package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.network.AiDebugPacket;
import net.minecraft.world.item.ItemStack;
import com.provinggrounds.core.WallClimb;
import net.minecraft.world.entity.Pose;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.MeleeGlassPacket;
import net.minecraft.world.InteractionHand;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 檔案: AiBrain.java
 * 目的: 一位 AI 的行為循環。每 tick 決定要看哪裡、往哪走、做什麼，再轉成跟玩家一樣的「按鍵輸入」。
 *   三層狀態機：戰略（每 10 tick 選宏觀目標）→ 戰術（每 5 tick 或緊急中斷時選手段）→ 執行（每 tick 只跑選中的那一個）。
 *   戰術優先順序：扶人中 → 投擲中 → 爆破後撤 → 強制脫困 → 規避投擲物 → 治療中 → 圈外趕路 → 速發育 → 拉扯／撤離 →
 *             治療 → 救隊友 → 提前開火 → 交戰／追擊 → 受擊警戒 → 爆破脫困／救援 → 戰略目標。
 *   戰略優先順序：進圈（中後期沿圈邊）→ 聽聲反應 → 勸架 → 復活牌與祭壇 → 舔包警戒 → 搜刮 → 支援隊友 →
 *             搶制高點（裝備齊全後）→ 巡邏。
 *   切換手持格、目標、路徑與蹲姿都經過黑板的最短鎖定時間；看門狗保底脫困。
 *   兩人以上站著時有一位指揮官，只發布戰略大方向（SquadIntent）。每位隊員照樣自己做戰略與戰術決定，
 *   大方向只在手邊沒事時讓人往建議地點靠攏（切換有 2 秒遲滯），不打斷任何正在做的事。
 *   敵人的資訊一律來自 {@link AiSenses}（眼睛）與 {@link AiHearing}（耳朵，只有大概位置），反透視。
 */
final class AiBrain {

    final AiPlayer self;
    final AiSenses senses;
    final AiNavigator nav;
    /** 山吹城（機關城）的跨區走法。 */
    final AiCastle castle;
    final AiCombat combat;
    final AiSupport support;
    final AiLoot loot;
    final AiHighGround highGround;
    final AiBreach breach;
    final AiHearing hearing;
    final AiKite kite;
    final AiThirdParty thirdParty;
    /** 團隊死鬥、佔點的目標（據點、巡戰）。 */
    final AiArena arena;
    /** 團隊模式：真人指揮官的指令（第 14 批）。 */
    final AiOrders orders;
    /** 統一威脅情報層。 */
    final ThreatContext threat;
    final AIBlackboard board = new AIBlackboard();
    // 緊急中斷偵測
    private long lastHit;
    private double lastRatio = 1;
    private boolean wasClose;
    private boolean crouching;
    // 看門狗
    private static final int WATCHDOG_TICKS = 200;
    private boolean stationary;
    private Vec3 dogPos = Vec3.ZERO, escapeDir = Vec3.ZERO;
    private long dogTick, dogSeen, escapeUntil, lastReset = -1000;
    private int resets;
    private double lastRemaining;
    // 翻上屋頂後往內踩實
    private Vec3 settleDir = Vec3.ZERO, settleFrom = Vec3.ZERO;
    private long settleUntil;
    /** 最後一次被敵方實體直接打到（毒圈扣血不算）。 */
    long lastEnemyHit = -1;
    final AiBag bag;
    final AiRescue rescue;
    final AiStatus status;
    // 跟隨大方向的遲滯
    private boolean heeding;
    private long heedSwitch;
    long now;
    /** 目前在做什麼（除錯監控顯示用）。 */
    String state = "待命";
    /** 目前在看的箱子或敵人（除錯監控顯示用；combatFocus = 交戰目標）。 */
    @Nullable Vec3 focus;
    boolean combatFocus;

    // 本 tick 的輸入
    private boolean hasLook;
    /** 這個 tick 已經由 snapLook 轉過準心（轉向段不再重複轉，避免一 tick 轉兩次超過強度轉角上限）。 */
    private long snapTick = -1;
    private float wantYaw, wantPitch;
    Vec3 move = Vec3.ZERO;
    boolean jump, sprint;
    @Nullable private Vec3 dropVelocity;

    private long jumpAt = -1;
    /** 落地過了（之後祭壇復活的空降直接往下降，不再飛回開局落點）。 */
    private boolean hasLanded;
    /** 第一次落地的時間。 */
    long landedAt;
    private long nextSwing;
    private long glassUntil;
    private long grantedTick = -1;
    private Prio granted = Prio.TRAVEL;
    @Nullable private Vec3 wander;
    private boolean wanderFlat;
    private static final float TURN_RATE = 40f, TRAVEL_TURN_RATE = 18f;
    /** 這 tick 躲在矮掩體後或原地打藥：一定要蹲著（不受姿勢鎖定限制）。 */
    boolean forceCrouch;
    /** 這 tick 要趴著（一格高掩體後面扶人）。 */
    boolean wantProne;
    /** 這 tick 正在踩進掩體停靠點最後一小段：微操不可以改移動方向。 */
    boolean precisionStep;
    /** 每 tick 找掩體的射線預算。 */
    final AiRayBudget rays = new AiRayBudget();
    /** 這 tick 戰術性蹲下（閃子彈、掩體後換彈）。 */
    boolean wantCrouch;
    private long wanderUntil;

    AiBrain(AiPlayer self) {
        this.self = self;
        this.senses = new AiSenses(self);
        this.nav = new AiNavigator(self, board);
        this.castle = new AiCastle(self);
        this.combat = new AiCombat(this);
        this.support = new AiSupport(this);
        this.loot = new AiLoot(this);
        this.highGround = new AiHighGround(this);
        this.breach = new AiBreach(this);
        this.hearing = new AiHearing(this);
        this.kite = new AiKite(this);
        this.thirdParty = new AiThirdParty(this);
        this.bag = new AiBag(this);
        this.rescue = new AiRescue(this);
        this.status = new AiStatus(this);
        this.ambush = new AiAmbush(this);
        this.pro = new AiPro(this);
        this.suppression = new AiSuppression(this);
        this.antiSniper = new AiAntiSniper(this);
        this.playbook = new AiPlaybook(this);
        this.combo = new AiCombo(this);
        this.retaliate = new AiRetaliate(this);
        this.threat = new ThreatContext(this);
        this.arbitrator = new AiArbitrator(this);
        this.micro = new AiMicro(this);
        this.peek = new AiCornerPeek(this);
        this.movement = new AiMovementTacticsEvaluator(this);
        this.gadgets = new AiGadgets(this);
        this.balloon = new AiBalloon(this);
        this.bell = new AiBell(this);
        this.gateKeeper = new AiGateKeeper(this);
        this.zipline = new AiZipline(this);
        this.elevator = new AiLift(this);
        this.arena = new AiArena(this);
        this.orders = new AiOrders(this);
        this.nav.bindMovement(movement);
    }

    /** 落地後 15 秒內、還沒湊齊槍、防具和藥：專心發育。 */
    boolean rushing() {
        if (AiMatch.arena()) return false; // 團隊模式身上裝備是配好的，沒有落地發育期
        if (!hasLanded || now - landedAt > 300) return false;
        return combat.bestGunSlot(20) < 0 || self.getArmorValue() == 0 || AiItems.countMedical(self) == 0;
    }

    /** 跳傘或翻爬中（移動由這裡接管，不算摔落傷害）。 */
    boolean overridesMovement() { return dropVelocity != null || nav.climbEnd != null; }

