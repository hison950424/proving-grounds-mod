package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.Zipline;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiZipline.java
 * 目的: 霓虹深城滑索的 AI 走法（第 30 批）：平靜趕路時，附近有滑索而且比走路明顯省時間就走過去搭。
 *   2027-01-01 起滑索兩端是門型固定架（3 格寬平台、兩側有柱子）：走到馬達座正下方站定，面向另一端就直接上索（不必再跳起）；
 *   到站直接站在另一端的固定架下。騎乘位置由 {@link Zipline} 在伺服器端推進（AI 沒有客戶端）。
 *   看得到敵人、有警報、打藥中都不搭（掛在線上不能開槍）。
 */
final class AiZipline {

    /** 找幾格內的滑索入口；入口與自己最多差幾格高（要在同一層）。 */
    private static final double SEARCH = 32, SAME_LEVEL = 3;
    private static final int MAX_BOOM = 7;
    /** 至少省下幾格路才搭（弱的 AI 門檻較高，比較少用）。 */
    static final double GAIN = 25, GAIN_WEAK = 45;

    /** 滑索的一端可以站的位置：stand＝起跳點、gate＝走上來（與到站後站）的安全位置；narrow＝兩旁懸空。 */
    private record End(Vec3 stand, Vec3 gate, boolean narrow) {}

    private record Plan(Zipline.Line line, boolean toB, End board, Vec3 land, long until) {}

    /** 騎乘中的紀錄：origin＝上索那一端站的位置（掉頭回去用）、reversed＝已掉頭過（最多一次）。 */
    private record Ride(Vec3 origin, Vec3 land, boolean reversed) {}

    /** 騎乘中的決定。 */
    enum Act { NONE, REVERSE, DISMOUNT }
    /** 只在騎完這個比例以前才值得掉頭（之後回去比往前還遠）。 */
    static final double REVERSE_BEFORE = 0.6;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Plan plan;
    private boolean onBoom;
    private long nextSearch, nextUse, lastStep = -1, nextProbe, nextReview;
    private boolean enabled;
    @Nullable private Ride ride;

    AiZipline(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── 純規則 ───────────────────────────────────────────────────────────────

    /** 走路的代價（格）：水平距離加上高度差的三倍（要繞樓梯）。 */
    static double walkCost(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z) + Math.max(0, Math.abs(a.y - b.y) - 1.5) * 3;
    }

    /** 搭這條線比直接走省幾格。滑索每秒 12 格、走路約 5.6 格；上下索另算 6 格。 */
    static double saving(Vec3 from, Vec3 board, double rideLength, Vec3 land, Vec3 goal) {
        return walkCost(from, goal) - (walkCost(from, board) + rideLength * 0.47 + 6 + walkCost(land, goal));
    }

    /**
     * 純規則：騎乘中要不要改變。看得到敵人而且腳下不高＝放手下去打（掛在線上不能開槍）；
     * 落點變危險（圈外、交戰熱區、落點附近有敵人）而且上索那端安全、還沒掉頭、騎不到六成＝掉頭回去；其餘照騎。
     */
    static Act decide(boolean enemyVisible, boolean groundNear, boolean landUnsafe, boolean originSafe, boolean reversed, double progress) {
        if (enemyVisible && groundNear) return Act.DISMOUNT;
        if (landUnsafe && originSafe && !reversed && progress >= 0 && progress < REVERSE_BEFORE) return Act.REVERSE;
        return Act.NONE;
    }

    // ── 走去搭 ───────────────────────────────────────────────────────────────

    private boolean calm() {
        AiSenses.Contact t = brain.target();
        return (t == null || !t.visible) && brain.senses.alert == null && !brain.closeThreat()
            && !brain.support.isHealing() && !self.isUsingItem() && !AiMatch.isDowned(self.getUUID());
    }

