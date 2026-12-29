package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.Zipline;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiZipline.java
 * 目的: 霓虹深城滑索的 AI 走法（第 30 批）：平靜趕路時，附近有滑索而且比走路明顯省時間就走過去搭。
 *   屋頂的吊臂只有 1 格寬、兩旁懸空，所以最後兩格蹲著走（蹲著不會走出邊緣），站定後原地跳起上索；
 *   到站直接站回屋頂邊緣或地面平台。騎乘位置由 {@link Zipline} 在伺服器端推進（AI 沒有客戶端）。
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

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Plan plan;
    private boolean onBoom;
    private long nextSearch, nextUse, lastStep = -1;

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
        brain.jump = brain.angleTo(far) < 30;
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
                if (Math.abs(from.getY() - 3 - me.y) > SAME_LEVEL || flat(Vec3.atCenterOf(from)) > SEARCH) continue;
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

    /** 馬達座旁邊能站的位置（馬達座下方第 3 格高，柱子四邊挑離 near 最近的）；沒有回傳 null。 */
    @Nullable
    private static End end(ServerLevel level, BlockPos anchor, Vec3 near) {
        End best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos at = anchor.below(3).relative(d);
            if (!standable(level, at)) continue;
            boolean narrow = !standable(level, at.relative(d.getClockWise())) && !standable(level, at.relative(d.getCounterClockWise()));
            BlockPos gate = at;
            if (narrow) { // 沿吊臂往回找到不再懸空的地方（屋頂邊緣）；中間斷掉就不能用
                int k = 1;
                while (k <= MAX_BOOM && standable(level, at.relative(d, k)) && !standable(level, at.relative(d, k).relative(d.getClockWise()))) k++;
                gate = at.relative(d, k);
                if (k > MAX_BOOM || !standable(level, gate)) continue;
            }
            Vec3 stand = Vec3.atBottomCenterOf(at);
            double dist = stand.distanceToSqr(near);
            if (dist >= bestDist) continue;
            bestDist = dist;
            best = new End(stand, Vec3.atBottomCenterOf(gate), narrow);
        }
        return best;
    }

    private static boolean standable(ServerLevel level, BlockPos at) {
        List<BlockPos> body = new ArrayList<>(List.of(at, at.above()));
        for (BlockPos p : body) if (!AiPathfinder.shape(level.getBlockState(p), level, p).isEmpty()) return false;
        return !AiPathfinder.shape(level.getBlockState(at.below()), level, at.below()).isEmpty();
    }
}