    void tick() {
        now = self.server.getTickCount();
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        dropVelocity = null;
        wantCrouch = false;
        wantStealthCrouch = false;
        wantCombatDodgeCrouch = false;
        forceCrouch = false;
        wantProne = false;
        precisionStep = false;
        runForced = false;
        stationary = false;
        nav.priority = 1;
        nav.resetOutputs();
        nav.clearRefusal();
        focus = null;
        combatFocus = false;
        state = "待命";
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!AiMatch.isInPlay() || !AiMatch.isAliveParticipant(self.getUUID()) || self.isSpectator()) {
            senses.clear();
            threat.clear();
            peek.reset();
            movement.reset();
            gadgets.reset();
            antiSniper.clear();
            AiReactionHelper.clear(self); // 死亡、重生、對局外：反應計時歸零
            apply();
            return;
        }
        TeamBlackboard own = TeamBlackboard.of(self.getUUID());
        own.refreshMode(self, now);
        own.elect(self, now);
        if (AiMatch.isOnPlane(self.getUUID())) {
            state = "飛機上";
            tickPlane(br);
            return;
        }
        if (AiMatch.isAirborne(self.getUUID())) {
            state = "跳傘中";
            tickDrop(br);
            return;
        }
        if (self.pranks.lagged()) { // 欸伺服器卡了：不思考，照最後方向滑行
            state = "斷線";
            loot.interrupt();
            self.pranks.coast();
            return;
        }
        if (AiMatch.isDowned(self.getUUID())) {
            loot.interrupt();
            com.provinggrounds.core.Zipline.release(self); // 掛在滑索上被擊倒：放手
            if (WallClimb.isClimbing(self)) WallClimb.cancelServer(self);
            senses.update(now);
            noteSightings(own);
            state = "倒地求生";
            antiSniper.clear();
            support.tickDowned();
            apply();
            return;
        }
        if (!hasLanded) {
            hasLanded = true;
            landedAt = now;
        }
        com.provinggrounds.core.AirStrafePhysics.tickAiGroundReset(self); // 落地後恢復可走上台階的高度
        if (com.provinggrounds.core.Zipline.isRiding(self)) { // 滑索上：雙手沒空，只看前方，位置由 Zipline 推進
            senses.update(now);
            noteSightings(own);
            zipline.ride();
            relax();
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            self.setShiftKeyDown(false);
            self.setSprinting(false);
            state = "滑索";
            return;
        }
        if (WallClimb.isPeeking(self) || WallClimb.isSliding(self)) { // 掛在牆上：只做探頭、放手或蹬牆跳
            senses.update(now);
            noteSightings(own);
            movement.tickHanging();
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            self.setShiftKeyDown(false);
            return;
        }
        if (WallClimb.isClimbing(self) && !movement.tryClimbEscape()) { // 翻爬中雙手騰不出來
            if (nav.climbEnd == null) nav.climbEnd = WallClimb.serverClimbTarget(self); // 滑牆滑到開口自動翻進去
            self.zza = 0;
            self.xxa = 0;
            self.setJumping(false);
            state = "翻爬中";
            return;
        }
        nav.watchFall(now);
        status.update();
        status.checkStun();
        senses.setAlerted(suppression.confused() || senses.alert != null
            || now - TeamBlackboard.of(self.getUUID()).lastCombat < 100);
        senses.update(now);
        noteSightings(own);
        support.tickBomb();
        nav.allowEscape = senses.contacts.values().stream().noneMatch(c -> c.visible);
        if ((now + self.getId()) % 10 == 0) {
            TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
            if (!self.pranks.jammed()) { // 顯示干擾中：收不到也送不出小隊情報
                for (AiSenses.Contact c : senses.contacts.values()) if (c.visible && !c.shared) squad.report(self, c);
                squad.receive(self, senses.contacts, now);
            }
            noteDangers(squad);
        }
        self.pranks.tick(this);
        think(br);
        micro.apply(target);
        peek.frame();
        movement.tickFrame(target);
        AiAmmoManager.guaranteeFloor(this);
        if (!self.pranks.brainwashed() && !AiMatch.arena()) bag.tick(); // 洗腦：不能開物品欄整理；團隊模式的裝備由模式管，不整理背包
        if (self.pranks.rooted()) holdStill(); // 定身中不算卡住
        watchdog();
        sectorWatch();
        apply();
        AiMatchStatsTracker.tick(self.getUUID(), arbitrator.statsMode()); // 只記錄，不影響行為
    }

    // ── 三層狀態機 ───────────────────────────────────────────────────────────
    // 戰略層（每 10 tick）：在 goals 裡選一個宏觀目標。
    // 戰術層（每 5 tick，或緊急中斷）：在 tactics 裡由上往下選一個手段；最後一項是「執行目前的戰略目標」。
    // 執行層（每 tick）：只跑目前選中的那一個，再由 apply() 轉成唯一的一組移動、視角、手持格與開槍。

    private static final int TACTIC_EVERY = 5, STRATEGY_EVERY = 10;

    /** 大逃殺獨有的行為（祭壇、毒圈、搜刮、炸牆、空降…）：團隊死鬥、佔點等其他模式直接略過。 */
    private BooleanSupplier brOnly(BooleanSupplier f) { return () -> !AiMatch.arena() && f.getAsBoolean(); }

    /** 只有團隊模式才有的目標（佔點據點、死鬥巡戰）。 */
    private BooleanSupplier arenaOnly(BooleanSupplier f) { return () -> AiMatch.arena() && f.getAsBoolean(); }

    private final List<BooleanSupplier> tactics = List.of(
        this::doBlinded, this::doReviveLock, brOnly(this::doAltarLock), this::doThrow, brOnly(this::doBreachRetreat), this::doWatchdogEscape, this::doSettle,
        this::doEvade, this::doHazard, this::doHealing, brOnly(this::doZoneHealFirst), brOnly(this::doZoneRun), brOnly(this::doRush), this::doRetreat, this::doStartHealing, this::doRevive,
        brOnly(this::doSoloRun), this::doCombat, brOnly(this::doBreachEscape), brOnly(this::doBreachRescue), this::doGoal);
    private final List<BooleanSupplier> goals = List.of(
        arenaOnly(this::goalOrders), arenaOnly(this::goalObjective), brOnly(this::goalZone), brOnly(this::goalForecast), brOnly(this::goalCloseGate), brOnly(this::goalSoloCards), brOnly(this::goalRegroup), brOnly(this::goalGuerrilla),
        this::goalHearing, this::goalThirdParty, brOnly(this::goalShootBalloon),
        brOnly(this::goalCards), this::goalGuard, brOnly(this::goalMedic), brOnly(this::goalIntent), this::goalFinishDowned, brOnly(this::goalUseBalloon), brOnly(this::goalRingBell), brOnly(this::goalLoot), this::goalSupport,
        arenaOnly(this::goalRoam), brOnly(this::goalHighGround), brOnly(this::goalPatrol));
    @Nullable private BooleanSupplier tactic, goal;
    private long tacticTick, goalTick, tacticStart, goalStart;

    /** 行動最短鎖定時間（2 秒）。 */
    private static final int COMMIT_TICKS = 40;
    /** tactics 前幾項（致盲～毒火）不受鎖定限制；治療中、撤退狀態、扶人與戰鬥狀態在清單中的位置。 */
    private static final int URGENT_TACTICS = 9, HEALING_INDEX = 9, RETREAT_INDEX = 13, REVIVE_INDEX = 15, COMBAT_INDEX = 17;

    private final AiProgress progress = new AiProgress();
    // 以下模組只是戰鬥主狀態的執行者，由 AiArbitrator 呼叫
    final AiAmbush ambush;
    final AiPro pro;
    final AiSuppression suppression;
    final AiAntiSniper antiSniper;
    final AiPlaybook playbook;
    final AiCombo combo;
    final AiRetaliate retaliate;
    final AiArbitrator arbitrator;
    /** 微操副層。 */
    final AiMicro micro;
    /** 轉角側移拉出、依強度的身法。 */
    final AiCornerPeek peek;
    final AiMovementTacticsEvaluator movement;
    final AiGadgets gadgets;
    /** 萬象大陸的偵查氣球（第 29 批）。 */
    final AiBalloon balloon;
    /** 地圖特色（第 30 批）：緋櫻古城敲鐘、山吹城關機關擋敵、霓虹深城滑索。 */
    final AiBell bell;
    final AiGateKeeper gateKeeper;
    final AiZipline zipline;
    final AiLift elevator;
    /** 非交戰靜步與交戰閃避蹲起分開控制（走路邏輯與對槍邏輯互不干擾）。 */
    boolean wantStealthCrouch;
    boolean wantCombatDodgeCrouch;
    /** 這 tick 在落地逃逸／搶槍：強制不蹲、衝刺。 */
    private boolean runForced;
    private long nextEscapeSmoke;

    void forceRun() { runForced = true; }
    /** 這個行為的移動目標被拒絕（黑名單、圈外、3 秒沒進展）。 */
    private boolean moveRefused;
    /** 這個行為是在進圈或救人：不套用圈外過濾與進展看門狗。 */
    private boolean zoneMove;

    /** 目標被拒絕但行為自己有替代做法（例如原地打藥），不算失敗。 */
    void acceptRefusal() { moveRefused = false; }

    // 這 tick 的情境
    private BattleRoyaleMode br;
    @Nullable private AiSenses.Contact target;
    @Nullable private Circle circle;

    /** 自己小隊被偵測器掃到，提高警覺到這個時間（手上保持拿槍）。 */
    long exposedUntil;
    /** 5 格內有敵人動靜：這段時間不開箱、不整理背包、不開始非緊急讀條。 */
    private long closeThreatUntil, lastCloseSound, lastLootAlert;

    boolean closeThreat() { return now < closeThreatUntil; }

    /** 手上沒有能用的槍（沒槍或沒子彈）；空手的人優先搜刮，不跟小隊意向走。 */
    boolean unarmed() { return combat.bestGunSlot(20) < 0; }

    /** 純規則：小隊意向（重整、集合）是否適用於這個人。沒槍時只有「正在跑圈」例外。 */
    static boolean intentApplies(boolean unarmed, boolean advancingIntoZone) {
        return !unarmed || advancingIntoZone;
    }

    /** 純規則：換成拿刀趕路前的「平靜」條件；有警報、倒地通報、近 10 秒聽到槍爆聲都不拿刀。 */
    static boolean calmForMelee(boolean noAlert, boolean notExposed, boolean noRecentContact, boolean noSquadAlert, boolean noDowned, boolean noRecentCombatSound) {
        return noAlert && notExposed && noRecentContact && noSquadAlert && noDowned && noRecentCombatSound;
    }

    /** 純規則：低空備用落點（第 i 人）的半徑與角度；每滿 4 人外擴一圈、角度偏 45 度，避免第 5 人起重疊。 */
    static double[] dropSpot(int index) {
        int i = Math.max(0, index);
        double radius = 9 + 9 * (i / 4);
        double angle = (i % 4) * Math.PI / 2 + (i / 4) * Math.PI / 4;
        return new double[] { radius, angle };
    }

    @Nullable
    AiSenses.Contact target() { return target; }

    /** 5 格內出現敵方腳步聲或貼臉的敵人：立刻中斷開箱、整理、讀祭壇與血量還夠時的打藥。 */
    private boolean checkCloseThreat() {
        if (!AiConfig.cqcEnabled()) return false;
        boolean threat = target != null && target.visible && target.pos.distanceToSqr(self.position()) <= 25;
        for (AiHearing.Heard h : hearing.recent()) {
            if (h.tick() <= lastCloseSound || now - h.tick() > 10 || h.pos().distanceToSqr(self.position()) > 25) continue;
            AISoundEventBus.Kind k = h.kind();
            if (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT && k != AISoundEventBus.Kind.BREAK) continue;
            lastCloseSound = h.tick();
            threat = true;
        }
        if (!threat) return false;
        boolean fresh = !closeThreat();
        closeThreatUntil = now + 40;
        loot.interrupt();
        if (self.getHealth() > self.getMaxHealth() * 0.5f) support.interruptHealing();
        if (board.altar != null) {
            if (AiMatch.isReadingAltar(self.getUUID())) AiMatch.interruptProgress(self);
            board.altar = null;
        }
        return fresh;
    }

    /**
     * 搜刮時每 5 tick 聽一次 24 格內的敵方腳步聲與槍聲：一有動靜就蓋上箱子、2 秒內不再搜，改由聽聲預瞄與交戰接手。
     * 手上還沒有能打的槍時繼續搜（不然只會空手發呆）。
     */
    private boolean checkLootAlert() {
        if (now % 5 != 0 || (loot.target() == null && loot.groundTarget() == null) || combat.bestGunSlot(12) < 0) return false;
        for (AiHearing.Heard h : hearing.recent()) {
            if (h.tick() <= lastLootAlert || now - h.tick() > 10 || h.pos().distanceToSqr(self.position()) > 24 * 24) continue;
            AISoundEventBus.Kind k = h.kind();
            if (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT && k != AISoundEventBus.Kind.GUNFIRE) continue;
            lastLootAlert = now + 100; // 遠處一直有聲音時，至少讓它搜 3 秒再重新警戒
            loot.interrupt();
            closeThreatUntil = Math.max(closeThreatUntil, now + 40);
            return true;
        }
        return false;
    }

    private void think(BattleRoyaleMode mode) {
        br = mode;
        circle = AiMatch.circle();
        // 近距離突然冒出敵人：解除主狀態鎖定；打藥中被貼臉：放下藥反打
        boolean surprised = arbitrator.checkCloseQuarters() | arbitrator.checkHealBreach();
        target = combat.chooseTarget();
        if (target != null) {
            focus = target.predicted(now).add(target.aim);
            combatFocus = true;
            if (target.visible) TeamBlackboard.of(self.getUUID()).lastCombat = now;
        }
        TeamBlackboard.of(self.getUUID()).coordinate(self, now);
        combo.tick();
        boolean interrupt = checkEmergency() | checkCloseThreat() | checkLootAlert() | antiSniper.poll() | hearing.pollThrown() | surprised;
        if ((now + self.getId()) % 10 == 0) TeamTactics.detectAdvantage(this);
        if ((now + self.getId()) % 5 == 0) TeamTactics.detectFocus(this);
        if (target != null || senses.alert != null) { // 交戰中：指揮官持續更新大方向、分配角色
            TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
            if (isCommander()) {
                if (now % 20 == 0) planIntent(squad);
                if (TeamTactics.advantage(this)) {
                    squad.intent = SquadIntent.ADVANCE;
                    squad.intentPoint = squad.advantageAt;
                }
            }
            TeamTactics.assignRoles(this);
        }
        if (ambush.sense(target)) { // 突襲：1 tick 內放下手邊的事、重新決定
            loot.interrupt();
            if (self.isUsingItem() && combat.bestGunSlot(12) >= 0) support.interruptHealing();
            board.raiseEmergency(now);
            goal = null;
            interrupt = true;
        }
        threat.update(target);
        if (zoneRunFirst()) {
            support.interruptHealing();
            if (board.altar != null) {
                if (AiMatch.isReadingAltar(self.getUUID())) AiMatch.interruptProgress(self);
                board.altar = null;
            }
            if (run(urgentZoneRun)) {
                choose(urgentZoneRun);
                return;
            }
        }
        boolean pending = combat.throwing() || combo.averting() || AiMatch.reviveTargetOf(self.getUUID()) != null || breach.retreating() || support.isHealing();
        boolean evaluate = tactic == null || interrupt || pending || status.blind || status.hazard || now - tacticTick >= TACTIC_EVERY;
        if (!evaluate && run(tactic)) return;
        BooleanSupplier held = evaluate ? tactic : null; // 剛跑過又失敗的不再重跑
        // 行動鎖定：切到一個行動後至少做 2 秒；只有保命類戰術、看得到敵人的交戰與三種最高危機能搶走
        if (held != null && now - tacticStart < COMMIT_TICKS && !crisis()) {
            for (BooleanSupplier option : tactics) {
                if (option != held && urgent(option) && run(option)) {
                    choose(option);
                    return;
                }
            }
            if (run(held)) {
                tacticTick = now;
                return;
            }
        }
        for (BooleanSupplier option : tactics) {
            if (run(option)) {
                choose(option);
                return;
            }
        }
        tactic = null;
    }

    private final BooleanSupplier urgentZoneRun = this::doZoneRun;

    /** 要不要放下所有事先跑圈：撐不到安全區，而且不是正在脫困、炸牆、丟東西，手上的藥讀完也救不回來。 */
    private boolean zoneRunFirst() {
        if (status.blind || status.hazard || now < settleUntil || now < escapeUntil || detour != null
            || combat.throwing() || breach.retreating() || !zoneRunUrgent()) return false;
        return !support.isHealing() || !support.finishingSaves(AiMatch.zoneDamagePerSecond(), zoneRunSeconds());
    }

    /** 與 tactics 清單同順序的戰術名稱（監控器與切換日誌用）。 */
    private static final String[] TACTIC_NAMES = {
        "致盲", "扶人鎖定", "祭壇鎖定", "投擲", "爆破撤退", "看門狗脫困", "落地整備",
        "躲雷", "毒火", "治療中", "先打藥再跑圈", "跑圈", "衝刺", "撤退", "開始打藥", "救援",
        "單人跑圈", "戰鬥", "爆破脫困", "爆破救援", "戰略目標" };
    private long flipWindowStart;
    private int flipCount;

    /** 目前控制中的戰術名稱。 */
    String tacticName() {
        int i = tactic == null ? -1 : tactics.indexOf(tactic);
        return i >= 0 && i < TACTIC_NAMES.length ? TACTIC_NAMES[i] : "無";
    }

    /** 除錯：1 秒內切換超過 3 次寫一筆日誌（預設關，只收統計）。 */
    private void noteFlip(BooleanSupplier next) {
        if (!AiConfig.logTacticFlip()) return;
        if (now - flipWindowStart > 20) {
            flipWindowStart = now;
            flipCount = 0;
        }
        if (++flipCount == 4) {
            int i = tactics.indexOf(next);
            com.provinggrounds.ProvingGroundsMod.LOGGER.info("AI {} 戰術 1 秒內切換超過 3 次，最新：{}（{}）",
                self.getGameProfile().getName(), i >= 0 && i < TACTIC_NAMES.length ? TACTIC_NAMES[i] : "?", state);
        }
    }

    private void choose(BooleanSupplier option) {
        if (option != tactic) {
            tacticStart = now;
            noteFlip(option);
        }
        tactic = option;
        tacticTick = now;
    }

    /** 執行一個行為；做到一半發現目標在黑名單或圈外就當成沒做成，換下一個。 */
    private boolean run(BooleanSupplier option) {
        moveRefused = false;
        zoneMove = false;
        boolean done = option.getAsBoolean();
        return done && !moveRefused;
    }

    /** 不受行動鎖定限制的戰術（清單前段的保命項目，加上看得到敵人時的交戰）。 */
    private boolean urgent(BooleanSupplier option) {
        int i = tactics.indexOf(option);
        // 已經在打藥就一定輪到打藥流程，否則被鎖定的「撤退／開始打藥」只會站著空轉
        return i >= 0 && (i < URGENT_TACTICS || i == RETREAT_INDEX || (i == HEALING_INDEX && support.isHealing())
            || (i == REVIVE_INDEX && arbitrator.rescueUrgent())
            || (i == COMBAT_INDEX && ((target != null && target.visible) || ambush.active() || retaliate.active() || suppression.confused() || antiSniper.active())));
    }

    /** 三種最高危機：剛被敵人打中、敵人在 6 格內、毒圈正要吞掉自己。 */
    private boolean crisis() {
        if (now - lastEnemyHit <= 10) return true;
        if (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 36) return true;
        return ambush.active() || zonePressure();
    }

    /** 人在圈外，或毒圈正在收、自己還沒進下一圈。 */
    boolean zonePressure() {
        return outsideZone() || (circle != null && circle.isShrinking() && shouldMoveIn(circle));
    }

    private boolean doRetreat() {
        return arbitrator.tickRetreat(target);
    }

    private boolean doCombat() {
        return arbitrator.tickCombat(target);
    }

    /** 血量健康、手上有槍：獨狼也敢主動出擊。 */
    boolean strong() {
        return self.getHealth() >= self.getMaxHealth() * 0.75f && combat.bestGunSlot(20) >= 0;
    }

    /** 緊急中斷：剛被打、血量剛跌破拉扯門檻、敵人剛貼臉、聽到拉插銷。 */
    private boolean checkEmergency() {
        boolean hit = senses.hits.stream().anyMatch(h -> h.tick() > lastHit);
        if (hit) lastHit = now;
        double ratio = self.getHealth() / self.getMaxHealth(), threshold = AiKite.threshold();
        boolean low = ratio < threshold && lastRatio >= threshold;
        lastRatio = ratio;
        boolean close = target != null && target.visible && target.pos.distanceToSqr(self.position()) < 36;
        boolean newClose = close && !wasClose;
        wasClose = close;
        if (hit || low || newClose) board.raiseEmergency(now);
        return hit || low || newClose || hearing.newThrow();
    }

    /** 離開戰鬥狀態：收起瞄準、清掉監控上的敵人目標。 */
    void relax() {
        focus = null;
        combatFocus = false;
        TaczBot.aim(self, false);
    }

    /** 跑進安全區（圈正在收時是下一圈）要幾秒。 */
    private double zoneRunSeconds() {
        return AiZoneRun.seconds(outsideZone() ? circle.distanceOutside(self.getX(), self.getZ())
            : Math.hypot(self.getX() - circle.nextX(), self.getZ() - circle.nextZ()) - circle.nextRadius());
    }

    /** 人在圈外（或圈正在收、趕到下一圈再加打藥就來不及），照目前血量撐不到安全區。 */
    private boolean zoneRunUrgent() {
        if (circle == null || !circle.started()) return false;
        if (!outsideZone()) {
            final double healSeconds = 4; // 估計一個醫療品的讀條秒數
            if (!circle.isShrinking() || circle.nextRadius() < 0 || !shouldMoveIn(circle)
                || zoneRunSeconds() + healSeconds <= circle.secondsLeft()) return false;
        }
        return AiZoneRun.urgent(self.getHealth(), AiMatch.zoneDamagePerSecond(), zoneRunSeconds());
    }

    private boolean outsideZone() {
        return circle != null && circle.started() && circle.isOutside(self.getX(), self.getZ());
    }

    // ── 戰術層 ──

    private boolean doReviveLock() {
        if (!support.tickReviveLock()) return false; // 扶人中：原地不動、不轉向、不做別的事
        state = "扶起隊友";
        holdStill();
        return true;
    }

    /** 讀祭壇中：站定、準心鎖死祭壇、不換手持格。只有直接受傷或 20 格內看得到敵人才中斷。 */
    private boolean doAltarLock() {
        BlockPos altar = board.altar;
        if (altar == null) return false;
        boolean hurt = senses.hits.stream().anyMatch(h -> h.tick() > board.altarStart);
        boolean threat = target != null && target.visible && target.pos.distanceToSqr(self.position()) < 20 * 20;
        if (hurt || threat || !AiMatch.isReadingAltar(self.getUUID())) {
            if (AiMatch.isReadingAltar(self.getUUID())) AiMatch.interruptProgress(self);
            board.altar = null;
            return false;
        }
        nav.stop();
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        wantCrouch = false;
        snapLookPrecise(Vec3.atBottomCenterOf(altar).add(0, 0.8, 0));
        holdStill();
        focus = null;
        combatFocus = false;
        state = "祭壇復活中";
        return true;
    }

    /** 剛翻上屋頂：往裡面再走一段踩實。 */
    private boolean doSettle() {
        if (now >= settleUntil) return false;
        Vec3 ahead = self.position().add(settleDir.scale(0.5));
        boolean edge = self.serverLevel().noCollision(self, new net.minecraft.world.phys.AABB(ahead.x - 0.05, self.getY() - 1.25, ahead.z - 0.05,
            ahead.x + 0.05, self.getY() + 0.3, ahead.z + 0.05));
        if (edge || self.position().distanceToSqr(settleFrom) >= 1.2 * 1.2) {
            settleUntil = 0;
            return false;
        }
        move = settleDir;
        state = "登上屋頂";
        return true;
    }

    private boolean doBlinded() {
        return status.tickBlind();
    }

    private boolean doHazard() {
        zoneMove = true; // 走出毒火：不過濾
        if (status.tickLift()) return true;
        return status.tickHazard(target) || status.tickShelter(target);
    }

    private boolean doThrow() {
        if (!combat.tickThrow()) return combo.tickAvert(); // 閃光爆炸前轉開視線（團隊模式的閃後拉出）
        state = "投擲中";
        holdStill();
        return true;
    }

    private boolean doBreachRetreat() {
        if (!breach.tickRetreat()) return false;
        state = "炸牆脫困";
        return true;
    }

    /** 看門狗觸發後的強制脫離：朝一個方向衝跳。 */
    private boolean doWatchdogEscape() {
        if (detour != null) { // 繞行中：走到、超時、走不到或遇敵就結束
            if (now >= detourUntil || nav.failed() || (target != null && target.visible)) {
                detour = null;
            } else {
                zoneMove = true; // 不套用圈外與進展過濾
                if (!walkTo(detour, 1.2)) {
                    state = "繞路脫困";
                    return true;
                }
                detour = null;
            }
        }
        if (now >= escapeUntil) return false;
        state = "強制脫困";
        move = escapeDir;
        jump = true;
        sprint = true;
        return true;
    }

    private boolean doEvade() {
        zoneMove = true; // 躲手榴彈：不過濾
        if (!hearing.tickEvade()) return false;
        loot.interrupt();
        state = "規避投擲物";
        return true;
    }

    /** 山吹城：低血量、還沒開始讀條時，機關台就在旁邊就先把追兵關在外面再打藥（否則打藥與關門會輪流搶移動，兩邊都做不成）。 */
    private boolean closeGateFirst() {
        if (self.isUsingItem() || self.getHealth() >= self.getMaxHealth() * 0.6f || !gateKeeper.tick(true)) return false;
        support.stopHealing();
        loot.interrupt();
        nav.priority = 2;
        state = "關機關擋敵";
        return true;
    }

    private boolean doHealing() {
        if (support.isHealing() && closeGateFirst()) return true;
        if (!support.tickHealing(target)) return false;
        state = outsideZone() ? "毒圈打藥" : "撤退補血";
        if (self.isUsingItem()) holdStill();
        return true;
    }

    /** 圈外血量低於 55%（或拉扯門檻）且有藥：先把一個補品讀完。 */
    private boolean doZoneHealFirst() {
        if (!outsideZone() || AiItems.countMedical(self) == 0
            || self.getHealth() >= self.getMaxHealth() * Math.max(0.55, AiKite.threshold())) return false;
        if (!support.startZonePriorityHeal(target)) return false;
        loot.interrupt();
        nav.priority = 2;
        state = "毒圈打藥";
        return true;
    }

    private boolean doZoneRun() {
        if (!zoneRunUrgent() && (!outsideZone() || (target != null && target.visible))) return false;
        loot.interrupt();
        nav.priority = 2;
        support.zoneSpecials();
        if (support.startZoneHealing(circle, target)) {
            state = "毒圈打藥";
        } else if (breach.tickEscape(circle)) {
            state = "炸牆脫困";
        } else {
            state = "切刀跑圈";
            zoneMove = true;
            travelFlat(zoneGoal(circle), 3);
        }
        return true;
    }

    private boolean doRush() {
        if (ambush.active()) return false; // 突襲中：交給戰鬥狀態
        if (!rushing() || (target != null && target.visible
            && (combat.bestGunSlot(20) >= 0 || target.predicted(now).distanceToSqr(self.position()) <= 16))) return false;
        if (!loot.tick(false)) return false;
        state = "速發育";
        return true;
    }


    private boolean doStartHealing() {
        if (closeThreat() && self.getHealth() > self.getMaxHealth() * 0.5f) return false;
        if (closeGateFirst()) return true;
        if (!support.startHealing(target)) return false;
        loot.interrupt();
        state = "撤退補血";
        return true;
    }

    private boolean doRevive() {
        if (!rescue.tick(target)) return false;
        loot.interrupt();
        return true;
    }


    private boolean doBreachEscape() {
        if (!breach.tickEscape(circle)) return false;
        relax();
        loot.interrupt();
        state = "炸牆脫困";
        return true;
    }

    private boolean doBreachRescue() {
        if (!breach.tickRescue()) return false;
        relax();
        loot.interrupt();
        state = "爆破救援";
        return true;
    }

    // ── 小隊性格 ──

    SquadMode mode() { return TeamBlackboard.of(self.getUUID()).mode; }

    // ── 指揮官 ──

    /** 目前的指揮官；沒有編制回傳 null。 */
    @Nullable
    AiPlayer commander() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.leader == null ? null : AiManager.get(squad.leader);
    }

    private boolean isCommander() { return self.getUUID().equals(TeamBlackboard.of(self.getUUID()).leader); }

    /** 指揮官：依全隊裝備與血量決定大方向（40% 以下重整；全員 75% 以上才進取）。 */
    private void planIntent(TeamBlackboard squad) {
        if (!squad.intentDue(now)) return;
        boolean geared = true, healthy = true;
        AiPlayer hurt = null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            float ratio = m.getHealth() / m.getMaxHealth();
            if (!m.geared()) geared = false;
            if (ratio < 0.75f) healthy = false;
            if (ratio < 0.4f || m.healing()) hurt = m;
        }
        Vec3 here = self.position();
        SquadIntent intent;
        Vec3 point = null;
        if (hurt != null) {
            intent = SquadIntent.REGROUP;
            point = hurt.position();
        } else if (circle != null && shouldMoveIn(circle)) {
            intent = SquadIntent.ADVANCE; // 跑圈是保命，裝備不齊也要建議
            point = zoneGoal(circle);
        } else if (!geared) {
            intent = SquadIntent.DEVELOP;
            point = squad.intent == SquadIntent.DEVELOP && squad.intentPoint != null
                && squad.intentPoint.distanceToSqr(here) < 40 * 40 ? squad.intentPoint : here;
        } else if (!healthy) { // 40～74%：維持原本節奏
            return;
        } else {
            Vec3 drop = openAirdrop();
            if (squad.dangers.inside(here.x, here.z, now)) {
                intent = SquadIntent.LEAVE_DANGER;
                if (circle != null) point = new Vec3(circle.nextX(), here.y, circle.nextZ());
            } else if (drop != null) {
                intent = SquadIntent.AIRDROP;
                point = drop;
            } else if (hearing.recent().stream().anyMatch(h -> h.kind() == AISoundEventBus.Kind.GUNFIRE
                && now - h.tick() < 120 && h.pos().distanceToSqr(here) > 30 * 30)) {
                intent = SquadIntent.WATCH_FIGHT;
            } else {
                intent = SquadIntent.ADVANCE;
                if (circle != null && circle.nextRadius() >= 0) point = zoneGoal(circle);
            }
        }
        squad.intent = intent;
        squad.intentPoint = point;
    }

    /** 安全區裡最近的已落地空投箱。 */
    @Nullable
    private Vec3 openAirdrop() {
        Vec3 best = null;
        for (BlockPos p : com.provinggrounds.data.AirdropLedger.get(self.server).entries()) {
            if (!self.serverLevel().isLoaded(p) || !self.serverLevel().getBlockState(p).is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())
                || (circle != null && circle.started() && circle.isOutside(p.getX(), p.getZ()))
                || p.distSqr(self.blockPosition()) > 160 * 160) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (best == null || at.distanceToSqr(self.position()) < best.distanceToSqr(self.position())) best = at;
        }
        return best;
    }

    /** 可不可以把空投當目標：裝備齊全、血量健康；有指揮官時要他把大方向定為爭奪空投。 */
    boolean wantsAirdrop() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (squad.leader != null) return squad.intent == SquadIntent.AIRDROP;
        return mode() != SquadMode.SOLO && highGround.geared() && self.getHealth() >= self.getMaxHealth() * 0.75f;
    }

    /** 隊友殘血又沒藥：身上有兩個以上就帶一個過去。 */
    private boolean goalMedic() {
        if (unarmed() || AiItems.countMedical(self) < 2) return false; // 沒槍先去找槍，不送藥
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m == self || AiMatch.isDowned(m.getUUID()) || m.getHealth() >= m.getMaxHealth() * 0.4f
                || AiItems.countMedical(m) > 0 || m.distanceToSqr(self) > 48 * 48 || !zoneAllows(m.position())) continue;
            for (int i = 0; i < 36; i++) {
                ItemStack s = self.getInventory().getItem(i);
                if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
                if (m.distanceToSqr(self) <= 4 * 4) {
                    loot.give(m, s, 1);
                } else {
                    travel(m.position(), 3);
                }
                state = "送藥給隊友";
                return true;
            }
        }
        return false;
    }

    /**
     * 手邊沒事時回應指揮官的大方向：離建議地點超過 20 格就自己規劃路線靠過去；
     * 就地重整時健康的人在附近架槍。開始與停止回應之間至少隔 2 秒。
     */
    private boolean goalIntent() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        // 沒槍的人不跟意向走（先搜刮）；只有「跑圈」例外，跑圈本身由 goalZone 處理
        if (!intentApplies(unarmed(), squad.intent == SquadIntent.ADVANCE && circle != null && shouldMoveIn(circle))) {
            heeding = false;
            return false;
        }
        Vec3 point = squad.intentPoint;
        boolean busy = loot.busy() || support.isHealing() || TaczBot.isReloading(self);
        boolean want = squad.leader != null && point != null && !busy && squad.intent != SquadIntent.DEVELOP
            && self.position().distanceToSqr(point) > (heeding ? 12 * 12 : 20 * 20);
        if (want != heeding && now - heedSwitch >= 40) {
            heeding = want;
            heedSwitch = now;
        }
        if (point == null || busy || !zoneAllows(point)) return false;
        if (heeding) {
            state = "響應意向：" + (squad.intent == null ? "" : squad.intent.label);
            travel(point, 10);
            return true;
        }
        if (squad.intent != SquadIntent.REGROUP || self.getHealth() < self.getMaxHealth() * 0.75f
            || self.position().distanceToSqr(point) > 20 * 20) return false;
        state = "掩護重整";
        holdStill();
        wantCrouch = true;
        Vec3 out = self.position().subtract(point).multiply(1, 0, 1);
        lookAt(self.getEyePosition().add((out.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : out.normalize()).scale(20)));
        return true;
    }

    /** 指派一名裝備達標、離牌最近的隊員去摸牌復活。 */
    private void assignRevive(TeamBlackboard squad) {
        if (!support.cardsPending()) {
            squad.assignee = null;
            return;
        }
        List<Vec3> cards = br.teamGroundCards(self.getUUID());
        AiPlayer best = null;
        double bestScore = Double.MAX_VALUE;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (AiMatch.isDowned(m.getUUID())) continue;
            double score = (cards.isEmpty() ? 0 : m.position().distanceTo(cards.get(0))) - (m.readyForAltar() ? 1000 : 0)
                - (m.getUUID().equals(squad.assignee) ? 20 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = m;
            }
        }
        squad.assignee = best == null ? null : best.getUUID();
    }

    /** 復活牌建議由指派的人處理，避免大家擠同一張；自己就在牌旁邊或手上有牌照樣可以做。 */
    private boolean myCardJob() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.leader == null || squad.assignee == null || self.getUUID().equals(squad.assignee)
            || br.teamGroundCards(self.getUUID()).stream().anyMatch(c -> c.distanceToSqr(self.position()) < 12 * 12);
    }

    // ── 安全區邊界 ──

    /** 圈內保留的緩衝格數。 */
    private static final double ZONE_MARGIN = 3.0;

    private static boolean within(double x, double z, double cx, double cz, double radius) {
        return Math.hypot(x - cx, z - cz) <= Math.max(radius * 0.5, radius - ZONE_MARGIN);
    }

    /**
     * 能不能把這個位置當搜刮、轉點、高點目標：在目前圈內 3 格以上；下一圈快到了（收縮中或 45 秒內）也要在下一圈內。
     */
    boolean zoneAllows(Vec3 p) {
        Circle c = AiMatch.circle();
        if (c == null) return true;
        if (c.started() && !within(p.x, p.z, c.centerX(), c.centerZ(), c.radius())) return false;
        double r = c.nextRadius();
        if (r < 0 || !(c.isShrinking() || c.secondsLeft() < 45)) return true;
        // 跟 shouldMoveIn 用同一條線，避免挑到「走過去又被進圈邏輯叫回來」的目標
        double edge = c.completedStages() >= 2 ? 0.93 : 0.85;
        return Math.hypot(p.x - c.nextX(), p.z - c.nextZ()) <= Math.min(r * edge, Math.max(r * 0.5, r - ZONE_MARGIN));
    }

    /** 撤退、掩體、包抄點必須在目前圈內 3 格以上；自己已經在邊界外時只接受更靠內的點。 */
    boolean zoneSafe(Vec3 p) {
        Circle c = AiMatch.circle();
        if (c == null || !c.started()) return true;
        double limit = Math.max(c.radius() * 0.5, c.radius() - ZONE_MARGIN);
        double here = Math.hypot(self.getX() - c.centerX(), self.getZ() - c.centerZ());
        double there = Math.hypot(p.x - c.centerX(), p.z - c.centerZ());
        return there <= limit || (here > limit && there < here - 0.5);
    }

    /** 把圈外的目的地拉回圈內。 */
    Vec3 zoneClamp(Vec3 p) {
        Circle c = AiMatch.circle();
        if (c == null || !c.started()) return p;
        double limit = Math.max(c.radius() * 0.5, c.radius() - ZONE_MARGIN - 0.5);
        double dx = p.x - c.centerX(), dz = p.z - c.centerZ(), d = Math.hypot(dx, dz);
        return d <= limit || d < 0.01 ? p : new Vec3(c.centerX() + dx / d * limit, p.y, c.centerZ() + dz / d * limit);
    }

    /** 裝備評分（選指揮官與舔包人選）。 */
    double gearScore() {
        double score = self.getArmorValue() + Backpack.level(self) * 3 + AiItems.countMedical(self) * 1.5;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            if (AiItems.hasAmmo(self, self.getInventory().getItem(slot))) score += 8;
        }
        return score;
    }

    /** 雙人模式的另一位站著的 AI 隊友；其他模式回傳 null。 */
    @Nullable
    AiPlayer partner() {
        if (mode() != SquadMode.DUO) return null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && !AiMatch.isDowned(m.getUUID())) return m;
        }
        return null;
    }

    /** 不追擊：獨狼、雙人離隊友超過 14 格、雙人面對三人以上。 */
    /** 純規則：中強度以上、血量健康、只有 1 個敵人時，單人也可以追擊。 */
    static boolean soloMayChase(int tier, double hpRatio, int enemies) {
        return tier >= 1 && hpRatio >= 0.7 && enemies == 1;
    }

    /** 純規則：單人中強度以上，30 格內、自己有掩體或敵人沒看到自己（背對）時可以開火。 */
    static boolean soloMayFire(int tier, double dist, boolean hasCover, boolean enemyUnaware) {
        return tier >= 1 && dist < 30 && (hasCover || enemyUnaware);
    }

    boolean restrained() {
        SquadMode m = mode();
        if (m == SquadMode.SOLO) {
            int enemies = (int) senses.contacts.values().stream().filter(c -> now - c.seenTick < 100 && !c.rough).count();
            if (soloMayChase(AiDifficultyResolver.getEffectiveTier(self).ordinal(), self.getHealth() / self.getMaxHealth(), enemies)) return false;
            return !(thirdParty.striking() || strong());
        }
        if (m != SquadMode.DUO) return false;
        AiPlayer mate = partner();
        if (mate != null && mate.distanceToSqr(self) > 14 * 14) return true;
        return senses.contacts.values().stream().filter(c -> now - c.seenTick < 100 && !c.rough).count() >= 3;
    }

    /**
     * 靜步摸近：只在室內或實心牆後、知道 10 格內有看不到的敵人、而且自己沒在挨打時短暫蹲走。
     * 露天空地一律正常跑；突襲應急、毒圈逼近、多方夾擊、附近有隊友倒地要救時也不蹲。
     */
    private boolean sneaking() {
        if (ambush.active() || outsideZone() || (target != null && target.visible && !target.facingAway)
            || senses.hits.stream().anyMatch(h -> now - h.tick() < 60)) return false;
        if (circle != null && circle.started() && circle.isShrinking() && shouldMoveIn(circle)) return false;
        // 團隊模式與迷你死鬥（第 12 批）：露天也靜走，範圍加大，聽到槍聲也算，但有時間預算（不能一直龜速）
        boolean arena = AiMatch.arena();
        if (arena) {
            if (arbitrator.retreating() || now < sneakCoolUntil) return false;
        } else if (!covered()) {
            return false;
        }
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate != self && (br != null || arena) && AiMatch.isDowned(mate.getUUID()) && mate.distanceToSqr(self) < 30 * 30) return false;
        }
        double range = arena ? ARENA_SNEAK_RANGE : 10;
        int window = arena ? 150 : 120;
        List<Vec3> near = new ArrayList<>();
        for (AiSenses.Contact c : senses.contacts.values()) {
            if ((!c.visible || c.facingAway) && !c.rough && now - c.seenTick < (arena ? 150 : 200)
                && c.pos.distanceToSqr(self.position()) < range * range) near.add(c.pos);
        }
        for (AiHearing.Heard h : hearing.recent()) {
            if (now - h.tick() < window && h.kind() != AISoundEventBus.Kind.EXPLOSION && h.kind() != AISoundEventBus.Kind.THROW
                && (arena || h.kind() != AISoundEventBus.Kind.GUNFIRE)
                && h.pos().distanceToSqr(self.position()) < range * range
                && !senses.canSee(self.getEyePosition(), h.pos().add(0, 1.2, 0))) near.add(h.pos());
        }
        if (near.isEmpty()) {
            sneakStart = 0;
            return false;
        }
        // 兩邊夾擊（方向差超過 100 度）：不潛行
        Vec3 first = near.get(0).subtract(self.position()).normalize();
        if (near.stream().anyMatch(p -> p.subtract(self.position()).normalize().dot(first) < -0.17)) return false;
        if (arena) { // 連續靜走最多 7 秒，之後 4 秒照常跑（聲音持續時才會再來一輪）
            if (sneakStart == 0 || now - sneakLastTick > 40) sneakStart = now;
            sneakLastTick = now;
            if (now - sneakStart > 140) {
                sneakStart = 0;
                sneakCoolUntil = now + 80;
                return false;
            }
        }
        return true;
    }

    private static final double ARENA_SNEAK_RANGE = 22;
    private long sneakStart, sneakLastTick, sneakCoolUntil;

    /** 團隊模式與迷你死鬥：聽到敵人聲響但沒看到人時，原地聽聲架槍也蹲下（第 12 批）。 */
    boolean arenaListenCrouch() {
        return AiMatch.arena() && !(target != null && target.visible) && !arbitrator.retreating();
    }

    /** 在室內，或貼著實心牆、轉角（獨狼要兩側都有遮蔽才算）。 */
    boolean covered() {
        return !self.serverLevel().canSeeSky(self.blockPosition().above())
            || (mode() == SquadMode.SOLO ? wallSides(2) >= 2 : besideWall());
    }

    /** reach 格內有幾個方向有兩格高的完整實心方塊（柵欄、樓梯、玻璃等假掩體不算）。 */
    private int wallSides(int reach) {
        BlockPos feet = BlockPos.containing(self.getX(), self.getY() + 0.2, self.getZ());
        int sides = 0;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            for (int d = 1; d <= reach; d++) {
                if (AiCover.full(self.serverLevel(), feet.relative(side, d))) {
                    sides++;
                    break;
                }
            }
        }
        return sides;
    }

    @Nullable private Vec3 soloCover;

    /** 孤狼身在 4 格內沒有任何實心掩體的空地：切刀（有威脅就拿槍蛇行）全速衝向下一棟建築，不在空地停下。 */
    private boolean doSoloRun() {
        if (mode() != SquadMode.SOLO || retaliate.active() || (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 8 * 8)) return false;
        boolean open = self.serverLevel().canSeeSky(self.blockPosition().above()) && wallSides(4) == 0;
        if (!open) {
            soloCover = null;
            return false;
        }
        if (soloCover == null || !zoneAllows(soloCover) || board.banned(BlockPos.containing(soloCover), now)
            || soloCover.distanceToSqr(self.position()) < 4) {
            soloCover = null;
            double best = Double.MAX_VALUE;
            Circle c = circle;
            for (LootBuildings.Building b : LootBuildings.all()) {
                if (b.center().distanceToSqr(self.position()) > 120 * 120 || !zoneAllows(b.center())) continue;
                Vec3 door = b.entrance(self.serverLevel(), self.position());
                if (door.distanceToSqr(self.position()) < 4 || board.banned(BlockPos.containing(door), now) || !zoneAllows(door)) continue;
                double score = door.distanceTo(self.position());
                if (c != null && c.nextRadius() >= 0) score += Math.hypot(door.x - c.nextX(), door.z - c.nextZ()) * 0.3;
                if (score < best) {
                    best = score;
                    soloCover = door;
                }
            }
            if (soloCover == null) return false;
        }
        loot.interrupt();
        boolean threat = senses.alert != null || (target != null && now - target.seenTick < 60);
        if (threat) {
            walkTo(soloCover, 1.0);
            if (!nav.stairFooting() && move.lengthSqr() > 0.01) { // 蛇行
                Vec3 m = move.normalize();
                move = m.add(new Vec3(-m.z, 0, m.x).scale(0.45 * swSnake.sign(now, self.getRandom()))).normalize();
            }
        } else {
            travel(soloCover, 1.0);
        }
        if (nav.failed()) return false;
        forceRun();
        state = "SPRINT_TO_COVER（孤狼轉點）";
        return true;
    }

    /** 兩格內有有效實心掩體（貼著牆或轉角）。 */
    private boolean besideWall() { return wallSides(2) > 0; }

    /** 自己親眼看到（或偵測器給的）敵人寫進小隊敵情表。 */
    private void noteSightings(TeamBlackboard squad) {
        if (self.pranks.jammed()) return;
        for (AiSenses.Contact c : senses.contacts.values()) {
            if (senses.mate(c.id)) continue;
            if (c.visible && !c.shared) {
                if ((now + self.getId()) % 5 == 0) squad.enemies.note(c.id, c.pos, 1, 1, now);
            } else if (c.rough && now - c.seenTick < 2) {
                squad.enemies.note(c.id, c.pos, 8, 0.6, c.seenTick);
            }
        }
    }

    /** 回報熱區裡的敵蹤；劣勢交火剛結束時把那裡記成熱區。 */
    private void noteDangers(TeamBlackboard squad) {
        for (AiSenses.Contact c : senses.contacts.values()) {
            if (c.visible) {
                squad.dangers.activity(c.pos, now);
                squad.lastCombatAt = self.position().lerp(c.pos, 0.5);
            }
        }
        for (AiHearing.Heard h : hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.GUNFIRE) squad.dangers.activity(h.pos(), h.tick());
        }
        long since = now - squad.lastCombat;
        if (squad.lastCombat > 0 && since >= 40 && since < 60 && squad.lastCombatAt != null
            && (squad.shortHanded() || self.getHealth() < self.getMaxHealth() * 0.5f)) {
            squad.dangers.add(squad.lastCombatAt, now);
        }
    }

    // ── 戰略層 ──

    /** 獨狼：撿牌復活隊友最優先；裝備不到門檻先找武器。其他模式：有牌可撿但沒裝備也先找武器。 */
    private boolean goalSoloCards() {
        if (!support.cardsPending() || !myCardJob()) return false;
        if (!support.combatReady() && loot.tick(false)) {
            state = "先找武器（要復活隊友）";
            return true;
        }
        if (mode() != SquadMode.SOLO || !support.tickCards()) return false;
        loot.interrupt();
        state = "潛行復活隊友";
        return true;
    }

    /** 雙人模式：分開超過 13 格就靠攏（後面的人跟上，前面的人等）。 */
    private boolean goalRegroup() {
        if (unarmed()) return false; // 沒槍先搜刮，不為了靠攏放下找槍
        AiPlayer mate = partner();
        // 房區發育時各自分棟搜刮，不拉近距離
        if (mate == null || !zoneAllows(mate.position()) || TeamBlackboard.of(self.getUUID()).intent == SquadIntent.DEVELOP || loot.busy()
            || mate.distanceToSqr(self) <= 13 * 13) return false;
        loot.interrupt();
        if (!isCommander()) {
            state = "靠攏隊友";
            travel(mate.position(), 8);
            return true;
        }
        if (mate.distanceToSqr(self) <= 15 * 15) return false;
        state = "掩護等隊友";
        holdStill();
        wantCrouch = true;
        lookAt(self.getEyePosition().add(self.position().subtract(mate.position()).multiply(1, 0, 1).normalize().scale(20)));
        return true;
    }


    /**
     * 脫戰（5 秒沒看到敵人、沒受擊）時補彈：先看手上的槍；手上不是槍、或手上的槍不缺彈，就找第 1、2 格裡
     * 低於彈匣 70% 且身上有備彈的槍（含副槍），切過去（下一輪就會裝填）。0.88.18：原本只認手上那把，
     * 從箱子拿到槍與子彈、槍還在快捷欄沒拿在手上時要拖到第一次交戰才補。
     */
    private void idleReload() {
        if (now % 10 != 0 || self.isUsingItem() || TaczBot.isReloading(self)) return;
        boolean calm = senses.alert == null && now >= exposedUntil && senses.hits.stream().noneMatch(h -> now - h.tick() < 100)
            && senses.contacts.values().stream().noneMatch(c -> c.visible || now - c.seenTick < 100);
        if (!calm) return;
        ItemStack gun = self.getMainHandItem();
        if (AiItems.isGun(gun) && AiItems.reserve(self, gun) > 0 && AiItems.lowForIdle(TaczBot.loaded(gun), AiItems.magSize(gun))) {
            TaczBot.reload(self);
            return;
        }
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack other = self.getInventory().getItem(slot);
            if (other == gun || !AiItems.isGun(other) || AiItems.reserve(self, other) <= 0) continue;
            if (!AiItems.lowForIdle(TaczBot.loaded(other), AiItems.magSize(other))) continue;
            select(slot, Prio.TRAVEL); // 切過去；拔槍完成後下一輪由上面那段裝填
            return;
        }
    }

    private boolean doGoal() {
        idleReload();
        relax();
        support.idle(target);
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (isCommander()) {
            planIntent(squad);
            assignRevive(squad);
        }
        if (orders.pending()) goal = null; // 剛收到新指令：不等 2 秒鎖定
        // 目標鎖定 2 秒；之後每 10 tick 重新挑一次
        if (goal != null && (now - goalTick < STRATEGY_EVERY || (now - goalStart < COMMIT_TICKS && !crisis())) && run(goal)) return true;
        for (BooleanSupplier option : goals) {
            if (run(option)) {
                if (option != goal) goalStart = now;
                goal = option;
                goalTick = now;
                return true;
            }
        }
        moveRefused = false; // 全部都走不成：doGoal 本身不能再被當成失敗
        goal = null;
        return false;
    }

    private boolean goalZone() {
        if (circle == null || !shouldMoveIn(circle)) return false;
        loot.interrupt();
        state = "切刀跑圈";
        zoneMove = true;
        travelFlat(zoneGoal(circle), 4);
        return true;
    }

    /** 孤狼與雙人殘編的游擊戰術：劣勢拉煙撤離、提早規劃進圈、狀態好就繞側翼收割。 */
    private boolean goalGuerrilla() {
        if (mode() == SquadMode.FULL || rushing()) return false;
        int close = 0;
        AiSenses.Contact nearest = null;
        for (AiSenses.Contact c : senses.contacts.values()) {
            if (now - c.seenTick > 100 || c.pos.distanceToSqr(self.position()) > 40 * 40) continue;
            close++;
            if (nearest == null || c.pos.distanceToSqr(self.position()) < nearest.pos.distanceToSqr(self.position())) nearest = c;
        }
        boolean weak = self.getHealth() < self.getMaxHealth() * 0.5f || close >= (mode() == SquadMode.SOLO ? 2 : 3);
        if (weak && nearest != null) {
            loot.interrupt();
            if (now >= nextEscapeSmoke && combat.throwSmoke(combat.selfScreen(nearest.pos))) nextEscapeSmoke = now + 400;
            Vec3 away = self.position().subtract(nearest.pos).multiply(1, 0, 1);
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            travelFlat(zoneClamp(self.position().add(away.scale(30))), 3);
            state = "游擊：撤離轉點";
            return true;
        }
        if (circle != null && circle.nextRadius() >= 0 && circle.secondsLeft() < 90 && !loot.busy()
            && Math.hypot(self.getX() - circle.nextX(), self.getZ() - circle.nextZ()) > circle.nextRadius() * 0.85) {
            loot.interrupt();
            zoneMove = true;
            travelFlat(zoneGoal(circle), 4);
            state = "游擊：提早進圈";
            return true;
        }
        if (!strong()) return false;
        AiHearing.Heard fight = null;
        for (AiHearing.Heard h : hearing.recent()) {
            double d = h.pos().distanceToSqr(self.position());
            if (h.kind() == AISoundEventBus.Kind.GUNFIRE && now - h.tick() < 200 && d > 30 * 30 && d < 64 * 64) fight = h;
        }
        if (fight == null) return false;
        Vec3 to = fight.pos().subtract(self.position()).multiply(1, 0, 1).normalize();
        double turn = (self.getId() & 1) == 0 ? 18 : -18;
        Vec3 flank = fight.pos().add(-to.z * turn, 0, to.x * turn);
        if (!zoneAllows(flank) || flank.distanceToSqr(self.position()) < 6 * 6) return false;
        loot.interrupt();
        travelFlat(flank, 4);
        state = "游擊：繞側翼收割";
        return true;
    }

    private boolean goalHearing() {
        if (rushing()) return false;
        String heard = hearing.react();
        if (heard == null) return false;
        loot.interrupt();
        state = heard;
        return true;
    }

    private boolean goalThirdParty() {
        if (rushing() || !thirdParty.tickFight()) return false;
        loot.interrupt();
        state = "勸架";
        return true;
    }

    private boolean goalCards() {
        if (!myCardJob() || !support.tickCards()) return false;
        loot.interrupt();
        state = "復活隊友";
        return true;
    }

    private boolean goalGuard() {
        if (!thirdParty.tickGuard()) return false;
        return true;
    }

    /** 沒有站著的威脅時，順手補掉看得到、附近安全的倒地敵人（規則在 AiPro.tickDowned；排在搜刮之前、交戰之後）。 */
    private boolean goalFinishDowned() {
        return pro.tickFinish();
    }

    /** 萬象大陸：打下看得到的敵方偵查氣球。 */
    private boolean goalShootBalloon() {
        if (rushing() || !balloon.tickShoot()) return false;
        loot.interrupt();
        state = "射擊偵查氣球";
        return true;
    }

    /** 萬象大陸：有槍有護甲時順路啟動附近的偵查氣球站。 */
    private boolean goalUseBalloon() {
        if (rushing() || !balloon.tickUse()) return false;
        loot.interrupt();
        state = "啟動偵查氣球";
        return true;
    }

    /** 腐蝕之地、極光要塞：預警一出就先找屋頂。 */
    private boolean goalForecast() {
        if (rushing() || !status.tickForecast()) return false;
        loot.interrupt();
        return true;
    }

    /** 山吹城：已知敵人在另一側、自己狀況不利時關橋或關門。 */
    private boolean goalCloseGate() {
        if (rushing() || !gateKeeper.tick(false)) return false;
        loot.interrupt();
        state = "關機關擋敵";
        return true;
    }

    /** 緋櫻古城：平靜時去敲鐘讓敵人現形。 */
    private boolean goalRingBell() {
        if (rushing() || !bell.tick()) return false;
        loot.interrupt();
        state = "敲鐘";
        return true;
    }

    private boolean goalLoot() {
        if (closeThreat()) return false;
        if (!loot.tick(highGround.geared())) return false;
        if (loot.groundTarget() != null) {
            state = "拾取掉落物";
            focus = loot.groundTarget().position();
        } else if (loot.target() != null) {
            state = "搜刮箱子";
            focus = Vec3.atCenterOf(loot.target());
        } else {
            state = "運送物資";
        }
        return true;
    }

    private boolean goalSupport() {
        Vec3 squadAlert = TeamBlackboard.of(self.getUUID()).alertFor(self, now);
        if (squadAlert == null || !zoneAllows(squadAlert)) return false;
        state = "支援隊友";
        travelFlat(squadAlert, 4);
        return true;
    }

    private boolean goalHighGround() {
        if (!highGround.geared() || !highGround.tick(circle)) return false;
        state = "搶佔制高點";
        return true;
    }

    /** 團隊模式：執行真人指揮官的指令（規則在 AiOrders；沒有指令或交戰、緊急時不會走到這裡或回傳 false）。 */
    private boolean goalOrders() {
        return orders.tick();
    }

    /** 佔點：去據點、站在據點裡守（規則在 AiArena）。 */
    private boolean goalObjective() {
        return arena.tickObjective();
    }

    /** 團隊死鬥：沒有目標時往場中央、敵方一側巡戰找人（規則在 AiArena）。 */
    private boolean goalRoam() {
        return arena.tickRoam();
    }

    private boolean goalPatrol() {
        state = "巡邏";
        patrol(br, circle);
        return true;
    }

    // ── 進度看門狗 ───────────────────────────────────────────────────────────

    // 同一點反覆脫困：次數、起點、繞行中繼點
    private int stuckStreak;
    private Vec3 streakPos = Vec3.ZERO;
    @Nullable private Vec3 detour;
    private long detourUntil;
    /** 連續脫困幾次、淨移動不到幾格就改繞路；目標與那一帶封多久。 */
    private static final int STREAK_LIMIT = 2, DETOUR_TICKS = 200;
    private static final double STREAK_RADIUS = 3;

    /** 在同一點連續卡住：把目前目標與朝它走的那一帶封 10 秒，改走側向 60～120 度的中繼點。回傳有沒有改成繞路。 */
    private boolean tryDetour(Vec3 here, @Nullable Vec3 to) {
        if (stuckStreak == 0 || Math.hypot(here.x - streakPos.x, here.z - streakPos.z) >= STREAK_RADIUS) {
            stuckStreak = 0;
            streakPos = here;
        }
        if (++stuckStreak < STREAK_LIMIT || (target != null && target.visible)) return false;
        if (to == null) to = circle != null ? new Vec3(circle.nextX(), here.y, circle.nextZ()) : here.add(1, 0, 0);
        Vec3 toward = to.subtract(here).multiply(1, 0, 1);
        toward = toward.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : toward.normalize();
        board.ban(BlockPos.containing(to), now, DETOUR_TICKS);
        nav.avoid(here.add(toward.scale(4)), now + DETOUR_TICKS);
        int first = self.getRandom().nextBoolean() ? 1 : -1;
        Vec3 unsure = null;
        for (int degrees : new int[] { 90, 60, 120 }) {
            for (int side : new int[] { first, -first }) {
                Vec3 q = here.add(toward.yRot((float) Math.toRadians(side * degrees)).scale(9));
                BlockPos p = AiNavigator.standPos(self.serverLevel(), q.x, here.y, q.z);
                if (p == null || Math.abs(p.getY() - here.y) > 4 || board.banned(p, now)
                    || (!outsideZone() && !zoneAllows(Vec3.atBottomCenterOf(p)))) continue;
                int reach = nav.checkReach(Vec3.atBottomCenterOf(p), now);
                if (reach > 0) return startDetour(Vec3.atBottomCenterOf(p));
                if (reach == 0 && unsure == null) unsure = Vec3.atBottomCenterOf(p); // 這 tick 尋路額度用完：先記著
            }
        }
        return unsure != null && startDetour(unsure);
    }

    private boolean startDetour(Vec3 to) {
        detour = to;
        detourUntil = now + DETOUR_TICKS;
        stuckStreak = 0;
        return true;
    }

    /** 這 tick 是定點架槍、打藥、扶人之類該站著的事，看門狗不計時。 */
    void holdStill() { stationary = true; }

    /** 同一個行為裡改成要移動了（取消 holdStill）。 */
    void moving() { stationary = false; }

    /** 該移動卻連續 10 秒水平位移不到 2 格：清掉路徑與鎖定、站起來，能炸就炸牆，否則往安全區方向強制衝跳。 */
    private void watchdog() {
        Vec3 p = self.position();
        boolean gap = now - dogSeen > 5;
        dogSeen = now;
        if (stationary || gap || Math.hypot(p.x - dogPos.x, p.z - dogPos.z) >= 2 || Math.abs(p.y - dogPos.y) >= 2) {
            dogPos = p;
            dogTick = now;
            return;
        }
        if (now - dogTick < WATCHDOG_TICKS) return;
        boolean again = now - lastReset < 600;
        lastReset = now;
        resets++;
        AiMatchStatsTracker.stuck();
        dogPos = p;
        dogTick = now;
        Vec3 blockedGoal = nav.goal();
        loot.abandon();
        highGround.abandon();
        wander = null;
        nav.hardReset();
        board.clearLocks();
        progress.clear();
        tactic = null;
        goal = null;
        crouching = false;
        self.setShiftKeyDown(false);
        if (ProneManager.isProne(self.getUUID())) ProneManager.toggle(self);
        if (tryDetour(p, blockedGoal)) return;
        if (breach.force(circle)) return;
        if (nav.enclosed(now)) { // 室內不朝安全區直線硬推（只會貼牆磨）：改找出口
            nav.requestExit(now);
            return;
        }
        Vec3 to = circle != null ? new Vec3(circle.nextX() - p.x, 0, circle.nextZ() - p.z) : new Vec3(1, 0, 0);
        to = to.lengthSqr() < 1 ? new Vec3(1, 0, 0) : to.normalize();
        if (again) to = to.yRot((float) (self.getRandom().nextDouble() * Math.PI * 2)); // 上次沒用：換方向
        // 挑第一個走得出一步的方向
        for (double turn : new double[] { 0, 0.8, -0.8, 1.6, -1.6, 2.4, -2.4, Math.PI }) {
            Vec3 dir = to.yRot((float) turn);
            if (self.serverLevel().noCollision(self, self.getBoundingBox().move(dir.x * 0.8, 1.05, dir.z * 0.8))) {
                to = dir;
                break;
            }
        }
        escapeDir = to;
        escapeUntil = now + 30;
    }

    // ── 管理員監控 ───────────────────────────────────────────────────────────

    AiDebugPacket.Entry debugEntry() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        String team = TeamManager.get().getTeamOrSolo(self.getUUID()).displayName;
        TeamBlackboard own = TeamBlackboard.of(self.getUUID());
        String intentText = own.intent == null ? "未定" : own.intent.label;
        String rank = own.leader == null ? "" : self.getUUID().equals(own.leader) ? "[指揮官 ★ 意向: " + intentText + "] "
            : "[隊員 · 意向: " + intentText + "] ";
        String line1 = rank + own.modeLabel() + " [" + team + " #" + (AiMatch.arena() ? 0 : br.teamNumber(self.getUUID())) + "] " + state;
        String line2 = String.format("血量 %.0f/%.0f　護甲 %d", self.getHealth(), self.getMaxHealth(), self.getArmorValue());
        String line3 = "無目標";
        if (focus != null) {
            line3 = String.format("%s　%.0f 格", combatFocus ? "敵人" : loot.groundTarget() != null ? "掉落物" : "箱子",
                focus.distanceTo(self.position()));
        } else if (nav.goal() != null) {
            line3 = String.format("前往 %.0f, %.0f, %.0f（%.0f 格）", nav.goal().x, nav.goal().y, nav.goal().z,
                nav.goal().distanceTo(self.position()));
        }
        DownedAlertInfo alert = AiMatch.isDowned(self.getUUID()) ? rescue.own() : null;
        if (alert != null) { // 倒地報點：頭上標方位，紅線指向兇手
            line1 += " [倒地報點 -> " + alert.compass() + "]";
            focus = alert.attackerPos.add(0, 1.0, 0);
            combatFocus = true;
        }
        line1 += status.labels() + senses.label();
        // 第二列固定三段式：主狀態(變體)｜情報｜微操
        line1 += "\n[戰術: " + tacticName() + "] [主狀態: " + arbitrator.stateLabel() + "] | [情報: " + threat.label() + "] | [微操: " + micro.label() + "]";
        String rescueLabel = rescue.label();
        if (!rescueLabel.isEmpty()) line1 += "\n" + rescueLabel;
        boolean stuck = nav.stuckCount() >= 3 || nav.trappedFor(now) > 0;
        AiPlayer lead = commander();
        if (lead != null && lead != self) line2 += AiDebugPacket.LINK + lead.getId(); // 監控畫面畫編隊連線
        return new AiDebugPacket.Entry(self.getId(), self.position(), line1, line2, line3, nav.remainingPath(),
            focus == null ? 0 : combatFocus ? 1 : 2, focus == null ? Vec3.ZERO : focus, stuck);
    }

    /** 分析儀用的即時診斷快照。 */
    List<String> tacticalSnapshot() {
        BattleRoyaleMode mode = BattleRoyaleMode.get();
        now = self.server.getTickCount();
        List<String> out = new ArrayList<>();
        out.add("§6── AI 診斷：" + self.getGameProfile().getName() + " ──");
        out.add(String.format("血量 %.0f/%.0f　護盾 %d%s　目前行為：%s", self.getHealth(), self.getMaxHealth(),
            (int) java.util.Arrays.stream(com.provinggrounds.core.EvoShieldSystem.readWornShields(self)).sum(),
            AiMatch.isDowned(self.getUUID()) ? "　（倒地）" : "", state));
        out.add("主狀態：" + arbitrator.stateLabel() + "　鎖定剩餘 " + arbitrator.lockRemaining() + " tick　變體：" + arbitrator.variantLabel()
            + "　微操：" + micro.label());
        out.add("情報：" + threat.label() + (threat.valid() && threat.type == ThreatContext.Type.SUSPECTED_ZONE
            ? "（懷疑區域半徑 " + (int) threat.radius + " 格）" : "") + "　視覺認知槽最高 " + senses.recognition() + "%");
        StringBuilder guns = new StringBuilder("武器：");
        for (int slot : new int[] { HotbarRules.LARGE_A, HotbarRules.LARGE_B, HotbarRules.PISTOL }) {
            ItemStack s = self.getInventory().getItem(slot);
            if (s.isEmpty()) continue;
            guns.append(s.getHoverName().getString());
            if (AiItems.isGun(s)) guns.append(" ").append(TaczBot.loaded(s)).append("+").append(AiItems.reserve(self, s));
            guns.append("　");
        }
        out.add(guns.toString());
        out.add("醫療品 " + AiItems.countMedical(self) + "　護甲電池 " + AiItems.countBatteries(self) + "　投擲物 " + AiItems.countThrowables(self));
        out.add("最近放棄救援原因：" + AiMatchStatsTracker.lastGiveUp(self.getUUID()) + "　最近放棄掩體原因："
            + AiMatchStatsTracker.lastCoverReason(self.getUUID()));
        return out;
    }

    List<String> debugDetails() {
        AiDebugPacket.Entry e = debugEntry();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 36; i++) {
            ItemStack s = self.getInventory().getItem(i);
            if (!s.isEmpty()) items.append(i + 1).append(':').append(s.getHoverName().getString()).append('×').append(s.getCount()).append("　");
        }
        return List.of(e.line1().replace("\n", "　"), AiDebugPacket.visible(e.line2()), e.line3(),
            "背包整理丟棄：" + bag.discarded() + " 件",
            "路線剩餘節點：" + e.path().size() + "　卡點次數：" + nav.stuckCount() + "　距上次卡點檢查：" + nav.stuckTimer(now) + " tick",
            "受困時間：" + nav.trappedFor(now) + " tick　裝備齊全：" + (highGround.geared() ? "是" : "否"),
            "敵人情報：" + senses.contacts.size() + " 筆　聽到的聲音：" + hearing.count() + " 筆　隊伍共享箱子：" + squad.tips.size()
                + "　代拿／待撿物品：" + loot.sharedItems(),
            "醫療品：" + AiItems.countMedical(self) + "　投擲物：" + AiItems.countThrowables(self)
                + "　背包等級：" + Backpack.level(self),
            "小隊模式：" + squad.modeLabel() + "　交戰熱區：" + squad.dangers.centers(now).size() + " 處　祭壇鎖定："
                + (board.altar == null ? "無" : board.altar.toShortString()),
            "走不到的黑名單：" + board.bannedCount() + "　看門狗重置：" + resets + " 次　緊急中斷中：" + (board.emergency(now) ? "是" : "否"),
            "最後沒開槍原因：" + combat.noFireSummary(),
            "強度：" + AiDifficultyResolver.getEffectiveTier(self).zh + (AiDifficultyResolver.override(self.getUUID()) == null ? "（全場設定）" : "（單獨設定）"),
            "物品：" + items);
    }

    private boolean circleOutside(BattleRoyaleMode br) {
        Circle c = AiMatch.circle();
        return c != null && c.started() && c.isOutside(self.getX(), self.getZ());
    }

    void onHurt(DamageSource source, float amount, float healthAfter) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (!AiMatch.isInPlay() || !AiMatch.isAliveParticipant(self.getUUID())) return;
        long t = self.server.getTickCount();
        if (AiMatch.reviveTargetOf(self.getUUID()) != null) { // 扶人時受傷：中斷救援、先應戰
            AiMatch.interruptProgress(self);
            support.delayRevive(t + 40);
        }
        if (amount >= AiConfig.emergencyHit()) arbitrator.interrupt(); // 重創：允許打破主狀態鎖定
        noteLane(source, amount, t);
        // 受擊寫進小隊敵情表：近距離知道位置，遠距離只知道偏移過的大概區域；遠處的消音冷槍完全不寫
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter && shooter != self
            && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) {
            boolean silenced = GunCompat.isSilenced(shooter.getMainHandItem());
            if (!silenced || shooter.distanceTo(self) <= AiSuppression.CONFUSE_RANGE) {
                boolean near = shooter.distanceTo(self) <= 15;
                double error = near ? 0 : silenced ? AiConfig.silencedError() : AiConfig.loudError();
                Vec3 about = shooter.position().add((self.getRandom().nextDouble() * 2 - 1) * error, 0,
                    (self.getRandom().nextDouble() * 2 - 1) * error);
                TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
                squad.enemies.note(shooter.getUUID(), about,
                    near ? 2 : silenced ? AiConfig.silencedRadius() : AiConfig.loudRadius(), 1, t);
                squad.mateHitAt = t;
                squad.mateHitFrom = about;
                if (!suppression.hidden(shooter, silenced)) antiSniper.onFire(shooter, about, t);
            }
        }
        AiSenses.Alert before = senses.alert;
        // 挨打太多：推出懷疑威脅區域並選反制策略（不寫入攻擊者的真實方向）
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter && shooter != self
            && !AiMatch.isDowned(self.getUUID()) && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) {
            now = t;
            if (retaliate.onHit(shooter, amount, healthAfter, t)) {
                suppression.clear();
                loot.interrupt();
                lastEnemyHit = t;
                rescue.noteHit();
                board.raiseEmergency(t);
                return;
            }
        }
        // 消音冷槍：不把真實方向寫進記憶與小隊黑板
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer shooter
            && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())
            && suppression.hit(shooter, GunCompat.isSilenced(shooter.getMainHandItem()))) {
            lastEnemyHit = t;
            loot.interrupt();
            rescue.noteHit();
            return;
        }
        if (source.getEntity() != null && source.getEntity() != self
            && !TeamManager.get().isSameTeam(source.getEntity().getUUID(), self.getUUID())) lastEnemyHit = t;
        senses.onHurt(source, t);
        if (source.getEntity() != null) rescue.noteHit();
        if (senses.alert != null && senses.alert != before) {
            TeamBlackboard.of(self.getUUID()).alert(self, self.position().add(senses.alert.dir().scale(16)), t);
        }
    }

    /** 子彈掠過身邊：放下搜刮、進入戒備。 */
    /** 受擊記一條槍線：方向套依強度的誤差（不記座標），類型取自打中自己的那一發。 */
    private void noteLane(DamageSource source, float amount, long t) {
        Vec3 from = source.getSourcePosition();
        net.minecraft.world.entity.Entity attacker = source.getEntity();
        if (attacker == self || (attacker != null && TeamManager.get().isSameTeam(attacker.getUUID(), self.getUUID()))) return;
        boolean explosion = source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION);
        if (from == null && attacker != null) from = attacker.position();
        if (from == null) return;
        AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
        String gun = null;
        boolean melee = false, silenced = false;
        double dist = from.distanceTo(self.position());
        if (attacker instanceof net.minecraft.server.level.ServerPlayer shooter) {
            ItemStack held = shooter.getMainHandItem();
            if (AiItems.isGun(held)) {
                gun = AiItems.gunType(held);
                silenced = GunCompat.isSilenced(held);
            } else {
                melee = !explosion && dist < 6;
            }
        }
        double err = silenced && dist > AiSuppression.CONFUSE_RANGE ? AiTuning.silencedError(tier) : AiTuning.hitError(tier);
        Vec3 dir = AiTuning.jitter(from.subtract(self.position()), err, self.getRandom());
        if (dir == null) return;
        ThreatLanes.Kind kind = ThreatLanes.classify(tier.ordinal(), explosion, melee, gun, dist);
        threat.lanes.note(dir, kind, amount, t, tier.ordinal());
        if (kind != ThreatLanes.Kind.EXPLOSION) support.noteHitWhileSafe(dir, t); // 以為安全卻挨打：往掩體深處再退
        if (kind == ThreatLanes.Kind.EXPLOSION) hearing.evadeBlast(dir); // 爆炸（含 RPG）：往爆點反方向離開
        if (kind == ThreatLanes.Kind.CLOSE) arbitrator.noteCloseThreat(t); // 貼臉：拉開距離、換近距武器反打
    }

    /** 最後一次子彈掠過自己的 tick（決賽圈忍耐解除用）。 */
    long lastWhizTick = -1_000_000L;

    void onWhiz(net.minecraft.server.level.ServerPlayer shooter, boolean silenced, Vec3 flight) {
        BattleRoyaleMode mode = BattleRoyaleMode.get();
        if (!AiMatch.isInPlay() || !AiMatch.isAliveParticipant(self.getUUID()) || AiMatch.isDowned(self.getUUID())) return;
        now = self.server.getTickCount();
        { // 掠過也記槍線：只有聽得出的（未消音）才分類，其餘當一般槍
            AiDifficultyResolver.Tier tier = AiDifficultyResolver.getEffectiveTier(self);
            ItemStack held = shooter.getMainHandItem();
            String gun = !silenced && AiItems.isGun(held) ? AiItems.gunType(held) : null;
            double whizErr = silenced && shooter.distanceTo(self) > AiSuppression.CONFUSE_RANGE ? AiTuning.silencedError(tier) : AiTuning.whizError(tier);
            Vec3 dir = AiTuning.jitter(flight.scale(-1), whizErr, self.getRandom());
            if (dir != null && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) {
                threat.lanes.note(dir, ThreatLanes.classify(tier.ordinal(), false, false, gun, shooter.distanceTo(self)), 0f, now, tier.ordinal());
            }
        }
        if (!suppression.hidden(shooter, silenced) && !TeamManager.get().isSameTeam(shooter.getUUID(), self.getUUID())) {
            double error = silenced ? AiConfig.silencedError() : AiConfig.loudError();
            antiSniper.onFire(shooter, shooter.position().add((self.getRandom().nextDouble() * 2 - 1) * error, 0,
                (self.getRandom().nextDouble() * 2 - 1) * error), now);
        }
        suppression.whiz(shooter, silenced, flight);
        lastWhizTick = now;
        if (target == null || !target.visible) {
            loot.interrupt();
            board.raiseEmergency(now);
        }
    }

    // ── 移動與視角 ───────────────────────────────────────────────────────────

    /** 這 tick 想看向某個點（有轉身速度限制）。 */
    void lookAt(Vec3 target) {
        Vec3 d = target.subtract(self.getEyePosition());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        look((float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f, (float) -(Mth.atan2(d.y, h) * Mth.RAD_TO_DEG));
    }

    void look(float yaw, float pitch) {
        hasLook = true;
        wantYaw = yaw;
        wantPitch = Mth.clamp(pitch, -89, 89);
    }

    /** 目前準心跟目標點差幾度。 */
    double angleTo(Vec3 target) {
        Vec3 to = target.subtract(self.getEyePosition()).normalize();
        double dot = Mth.clamp(to.dot(Vec3.directionFromRotation(self.getXRot(), self.getYRot())), -1, 1);
        return Math.acos(dot) * Mth.RAD_TO_DEG;
    }

    /** 走向目標（用找路）。回傳 true = 已到。 */
    boolean walkTo(Vec3 goal, double near) {
        return walk(goal, near, false);
    }

    private boolean walk(Vec3 goal, double near, boolean anyHeight) {
        // 非戰鬥移動：黑名單與圈外目標一律不走；3 秒沒進展就列入黑名單 20 秒
        boolean watch = !zoneMove && !outsideZone() && (target == null || !target.visible)
            && !AiMatch.isDowned(self.getUUID());
        Vec3 spot = anyHeight ? new Vec3(goal.x, self.getY(), goal.z) : goal;
        if (watch) {
            Circle c = AiMatch.circle();
            boolean outsideGoal = c != null && c.started() && !within(goal.x, goal.z, c.centerX(), c.centerZ(), c.radius());
            if (outsideGoal || board.banned(BlockPos.containing(spot), now)) {
                if (outsideGoal) giveUp(spot);
                return refuseMove();
            }
        }
        // 跑圈、撤退或長途轉點而人在室內：直接找路到不了時先找出口
        double flat = Math.hypot(goal.x - self.getX(), goal.z - self.getZ());
        boolean pressure = zoneMove || outsideZone();
        boolean transfer = target == null || !target.visible || arbitrator.retreating();
        nav.leaveBuilding = !AiMatch.isDowned(self.getUUID())
            && ((pressure && flat > 12) || (transfer && flat > AiConfig.indoorExitRadius()));
        Vec3 via = AiMatch.isDowned(self.getUUID()) ? null : castle.via(goal, now); // 山吹城：先走到橋、山道或城門
        if (via == null && zipline.step(goal, anyHeight)) { // 霓虹深城：搭滑索比較快
            nav.leaveBuilding = false;
            return false;
        }
        if (via == null && elevator.step(goal, anyHeight)) { // 目標在明顯不同的樓層：搭電梯比爬樓梯快
            nav.leaveBuilding = false;
            return false;
        }
        boolean arrived;
        if (via == null) {
            arrived = nav.moveTo(goal, near, anyHeight, now);
        } else {
            arrived = false;
            if (castle.waiting) {
                nav.stop();
                holdStill();
            } else {
                nav.moveTo(via, 1.5, false, now);
            }
        }
        nav.leaveBuilding = false;
        if (watch && via == null && !nav.exiting()) { // 走出口可能要往反方向繞：這段不算沒進展
            if (arrived) {
                progress.arrived(spot);
            } else if (!status.stunned && !self.pranks.rooted() && nav.breaking == null && !self.isUsingItem() && spot.distanceTo(self.position()) > near + 2
                && progress.stalled(spot, self.position(), nav.pathLeft(), now)) {
                giveUp(spot);
                return refuseMove();
            }
        }
        move = nav.move;
        jump = nav.jump;
        sprint = true;
        if (sneaking()) {
            sprint = false;
            wantStealthCrouch = true;
        }
        return arrived;
    }

    private boolean refuseMove() {
        nav.refuse();
        move = Vec3.ZERO;
        jump = false;
        sprint = false;
        moveRefused = true;
        return false;
    }

    /** 放棄一個走不到的目標：進黑名單，正在鎖定它的搜刮與巡邏一起清掉。 */
    private void giveUp(Vec3 spot) {
        board.ban(BlockPos.containing(spot), now);
        loot.blocked(spot);
        if (wander != null && Math.hypot(wander.x - spot.x, wander.z - spot.z) < 2) wander = null;
    }

    /** 非交戰的長距離移動：切近戰武器拿移速，接近了再換回槍。目標高度是確定的（會找路到那一層）。 */
    void travel(Vec3 goal, double near) {
        equipForTravel(goal);
        nav.exposureWeight = coverRouteWeight();
        walk(goal, near, false);
        nav.exposureWeight = 0;
    }

    /** 同上，但目標只有水平位置（高度不重要）。 */
    void travelFlat(Vec3 goal, double near) {
        Vec3 flat = new Vec3(goal.x, self.getY(), goal.z);
        equipForTravel(flat);
        nav.exposureWeight = coverRouteWeight();
        walk(flat, near, true);
        nav.exposureWeight = 0;
    }

    /**
     * 沿掩體走的暴露代價權重（計畫書 46）：只給平靜轉點（travel／travelFlat）。跑圈緊急、倒地、空投降落不用；
     * 決賽圈與剛被打過各強度上提一級（上限仍 60%）。
     */
    private double coverRouteWeight() {
        if (!AiConfig.coverRoute() || zoneRunUrgent() || AiMatch.isDowned(self.getUUID())) return 0;
        Circle c = AiMatch.circle();
        boolean finalCircle = c != null && c.started() && (c.completedStages() >= AiConfig.disciplineStage() || c.radius() <= AiConfig.disciplineRadius());
        boolean hitRecently = now < exposedUntil || senses.hits.stream().anyMatch(h -> now - h.tick() < 200);
        return AiConfig.coverRouteCap(AiDifficultyResolver.getEffectiveTier(self).ordinal(), finalCircle || hitRecently);
    }

    private void equipForTravel(Vec3 goal) {
        double dist = goal.distanceTo(self.position());
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        boolean calm = calmForMelee(senses.alert == null, now >= exposedUntil,
            senses.contacts.values().stream().noneMatch(c -> now - c.seenTick < 100),
            squad.alertFor(self, now) == null, squad.downed.isEmpty(), !hearing.recentCombat(200));
        if (calm && dist > 8 && self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE)) {
            select(HotbarRules.PISTOL, Prio.TRAVEL);
        } else {
            int gun = combat.bestGunSlot(20);
            if (gun >= 0) select(gun, Prio.TRAVEL);
        }
    }

    /** 把準心轉向某一點（開槍瞄準用）：每 tick 最多轉強度對應的角度（弱 15、中 25、強 40、惡夢 70 度）。 */
    void snapLook(Vec3 target) {
        lookAt(target);
        float rate = AiDifficultyResolver.getEffectiveTier(self).maxTurn;
        if (status.stunned) rate = Math.min(rate, TURN_RATE * 0.25f);
        snapTick = now;
        float yaw = Mth.approachDegrees(self.getYRot(), wantYaw, rate);
        float pitch = Mth.approachDegrees(self.getXRot(), wantPitch, rate);
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
    }

    /** 立刻把準心對到某一點（讀祭壇、扶人、拿物品這類需要精準對位的動作，沒有轉身速度限制）。 */
    void snapLookPrecise(Vec3 target) {
        lookAt(target);
        float yaw = wantYaw, pitch = wantPitch;
        snapTick = now;
        if (status.stunned) { // 震盪中轉不快
            yaw = Mth.approachDegrees(self.getYRot(), yaw, TURN_RATE * 0.25f);
            pitch = Mth.approachDegrees(self.getXRot(), pitch, TURN_RATE * 0.25f);
        }
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
    }

    /** 下樓梯時貼著斜坡走（上樓時不做，避免被往下拉）。 */
    void stickToStairs(boolean wasOnGround) {
        if (!nav.descending || !wasOnGround || self.onGround() || jump || self.getDeltaMovement().y > 0.01) return;
        if (self.serverLevel().noCollision(self, self.getBoundingBox().move(0, -0.62, 0))) return;
        self.move(MoverType.SELF, new Vec3(0, -0.62, 0));
        self.setOnGround(true);
    }

    /** 手持欄位的優先級（後面的比較高）：跑圖 → 打玻璃 → 交戰 → 使用醫療品／投擲物。 */
    enum Prio { TRAVEL, GLASS, COMBAT, USE }

    /**
     * 全部子系統唯一的切換手持格子入口（仲裁器）。切到槍會照玩家流程拔槍。回傳現在手上是不是那一格。
     *   同一 tick 低優先級不能蓋掉高優先級；切換後黑板鎖定約 1 秒，
     *   只有「使用醫療品／投擲物」或「突然要開火但手上不是槍」可以打破冷卻。
     */
    boolean select(int slot, Prio prio) {
        Inventory inv = self.getInventory();
        if (board.altar != null || self.pranks.brainwashed()) return inv.selected == slot; // 讀祭壇、被洗腦時不換手
        if (grantedTick != now) {
            grantedTick = now;
            granted = prio;
        } else if (prio.compareTo(granted) < 0) {
            return inv.selected == slot;
        } else {
            granted = prio;
        }
        if (inv.selected == slot) return true;
        if (prio.compareTo(Prio.GLASS) < 0 && now < glassUntil) return false; // 打玻璃中
        if (self.isUsingItem() && prio != Prio.USE) return false; // 吃藥、投擲中不能被切走
        boolean urgent = prio == Prio.USE || (prio == Prio.COMBAT
            && (!AiItems.isGun(inv.getSelected()) || TaczBot.loaded(inv.getSelected()) == 0)); // 打空了可以立刻換副武器
        if (!urgent && board.held(AIBlackboard.Lock.SLOT, now)) return false;
        self.stopUsingItem();
        TaczBot.aim(self, false);
        inv.selected = slot;
        board.lock(AIBlackboard.Lock.SLOT, now);
        if (AiItems.isGun(inv.getItem(slot))) TaczBot.draw(self);
        return true;
    }

    /** 拿近戰武器打破擋路的玻璃（跟玩家用刀打玻璃同一個判定）。 */
    private final SideSwitch swSnake = new SideSwitch(6);
    // 平靜移動中的張望（計畫書 46）：短瞄只轉頭、回頭看整個轉身
    private long nextGlance, glanceHoldUntil, lookBackUntil, nextLookBack;
    private float glanceCur, glanceGoal, lookBackYaw;

    /** 平靜地沿路徑移動、沒有別的東西要看，也不在需要精準步伐的地方。 */
    private boolean calmTravel() {
        return move.lengthSqr() > 0.01 && move == nav.move && senses.alert == null && !senses.alerted() && !combatFocus
            && (target == null || !target.visible) && nav.forceYaw == null && !precisionStep && nav.breaking == null
            && !nav.stairFooting() && nav.posture == AiPathfinder.Posture.STAND && self.onGround()
            && !self.isUsingItem() && !support.isHealing() && !combat.throwing() && !status.stunned && !overridesMovement()
            && !AiMatch.isDowned(self.getUUID()) && !self.pranks.keysInverted() && !loot.opening();
    }

    private void tickCalmGlance() {
        int tier = AiDifficultyResolver.getEffectiveTier(self).ordinal();
        var rnd = self.getRandom();
        boolean urgent = zoneRunUrgent();
        if (now < glanceHoldUntil) {
            glanceCur = Mth.approach(glanceCur, glanceGoal, 6f);
        } else if (now >= glanceHoldUntil && glanceGoal != 0f) {
            glanceGoal = 0f; // 看完收回
            glanceCur = Mth.approach(glanceCur, 0f, 6f);
        } else {
            glanceCur = Mth.approach(glanceCur, 0f, 6f);
        }
        if (now >= nextGlance) {
            // 每 3～6 秒短瞄一次（弱 AI 頻率減半）；左右 30～45 度，停 0.5～1 秒；沒回頭看時才排
            nextGlance = now + (60 + rnd.nextInt(61)) * (tier == 0 ? 2 : 1);
            glanceGoal = (rnd.nextBoolean() ? 1f : -1f) * (30f + rnd.nextInt(16));
            glanceHoldUntil = now + 8 + 10 + rnd.nextInt(11);
        }
        // 每 12～20 秒回頭看一次（弱 AI 不回頭、毒圈緊急只短瞄）：整個轉 90～135 度，停約 0.5 秒
        if (tier >= 1 && !urgent && now >= nextLookBack) {
            nextLookBack = now + 240 + rnd.nextInt(161);
            lookBackYaw = self.getYRot() + (rnd.nextBoolean() ? 1f : -1f) * (90f + rnd.nextInt(46));
            lookBackUntil = now + 8 + 10;
            glanceGoal = 0f;
            glanceHoldUntil = 0;
        }
    }

    private long lastCalmTick = -1000, lastHitCounted = -1;
    private long nextHeadAt;
    private float headCur, headGoal;

    /** 破玻璃拔刀後的額外延遲（弱、中、強、惡夢）。 */
    private static final int[] GLASS_EXTRA = { 8, 5, 3, 0 };

    void breakGlass(BlockPos pos) {
        glassUntil = now + 10;
        if (self.getInventory().selected != HotbarRules.PISTOL) {
            if (!select(HotbarRules.PISTOL, Prio.GLASS)) { // 切換冷卻中：先站著等
                move = Vec3.ZERO;
                jump = false;
                return;
            }
            nextSwing = now + 8 + GLASS_EXTRA[AiDifficultyResolver.getEffectiveTier(self).ordinal()]; // 拔刀時間＋依強度 0～8 tick 的微差
        }
        Vec3 d = Vec3.atCenterOf(pos).subtract(self.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        hasLook = false;
        move = Vec3.ZERO;
        jump = false;
        if (now >= nextSwing) {
            nextSwing = now + 14;
            self.swing(InteractionHand.MAIN_HAND, true);
            MeleeGlassPacket.tryBreakGlassAtAim(self, false);
        }
    }

    /** 這 tick 正在看自己的警戒扇區（此時不做原本的左右擺頭）。 */
    private boolean sectorActive;
    private float sweepOffset;
    private long nextSweep;

    /**
     * 同隊至少 2 名 AI 在附近警戒（沒交戰、沒在走、沒有別的東西要看）時，依人數均分四面八方，
     * 各自在扇區中心 ±35 度內每 25～45 tick 換一個角度慢慢掃視；任何隊員看到敵人、被打或收到通報就立即解除。
     */
    private void sectorWatch() {
        sectorActive = false;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (combatFocus || senses.alert != null || squad.alertFor(self, now) != null
            || senses.contacts.values().stream().anyMatch(c -> c.visible)) {
            squad.noteEngaged(now);
            return;
        }
        if (hasLook || move.lengthSqr() > 0.01 || !senses.alerted() || self.isUsingItem() || support.isHealing()
            || combat.throwing() || nav.forceYaw != null) return;
        squad.noteWatching(self, now);
        Float center = squad.sectorYaw(self, now);
        if (center == null) return;
        if (now >= nextSweep) {
            nextSweep = now + 25 + self.getRandom().nextInt(21);
            sweepOffset = (self.getRandom().nextFloat() * 2f - 1f) * 35f;
        }
        look(center + sweepOffset, 0);
        sectorActive = true;
    }

    private Vec3 stillAt = Vec3.ZERO;
    private long stillSince = -1, nextUnstick;

    /** 想走卻連續 10 tick 位移不到 0.15 格（卡門框、樓梯邊、半磚角）：往旁邊挪 0.35 格再小跳一下，1 秒最多一次。 */
    private void microUnstick() {
        if (move.lengthSqr() < 0.04 || stationary || precisionStep || status.stunned || self.isUsingItem() || support.isHealing()
            || loot.opening() || self.isPassenger() || self.getPose() == Pose.SWIMMING || nav.forceYaw != null || overridesMovement()
            || com.provinggrounds.special.ActionLock.rooted(self) || com.provinggrounds.special.ActionLock.sleepy(self)) {
            stillSince = -1;
            return;
        }
        if (stillSince < 0 || Math.hypot(self.getX() - stillAt.x, self.getZ() - stillAt.z) >= 0.15) {
            stillSince = now;
            stillAt = self.position();
            return;
        }
        if (now - stillSince < 10 || now < nextUnstick || !self.onGround()) return;
        nextUnstick = now + 20;
        stillSince = -1;
        Vec3 side = new Vec3(-move.z, 0, move.x).normalize().scale(self.getRandom().nextBoolean() ? 0.35 : -0.35);
        if (!nudgeable(side)) side = side.scale(-1);
        if (nudgeable(side)) self.move(MoverType.SELF, side);
        if (!nav.stairFooting()) jump = true; // 樓梯上不跳（會從側邊滑下去）；門口與低天花板由下面的規則擋掉
    }

    /** 往旁邊挪過去不會撞牆，也不會踩空。 */
    private boolean nudgeable(Vec3 side) {
        var box = self.getBoundingBox().move(side);
        return self.serverLevel().noCollision(self, box) && !self.serverLevel().noCollision(self, box.move(0, -0.6, 0));
    }

    private void apply() {
        long lastHit = senses.hits.stream().mapToLong(AiSenses.Alert::tick).max().orElse(-1);
        if (lastHit > lastHitCounted) { // 移動中中彈：當下有沒有掩體（計畫書 46 指標）
            lastHitCounted = lastHit;
            if (now - lastCalmTick <= 40) AiMatchStatsTracker.travelHit(AiExposure.of(self.serverLevel(), self.blockPosition()) >= 0.5f);
        }
        if (nav.breaking != null) breakGlass(nav.breaking);
        if (nav.forceYaw != null) { // 翻爬要正對牆壁
            float yaw = nav.forceYaw;
            self.setYRot(yaw);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
            hasLook = false;
        }
        // 樓梯上不做戰鬥橫移；找路走的方向再過一次邊緣防踩空
        if (move != nav.move && now >= escapeUntil && now >= settleUntil && self.onGround() && nav.stairFooting()) {
            move = Vec3.ZERO;
            jump = false;
        } else {
            move = nav.guardLedge(move, now);
        }
        com.provinggrounds.lift.Lift lift = com.provinggrounds.lift.Lifts.standingOn(self);
        if (lift != null && lift.moving()) { // 站在移動中的電梯上：不走出平台，停靠後再照常行動
            holdStill();
            jump = false;
            if (move.lengthSqr() > 1.0e-4) {
                Vec3 at = self.position().add(move.normalize().scale(0.5));
                if (!lift.overColumn(Mth.floor(at.x), Mth.floor(at.z))) move = Vec3.ZERO;
            }
        }
        float rate = TURN_RATE;
        if (nav.forceYaw == null && !hasLook && move.lengthSqr() > 0.01) {
            // 沒有要看的目標時，頭只平穩對齊前方的路徑（不跟著每 tick 的走位修正左右晃）
            double fx = move.x, fz = move.z;
            Vec3 ahead = move == nav.move ? nav.lookAhead() : null;
            if (ahead != null) {
                double ax = ahead.x - self.getX(), az = ahead.z - self.getZ();
                if (ax * ax + az * az > 1) {
                    fx = ax;
                    fz = az;
                }
            }
            float yaw = (float) (Mth.atan2(fz, fx) * Mth.RAD_TO_DEG) - 90f;
            if (Math.abs(Mth.wrapDegrees(yaw - self.getYRot())) < 4) yaw = self.getYRot();
            if (now < lookBackUntil && calmTravel()) yaw = lookBackYaw; // 回頭看：整個轉身（這段掉衝刺）
            look(yaw, 0);
            rate = TRAVEL_TURN_RATE;
        }
        if (status.stunned) rate *= 0.25f;
        if (hasLook && snapTick != now) { // 開槍瞄準（snapLook）本 tick 已轉過，不再轉第二次
            float yaw = Mth.approachDegrees(self.getYRot(), wantYaw + self.pranks.overshoot(now), rate);
            float pitch = Mth.approachDegrees(self.getXRot(), wantPitch, rate);
            self.setYRot(yaw);
            self.setXRot(pitch);
            self.setYHeadRot(yaw);
            self.setYBodyRot(yaw);
        }
        if (self.pranks.floorLocked()) self.setXRot(90f);
        // 戒備中（交戰或遭冷槍）沒看著敵人時，每 1.5 秒左右擺頭掃側翼
        if (!sectorActive && senses.alerted() && (target == null || !target.visible) && !combatFocus) {
            // 平滑掃視：每 20～60 tick 隨機挑一個 ±45 度的目標角度，頭慢慢轉過去
            if (now >= nextHeadAt) {
                nextHeadAt = now + 20 + self.getRandom().nextInt(41);
                headGoal = (self.getRandom().nextFloat() * 2f - 1f) * 45f;
            }
            headCur = Mth.approach(headCur, headGoal, 3f);
            self.setYHeadRot(self.getYRot() + headCur);
        } else if (calmTravel()) {
            tickCalmGlance();
            lastCalmTick = now;
            AiMatchStatsTracker.calmTick(AiExposure.of(self.serverLevel(), self.blockPosition()) >= 0.5f);
            self.setYHeadRot(self.getYRot() + glanceCur);
        } else {
            glanceCur = Mth.approach(glanceCur, 0f, 6f);
            lookBackUntil = 0;
        }
        float rad = self.getYRot() * Mth.DEG_TO_RAD;
        double sin = Mth.sin(rad), cos = Mth.cos(rad);
        // 戰術性蹲起也要過鎖定時間；通道需要的姿勢不受限
        boolean held = wantCrouch || wantStealthCrouch;
        if (held != crouching && !board.locked(AIBlackboard.Lock.CROUCH, now)) {
            crouching = held;
            board.lock(AIBlackboard.Lock.CROUCH, now);
        }
        // 露天移動中不該蹲的，立刻站起來（不等鎖定時間）；逃逸搶槍時強制站直衝刺
        boolean wanted = wantCrouch || wantStealthCrouch;
        if (crouching && !wanted && (runForced || (move.lengthSqr() > 0.01
            && self.serverLevel().canSeeSky(self.blockPosition().above())))) crouching = false;
        if (runForced) {
            crouching = false;
            sprint = true;
        }
        microUnstick();
        // 閃避蹲起不受姿勢鎖定限制；逃逸、轉點時一律不蹲
        boolean crouch = (crouching && !runForced) || (wantCombatDodgeCrouch && !runForced) || (forceCrouch && !runForced)
            || (peek.wantsCrouch() && !runForced) || combat.lowTossing() || nav.posture == AiPathfinder.Posture.CROUCH;
        boolean prone = nav.posture == AiPathfinder.Posture.PRONE || wantProne || peek.wantsProne();
        boolean sleepy = com.provinggrounds.special.ActionLock.sleepy(self); // 已經被強制趴下，不用自己按
        if (!sleepy && !AiMatch.isDowned(self.getUUID()) && prone != ProneManager.isProne(self.getUUID())) {
            ProneManager.toggle(self); // 跟玩家同一個趴下鍵（冷卻、頭頂空間檢查照舊）
        }
        boolean crawling = self.getPose() == Pose.SWIMMING;
        if (crawling) crouch = false;
        boolean inverted = self.pranks.keysInverted() && nav.forceYaw == null;
        if (inverted) { // 鍵盤進水：跳蹲互換、方向相反
            boolean j = jump;
            jump = crouch;
            crouch = j;
        }
        if (sleepy) jump = crouch = false;
        self.setShiftKeyDown(crouch);
        // 使用物品、蹲下、趴下時跟玩家一樣變慢
        float slow = self.isUsingItem() ? 0.2f : crouch || crawling ? 0.3f : 1f;
        if (status.stunned) slow *= 0.4f;
        if (inverted) slow = -slow;
        self.zza = (float) (move.x * -sin + move.z * cos) * slow;
        self.xxa = (float) (move.x * cos + move.z * sin) * slow;
        self.setSprinting(sprint && self.zza > 0.7f && !self.isUsingItem() && !crouch && !crawling && !nav.onStairs && !nav.walkOnly);
        // 門口、低天花板下一律不跳（會撞頭原地蹦）
        if (jump && nav.forceYaw == null && nav.jumpForbidden(move)) jump = false;
        self.setJumping(jump);
        self.pranks.afterInput(inverted ? move.scale(-1) : move, !AiMatch.isDowned(self.getUUID()));
    }

    // ── 圈與巡邏 ─────────────────────────────────────────────────────────────

    private boolean shouldMoveIn(Circle c) {
        double r = c.nextRadius();
        if (r < 0) return c.isOutside(self.getX(), self.getZ());
        double dx = self.getX() - c.nextX(), dz = self.getZ() - c.nextZ();
        double edge = c.completedStages() >= 2 ? 0.93 : 0.85;
        boolean outsideNext = dx * dx + dz * dz > (r * edge) * (r * edge);
        return outsideNext && (c.isShrinking() || c.secondsLeft() < 45);
    }

    /** 下一圈裡的目的地：前期往圈內集合（同隊同一側）；中後期貼著自己這一側的圈邊走，不穿過圈中心。 */
    private Vec3 zoneGoal(Circle c) {
        double r = Math.max(0, c.nextRadius());
        double angle = (TeamBlackboard.of(self.getUUID()).hashCode() & 0xFFFF) / 65535.0 * Math.PI * 2;
        double depth = 0.45;
        if (c.completedStages() >= 2 || mode() == SquadMode.SOLO) {
            double dx = self.getX() - c.nextX(), dz = self.getZ() - c.nextZ();
            if (dx * dx + dz * dz > 1) angle = Math.atan2(dz, dx);
            depth = 0.86;
        }
        // 目的地剛好在熱區：沿圈換一個角度
        TeamDangerZoneMap dangers = TeamBlackboard.of(self.getUUID()).dangers;
        for (double turn : new double[] { 0, 0.7, -0.7, 1.4, -1.4 }) {
            double x = c.nextX() + Math.cos(angle + turn) * r * depth, z = c.nextZ() + Math.sin(angle + turn) * r * depth;
            if (!dangers.inside(x, z, now)) return new Vec3(x, self.getY(), z);
        }
        return new Vec3(c.nextX() + Math.cos(angle) * r * depth, self.getY(), c.nextZ() + Math.sin(angle) * r * depth);
    }

    /** 巡邏的下一棟：還沒湊齊裝備時，有六成機會優先挑物資熱點裡的（弱的 AI 一律隨機）。 */
    private BlockPos pickPatrol(MapRegistry.BRMap map, List<BlockPos> near) {
        if (AiLanding.likesHot(self) && !highGround.geared() && self.getRandom().nextFloat() < 0.6f) {
            List<BlockPos> hot = near.stream().filter(p -> AiLanding.hot(map, p.getX(), p.getZ())).toList();
            if (!hot.isEmpty()) return hot.get(self.getRandom().nextInt(hot.size()));
        }
        return near.get(self.getRandom().nextInt(near.size()));
    }

    private void patrol(BattleRoyaleMode br, @Nullable Circle circle) {
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return;
        if (wander != null && !zoneAllows(wander)) wander = null; // 縮圈後落到圈外：作廢
        if (wander == null || now > wanderUntil || nav.failed()) {
            List<BlockPos> near = new ArrayList<>();
            TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
            for (LootBuildings.Building b : LootBuildings.all()) { // 往還沒搜過的建築走（只知道建築，不知道箱子）
                BlockPos p = BlockPos.containing(b.center());
                if (loot.searchedFor(b.id) || board.banned(p, now) || !zoneAllows(b.center())) continue;
                double d = p.distSqr(self.blockPosition());
                if (d <= 20 * 20 || d >= 140 * 140) continue;
                BlockPos door = BlockPos.containing(b.entrance(self.serverLevel(), self.position()));
                if (!board.banned(door, now) && zoneAllows(Vec3.atBottomCenterOf(door))) near.add(door);
            }
            wander = near.isEmpty()
                ? new Vec3(circle != null ? circle.nextX() : map.centerX, self.getY(), circle != null ? circle.nextZ() : map.centerZ)
                : Vec3.atBottomCenterOf(pickPatrol(map, near));
            wanderFlat = near.isEmpty();
            if (wanderFlat && (board.banned(BlockPos.containing(wander), now) || !zoneAllows(wander))) {
                // 預設的圈中心走不到：改在自己附近挑一點
                double a = self.getRandom().nextDouble() * Math.PI * 2;
                wander = zoneClamp(self.position().add(Math.cos(a) * 16, 0, Math.sin(a) * 16));
            }
            wanderUntil = now + 600;
            nav.stop();
        }
        Vec3 goal = wander;
        if (wanderFlat) travelFlat(goal, 3);
        else travel(goal, 3);
        if (new Vec3(goal.x, self.getY(), goal.z).distanceToSqr(self.position()) < 16 && Math.abs(goal.y - self.getY()) < 4) wander = null;
    }

    // ── 登機與跳傘 ───────────────────────────────────────────────────────────

    /** 空中的目標落點；還沒選好（被航線尾端送下來）就由指揮官在附近挑一個。 */
    private Vec3 landing() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (squad.landing != null) return squad.landing;
        if (squad.follower(self.getUUID())) return self.position(); // 落點由指揮官決定
        Vec3 picked = AiLanding.pickAirborne(self);
        if (picked == null) return self.position();
        squad.landing = picked;
        return picked;
    }

    private void tickPlane(BattleRoyaleMode br) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        double remaining = br.planeRemaining();
        double speed = lastRemaining > remaining ? lastRemaining - remaining : 1.5; // 飛機每 tick 前進幾格
        lastRemaining = remaining;
        if (squad.landing == null) { // 飛到本隊的時段（各隊平均分散在航線上）才由指揮官選落點
            double progress = 1 - remaining / Math.max(1, br.planeLength());
            if (!squad.follower(self.getUUID()) && now >= squad.nextLandingPick
                && (progress >= DropSchedule.progress(TeamManager.get().teamKey(self.getUUID())) - 0.04 || remaining < 200)) {
                squad.nextLandingPick = now + 10;
                squad.landing = AiLanding.pickFromPlane(self);
            }
            return;
        }
        if (squad.dropTick < 0) {
            Vec3 from = br.planePosition(), dir = br.planeDirection();
            double along = (squad.landing.x - from.x) * dir.x + (squad.landing.z - from.z) * dir.z;
            // 飛到航線上離落點最近的位置才跳，各隊之間錯開；快到尾端就不再等
            if (remaining > 60 && (along > speed * 1.5
                || !GlobalSquadDropRegistry.mayJump(now, DropSchedule.spacing(AiConfig.dropSpacing())))) return;
            squad.dropTick = now;
            GlobalSquadDropRegistry.jumped(now);
        }
        if (jumpAt < 0) jumpAt = Math.max(now, squad.dropTick + self.getRandom().nextInt(8)); // 隊友前後幾乎同時跳
        if (now >= jumpAt) br.onSkydiveKey(self);
    }

    private void tickDrop(BattleRoyaleMode br) {
        Vec3 aim;
        if (hasLanded) {
            aim = self.position();
        } else {
            List<AiPlayer> mates = TeamBlackboard.mates(self);
            aim = landing();
            Vec3 mine = self.getY() - aim.y < 90 ? AiLanding.memberSpot(self) : null; // 低空：各降各的屋頂
            if (mine != null) {
                aim = mine;
            } else {
                double[] spot = dropSpot(mates.indexOf(self));
                aim = aim.add(Math.cos(spot[1]) * spot[0], 0, Math.sin(spot[1]) * spot[0]);
            }
        }
        double dx = aim.x - self.getX(), dz = aim.z - self.getZ();
        double h = Math.sqrt(dx * dx + dz * dz);
        boolean chute = br.isChuteOpen(self.getUUID());
        double above = self.getY() - aim.y, dive = AiConfig.dropDiveDistance();
        boolean diving = !hasLanded && h <= dive;
        // 到落點上方：收傘快速下降（跟玩家按空白鍵一樣，跳傘中不吃摔落傷害）
        if (diving && chute && above > 6) br.onSkydiveKey(self);
        // 遠處全速滑翔，接近才減速對準
        double speed = h > dive ? (chute ? 0.45 : 1.1) : Math.min(chute ? 0.45 : 1.1, h / 6);
        double vy = chute ? -0.32 : diving ? -1.2 : hasLanded && h < 25 ? -1.0 : -0.45;
        if (!hasLanded && h > 3 && above < h * 0.7) vy = Math.max(vy, -0.14); // 高度不夠：放平滑過去，別落在牆外
        float yaw = self.getYRot();
        if (h > 0.3) yaw = Mth.approachDegrees(yaw, (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f, 15);
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        // 遠處照機頭方向滑，接近後直接對準落點
        Vec3 heading = h > 8 ? Vec3.directionFromRotation(0, yaw) : new Vec3(dx / Math.max(h, 0.01), 0, dz / Math.max(h, 0.01));
        dropVelocity = h < 0.2 ? new Vec3(0, vy, 0) : new Vec3(heading.x * speed, vy, heading.z * speed);
        self.zza = h > 0.5 ? 1 : 0; // 持續推進
        self.xxa = 0;
        self.setJumping(false);
    }

    /** 物理跑完後：翻爬照軌跡移動；跳傘中用自己算的速度覆蓋這 tick 的移動。 */
    void afterPhysics(Vec3 before) {
        if (nav.climbEnd != null) {
            Vec3 at = WallClimb.serverClimbPos(self);
            boolean finished = at == null;
            if (finished && self.position().distanceToSqr(nav.climbEnd) < 4
                && !AiMatch.isDowned(self.getUUID())) at = nav.climbEnd; // 最後一步站上平台
            if (at != null) {
                self.setPos(at.x, at.y, at.z);
                self.setDeltaMovement(Vec3.ZERO);
                self.fallDistance = 0;
            }
            if (finished) {
                self.setOnGround(true);
                nav.climbEnd = null;
                // 翻上去之後往屋內再踩一段，才恢復戰鬥走位
                settleDir = Vec3.directionFromRotation(0, self.getYRot());
                settleFrom = self.position();
                settleUntil = self.server.getTickCount() + 20;
            }
            return;
        }
        if (dropVelocity == null || !AiMatch.isAirborne(self.getUUID())) return;
        self.setPos(before.x, before.y, before.z);
        self.move(MoverType.SELF, dropVelocity);
        self.setDeltaMovement(Vec3.ZERO);
        self.fallDistance = 0;
    }
}
