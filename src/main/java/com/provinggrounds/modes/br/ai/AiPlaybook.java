package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: AiPlaybook.java
 * 目的: 小隊進攻戰術。敵人躲起來超過 3 秒、距離 14～60 格、至少兩人站著時，指揮官依地形與投擲物挑一種：
 *   雙線夾擊（一半正面牽制、一半繞側翼）、投擲物破點（丟完同步衝）、煙幕推進、假攻誘敵（打幾秒後撤退埋伏）。
 */
final class AiPlaybook {

    enum Play {
        PINCER("雙線夾擊"), BREACH("投擲物破點"), SMOKE("煙幕推進"), FEINT("假攻誘敵");
        final String label;
        Play(String label) { this.label = label; }
    }

    private static final int DURATION = 400, COOLDOWN = 600;

    private final AiBrain brain;
    private final AiPlayer self;

    AiPlaybook(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private List<AiPlayer> standing() {
        List<AiPlayer> out = TeamBlackboard.mates(self);
        out.removeIf(m -> BattleRoyaleMode.get().isDowned(m.getUUID()));
        return out;
    }

    boolean tick(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (!AiConfig.playbook()) return false;
        List<AiPlayer> mates = standing();
        if (squad.play != null && (now > squad.playUntil || mates.size() < 2)) end(squad);
        if (squad.play == null) {
            if (now < squad.nextPlay || !self.getUUID().equals(squad.leader) || mates.size() < 2 || target == null || target.visible
                || target.rough || now - target.seenTick < 60 || now - target.seenTick > 200
                || self.getHealth() < self.getMaxHealth() * 0.6f) return false;
            double dist = target.pos.distanceTo(self.position());
            if (dist < 14 || dist > 60) return false;
            choose(squad, mates, target.pos);
        }
        Vec3 goal = squad.playTarget;
        if (goal == null) return false;
        // 貼身交火交給一般戰鬥
        if (target != null && target.visible && target.pos.distanceToSqr(self.position()) < 12 * 12) {
            end(squad);
            return false;
        }
        if (target != null && target.visible) return false; // 看得到就先打
        int index = Math.max(0, mates.indexOf(self));
        long age = now - squad.playStart;
        double dist = goal.distanceTo(self.position());
        int gun = brain.combat.bestGunSlot(dist);
        if (gun < 0) return false;
        if (!brain.combat.throwing()) brain.select(gun, AiBrain.Prio.COMBAT);
        brain.state = "[進攻戰術: " + squad.play.label + "]";
        Vec3 aim = goal.add(0, 1.4, 0);
        switch (squad.play) {
            case PINCER -> {
                int per = AiConfig.groupSize();
                boolean big = mates.size() > AiConfig.bigSquad();
                if (big && index >= per * 3) { // 大編制：多的人留二線架槍，不擠同一條路
                    if (dist > 40) brain.walkTo(goal, 36);
                    else hold(aim);
                } else if (index < (big ? per : Math.max(1, mates.size() / 2))) { // 牽制組：壓到 28 格內架著打
                    if (dist > 28) brain.walkTo(goal, 26);
                    else if (age % 30 < 10) brain.combat.fireAtPoint(aim);
                    else hold(aim);
                } else { // 包抄組：先到側翼，再切進去
                    Vec3 dir = goal.subtract(squad.playFrom).multiply(1, 0, 1).normalize();
                    double side = big ? (index / per == 1 ? 30 : -30) : index % 2 == 0 ? 30 : -30;
                    if (big) side += (index % per - 1.5) * 3; // 同一路也左右錯開
                    Vec3 flank = brain.zoneClamp(goal.add(-dir.z * side, 0, dir.x * side));
                    if (age < 160 && flank.distanceToSqr(self.position()) > 8 * 8) brain.travelFlat(flank, 5);
                    else push(goal);
                }
            }
            case BREACH -> {
                if (squad.playGo > 0) {
                    if (now >= squad.playGo) push(goal);
                    else hold(aim);
                } else if (brain.combat.startThrow(AiItems.EXPLOSIVES, goal) || brain.combat.startThrow(AiItems.FLASH, goal)
                    || brain.combat.startThrow(AiItems.FIRE, goal)) {
                    squad.playGo = now + 70; // 出手到生效約 2 秒，之後一起衝
                } else if (dist < 14) { // 等投擲的人，保持安全距離
                    Vec3 away = self.position().subtract(goal).multiply(1, 0, 1).normalize();
                    brain.walkTo(brain.zoneClamp(self.position().add(away.scale(6))), 2);
                } else if (dist > 26) {
                    brain.walkTo(goal, 22);
                } else {
                    hold(aim);
                    if (age > 120) squad.playGo = now; // 丟不出來就直接上
                }
            }
            case SMOKE -> {
                if (squad.playGo > 0) {
                    if (now >= squad.playGo) push(goal);
                    else hold(aim);
                } else if (brain.combat.startThrow(AiItems.SMOKE, self.position().lerp(goal, 0.55))) {
                    squad.playGo = now + 50;
                } else {
                    hold(aim);
                    if (age > 100) squad.playGo = now;
                }
            }
            case FEINT -> {
                if (age < 60) {
                    if (dist > 36) brain.walkTo(goal, 32);
                    else if (age % 20 < 10) brain.combat.fireAtPoint(aim);
                    else hold(aim);
                } else {
                    Vec3 back = goal.subtract(squad.playFrom).multiply(1, 0, 1).normalize().scale(-24);
                    Vec3 ambush = brain.zoneClamp(goal.add(back).add((index - 1) * 3, 0, (index % 2) * 3));
                    if (ambush.distanceToSqr(self.position()) > 5 * 5 && age < 200) brain.travelFlat(ambush, 3);
                    else hold(aim);
                }
            }
        }
        return true;
    }

    private void hold(Vec3 aim) {
        brain.move = Vec3.ZERO;
        brain.holdStill();
        brain.lookAt(aim);
    }

    private void push(Vec3 goal) {
        if (brain.walkTo(goal, 3) || brain.nav.failed()) end(TeamBlackboard.of(self.getUUID()));
    }

    private void choose(TeamBlackboard squad, List<AiPlayer> mates, Vec3 enemy) {
        boolean smoke = false, ordnance = false;
        for (AiPlayer m : mates) {
            if (AiItems.findThrowable(m, AiItems.SMOKE) >= 0) smoke = true;
            if (AiItems.findThrowable(m, AiItems.EXPLOSIVES) >= 0 || AiItems.findThrowable(m, AiItems.FLASH) >= 0
                || AiItems.findThrowable(m, AiItems.FIRE) >= 0) ordnance = true;
        }
        boolean indoor = !self.serverLevel().canSeeSky(BlockPos.containing(enemy).above());
        boolean open = self.serverLevel().canSeeSky(BlockPos.containing(self.position().lerp(enemy, 0.5)).above(2));
        Play pick;
        if (smoke && open && (indoor || enemy.y > self.getY() + 3)) pick = Play.SMOKE;
        else if (indoor && ordnance) pick = Play.BREACH;
        else if (indoor && self.getRandom().nextBoolean()) pick = Play.FEINT;
        else pick = Play.PINCER;
        squad.play = pick;
        squad.playTarget = enemy;
        squad.playFrom = self.position();
        squad.playStart = brain.now;
        squad.playUntil = brain.now + DURATION;
        squad.playGo = 0;
    }

    private void end(TeamBlackboard squad) {
        squad.play = null;
        squad.playTarget = null;
        squad.nextPlay = brain.now + COOLDOWN;
    }
}
