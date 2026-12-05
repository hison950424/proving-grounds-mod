package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.SpecialType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;

/**
 * 檔案: AiAntiSniper.java
 * 目的: Z-01 遠距狙擊應變（全難度一致）。AI 被「超過 45 格、或超出自己主武器有效射程」的敵人打到或子彈擦過時，
 *   不准原地站樁對點，改做複合防爆頭身法 5 秒：
 *     1. 往最近的實心掩體移動（沒有就背離狙擊方向橫向跑），移動方向每 6～10 tick 不規則 Z 字換邊；
 *     2. 每 12～25 tick 跳一下；
 *     3. 趴下避頭線：趴地並啟動 30 tick（1.5 秒）計時，時間一到「立刻」站起來繼續跑，之後至少隔 20 tick 才能再趴；
 *     4. 離最近實心掩體超過 10 格：朝自己與狙擊手之間的視線中軸封煙（煙霧彈／煙幕特殊道具），
 *        或放雪牆、快乾水泥、反彈護盾；
 *     5. 躲進掩體後蹲守到應變結束。
 *   群組 D（隊友被遠距擊倒）呼叫 {@link #engage} 共用同一套走位與封煙，不另寫第二套。
 *   觸發門檻：距離 &gt; 45 格，或距離超過手上槍的有效射程（衝鋒槍／霰彈槍／手槍 30 格、步槍與機槍 55 格）；
 *   自己持有狙擊槍或精準射手步槍而且血量還有 70% 以上時不躲（可以對狙）。
 *   這裡只用「被打到時算出的大概位置」，不讀攻擊者的真實座標。
 */
final class AiAntiSniper {

    static final double FAR = 45.0, SMG_RANGE = 30.0, AR_RANGE = 55.0;
    static final int ACTIVE_TICKS = 100;
    /** 趴下避頭線：趴地多久後強制站起、站起後多久才能再觸發。 */
    static final int DROP_TICKS = 30, DROP_GAP = 20;
    /** 離最近掩體超過這個格數就封煙／放掩體道具。 */
    static final double SMOKE_COVER_DIST = 10.0;
    private static final int JUMP_MIN = 12, JUMP_SPAN = 14;

    private final AiBrain brain;
    private final AiPlayer self;

    private long activeUntil;
    @Nullable private Vec3 threat;
    private boolean allowSmoke = true;
    @Nullable private Vec3 pending;
    private long pendingAt;
    private long dropUntil = -1, nextDrop, nextJump, nextSwing, nextSmoke;
    private int swingSign = 1;
    // 掩體分幀搜尋（射線預算用完就順延到下一 tick）
    @Nullable private Vec3 coverSpot;
    private int coverNext = -1;
    private double coverBest;
    @Nullable private Vec3 coverCandidate;
    private Vec3 coverOrigin = Vec3.ZERO;
    private long coverRefreshAt;
    private String note = "";
    private long noteTick = -1000;

    AiAntiSniper(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 這把槍的有效射程（格）；狙擊槍、精準射手步槍視為無限。 */
    static double effectiveRange(ItemStack gun) {
        if (!AiItems.isGun(gun)) return SMG_RANGE;
        return switch (AiItems.gunType(gun)) {
            case "sniper", "dmr" -> Double.MAX_VALUE;
            case "smg", "shotgun", "pistol" -> SMG_RANGE;
            default -> AR_RANGE;
        };
    }

    /** 兩把大槍裡有沒有狙擊槍或精準射手步槍。 */
    boolean hasMarksmanGun() {
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = self.getInventory().getItem(g);
            if (!AiItems.isGun(gun)) continue;
            String t = AiItems.gunType(gun);
            if (t.equals("sniper") || t.equals("dmr")) return true;
        }
        return false;
    }

    boolean active() { return brain.now < activeUntil; }

    void clear() {
        pending = null;
        activeUntil = 0;
        dropUntil = -1;
        coverSpot = null;
        coverNext = -1;
        threat = null;
    }

    String label() { return brain.now - noteTick <= 10 ? note : ""; }

    /** 被敵人打到或子彈擦過。about＝大概的開火位置（不是真實座標）。 */
    void onFire(ServerPlayer shooter, Vec3 about, long now) {
        double d = shooter.distanceTo(self);
        double range = effectiveRange(self.getMainHandItem());
        if (d <= FAR && d <= range) return; // 還在對槍距離內：照一般戰鬥
        if (hasMarksmanGun() && self.getHealth() >= self.getMaxHealth() * 0.7f) return; // 自己有狙擊槍而且血夠：可以對狙
        pending = about; // AA：ANTI_SNIPER——先過難度反應時間，apply() 每 tick 倒數，到了才真正啟動
        pendingAt = now;
    }

