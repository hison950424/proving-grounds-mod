package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 檔案: TeamTactics.java
 * 目的: 小隊層戰術（寫進 TeamBlackboard，個人仲裁器自己決定要不要照做；保命永遠優先）：
 *   優勢窗口（敵人倒地、打藥、換彈、人數優勢時全隊壓上）、固定角色分工、統一撤退集結點。
 *   只用感知、聽覺與小隊敵情表。
 */
final class TeamTactics {

    enum Role {
        FLANKER("突擊包抄"), SUPPRESSOR("火力壓制"), MEDIC_REARGUARD("救援後衛");
        final String label;
        Role(String label) { this.label = label; }
    }

    private TeamTactics() {}

    private static List<AiPlayer> standing(AiPlayer self) {
        List<AiPlayer> out = TeamBlackboard.mates(self);
        out.removeIf(m -> BattleRoyaleMode.get().isDowned(m.getUUID()));
        return out;
    }

    // ── 優勢窗口 ─────────────────────────────────────────────────────────────

    /** 每 10 tick：這位隊員有沒有看到或近距聽到敵人的破綻；有而且全隊血量夠就發布集體壓上。 */
    static void detectAdvantage(AiBrain brain) {
        long now = brain.now;
        AiPlayer self = brain.self;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        BattleRoyaleMode br = BattleRoyaleMode.get();
        List<AiPlayer> team = standing(self);
        if (team.size() < 2) return;
        double health = team.stream().mapToDouble(m -> m.getHealth() / m.getMaxHealth()).average().orElse(0);
        if (health < AiConfig.advantageHealth()) return;
        double range = AiConfig.advantageHearRange();
        Vec3 at = null;
        String why = null;
        for (AiSenses.Contact c : brain.senses.contacts.values()) { // 親眼看到倒地的敵人
            if (c.visible && br.isDowned(c.id) && c.pos.distanceToSqr(self.position()) < 45 * 45) {
                at = c.pos;
                why = "敵人倒地";
            }
        }
        if (at == null) {
            for (AiHearing.Heard h : brain.hearing.recent()) {
                if (now - h.tick() > 20 || h.pos().distanceToSqr(self.position()) > range * range) continue;
                String signal = h.kind() == AISoundEventBus.Kind.DOWNED ? "敵人倒地"
                    : h.kind() == AISoundEventBus.Kind.HEAL ? "敵人打藥" : h.kind() == AISoundEventBus.Kind.RELOAD ? "敵人換彈" : null;
                if (signal != null) {
                    at = h.pos();
                    why = signal;
                }
            }
        }
        if (at == null) { // 人數優勢：已知敵人比我方站著的少
            Vec3 first = null;
            int known = 0;
            for (SquadIntel.SharedIntelEntry e : squad.enemies.active(now, 0.5)) {
                if (!e.identified || e.lastKnownPos.distanceToSqr(self.position()) > 40 * 40) continue;
                known++;
                first = e.lastKnownPos;
            }
            if (known >= 1 && team.size() >= known + 2) {
                at = first;
                why = "人數優勢";
            }
        }
        if (at == null) return;
        squad.advantageUntil = now + AiConfig.advantageTicks();
        squad.advantageAt = at;
        squad.advantageWhy = why;
    }

    /** 離破綻位置太遠的隊員不用趕過來。 */
    private static final double RUSH_RANGE = 60;

    /** 現在有沒有生效中、而且自己趕得上的優勢窗口。 */
    static boolean advantage(AiBrain brain) {
        TeamBlackboard squad = TeamBlackboard.of(brain.self.getUUID());
        return brain.now < squad.advantageUntil && squad.advantageAt != null
            && squad.advantageAt.distanceToSqr(brain.self.position()) < RUSH_RANGE * RUSH_RANGE;
    }

    // ── 殘血集火 ─────────────────────────────────────────────────────────────