    /** AiBrain.walk 每 tick 呼叫。回傳 true = 這 tick 的移動由這裡決定（正走向滑索或正要上索）。 */
    boolean step(Vec3 goal, boolean anyHeight) {
        long now = brain.now;
        if (AiMatch.arena() || !Zipline.any(self.level())) return false;
        ride = null; // step 只在沒騎乘時被呼叫
        if (now >= nextProbe) { // 地圖技能包：附近有滑索才啟用（沒有就完全不跑）
            nextProbe = now + AiMapSkills.PROBE_TICKS + self.getRandom().nextInt(20);
            enabled = AiMapSkills.zipline(self.serverLevel(), self.position());
        }
        if (!enabled) {
            drop();
            return false;
        }
        if (now - lastStep > 20) drop(); // 中斷過：重新評估
        lastStep = now;
        if (!calm()) {
            drop();
            return false;
        }
        if (plan == null) {
            if (now < nextUse || now < nextSearch || !self.onGround()) return false;
            nextSearch = now + 40 + self.getRandom().nextInt(20);
            plan = find(goal, anyHeight);
            if (plan == null) return false;
            onBoom = false;
            brain.nav.stop();
        }
        Plan p = plan;
        if (now > p.until() || !Zipline.valid(self.level(), p.line())) return abandon(p);
        if (!self.onGround()) { // 起跳後：手搆得到線就上索
            if (flat(p.board().stand()) < 1.0 && self.getY() > p.board().stand().y + 0.1
                && Zipline.board(self, p.line(), p.toB(), p.land())) {
                ride = new Ride(p.board().stand(), p.land(), false);
                plan = null;
                nextUse = now + 300;
                brain.nav.stop();
            }
            return true;
        }
        Vec3 first = p.board().narrow() ? p.board().gate() : p.board().stand();
        if (!onBoom) {
            if (!brain.nav.moveTo(first, 0.5, false, now)) {
                if (brain.nav.failed()) return abandon(p);
                brain.move = brain.nav.move;
                brain.jump = brain.nav.jump;
                brain.sprint = flat(first) > 4;
                brain.state = "前往滑索";
                return true;
            }
            onBoom = true;
        }
        // 最後一小段：蹲著對準中線走到起跳點
        if (Math.abs(self.getY() - p.board().stand().y) > 0.6 || flat(p.board().stand()) > MAX_BOOM + 1) return abandon(p);
        brain.state = "上滑索";
        brain.sprint = false;
        brain.jump = false;
        brain.holdStill();
        Vec3 to = p.board().stand().subtract(self.position()).multiply(1, 0, 1);
        if (to.length() > 0.25) {
            brain.forceCrouch = p.board().narrow();
            brain.move = to.normalize();
            return true;
        }
        brain.move = Vec3.ZERO;
        Vec3 far = p.toB() ? p.line().pb() : p.line().pa();
        brain.lookAt(far);
        brain.jump = false;
        if (brain.angleTo(far) < 30 && Zipline.board(self, p.line(), p.toB(), p.land())) { // 站在固定架下直接上索（與真人按互動鍵同一條規則）
            ride = new Ride(p.board().stand(), p.land(), false);
            plan = null;
            nextUse = now + 300;
            brain.nav.stop();
        }
        return true;
    }

    /** 騎乘中每 tick：看著前進方向，不做別的事。 */
    void ride() {
        Vec3 d = Zipline.heading(self);
        if (d.lengthSqr() < 1.0e-6) return;
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
        self.setYRot(yaw);
        self.setYHeadRot(yaw);
        self.setYBodyRot(yaw);
        review();
    }

    /** 騎乘中每 5 tick 看一次：值不值得掉頭或放手。 */
    private void review() {
        Ride r = ride;
        long now = brain.now;
        if (r == null || now < nextReview) return;
        nextReview = now + 5;
        AiSenses.Contact t = brain.target();
        boolean enemy = t != null && t.visible;
        boolean ground = Zipline.aiGroundNear(self);
        boolean landUnsafe = !r.reversed() && unsafe(r.land());
        boolean originSafe = !unsafe(r.origin());
        switch (decide(enemy, ground, landUnsafe, originSafe, r.reversed(), Zipline.aiProgress(self))) {
            case DISMOUNT -> {
                if (Zipline.aiDismount(self)) {
                    ride = null;
                    nextUse = now + 300;
                }
            }
            case REVERSE -> {
                if (Zipline.aiReverse(self, r.origin())) ride = new Ride(r.origin(), r.origin(), true);
            }
            default -> { }
        }
    }

