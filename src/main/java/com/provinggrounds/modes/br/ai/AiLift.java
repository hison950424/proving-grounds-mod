package com.provinggrounds.modes.br.ai;

import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.Lifts;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiLift.java
 * 目的: AI 搭升降電梯（所有有電梯的地方、所有有 AI 的模式）。電梯井是「虛擬平台」，一般尋路走不進去，
 *   所以跟滑索一樣由 {@link AiBrain#walk} 呼叫 {@link #step}：目標在明顯不同的樓層、搭電梯比爬樓梯省時間時，
 *   走到門外 → 呼叫 → 等平台到站且門開 → 直線走進平台中心 → 在車內選目標層 → 到站門開後直線走出門外，再交還給一般尋路。
 *   只搭「起點層與目標層都有滑門」的電梯（沒門的舊開放井不搭）；樓梯永遠是備案（每層都走得上去）。
 *   看得到敵人、有警報、打藥、被暈、落單逃命（跑圈緊急）時不搭；等太久、被擋、電梯不見都放棄並回去走樓梯。
 *   負擔：只有目標高度差 ≥ {@link #MIN_RISE} 格且世界有電梯時才搜尋，每 30～50 tick 最多一次，路線驗證走 AiPathScheduler 額度。
 */
final class AiLift {

    /** 起點層離腳多少格內算「站在這一層」；目標離某層多少格內算「到得了這一層」。 */
    static final double FLOOR_TOL = 1.4, GOAL_TOL = 2.0;
    /** 至少差幾格高才考慮；搜尋範圍。 */
    static final double MIN_RISE = 6, SEARCH = 40;
    /** 至少比爬樓梯省幾格的路才搭（弱的 AI 門檻較高）。 */
    static final double GAIN = 10, GAIN_WEAK = 25;
    /** 路程估算（以「走幾格」為單位）：樓梯每升 1 格高要走約 4 格；電梯叫車與開關門約 34 格，升降每格高約 1.3 格。 */
    static final double STAIRS_PER_BLOCK = 4, WAIT_COST = 34, RIDE_PER_BLOCK = 1.3;
    /** 從建立計畫到上車最多等幾 tick；上車後到目標層最多幾 tick；出門後最多幾 tick 就交回一般尋路。 */
    private static final int WAIT_TICKS = 800, RIDE_TICKS = 900, EXIT_TICKS = 60;

    private static final class Plan {
        final Lift lift;
        final int from, to;
        /** 起點層門外站位、目標層門外站位、這次的最終目標。 */
        final Vec3 board, land, goal;
        long until;
        /** 路線驗證：0＝還沒算、1＝走得到、-1＝走不到。 */
        int boardOk, landOk;
        /** engaged＝正走進電梯；riding＝已經站在平台上；settled＝已站到平台中心。 */
        boolean engaged, riding, settled;
        long aboardAt, leftAt, nextCall;

        Plan(Lift lift, int from, int to, Vec3 board, Vec3 land, Vec3 goal, long until) {
            this.lift = lift;
            this.from = from;
            this.to = to;
            this.board = board;
            this.land = land;
            this.goal = goal;
            this.until = until;
        }
    }

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Plan plan;
    private long nextSearch, nextUse, lastStep = -1, nextProbe;
    /** 地圖技能包：附近有電梯才啟用（{@link AiMapSkills#elevator}），每 100 tick 重查。 */
    private boolean enabled;

    AiLift(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── 純規則（有單測）────────────────────────────────────────────────────

    /** 爬樓梯的代價（格）：水平距離加上高度差 × {@link #STAIRS_PER_BLOCK}。 */
    static double stairsCost(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z) + Math.abs(a.y - b.y) * STAIRS_PER_BLOCK;
    }

    /** 搭電梯的代價（格）：走到門口、叫車與開關門、升降、出門走到目標（剩下的高度差仍走樓梯）。 */
    static double liftCost(Vec3 from, Vec3 board, Vec3 land, Vec3 goal) {
        double walkToDoor = Math.hypot(from.x - board.x, from.z - board.z);
        return walkToDoor + WAIT_COST + Math.abs(board.y - land.y) * RIDE_PER_BLOCK + stairsCost(land, goal);
    }

    /** 搭電梯比爬樓梯省幾格（負數＝不划算）。 */
    static double gain(Vec3 from, Vec3 board, Vec3 land, Vec3 goal) {
        return stairsCost(from, goal) - liftCost(from, board, land, goal);
    }

    /** stops 裡離 y 最近、且在 tol 格內的那一層；沒有回傳 {@link Integer#MIN_VALUE}。 */
    static int nearestStop(int[] stops, double y, double tol) {
        int best = Integer.MIN_VALUE;
        for (int s : stops) {
            double d = Math.abs(s - y);
            if (d <= tol && (best == Integer.MIN_VALUE || d < Math.abs(best - y))) best = s;
        }
        return best;
    }

    // ── 給 AiStatus 用 ──────────────────────────────────────────────────────

    /** 正在走進電梯或在車上（這時不能讓「被關在井道裡就走出去」的保護把人趕出來）。 */
    boolean active() {
        Plan p = plan;
        return p != null && (p.engaged || p.riding) && brain.now - lastStep <= 20;
    }

    // ── 每 tick ─────────────────────────────────────────────────────────────

    private boolean calm() {
        AiSenses.Contact t = brain.target();
        return (t == null || !t.visible) && brain.senses.alert == null && !brain.closeThreat()
            && !brain.support.isHealing() && !self.isUsingItem() && !AiMatch.isDowned(self.getUUID())
            && !brain.status.stunned && !self.pranks.rooted();
    }

    /** AiBrain.walk 每 tick 呼叫。回傳 true＝這 tick 的移動由這裡決定（正走向電梯、等電梯或在車上）。 */
    boolean step(Vec3 goal, boolean anyHeight) {
        long now = brain.now;
        ServerLevel level = self.serverLevel();
        if (plan == null) {
            if (anyHeight) return false;
            if (now >= nextProbe) {
                nextProbe = now + AiMapSkills.PROBE_TICKS + self.getRandom().nextInt(20);
                enabled = AiMapSkills.elevator(level, self.position());
            }
            if (!enabled) return false; // 這張圖（這個位置附近）沒有電梯：技能包不啟用
        }
        if (now - lastStep > 20) drop();
        lastStep = now;
        Plan p = plan;
        if (!calm()) {
            drop();
            return false;
        }
        if (p == null) {
            if (now < nextUse || now < nextSearch || !self.onGround() || brain.zonePressure()) return false;
            nextSearch = now + 30 + self.getRandom().nextInt(20);
            plan = p = find(goal);
            if (p == null) return false;
        }
        if (p.lift.removed()) return abandon(p, false);
        if (!p.riding && !p.engaged && (Math.hypot(goal.x - p.goal.x, goal.z - p.goal.z) > 6 || Math.abs(goal.y - p.goal.y) > 3)) {
            drop(); // 目標換了：重新評估
            return false;
        }
        boolean aboard = Lifts.aiAboard(p.lift, self);
        if (aboard && !p.riding) {
            p.riding = true;
            p.engaged = true;
            p.settled = false;
            p.aboardAt = now;
            p.until = now + RIDE_TICKS;
            brain.nav.stop();
        }
        if (p.riding) return ride(p, aboard);
        if (now > p.until) return abandon(p, true);
        if (!verified(p)) return false; // 這幾 tick 照常走（可能沒配到尋路額度）
        return approach(p);
    }

    /** 驗證路線：走得到門口、出門後走得到目標。任一個走不到就放棄並暫時不考慮這個入口。 */
    private boolean verified(Plan p) {
        if (p.boardOk == 0) {
            p.boardOk = brain.nav.checkReach(p.board, brain.now);
            if (p.boardOk < 0) {
                abandon(p, true);
                return false;
            }
        }
        if (p.boardOk > 0 && p.landOk == 0) {
            p.landOk = brain.nav.checkReachFrom(p.land, p.goal, brain.now);
            if (p.landOk < 0) {
                brain.board.ban(BlockPos.containing(p.land), brain.now, 1200);
                abandon(p, false);
                return false;
            }
        }
        return p.boardOk > 0 && p.landOk > 0;
    }

    /** 還在電梯外：走到門口、呼叫、等門開，門開了就走進去。 */
    private boolean approach(Plan p) {
        long now = brain.now;
        Lift l = p.lift;
        if (!Lifts.aiUsable(l, p.from, p.to)) return abandon(p, false);
        if (!p.engaged && Math.abs(self.getY() - p.from) > 1.6) return abandon(p, false); // 已經離開那一層
        if (p.engaged && !Lifts.aiParked(l, p.from)) p.engaged = false; // 平台走了
        if (!p.engaged && flat(p.board) > 1.4) {
            if (!brain.nav.moveTo(p.board, 0.9, false, now)) {
                if (brain.nav.failed()) return abandon(p, true);
                brain.move = brain.nav.move;
                brain.jump = brain.nav.jump;
                brain.sprint = flat(p.board) > 4;
                brain.state = "前往電梯";
                return true;
            }
        }
        brain.holdStill();
        brain.sprint = false;
        brain.jump = false;
        if (!p.engaged) {
            if (Lifts.aiParked(l, p.from) && Lifts.aiDoorOpen(l, p.from)) {
                p.engaged = true;
                brain.nav.stop();
            } else {
                brain.nav.stop();
                brain.move = Vec3.ZERO;
                brain.state = "等電梯";
                if (!Lifts.aiDoors(l, p.from).isEmpty()) brain.lookAt(Lifts.aiDoors(l, p.from).get(0).mid().add(0, 1.5, 0));
                if (now >= p.nextCall) {
                    p.nextCall = now + 20;
                    Lifts.AiCall r = Lifts.aiCall(l, p.from, false);
                    if (r == Lifts.AiCall.BLOCKED || r == Lifts.AiCall.FAILED) return abandon(p, true);
                }
                return true;
            }
        }
        heading(Lifts.aiCenter(l));
        brain.state = "上電梯";
        return true;
    }

    /** 已站在平台上（或剛走出門）：站到中心、選目標層、到站門開後走出去。 */
    private boolean ride(Plan p, boolean aboard) {
        long now = brain.now;
        Lift l = p.lift;
        brain.holdStill();
        brain.sprint = false;
        brain.jump = false;
        if (!aboard) { // 走出電梯（或被擠出去）
            if (p.leftAt == 0) p.leftAt = now;
            boolean onTarget = Math.abs(self.getY() - p.to) <= 1.5;
            if (!onTarget || now - p.leftAt > EXIT_TICKS || flat(p.land) < 0.8) {
                finish(onTarget);
                return false;
            }
            heading(p.land);
            brain.state = "走出電梯";
            return true;
        }
        p.leftAt = 0;
        if (now > p.until) return abandon(p, false);
        Vec3 c = Lifts.aiCenter(l);
        if (!p.settled) {
            if (flat(c) > 0.45 && now - p.aboardAt < 60) {
                heading(c);
                brain.state = "上電梯";
                return true;
            }
            p.settled = true;
        }
        brain.move = Vec3.ZERO;
        brain.state = "搭電梯";
        if (Lifts.aiParked(l, p.to)) {
            if (Lifts.aiDoorOpen(l, p.to)) {
                heading(p.land);
                brain.state = "走出電梯";
                return true;
            }
            if (now >= p.nextCall) { // 門還沒開好或剛關上：再叫一次（會重新打開）
                p.nextCall = now + 10;
                Lifts.AiCall r = Lifts.aiCall(l, p.to, false);
                if (r == Lifts.AiCall.FAILED) return abandon(p, false);
            }
            return true;
        }
        if (now >= p.nextCall) {
            p.nextCall = now + 20;
            if (!Lifts.aiQueued(l, p.to)) {
                Lifts.AiCall r = Lifts.aiCall(l, p.to, true); // 在車內選目標層
                if (r == Lifts.AiCall.BLOCKED || r == Lifts.AiCall.FAILED) return abandon(p, false);
            }
        }
        return true;
    }

    /** 這 tick 直線朝某點走（電梯內外沒有一般路線可用）。 */
    private void heading(Vec3 to) {
        Vec3 d = new Vec3(to.x - self.getX(), 0, to.z - self.getZ());
        brain.move = d.lengthSqr() < 1.0e-4 ? Vec3.ZERO : d.normalize();
    }

    private double flat(Vec3 at) { return Math.hypot(at.x - self.getX(), at.z - self.getZ()); }

    private void drop() { plan = null; }

    /** 搭完了：交回一般尋路，隔一段時間才會再搭（避免來回）。 */
    private void finish(boolean arrived) {
        plan = null;
        nextUse = brain.now + (arrived ? 200 : 100);
        brain.nav.stop();
    }

    /** 放棄（等太久、被擋、電梯不見、走不到）：回去走樓梯；ban＝這個入口 1 分鐘內不再試。 */
    private boolean abandon(Plan p, boolean ban) {
        if (ban) brain.board.ban(BlockPos.containing(p.board), brain.now, 1200);
        plan = null;
        nextUse = brain.now + 100;
        brain.nav.stop();
        return false;
    }

    // ── 找電梯 ──────────────────────────────────────────────────────────────

    @Nullable
    private Plan find(Vec3 goal) {
        ServerLevel level = self.serverLevel();
        Vec3 me = self.position();
        if (Math.abs(goal.y - me.y) < MIN_RISE) return null;
        boolean weak = AiDifficultyResolver.getEffectiveTier(self) == AiDifficultyResolver.Tier.WEAK;
        double best = weak ? GAIN_WEAK : GAIN;
        Plan found = null;
        TeamDangerZoneMap dangers = TeamBlackboard.of(self.getUUID()).dangers;
        for (Lift l : Lifts.all(level)) {
            int from = nearestStop(l.stops(), me.y, FLOOR_TOL), to = nearestStop(l.stops(), goal.y, GOAL_TOL);
            if (from == Integer.MIN_VALUE || to == Integer.MIN_VALUE || Math.abs(to - from) < MIN_RISE || !Lifts.aiUsable(l, from, to)) continue;
            Vec3 board = front(level, l, from, me), land = front(level, l, to, goal);
            if (board == null || land == null || flat(board) > SEARCH) continue;
            if (!brain.zoneSafe(land) || dangers.inside(land.x, land.z, brain.now)
                || brain.board.banned(BlockPos.containing(board), brain.now) || brain.board.banned(BlockPos.containing(land), brain.now)) continue;
            double g = gain(me, board, land, goal);
            if (g <= best) continue;
            best = g;
            found = new Plan(l, from, to, board, land, goal, brain.now + WAIT_TICKS);
        }
        return found;
    }

    /** 這層某道門外面的站位（離 near 最近的那道門）；門外不是平地就不算。 */
    @Nullable
    private static Vec3 front(ServerLevel level, Lift l, int stop, Vec3 near) {
        Vec3 best = null;
        double bestD = Double.MAX_VALUE;
        for (Lifts.AiDoor d : Lifts.aiDoors(l, stop)) {
            Vec3 f = d.mid().add(d.facing().getStepX(), 0, d.facing().getStepZ());
            BlockPos p = AiNavigator.standPos(level, f.x, stop, f.z);
            if (p == null || p.getY() != stop) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            double dist = Math.hypot(at.x - near.x, at.z - near.z);
            if (dist < bestD) {
                bestD = dist;
                best = at;
            }
        }
        return best;
    }
}
