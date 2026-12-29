package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.BRMapPresets;
import com.provinggrounds.data.CastleGorge;
import com.provinggrounds.data.CastleRoutes;
import com.provinggrounds.data.CastleWorks;
import com.provinggrounds.modes.br.CastleMechanisms;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiGateKeeper.java
 * 目的: 山吹城（機關城）主動關橋、關城門擋住追兵（第 30 批）。只在「已知的敵人在另一側、而且他過來最短的路就是這座機關」時才關；
 *   隊友（含真人）還在另一側或站在機關上就不關，毒圈要過去的方向也不關。敵人位置只用自己看到、聽到與隊友通報的情報。
 *   由 AiArbitrator 的撤退狀態與 AiBrain 的戰略目標呼叫。
 */
final class AiGateKeeper {

    private static final double CALM_WALK = 18, RETREAT_WALK = 12, ENEMY_RANGE = 70;

    private final AiBrain brain;
    private final AiPlayer self;
    private int gate = -1;
    @Nullable private BlockPos console;
    private long nextCheck, giveUpAt, nextUse;

    AiGateKeeper(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 純規則：想不想把敵人擋在外面。弱的不會用；中的只有自己狀況差才關；強與惡夢在人數劣勢時也關。 */
    static boolean wants(int tier, double hpRatio, boolean armed, int enemies, int allies) {
        if (tier <= 0 || enemies <= 0) return false;
        if (!armed || hpRatio < 0.6) return true;
        return tier >= 2 && enemies > allies;
    }

    /** 純規則：來不來得及。敵人到我這一側的距離要比我到機關台遠；橋要先警告再收，留更多時間。 */
    static boolean inTime(double mine, double enemy, boolean bridge) { return enemy > mine + (bridge ? 22 : 8); }

    /** 回傳 true = 這 tick 正走去機關台或正在操作。 */
    boolean tick(boolean retreating) {
        long now = brain.now;
        BRMapPresets.Preset p = CastleMechanisms.preset();
        if (p == null || now < nextUse || self.level() != self.getServer().overworld()) return false;
        if (now >= nextCheck) { // 每 0.5 秒重新確認整套條件（敵人過來了、隊友跑過去了就停手）
            nextCheck = now + 10;
            int old = gate;
            gate = pick(p, retreating ? RETREAT_WALK : CALM_WALK);
            if (gate != old) giveUpAt = now + 120;
        }
        if (gate < 0 || console == null) return false;
        if (now > giveUpAt || !CastleMechanisms.canClose(gate)) {
            gate = -1;
            nextUse = now + 100;
            return false;
        }
        Vec3 c = Vec3.atBottomCenterOf(console);
        if (self.position().distanceToSqr(c) > 3.0 * 3.0) {
            brain.walkTo(c, 1.6);
            return true;
        }
        brain.nav.stop();
        brain.holdStill();
        brain.lookAt(c.add(0, 0.6, 0));
        if (brain.angleTo(c.add(0, 0.6, 0)) > 25) return true;
        self.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        nextUse = now + (CastleMechanisms.use(self, console) ? 600 : 100);
        gate = -1;
        return true;
    }

    private int pick(BRMapPresets.Preset p, double walk) {
        int cx = CastleMechanisms.centerX(), cz = CastleMechanisms.centerZ();
        if (!brain.zoneAllows(self.position()) || brain.zonePressure()) return -1;
        List<Vec3> enemies = enemies();
        if (enemies.isEmpty()) return -1;
        AiSenses.Contact t = brain.target();
        if (t != null && t.visible && t.pos.distanceToSqr(self.position()) < 20 * 20) return -1; // 就在眼前：先打
        int allies = 0;
        List<Vec3> mates = new ArrayList<>();
        for (ServerPlayer m : self.server.getPlayerList().getPlayers()) {
            if (m != self && !TeamManager.get().isSameTeam(m.getUUID(), self.getUUID())) continue;
            if (!AiMatch.isAliveParticipant(m.getUUID()) || m.level() != self.level()) continue;
            if (!AiMatch.isDowned(m.getUUID())) allies++;
            if (m != self) mates.add(m.position());
        }
        if (!wants(AiDifficultyResolver.getEffectiveTier(self).ordinal(), self.getHealth() / self.getMaxHealth(), !brain.unarmed(),
            enemies.size(), allies)) return -1;
        double mx = self.getX() - 0.5 - cx, mz = self.getZ() - 0.5 - cz;
        int home = CastleGorge.region(p, mx, mz);
        for (Vec3 m : mates) { // 隊友在別的區塊（或在橋上）：不關
            if (m.distanceToSqr(self.position()) < 150 * 150 && CastleGorge.region(p, m.x - 0.5 - cx, m.z - 0.5 - cz) != home) return -1;
        }
        int best = -1;
        double bestDist = walk;
        for (CastleRoutes.Passage q : CastleRoutes.passages(p)) {
            int id = q.mechanism();
            if (id == CastleRoutes.FORD || !CastleMechanisms.canClose(id)) continue;
            BlockPos at = CastleMechanisms.console(id, self.position());
            if (at == null || CastleGorge.region(p, at.getX() - cx, at.getZ() - cz) != home) continue;
            double mine = Vec3.atBottomCenterOf(at).distanceTo(self.position());
            if (mine > bestDist) continue;
            boolean cuts = false, late = false;
            for (Vec3 e : enemies) {
                double ex = e.x - 0.5 - cx, ez = e.z - 0.5 - cz;
                if (CastleRoutes.cuts(p, id, mx, mz, ex, e.y, ez, CastleMechanisms::routeCost)) cuts = true;
                if (!inTime(mine, Vec3.atBottomCenterOf(at).distanceTo(e), id < CastleWorks.TRAIL)) late = true;
                if (CastleGorge.region(p, ex, ez) == home) late = true; // 已經有敵人在我這一側：關了反而把自己鎖在一起
            }
            if (!cuts || late) continue;
            best = id;
            bestDist = mine;
            console = at;
        }
        return best;
    }

    /** 已知的敵人大概位置：10 秒內看到或隊友通報的，加上 8 秒內聽到的腳步與槍聲（離已知敵人 12 格內的聲音算同一人）。 */
    private List<Vec3> enemies() {
        List<Vec3> out = new ArrayList<>();
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (c.rough || brain.now - c.seenTick > 200 || AiMatch.isDowned(c.id) || brain.senses.mate(c.id)) continue;
            if (c.pos.distanceToSqr(self.position()) < ENEMY_RANGE * ENEMY_RANGE) out.add(c.pos);
        }
        for (AiHearing.Heard h : brain.hearing.recent()) {
            AISoundEventBus.Kind k = h.kind();
            if (brain.now - h.tick() > 160 || (k != AISoundEventBus.Kind.WALK && k != AISoundEventBus.Kind.SPRINT && k != AISoundEventBus.Kind.GUNFIRE)) continue;
            if (h.pos().distanceToSqr(self.position()) > ENEMY_RANGE * ENEMY_RANGE) continue;
            if (out.stream().noneMatch(o -> o.distanceToSqr(h.pos()) < 12 * 12)) out.add(h.pos());
        }
        return out;
    }
}
