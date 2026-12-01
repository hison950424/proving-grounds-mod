package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Tombstones;
import com.provinggrounds.modes.br.ai.AISoundEventBus.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: AiThirdParty.java
 * 目的: 小隊的戰場節奏。
 *   勸架：全隊裝備齊全又滿血時，聽到 30～64 格外兩邊持續交火 → 切刀靠到交火區側翼的高處等著，
 *         有人倒地或槍聲停下（收尾、換彈）後再等 2～3 秒一起切入。
 *   舔包警戒：打完仗搜墓碑時只派一人搜，其他人圍在外圈面向外面架槍。
 */
final class AiThirdParty {

    private static final int FIGHT_TICKS = 600;

    private final AiBrain brain;
    private final AiPlayer self;
    private long nextCheck;

    AiThirdParty(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 正在等時機：遠處看到敵人也先不開槍。 */
    boolean holding() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.fight != null && brain.now < squad.fightExpires && (squad.strikeAt < 0 || brain.now < squad.strikeAt);
    }

    private List<AiPlayer> standing() {
        List<AiPlayer> out = new ArrayList<>(TeamBlackboard.mates(self));
        out.removeIf(m -> BattleRoyaleMode.get().isDowned(m.getUUID()));
        return out;
    }

    private boolean ready() {
        float need = brain.mode() == SquadMode.FULL ? 0.7f : 0.9f;
        for (AiPlayer m : standing()) {
            if (!m.geared() || m.getHealth() < m.getMaxHealth() * need) return false;
        }
        return true;
    }