    /** 啟動（或延長）防狙擊應變。allowSmoke=false 時不自己封煙（隊友倒地由救援流程統一丟煙）。 */
    void engage(Vec3 threatPos, long now, boolean allowSmoke) {
        if (!active()) {
            coverNext = -1;
            coverSpot = null;
            coverRefreshAt = 0;
            nextJump = now + JUMP_MIN;
            nextSmoke = Math.max(nextSmoke, now);
        }
        this.threat = threatPos;
        this.allowSmoke = allowSmoke;
        activeUntil = Math.max(activeUntil, now + ACTIVE_TICKS);
    }

    /** 每 tick 在微操之後呼叫：應變中就接管這 tick 的移動、跳、趴、丟煙。 */
    void apply(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (pending != null) {
            if (now - pendingAt > AiReactionHelper.MAX_DELAY + 20) { // 刺激早就消失：放棄這次
                pending = null;
                AiReactionHelper.release(self, AiReactionHelper.Channel.ANTI_SNIPER);
            } else if (AiReactionHelper.check(self, AiReactionHelper.Channel.ANTI_SNIPER, true, now)) {
                engage(pending, now, true);
                pending = null;
                AiReactionHelper.release(self, AiReactionHelper.Channel.ANTI_SNIPER);
            }
        }
        if (now >= activeUntil || threat == null) {
            dropUntil = -1;
            return;
        }
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        boolean safeApproach = self.getUUID().equals(squad.rescuer) && now - squad.rescueActive < 20;
        if (self.isUsingItem() || brain.combat.throwing() || br.reviveTargetOf(self.getUUID()) != null || safeApproach
            || brain.support.isHealing() || WallClimb.isClimbing(self) || brain.overridesMovement() || brain.nav.breaking != null) return;
        // 近處有看得到的敵人：這已經是近距離對槍，狙擊應變結束
        if (target != null && target.visible && target.pos.distanceTo(self.position()) <= SMG_RANGE) {
            activeUntil = 0;
            dropUntil = -1;
            return;
        }

        Vec3 pos = self.position();
        Vec3 flat = new Vec3(threat.x - pos.x, 0, threat.z - pos.z);
        if (flat.lengthSqr() < 1) return;
        Vec3 to = flat.normalize();
        Vec3 lateral = new Vec3(-to.z, 0, to.x);
        Vec3 eye = threat.add(0, 1.6, 0);
        searchCover(eye);

        // 趴下避頭線：計時一到立刻站起（wantProne 不再要求，ProneManager 冷卻預設 0.5 秒 < 1.5 秒，馬上就能站）
        boolean prone = dropUntil >= 0 && now < dropUntil;
        if (dropUntil >= 0 && now >= dropUntil) {
            dropUntil = -1;
            nextDrop = now + DROP_GAP;
            prone = false;
        }

        boolean atCover = coverSpot != null && pos.distanceToSqr(coverSpot) <= 1.0;
        double coverDist = coverSpot == null ? Double.MAX_VALUE : pos.distanceTo(coverSpot);

        // 封煙／掩體道具：空曠處（最近掩體 > 10 格）朝視線中軸放
        if (allowSmoke && !prone && !atCover && coverDist > SMOKE_COVER_DIST && now >= nextSmoke) {
            Vec3 at = pos.add(to.scale(Math.min(5.0, 2.5 + flat.length() * 0.05)));
            if (brain.combat.throwSmoke(at) || brain.support.useSpecialDecided(Set.of(SpecialType.SMOKE_BURST), at)
                || brain.support.useSpecialDecided(Set.of(SpecialType.SNOW_WALL, SpecialType.QUICK_CEMENT, SpecialType.REFLECT_SHIELD), at)) {
                nextSmoke = now + 160;
                show("[狙擊應變: 視線中軸封煙]");
                return;
            }
            nextSmoke = now + 40; // 沒東西可丟：隔一下再試，不要每 tick 都查
        }

        if (atCover) { // 躲進實心掩體：蹲守到應變結束
            brain.holdStill();
            brain.wantCrouch = true;
            brain.state = "[狙擊應變: 掩體後蹲守]";
            show("[狙擊應變: 掩體後蹲守]");
            return;
        }

        // 趴下避頭線觸發：不趴的時候才抽，趴著時原地不動（爬行太慢，目的是閃過預瞄的頭部高度）
        if (!prone && now >= nextDrop && dropUntil < 0 && self.onGround() && self.getRandom().nextInt(3) == 0) {
            dropUntil = now + DROP_TICKS;
            prone = true;
        }
        if (prone) {
            brain.wantProne = true;
            brain.holdStill();
            brain.state = "[狙擊應變: 趴下避頭線]";
            show("[狙擊應變: 趴下避頭線(1.5s後立刻起身)]");
            return;
        }

        // Z 字蛇行前：距掩體 3.5 ～ 6.0 格時依強度機率觸發防狙擊飛撲入掩體（AV-03 情境 3）
        if (!prone && !atCover && brain.movementTactics.tryRetreatEscape(now, threat, coverSpot, false)) {
            show("[狙擊應變: 飛撲進掩體]");
            return;
        }

        // Z 字蛇行：往掩體跑，或沒掩體時背離狙擊方向橫向跑
        if (now >= nextSwing) {
            swingSign = -swingSign;
            nextSwing = now + 6 + self.getRandom().nextInt(5);
        }
        if (coverSpot != null) {
            brain.walkTo(coverSpot, 0.8);
        }
        Vec3 base = brain.move.lengthSqr() > 0.01 && coverSpot != null ? brain.move.normalize() : to.scale(-0.5);
        Vec3 want = base.add(lateral.scale((coverSpot != null ? 0.45 : 0.9) * swingSign));
        if (want.lengthSqr() > 0.01) {
            Vec3 m = want.normalize();
            if (!brain.zoneSafe(pos.add(m.scale(1.5)))) {
                swingSign = -swingSign;
                m = base.add(lateral.scale(0.45 * swingSign)).normalize();
            }
            if (brain.zoneSafe(pos.add(m.scale(1.5)))) {
                brain.moving();
                brain.move = m;
            }
        }
        brain.forceRun();

        // 隨機跳躍
        if (now >= nextJump && self.onGround()) {
            nextJump = now + JUMP_MIN + self.getRandom().nextInt(JUMP_SPAN);
            brain.jump = true;
        }
        brain.state = "[狙擊應變: Z字蛇行" + (coverSpot != null ? "→掩體" : "") + "]";
        show("[狙擊應變: Z字蛇行" + (coverSpot != null ? "→掩體" : "") + "]");
    }

