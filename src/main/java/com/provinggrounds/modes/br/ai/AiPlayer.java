package com.provinggrounds.modes.br.ai;

import com.mojang.authlib.GameProfile;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: AiPlayer.java
 * 目的: AI 敵人本體。它就是一個「伺服器自己操作的玩家」，所以外觀、名條、受擊部位、防具、背包規則、
 *       倒地、墓碑、戰績全部和真人走同一套程式。沒有客戶端，移動與重力由伺服器每 tick 自己跑。
 * 執行者：伺服器（世界每 tick 呼叫 tick()）。
 */
public class AiPlayer extends ServerPlayer {

    private int errors;
    private final AiBrain brain;

    public AiPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
        this.brain = new AiBrain(this);
    }

    /** 正在搜的物資箱（讓隊友避開同一箱）。 */
    @javax.annotation.Nullable
    BlockPos brainTarget() { return brain.loot.target(); }

    /** 正在巡的建築編號（讓隊友分散到不同棟；沒有回傳 -1）。 */
    int brainHouse() { return brain.loot.houseId(); }

    /** 正要去撿的掉落物（讓隊友避開）。 */
    @javax.annotation.Nullable
    net.minecraft.world.entity.item.ItemEntity brainItem() { return brain.loot.groundTarget(); }

    /** Z-04：隊友倒地報點，喚醒這位 AI 重新評估戰術。 */
    void wakeForCallout(long now) { brain.board.raiseEmergency(now); }

    void expectGift(net.minecraft.world.entity.item.ItemEntity item) { brain.loot.expectGift(item); }

    /** 管理員監控：這位 AI 目前的狀態摘要。 */
    com.provinggrounds.network.AiDebugPacket.Entry debugEntry() { return brain.debugEntry(); }

    java.util.List<String> debugDetails() { return brain.debugDetails(); }

    /** 分析儀對這一位右鍵時印出的即時診斷。 */
    public java.util.List<String> tacticalSnapshot() { return brain.tacticalSnapshot(); }

    /** 聽到敵人的聲音（AISoundEventBus）。 */
    void hear(AISoundEventBus.Kind kind, Vec3 pos) { brain.hearing.add(kind, pos); }

    boolean geared() { return brain.highGround.geared(); }

    /** 裝備與血量評分（選指揮官、分派舔包）。 */
    @javax.annotation.Nullable
    AiCombat.Toss takeToss() { return brain.combat.takeToss(); }

    /** 自己小隊被偵測器掃到（只知道暴露了，不知道方位）。 */
    public void scanAlert() { brain.exposedUntil = level().getServer().getTickCount() + 100; }

    boolean blinded() { return brain.status.blind; }

    /** 附近有閃光彈引爆。 */
    void flashed(Vec3 at) { brain.status.flash(at); }

    /** X 光透視：隔牆知道這位移動中的敵人在哪（只對自己，不廣播）。 */
    public void xrayClue(java.util.UUID id, net.minecraft.world.phys.Vec3 pos) { brain.senses.report(id, pos, level().getServer().getTickCount()); }

    /** 自己發現了一個陷阱：記進個人避障記憶（不廣播給隊友）。 */
    public void avoidTrap(net.minecraft.world.phys.Vec3 at) { brain.nav.avoid(at, level().getServer().getTickCount() + 1200); }

    /** 被「欸你看」叫到抬頭（特殊道具呼叫）。 */
    public void forceLookUp() { brain.effects.lookUp(); }

    boolean lookingUp() { return brain.effects.lookingUp(); }

    /** 敵我不分：是不是把這位隊友認成敵人。 */
    boolean mistakes(net.minecraft.server.level.ServerPlayer mate) { return brain.effects.mistakes(mate); }

    boolean hudJammed() { return brain.effects.jammed(); }

    boolean confusedSides() { return brain.effects.confusedSides(); }

    /** 有子彈從身邊掠過（BulletWatch）。 */
    void bulletNear(net.minecraft.server.level.ServerPlayer shooter, boolean silenced, Vec3 flight) {
        try {
            brain.onWhiz(shooter, silenced, flight);
        } catch (RuntimeException e) {
            reportError(e);
        }
    }

    /** 最近 ticks 內被敵人打過。 */
    boolean hitWithin(int ticks) { return brain.lastEnemyHit >= 0 && level().getServer().getTickCount() - brain.lastEnemyHit < ticks; }

    boolean healing() { return brain.support.isHealing(); }

    boolean readyForAltar() { return brain.support.combatReady(); }

    double fitness() { return brain.gearScore() + getHealth() / 5.0; }

    boolean ignoresDrop(net.minecraft.world.entity.item.ItemEntity item) { return brain.bag.ignores(item); }

    /** 這位 AI 目前的敵人情報（隊內分工用）。 */
    java.util.Map<java.util.UUID, AiSenses.Contact> contacts() { return brain.senses.contacts; }

    boolean hasGun() { return brain.combat.bestGunSlot(20) >= 0; }

    /** 正在撤退打藥狀態。 */
    boolean retreating() { return brain.arbitrator.retreating() && level().getServer().getTickCount() - brain.arbitrator.actedAt < 40; }

    /** 聽到敵方槍聲：記進小隊敵情表（只有大概位置）。 */
    void noteGunfire(Vec3 heard, boolean silenced) {
        if (brain.status.deaf || brain.status.blind) return;
        TeamBlackboard.of(getUUID()).enemies.sound(heard, silenced ? AiConfig.silencedRadius() : AiConfig.loudRadius(), level().getServer().getTickCount());
    }

    /** 正在進攻（包抄、突入）：不適合被指派去救人。 */
    boolean pushing() { return brain.arbitrator.state == AiArbitrator.State.PUSH && level().getServer().getTickCount() - brain.arbitrator.actedAt < 20; }

    /** 正在掩體後跟這個目標對槍。 */
    boolean fightingFromCover(java.util.UUID enemy) {
        return brain.arbitrator.state == AiArbitrator.State.COVER && enemy.equals(brain.board.target);
    }

    /** 目前佔用的掩體。 */
    @javax.annotation.Nullable
    Vec3 coverSpot() { return brain.combat.coverSpot(); }

    void hurtBy(DamageSource source, float amount, float healthAfter) {
        try {
            brain.onHurt(source, amount, healthAfter);
        } catch (RuntimeException e) {
            reportError(e);
        }
    }

    @Override
    public void tick() {
        if (level().getServer().getTickCount() % 10 == 0) {
            connection.resetPosition();
            level().getChunkSource().move(this); // 一般玩家靠移動封包更新區塊載入，AI 要自己做
        }
        Vec3 before = position();
        boolean wasOnGround = onGround();
        try {
            brain.tick(); // 決定這 tick 的按鍵輸入
        } catch (RuntimeException e) {
            reportError(e);
        }
        super.tick();
        doTick(); // 一般玩家這一步由網路封包處理觸發：物理、使用物品、藥水效果
        com.provinggrounds.core.AirStrafePhysics.tickAiGroundReset(this);
        brain.peek.tickAirReturn();
        if (brain.overridesMovement()) {
            brain.afterPhysics(before);
        } else {
            brain.stickToStairs(wasOnGround);
            // 摔落傷害（一般玩家由移動封包計算）
            doCheckFallDamage(getX() - before.x, getY() - before.y, getZ() - before.z, onGround());
        }
    }

    /** AI 出錯時只記錄，不讓伺服器當機。 */
    void reportError(Throwable t) {
        if (errors++ < 5) ProvingGroundsMod.LOGGER.error("AI {} error", getGameProfile().name(), t);
    }
}