    /** 時機到了、正在切入收割。 */
    boolean striking() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        return squad.fight != null && squad.strikeAt >= 0 && brain.now >= squad.strikeAt;
    }

    /** 勸架中回傳 true。 */
    boolean tickFight() {
        long now = brain.now;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (squad.fight != null && (now > squad.fightExpires || (squad.strikeAt >= 0 && now > squad.strikeAt + 200))) {
            squad.fight = null;
            squad.nextFight = now + 400;
        }
        if (squad.fight == null) {
            // 有指揮官時，大方向是「關注交火區」才主動去勸架
            if (squad.leader != null && squad.intent != SquadIntent.WATCH_FIGHT) return false;
            if (now < squad.nextFight || now < nextCheck) return false;
            nextCheck = now + 20;
            Vec3 center = listenForFight();
            if (center == null || !ready()) return false;
            squad.fight = center;
            squad.flank = flankOf(center);
            squad.fightExpires = now + FIGHT_TICKS;
            squad.lastShot = now;
            squad.strikeAt = -1;
        }
        Vec3 center = squad.fight, flank = squad.flank;
        boolean downed = false;
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.pos().distanceToSqr(center) > 24 * 24) continue;
            if (h.kind() == Kind.GUNFIRE || h.kind() == Kind.EXPLOSION) squad.lastShot = Math.max(squad.lastShot, h.tick());
            if (h.kind() == Kind.DOWNED && now - h.tick() < 40) downed = true;
        }
        int index = Math.max(0, standing().indexOf(self));
        Vec3 spot = flank.add((index % 2) * 2, 0, (index / 2) * 2);
        boolean there = horizontalSqr(spot) < 9;
        // 獨狼只撿現成的：要聽到有人倒地才出手
        if (squad.strikeAt < 0 && (downed || (there && brain.mode() != SquadMode.SOLO && now - squad.lastShot >= 30))) {
            squad.strikeAt = now + 40 + self.getRandom().nextInt(20);
        }
        if (squad.strikeAt >= 0 && now >= squad.strikeAt) { // 切入收割
            int gun = brain.combat.bestGunSlot(15);
            if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
            if (brain.walkTo(center, 4) || brain.nav.failed()) {
                squad.fight = null;
                squad.nextFight = now + 400;
            }
            if (self.position().distanceToSqr(center) < 30 * 30) brain.lookAt(center.add(0, 1.3, 0));
            return true;
        }
        if (!there) {
            brain.travel(spot, 2);
            if (brain.nav.failed()) brain.travelFlat(spot, 3);
            return true;
        }
        int gun = brain.combat.bestGunSlot(30);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
        TaczBot.aim(self, true);
        brain.holdStill();
        brain.wantCrouch = true;
        brain.lookAt(center.add(0, 1.3, 0));
        return true;
    }

    /** 30～64 格外有兩個以上位置在持續交火：回傳交火中心。 */
    @Nullable
    private Vec3 listenForFight() {
        List<Vec3> shots = new ArrayList<>();
        long first = Long.MAX_VALUE, last = 0;
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if ((h.kind() != Kind.GUNFIRE && h.kind() != Kind.DOWNED) || brain.now - h.tick() > 120) continue;
            double d = h.pos().distanceTo(self.position());
            if (d < (brain.mode() == SquadMode.FULL ? 20 : 30) || d > 66) continue;
            shots.add(h.pos());
            first = Math.min(first, h.tick());
            last = Math.max(last, h.tick());
        }
        boolean eager = brain.mode() == SquadMode.FULL;
        if (shots.size() < (eager ? 3 : 5) || last - first < (eager ? 15 : 30)) return null;
        Vec3 a = shots.get(shots.size() - 1);
        Vec3 b = null;
        for (Vec3 s : shots) {
            if (s.distanceToSqr(a) > 8 * 8 && s.distanceToSqr(a) < 50 * 50) b = s;
        }
        return b == null ? null : a.lerp(b, 0.5);
    }

    /** 交火線側面 26 格、自己這一側比較高的位置。 */
    private Vec3 flankOf(Vec3 center) {
        Vec3 to = new Vec3(center.x - self.getX(), 0, center.z - self.getZ()).normalize();
        Vec3 best = null;
        double bestScore = -Double.MAX_VALUE;
        for (double angle : new double[] { 0.6, -0.6, 1.1, -1.1, 1.57, -1.57 }) {
            Vec3 at = center.subtract(to.yRot((float) angle).scale(26));
            int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z);
            if (!self.serverLevel().hasChunk(x >> 4, z >> 4)) continue;
            int y = self.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            double score = Math.min(12, y - self.getY()) * 3 - Math.sqrt(horizontalSqr(at)) * 0.5;
            if (score > bestScore) {
                bestScore = score;
                best = new Vec3(at.x, y, at.z);
            }
        }
        return best != null ? best : center.subtract(to.scale(26));
    }

    private double horizontalSqr(Vec3 p) {
        double dx = p.x - self.getX(), dz = p.z - self.getZ();
        return dx * dx + dz * dz;
    }

    // ── 舔包警戒 ─────────────────────────────────────────────────────────────

    /**
     * 打完仗搜墓碑：周圍 18 格沒有站著的敵人時，指定唯一一位舔包員（離墓碑近、裝備缺口大），其他人外圍警戒。
     * 搜超過上限或走不到就標記完成、解除警戒。回傳 true = 這 tick 已經決定我要做什麼。
     */
    boolean tickGuard() {
        long now = brain.now;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        List<AiPlayer> mates = standing();
        if (mates.isEmpty() || squad.lastCombat == 0 || now - squad.lastCombat > 900 || now - squad.lastCombat < 60) {
            squad.lootSite = null;
            return false;
        }
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (now - c.seenTick < 60 && !br.isDowned(c.id) && c.pos.distanceToSqr(self.position()) < 18 * 18) return false;
        }
        BlockPos site = squad.lootSite;
        if (site != null && (!Tombstones.positions(self.serverLevel()).contains(site)
            || mates.stream().noneMatch(m -> m.getUUID().equals(squad.looter)))) {
            squad.lootSite = site = null;
        }
        if (site == null) {
            for (BlockPos p : Tombstones.positions(self.serverLevel())) {
                if (p.distSqr(self.blockPosition()) > 24 * 24 || squad.looted.contains(p) || !brain.zoneAllows(Vec3.atCenterOf(p))) continue;
                double best = Double.MAX_VALUE, top = 0;
                for (AiPlayer m : mates) top = Math.max(top, m.fitness());
                for (AiPlayer m : mates) {
                    double score = Math.sqrt(p.distSqr(m.blockPosition())) - (top - m.fitness()); // 近、缺裝備的優先
                    if (score < best) {
                        best = score;
                        squad.looter = m.getUUID();
                        squad.lootDeadline = now + Math.max(60, (long) (Math.sqrt(p.distSqr(m.blockPosition())) * 8));
                    }
                }
                squad.lootSite = site = p;
                squad.lootArrived = false;
                squad.lootStart = now;
                break;
            }
        }
        if (site == null || site.distSqr(self.blockPosition()) > 40 * 40) return false;
        Vec3 center = Vec3.atBottomCenterOf(site);
        if (self.getUUID().equals(squad.looter)) {
            if (!squad.lootArrived && center.distanceToSqr(self.getEyePosition()) < 4.5 * 4.5) {
                squad.lootArrived = true;
                squad.lootDeadline = now + AiConfig.corpseLootTicks();
            }
            if (now > squad.lootDeadline || !brain.loot.assign(site) || !brain.loot.tick(false)) { // 搜完、超時或走不到
                finishSite(squad, site);
                return false;
            }
            brain.state = "[戰後: 執行舔包中]";
            return true;
        }
        if (now - squad.lootStart > 600) { // 舔包員被別的事絆住太久：解除警戒
            finishSite(squad, site);
            return false;
        }
        int index = Math.max(0, mates.indexOf(self));
        double angle = index * Math.PI * 2 / mates.size() + 0.5;
        Vec3 spot = center.add(Math.cos(angle) * 6, 0, Math.sin(angle) * 6);
        BlockPos stand = AiNavigator.standPos(self.serverLevel(), spot.x, spot.y, spot.z);
        if (stand != null) spot = Vec3.atBottomCenterOf(stand);
        brain.loot.interrupt();
        brain.state = "[戰後: 外圍警戒]";
        if (horizontalSqr(spot) > 4 && !brain.nav.failed()) {
            brain.walkTo(spot, 1.2);
            return true;
        }
        int gun = brain.combat.bestGunSlot(25);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
        brain.holdStill();
        brain.wantCrouch = true;
        Vec3 out = new Vec3(self.getX() - center.x, 0, self.getZ() - center.z);
        out = out.lengthSqr() < 0.01 ? new Vec3(Math.cos(angle), 0, Math.sin(angle)) : out.normalize();
        brain.lookAt(self.getEyePosition().add(out.scale(20)));
        return true;
    }

    private void finishSite(TeamBlackboard squad, BlockPos site) {
        squad.looted.add(site);
        squad.lootSite = null;
        brain.loot.skip(site);
    }
}
