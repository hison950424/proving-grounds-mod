package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiBreach.java
 * 目的: 爆破脫困。AI 被完全封住（尋路確認走不出去）超過 3 秒、大廳「炸毀方塊」允許投擲物、身上有爆破手榴彈時，
 *       朝目標方向 1～2 格厚的牆腳丟手榴彈，然後退開 4.5 格以上、蹲下躲爆炸，炸開後通過。
 *       敵人躲在薄牆後時也會用同一套方法炸牆打人（wallBang）。
 *       受困的 AI 會通知小隊；牆外拿得到手榴彈又走不進去的隊友會過來從外面炸開，裡面的人先退到另一側。
 */
final class AiBreach {

    private static final int TRAPPED_TICKS = 60;
    private static final double SAFE = 4.5;

    /** 一面可以炸的牆：face = 靠自己這側的牆腳方塊，dir = 穿牆方向，near = 牆前（自己這側）的位置。 */
    private record Wall(BlockPos face, Direction dir, Vec3 near) {}

    private final AiBrain brain;
    private final AiPlayer self;
    /** 丟出去之後要遠離的爆點。 */
    @Nullable private Vec3 blast;
    private long retreatUntil;
    private long nextTry;
    // 救援
    @Nullable private UUID rescuing;
    @Nullable private Wall rescueWall;
    private long rescueUntil;

    AiBreach(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private static boolean allowed() {
        int mode = BlockProtection.explosionMode();
        return mode == BlockProtection.BOOM_ALL || mode == BlockProtection.BOOM_THROWABLES;
    }

    private boolean armed() {
        return AiItems.findThrowable(self, AiItems.EXPLOSIVES) >= 0;
    }

    boolean retreating() { return blast != null; }

    /** 看門狗保底：附近有可以炸的牆、規則允許、身上有手榴彈就直接炸。 */
    boolean force(@Nullable Circle circle) {
        return allowed() && armed() && blast == null && blow(circle);
    }

    private long nextWallTry;

    /**
     * 敵人剛躲到可破壞的薄牆後（3～12 格、看不到本人、位置夠確定）：過了強度反應時間朝中間那面牆的牆腳丟雷，
     * 丟完照原本流程退開，炸開後由交戰或追擊自然穿過缺口。回傳 true = 這 tick 丟出去了。
     */
    boolean wallBang(AiSenses.Contact c) {
        long now = brain.now;
        if (c.visible || c.rough || blast != null || now < nextWallTry || (now + self.getId()) % 5 != 0) return false;
        long hidden = now - c.seenTick;
        double dist = self.position().distanceTo(c.pos);
        if (hidden < 2 || hidden > 120 || dist < 3 || dist > 12 || !allowed() || !armed()) return false;
        if (brain.senses.canSee(self.getEyePosition(), c.pos.add(0, 1.2, 0))) return false; // 中間沒有東西擋著
        Wall wall = findWall(self.position(), c.pos, true);
        if (wall == null || horizontalSqr(Vec3.atCenterOf(wall.face()), self.position()) >= horizontalSqr(c.pos, self.position())) return false;
        Vec3 at = Vec3.atCenterOf(wall.face()).subtract(Vec3.atLowerCornerOf(wall.dir().getNormal()).scale(0.55));
        if (brain.combat.teammateNear(at, 6)) return false;
        if (!AiReactionHelper.check(self, AiReactionHelper.Channel.WALL_BREACH, true, now)) return false;
        AiReactionHelper.release(self, AiReactionHelper.Channel.WALL_BREACH);
        boolean thrown = brain.combat.throwBreach(at);
        nextWallTry = now + (thrown ? 300 : 40);
        if (thrown) throwingAt(at, 110);
        return thrown;
    }

    /** 丟完正在退開躲爆炸。 */
    boolean tickRetreat() {
        if (blast == null) return false;
        if (brain.now > retreatUntil) {
            blast = null;
            brain.nav.stop();
            return false;
        }
        Vec3 away = new Vec3(self.getX() - blast.x, 0, self.getZ() - blast.z);
        if (away.horizontalDistance() < SAFE + 1) {
            Vec3 spot = farthestSpot(blast);
            if (spot != null && spot.distanceToSqr(self.position()) > 0.6) {
                brain.walkTo(spot, 0.4);
                return true;
            }
        }
        brain.nav.stop();
        brain.holdStill();
        brain.wantCrouch = true; // 退到底了：蹲下
        brain.lookAt(blast);
        return true;
    }

    /** 室內離爆點最遠、直線走得過去的站位。 */
    @Nullable
    private Vec3 farthestSpot(Vec3 from) {
        Vec3 best = null;
        double bestDist = horizontalSqr(self.position(), from);
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            for (int r = 2; r <= 7; r++) {
                BlockPos p = AiNavigator.standPos(self.serverLevel(), self.getX() + Math.cos(a) * r, self.getY(), self.getZ() + Math.sin(a) * r);
                if (p == null || Math.abs(p.getY() - self.getY()) > 1.2) break;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (!brain.senses.canSee(self.getEyePosition(), at.add(0, 1.2, 0))) break;
                double d = horizontalSqr(at, from);
                if (d > bestDist) {
                    bestDist = d;
                    best = at;
                }
            }
        }
        return best;
    }