    private void show(String text) {
        note = text;
        noteTick = brain.now;
    }

    /** 分幀找最近的實心掩體（對狙擊手的眼睛位置，站姿到蹲姿的身體取樣高度都被實心方塊完全擋住）。 */
    private void searchCover(Vec3 eye) {
        long now = brain.now;
        if (coverNext < 0) {
            if (now < coverRefreshAt) return;
            coverNext = 0;
            coverOrigin = self.position();
            coverBest = Double.MAX_VALUE;
            coverCandidate = null;
        }
        double[] radii = { 2, 4, 6, 8, 10, 12 };
        Vec3 flat = new Vec3(eye.x - coverOrigin.x, 0, eye.z - coverOrigin.z);
        Vec3 to = flat.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : flat.normalize();
        List<Vec3> threats = List.of(eye);
        while (coverNext < radii.length * 12) {
            if (!brain.rays.available(now)) return;
            int n = coverNext++;
            double r = radii[n / 12];
            double a = (n % 12) * Math.PI / 6;
            net.minecraft.core.BlockPos p = AiNavigator.standPos(self.serverLevel(), coverOrigin.x + Math.cos(a) * r, coverOrigin.y,
                coverOrigin.z + Math.sin(a) * r);
            if (p == null || Math.abs(p.getY() - coverOrigin.y) > 1.5) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            brain.rays.spend(now, 3);
            if (!brain.zoneSafe(at) || !AiCoverEvaluator.isPositionShieldedFromThreats(self.serverLevel(), at, threats)) continue;
            Vec3 off = at.subtract(coverOrigin).multiply(1, 0, 1);
            double score = r + (off.lengthSqr() > 0.01 && off.normalize().dot(to) > 0.3 ? 5 : 0); // 不要往狙擊手那邊衝
            if (score < coverBest) {
                coverBest = score;
                coverCandidate = at;
            }
        }
        coverNext = -1;
        coverSpot = coverCandidate;
        coverRefreshAt = now + 60;
    }
}