    /**
     * 每 5 tick 看自己親眼看到的敵人，血量低於 40%、或旁邊聽到他在補血／換彈，
     * 就在小隊黑板標成優先集火目標（4 秒）；25 格內看得到他的隊友會優先轉火。
     * （血量取自「親眼看到」的敵人；看不到的不讀。）
     */
    static void detectFocus(AiBrain brain) {
        long now = brain.now;
        AiPlayer self = brain.self;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        BattleRoyaleMode br = BattleRoyaleMode.get();
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.visible || c.shared || br.isDowned(c.id) || c.pos.distanceToSqr(self.position()) > 40 * 40) continue;
            net.minecraft.server.level.ServerPlayer p = self.server.getPlayerList().getPlayer(c.id);
            boolean weak = p != null && p.getHealth() < p.getMaxHealth() * 0.4f;
            if (!weak) {
                for (AiHearing.Heard h : brain.hearing.recent()) {
                    if (now - h.tick() > 20 || h.pos().distanceToSqr(c.pos) > 6 * 6) continue;
                    if (h.kind() == AISoundEventBus.Kind.HEAL || h.kind() == AISoundEventBus.Kind.RELOAD) weak = true;
                }
            }
            if (weak) squad.markFocus(c.id, now);
        }
    }

    // ── 角色分工 ─────────────────────────────────────────────────────────────

    /** 衝鋒槍、霰彈、沒裝瞄準鏡的步槍算近戰火力。 */
    private static boolean shortWeapon(AiPlayer p) {
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = p.getInventory().getItem(slot);
            if (!AiItems.isGun(gun)) continue;
            String type = AiItems.gunType(gun);
            if (type.equals("smg") || type.equals("shotgun") || (type.equals("rifle") && !AiItems.scoped(gun))) return true;
        }
        return false;
    }

    /** 交戰中分配角色，鎖定一段時間避免一直互換。 */
    static void assignRoles(AiBrain brain) {
        long now = brain.now;
        TeamBlackboard squad = TeamBlackboard.of(brain.self.getUUID());
        List<AiPlayer> team = standing(brain.self);
        if (now < squad.rolesUntil && team.stream().allMatch(m -> squad.roles.containsKey(m.getUUID()))) return;
        squad.rolesUntil = now + AiConfig.roleTicks();
        squad.roles.clear();
        if (team.size() < 2) return;
        // 後衛：帶最多煙的人（一樣多就血量較低的）
        AiPlayer medic = team.stream().max(Comparator.comparingDouble((AiPlayer m) ->
            (AiItems.findThrowable(m, AiItems.SMOKE) >= 0 ? 10 : 0) - m.getHealth() / m.getMaxHealth())).orElse(null);
        List<AiPlayer> rest = new ArrayList<>(team);
        if (team.size() >= 3 && medic != null) {
            squad.roles.put(medic.getUUID(), Role.MEDIC_REARGUARD);
            rest.remove(medic);
        }
        rest.sort(Comparator.comparingDouble((AiPlayer m) -> -(m.getHealth() / m.getMaxHealth()) - (shortWeapon(m) ? 1 : 0)));
        int flankers = Math.min(2, rest.size() / 2);
        for (int i = 0; i < rest.size(); i++) {
            squad.roles.put(rest.get(i).getUUID(), i < flankers ? Role.FLANKER : Role.SUPPRESSOR);
        }
    }

    @Nullable
    static Role role(AiPlayer p) { return TeamBlackboard.of(p.getUUID()).roles.get(p.getUUID()); }

    // ── 統一撤退集結點 ───────────────────────────────────────────────────────

    /** 兩人以上在撤退或全隊血量偏低時，算一個背離敵情、偏向安全區內側的集結掩體。 */
    static void planRetreat(AiBrain brain) {
        long now = brain.now;
        AiPlayer self = brain.self;
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (now < squad.retreatPlanned + 60) return;
        List<AiPlayer> team = standing(self);
        if (team.size() < 2) return;
        long retreating = team.stream().filter(AiPlayer::retreating).count();
        double health = team.stream().mapToDouble(m -> m.getHealth() / m.getMaxHealth()).average().orElse(1);
        if (retreating < 2 && health >= AiConfig.retreatRatio()) return;
        squad.retreatPlanned = now;
        Vec3 center = Vec3.ZERO;
        for (AiPlayer m : team) center = center.add(m.position());
        center = center.scale(1.0 / team.size());
        Vec3 away = Vec3.ZERO;
        Vec3 worst = null;
        double worstConfidence = 0;
        for (SquadIntel.SharedIntelEntry e : squad.enemies.active(now, AiConfig.intelMinConfidence())) {
            Vec3 d = center.subtract(e.lastKnownPos).multiply(1, 0, 1);
            if (d.lengthSqr() > 0.01 && d.lengthSqr() < 80 * 80) away = away.add(d.normalize().scale(e.confidence(now)));
            if (e.confidence(now) > worstConfidence) {
                worstConfidence = e.confidence(now);
                worst = e.lastKnownPos;
            }
        }
        if (worst == null) return;
        Circle circle = BattleRoyaleMode.get().circle();
        if (circle != null) {
            Vec3 zone = new Vec3(circle.nextX() - center.x, 0, circle.nextZ() - center.z);
            if (zone.lengthSqr() > 1) away = away.add(zone.normalize().scale(0.5));
        }
        if (away.lengthSqr() < 0.01) return;
        away = away.normalize();
        Vec3 chosen = null;
        search:
        for (int dist : new int[] { 20, 16, 26 }) {
            for (double turn : new double[] { 0, 0.4, -0.4, 0.8, -0.8 }) {
                Vec3 q = center.add(away.yRot((float) turn).scale(dist));
                BlockPos p = AiNavigator.standPos(self.serverLevel(), q.x, center.y, q.z);
                if (p == null) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (!brain.zoneSafe(at)) continue;
                if (chosen == null) chosen = at; // 沒有掩體時至少有個方向
                if (AiCover.has(self.serverLevel(), at, worst.add(0, 1.6, 0), 2.0, AiCover.CoverTier.TIER_1_CROUCH)
                    && AiCover.fanBlocked(self.serverLevel(), self, at, worst.add(0, 1.6, 0), AiConfig.coverCrouchHeight())) {
                    chosen = at;
                    break search;
                }
            }
        }
        if (chosen == null) return;
        squad.retreatAnchorPos = chosen;
        squad.retreatUntil = now + 120;
        assignSlots(brain, squad, team, chosen, away, worst.add(0, 1.6, 0));
    }

    /** 集結點左右與後排排開站位：每人一格、彼此至少 1.5 格；有掩體的位置優先。 */
    private static void assignSlots(AiBrain brain, TeamBlackboard squad, List<AiPlayer> team, Vec3 anchor, Vec3 away, Vec3 threatEye) {
        AiPlayer self = brain.self;
        squad.retreatSlots.clear();
        Vec3 side = new Vec3(-away.z, 0, away.x);
        List<Vec3> covered = new ArrayList<>(), open = new ArrayList<>();
        for (int row = 0; row <= 2; row++) { // 往遠離敵人的方向分排
            for (int k : new int[] { 0, 1, -1, 2, -2, 3, -3 }) {
                Vec3 q = anchor.add(side.scale(k * 1.75)).add(away.scale(row * 1.75));
                BlockPos p = AiNavigator.standPos(self.serverLevel(), q.x, anchor.y, q.z);
                if (p == null || Math.abs(p.getY() - anchor.y) > 1.5) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (!brain.zoneSafe(at)) continue;
                boolean hidden = AiCover.has(self.serverLevel(), at, threatEye, 2.0, AiCover.CoverTier.TIER_1_CROUCH);
                (hidden ? covered : open).add(at);
            }
        }
        covered.addAll(open);
        List<Vec3> taken = new ArrayList<>();
        for (AiPlayer m : team) { // 固定順序分配，每個人挑還沒被佔、離自己最近的有利位置
            Vec3 best = null;
            double bestScore = Double.MAX_VALUE;
            for (int i = 0; i < covered.size(); i++) {
                Vec3 at = covered.get(i);
                if (taken.stream().anyMatch(t -> t.distanceToSqr(at) < 1.5 * 1.5)) continue;
                double score = i * 2 + m.position().distanceTo(at); // 排在前面的（有掩體、靠集結點）優先
                if (score < bestScore) {
                    bestScore = score;
                    best = at;
                }
            }
            if (best == null) continue;
            taken.add(best);
            squad.retreatSlots.put(m.getUUID(), best);
        }
    }
}
