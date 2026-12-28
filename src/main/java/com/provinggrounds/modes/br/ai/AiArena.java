package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.arena.ArenaMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AiArena.java
 * 目的: 團隊模式（團隊死鬥、佔點）裡 AI 沒有目標時要做的事：
 *       佔點＝往開放的據點走、站進據點守住（有敵人就交給戰鬥層）；
 *       團隊死鬥＝在己方與敵方重生區之間挑巡戰點，走到再換，避開會被防蹲點處罰的敵方重生區。
 *       只問 {@link AiMatch}，不讀敵人座標；移動一律走 AiBrain.travelFlat（有進度看門狗與黑名單）。
 * 執行者：伺服器（AiBrain 的目標清單呼叫，只在團隊模式）。
 */
final class AiArena {

    private final AiBrain brain;
    private final AiPlayer self;

    @Nullable private Vec3 roam;
    private long roamUntil;
    @Nullable private Vec3 hold;
    private long holdUntil;

    AiArena(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 佔點：去據點、守在據點裡。回傳 true＝這 tick 在做這件事。 */
    boolean tickObjective() {
        ArenaMode mode = AiMatch.arenaMode();
        if (mode == null) return false;
        int team = mode.sideOf(self.getUUID());
        List<ArenaMode.AiPoint> pts = mode.aiPoints(team);
        if (pts.isEmpty()) return false;
        // 同隊的 AI 依編號分散到不同據點（兩個點開著時不全擠在同一個）；自己這邊已佔住的優先守
        ArenaMode.AiPoint pick = pts.get(0);
        int best = Integer.MIN_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            ArenaMode.AiPoint p = pts.get(i);
            int score = (p.ownSide() ? 2 : 0) + (Math.floorMod(self.getUUID().hashCode() + i, pts.size()) == 0 ? 3 : 0);
            if (score > best) { best = score; pick = p; }
        }
        Vec3 c = pick.center();
        double flat = Math.hypot(c.x - self.getX(), c.z - self.getZ());
        if (flat > Math.max(1.5, pick.radius() - 1) || Math.abs(c.y - self.getY()) > 3) {
            hold = null;
            brain.state = "前往據點 " + pick.name();
            brain.travel(c, Math.max(1.5, pick.radius() - 1));
            return true;
        }
        // 已在據點裡：在據點範圍內挑一個點站著，守一陣子再換位置（不站樁、也不離開據點）
        if (hold == null || brain.now > holdUntil) {
            double r = Math.max(1, pick.radius() - 1);
            double a = self.getRandom().nextDouble() * Math.PI * 2;
            double d = self.getRandom().nextDouble() * r;
            Vec3 want = new Vec3(c.x + Math.cos(a) * d, c.y, c.z + Math.sin(a) * d);
            BlockPos ground = AiNavigator.standPos(self.serverLevel(), want.x, c.y, want.z);
            hold = ground == null ? c : Vec3.atBottomCenterOf(ground);
            holdUntil = brain.now + 60 + self.getRandom().nextInt(80);
        }
        brain.state = "守據點 " + pick.name();
        if (hold.distanceToSqr(self.position()) > 2.25) {
            brain.travelFlat(hold, 1.2);
        } else {
            brain.holdStill();
        }
        return true;
    }

    /** 團隊死鬥：往場中央、敵方一側巡戰。回傳 true＝這 tick 在走路。 */
    boolean tickRoam() {
        ArenaMode mode = AiMatch.arenaMode();
        if (mode == null) return false;
        int team = mode.sideOf(self.getUUID());
        if (team == 0) return false;
        if (roam != null && (brain.now > roamUntil || brain.nav.failed()
            || roam.distanceToSqr(self.position()) < 16)) roam = null;
        if (roam == null) {
            roam = pickRoam(mode, team);
            roamUntil = brain.now + 500;
            if (roam == null) return false;
        }
        brain.state = "巡戰";
        brain.travelFlat(roam, 3);
        return true;
    }

    @Nullable
    private Vec3 pickRoam(ArenaMode mode, int team) {
        List<Vec3> mine = mode.teamSpawns(team);
        List<Vec3> theirs = mode.teamSpawns(team == ArenaMode.RED ? ArenaMode.BLUE : ArenaMode.RED);
        if (mine.isEmpty() || theirs.isEmpty()) return null;
        var rnd = self.getRandom();
        for (int tries = 0; tries < 6; tries++) {
            Vec3 a = mine.get(rnd.nextInt(mine.size()));
            Vec3 b = theirs.get(rnd.nextInt(theirs.size()));
            double t = 0.25 + rnd.nextDouble() * 0.6; // 己方出口到敵方門口之間
            Vec3 p = a.add(b.subtract(a).scale(t));
            p = p.add((rnd.nextDouble() * 2 - 1) * 14, 0, (rnd.nextDouble() * 2 - 1) * 14);
            BlockPos ground = AiNavigator.standPos(self.serverLevel(), p.x, p.y, p.z);
            if (ground == null) continue;
            Vec3 at = Vec3.atBottomCenterOf(ground);
            if (mode.punishesCamp(team, at) || brain.board.banned(ground, brain.now)) continue;
            return at;
        }
        return null;
    }

    void reset() {
        roam = null;
        hold = null;
    }
}