    private static double horizontalSqr(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /** 自己受困時求援與自救。回傳 true = 這 tick 在處理脫困。 */
    boolean tickEscape(@Nullable Circle circle) {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        // 有隊友正要從外面炸：退到離牆最遠處蹲著等
        Vec3 incoming = squad.incoming.remove(self.getUUID());
        if (incoming != null) {
            throwingAt(incoming, 100);
            return tickRetreat();
        }
        boolean trapped = brain.nav.trappedFor(brain.now) >= TRAPPED_TICKS;
        if (!trapped) {
            squad.trapped.remove(self.getUUID());
            return false;
        }
        squad.trapped.put(self.getUUID(), self.position());
        Vec3 to = brain.nav.goal();
        if (brain.now >= nextTry && to != null && brain.gadgets.tryTunnelOut(to)) { // 有穿牆術：開通道走出去，不用炸
            nextTry = brain.now + 160;
            return true;
        }
        if (!allowed()) return false;
        return armed() && brain.now >= nextTry && blow(circle);
    }

    /** 朝目標方向的薄牆丟手榴彈，丟出去後退開。 */
    private boolean blow(@Nullable Circle circle) {
        Vec3 goal = brain.nav.goal();
        if (goal == null || horizontalSqr(goal, self.position()) < 4) {
            goal = circle != null ? new Vec3(circle.nextX(), self.getY(), circle.nextZ()) : self.position().add(10, 0, 0);
        }
        Wall wall = findWall(self.position(), goal);
        if (wall == null) {
            nextTry = brain.now + 100;
            return false;
        }
        Vec3 target = Vec3.atCenterOf(wall.face()).subtract(Vec3.atLowerCornerOf(wall.dir().getNormal()).scale(0.55));
        if (!brain.combat.throwBreach(target)) {
            nextTry = brain.now + 40;
            return false;
        }
        nextTry = brain.now + 200;
        throwingAt(target, 110);
        return true;
    }

    private void throwingAt(Vec3 point, int ticks) {
        blast = point;
        retreatUntil = brain.now + ticks;
        brain.nav.stop();
    }

    /** 牆外的隊友：走到受困隊友的牆邊、保持安全距離丟手榴彈。 */
    boolean tickRescue() {
        if (!allowed() || !armed()) return false;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (rescuing == null) {
            if (brain.now < nextTry || (brain.now + self.getId()) % 20 != 0) return false;
            for (Map.Entry<UUID, Vec3> e : squad.trapped.entrySet()) {
                if (e.getKey().equals(self.getUUID()) || !BattleRoyaleMode.get().isAliveParticipant(e.getKey())) continue;
                Vec3 in = e.getValue();
                if (in.distanceToSqr(self.position()) > 48 * 48 || brain.nav.reachable(in, brain.now)) continue;
                Wall wall = findWall(in, self.position());
                if (wall == null) continue;
                rescuing = e.getKey();
                rescueWall = wall;
                rescueUntil = brain.now + 400;
                brain.nav.stop();
                break;
            }
            if (rescuing == null) return false;
        }
        Wall wall = rescueWall;
        AiPlayer inside = AiManager.get(rescuing);
        if (wall == null || inside == null || brain.now > rescueUntil || !BattleRoyaleMode.get().isAliveParticipant(rescuing)) {
            endRescue();
            return false;
        }
        Vec3 in = inside.position();
        // 外側牆面：穿過牆到另一邊的第一格空地
        BlockPos out = wall.face();
        for (int i = 0; i < 3 && solid(out); i++) out = out.relative(wall.dir());
        Vec3 target = Vec3.atCenterOf(out).subtract(Vec3.atLowerCornerOf(wall.dir().getNormal()).scale(0.45));
        Vec3 stand = Vec3.atBottomCenterOf(out).add(Vec3.atLowerCornerOf(wall.dir().getNormal()).scale(6));
        BlockPos ground = AiNavigator.standPos(self.serverLevel(), stand.x, stand.y, stand.z);
        if (ground != null) stand = Vec3.atBottomCenterOf(ground);
        double dist = Math.sqrt(horizontalSqr(self.position(), target));
        if (dist < SAFE + 0.5 || dist > 9 || !brain.senses.canSee(self.getEyePosition(), target.add(0, 0.3, 0))) {
            brain.travel(stand, 0.8);
            if (brain.nav.failed()) endRescue();
            return true;
        }
        brain.nav.stop();
        brain.lookAt(target);
        // 裡面的人要先離牆夠遠（通知他退開，沒退開就一直等，逾時放棄）
        squad.incoming.put(rescuing, target);
        if (horizontalSqr(in, target) < SAFE * SAFE) return true;
        if (brain.combat.throwBreach(target)) {
            throwingAt(target, 100);
            endRescue();
        }
        return true;
    }

    private void endRescue() {
        rescuing = null;
        rescueWall = null;
        nextTry = brain.now + 200;
    }

    private boolean solid(BlockPos p) {
        return !self.serverLevel().getBlockState(p).getCollisionShape(self.serverLevel(), p).isEmpty();
    }

    private boolean destroyable(BlockPos p) {
        ServerLevel level = self.serverLevel();
        BlockState s = level.getBlockState(p);
        return s.getDestroySpeed(level, p) >= 0 && s.getBlock().getExplosionResistance() < 1000
            && level.getBlockEntity(p) == null && BlockProtection.allowsDamage(level, p);
    }

    /** 從 from 往四個方向找 1～2 格厚、後面是空地的可破壞牆；挑最薄、最朝向 toward 的。 */
    @Nullable
    private Wall findWall(Vec3 from, Vec3 toward) { return findWall(from, toward, false); }

    /** aligned = 只看朝向 toward 的方向（炸牆打人用，不炸背後的牆）。 */
    @Nullable
    private Wall findWall(Vec3 from, Vec3 toward, boolean aligned) {
        BlockPos base = BlockPos.containing(from.x, from.y + 0.1, from.z);
        Vec3 want = new Vec3(toward.x - from.x, 0, toward.z - from.z).normalize();
        List<Direction> dirs = new ArrayList<>();
        Direction.Plane.HORIZONTAL.forEach(dirs::add);
        dirs.sort(Comparator.comparingDouble((Direction d) -> -(d.getStepX() * want.x + d.getStepZ() * want.z)));
        Wall best = null;
        int bestThickness = 3;
        for (Direction d : dirs) {
            if (aligned && d.getStepX() * want.x + d.getStepZ() * want.z < 0.5) continue;
            BlockPos p = base;
            for (int i = 1; i <= 8; i++) {
                p = base.relative(d, i);
                if (solid(p) || solid(p.above())) break;
            }
            if (!solid(p) && !solid(p.above())) continue;
            int thickness = 0;
            BlockPos q = p;
            boolean ok = true;
            while (thickness < 3 && (solid(q) || solid(q.above()))) {
                if ((solid(q) && !destroyable(q)) || (solid(q.above()) && !destroyable(q.above()))) {
                    ok = false;
                    break;
                }
                thickness++;
                q = q.relative(d);
            }
            if (!ok || thickness > 2 || thickness >= bestThickness) continue;
            bestThickness = thickness;
            best = new Wall(p, d, Vec3.atBottomCenterOf(p.relative(d.getOpposite())));
        }
        return best;
    }
}