    /** 這個落點現在安全嗎：圈外、交戰熱區、或 25 格內 5 秒內有敵人的跡象都算不安全。 */
    private boolean unsafe(Vec3 at) {
        if (!brain.zoneSafe(at) || TeamBlackboard.of(self.getUUID()).dangers.inside(at.x, at.z, brain.now)) return true;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (brain.now - c.seenTick < 100 && c.pos.distanceToSqr(at) < 25 * 25) return true;
        }
        return false;
    }

    private double flat(Vec3 at) { return Math.hypot(at.x - self.getX(), at.z - self.getZ()); }

    private void drop() {
        plan = null;
        onBoom = false;
    }

    /** 上不去：這個入口 1 分鐘內不再試，回去照常走路。 */
    private boolean abandon(Plan p) {
        brain.board.ban(BlockPos.containing(p.board().stand()), brain.now, 1200);
        drop();
        nextUse = brain.now + 100;
        brain.nav.stop();
        return false;
    }

    @Nullable
    private Plan find(Vec3 goal, boolean anyHeight) {
        ServerLevel level = self.serverLevel();
        Vec3 me = self.position();
        boolean weak = AiDifficultyResolver.getEffectiveTier(self) == AiDifficultyResolver.Tier.WEAK;
        double best = weak ? GAIN_WEAK : GAIN;
        Plan found = null;
        TeamDangerZoneMap dangers = TeamBlackboard.of(self.getUUID()).dangers;
        for (Zipline.Line line : Zipline.linesNear(level, me, SEARCH)) {
            for (int side = 0; side < 2; side++) {
                boolean toB = side == 0;
                BlockPos from = toB ? line.a() : line.b(), to = toB ? line.b() : line.a();
                if (Math.abs(from.getY() - Zipline.STAND_BELOW - me.y) > SAME_LEVEL || flat(Vec3.atCenterOf(from)) > SEARCH) continue;
                End board = end(level, from, me), land = end(level, to, goal);
                if (board == null || land == null) continue;
                Vec3 out = land.narrow() ? land.gate() : land.stand();
                if (!brain.zoneSafe(out) || dangers.inside(out.x, out.z, brain.now)
                    || brain.board.banned(BlockPos.containing(board.stand()), brain.now)) continue;
                // 目標高度不重要時，下到比較低的那一端就算到了
                Vec3 real = anyHeight ? new Vec3(goal.x, Math.min(me.y, out.y), goal.z) : goal;
                double gain = saving(me, board.stand(), line.length(), out, real);
                if (gain <= best) continue;
                best = gain;
                found = new Plan(line, toB, board, out, brain.now + 400);
            }
        }
        if (found == null) return null;
        if (!clear(level, found.line())) {
            brain.board.ban(BlockPos.containing(found.board().stand()), brain.now, 1200);
            return null;
        }
        int reach = brain.nav.checkReach(found.board().narrow() ? found.board().gate() : found.board().stand(), brain.now);
        if (reach < 0) brain.board.ban(BlockPos.containing(found.board().stand()), brain.now, 1200);
        return reach > 0 ? found : null; // 0＝這 tick 沒有尋路額度：下次再試
    }

    /** 沿線騎乘時身體會不會穿過方塊（兩端的柱子與吊臂不算）。 */
    private static boolean clear(ServerLevel level, Zipline.Line line) {
        for (double t = 5; t < line.length() - 5; t += 1) {
            BlockPos at = BlockPos.containing(Zipline.feetAt(line, t));
            for (int dy = 0; dy < 2; dy++) {
                BlockPos p = at.above(dy);
                if (level.isLoaded(p) && !AiPathfinder.shape(level.getBlockState(p), level, p).isEmpty()) return false;
            }
        }
        return true;
    }

    /** 固定架下能站的位置（馬達座正下方、腳在站立面上，兩旁有柱子不會走出邊緣）；不能站回傳 null。near 不再需要挑邊。 */
    @Nullable
    private static End end(ServerLevel level, BlockPos anchor, Vec3 near) {
        BlockPos at = anchor.below(Zipline.STAND_BELOW);
        if (!standable(level, at)) return null;
        Vec3 stand = Vec3.atBottomCenterOf(at);
        return new End(stand, stand, false);
    }

    private static boolean standable(ServerLevel level, BlockPos at) {
        List<BlockPos> body = new ArrayList<>(List.of(at, at.above()));
        for (BlockPos p : body) if (!AiPathfinder.shape(level.getBlockState(p), level, p).isEmpty()) return false;
        return !AiPathfinder.shape(level.getBlockState(at.below()), level, at.below()).isEmpty();
    }
}
