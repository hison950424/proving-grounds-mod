package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.SpecialType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;

/**
 * 檔案: AiRescue.java
 * 目的: 倒地救援（清點確認後才扶）。
 *   倒地瞬間報點給小隊；倒地者在 8 格內找背對攻擊方向、靠近隊友的掩體爬過去。
 *   隊友三階段：① 轉向攻擊方向搜索清點（看到威脅就交給戰鬥）② 倒地處暴露時丟煙／雪牆或繞側翼壓制
 *   ③ 附近沒敵人、攻擊方向被牆或煙擋住、2.5 秒沒再中彈，指派的一人才靠過去扶，其他人架槍盯著攻擊方向。
 */
public final class AiRescue {

    /** 安全：倒地處這個距離內不能有敵人。 */
    private static final double CLEAR = 20;
    /** 安全：多久沒再中彈（2.5 秒）。 */
    private static final int QUIET = 50;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Vec3 crawlTo;
    private long nextCrawlSearch;

    AiRescue(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 隊員被擊倒（BattleRoyaleMode 呼叫）：寫報點。 */
    public static void onDowned(ServerPlayer victim, DamageSource source) {
        if (AiManager.all().isEmpty()) return;
        long now = victim.server.getTickCount();
        Entity attacker = source.getEntity() == victim ? null : source.getEntity();
        Vec3 from = attacker != null ? attacker.position() : source.getSourcePosition();
        Vec3 at = victim.position();
        if (from == null) from = at;
        if (attacker instanceof ServerPlayer shooter && shooter.distanceTo(victim) > AiSuppression.CONFUSE_RANGE
            && com.provinggrounds.compat.GunCompat.isSilenced(shooter.getMainHandItem())) {
            double a = victim.getRandom().nextDouble() * Math.PI * 2;
            from = at.add(Math.cos(a) * 20, 0, Math.sin(a) * 20);
            attacker = null;
        }
        Vec3 dir = new Vec3(from.x - at.x, 0, from.z - at.z);
        dir = dir.lengthSqr() < 0.01 ? new Vec3(0, 0, 1) : dir.normalize();
        long bleed;
        try {
            bleed = (long) (PGConfig.SERVER.brDownedHealth.get() / PGConfig.SERVER.brBleedPerSecond.get() * 20);
        } catch (IllegalStateException e) {
            bleed = 2000;
        }
        TeamBlackboard.of(victim.getUUID()).downed.put(victim.getUUID(), new DownedAlertInfo(victim.getUUID(), at, now + bleed, dir,
            attacker instanceof ServerPlayer p ? p.getUUID() : null, from, now));
    }

    /** 自己中彈：倒在附近的隊友那裡還不安全。 */
    void noteHit() {
        for (DownedAlertInfo info : TeamBlackboard.of(self.getUUID()).downed.values()) {
            if (info.pos.distanceToSqr(self.position()) < 6 * 6) info.lastDanger = self.server.getTickCount();
        }
    }

    // ── 倒地的人 ─────────────────────────────────────────────────────────────

    @Nullable
    DownedAlertInfo own() { return TeamBlackboard.of(self.getUUID()).downed.get(self.getUUID()); }

    /** 倒地爬向完全遮住身體的掩體。回傳 false = 沒有報點，交給原本的躲藏方式。 */
    boolean tickDownedCrawl() {
        DownedAlertInfo info = own();
        if (info == null) return false;
        info.pos = self.position();
        List<Vec3> threats = new java.util.ArrayList<>();
        threats.add(info.attackerPos.add(0, 1.6, 0));
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (brain.now - c.seenTick < 100 && !c.rough && !BattleRoyaleMode.get().isDowned(c.id)) threats.add(c.pos.add(0, 1.6, 0));
        }
        boolean here = occluded(threats, self.position());
        boolean arrived = crawlTo == null || crawlTo.distanceToSqr(self.position()) <= 0.8 * 0.8;
        if (here && arrived) { // 整個身體都在掩體後：停下，面向出口戒備
            crawlTo = null;
            brain.nav.stop();
            brain.lookAt(info.attackerPos.add(0, 0.6, 0));
            brain.state = "[倒地: 已完全隱蔽]";
            return true;
        }
        if (crawlTo != null && !occluded(threats, crawlTo)) { // 被繞側翼：這個點不安全了
            crawlTo = null;
            nextCrawlSearch = 0;
        }
        if (crawlTo == null && brain.now >= nextCrawlSearch) {
            nextCrawlSearch = brain.now + 20;
            double best = Double.MAX_VALUE;
            List<AiPlayer> mates = TeamBlackboard.mates(self);
            for (double r : new double[] { 1.5, 3, 4.5, 6, 8, 10 }) {
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.PI / 6;
                    BlockPos p = AiNavigator.standPos(self.serverLevel(), self.getX() + Math.cos(a) * r, self.getY(), self.getZ() + Math.sin(a) * r);
                    if (p == null || Math.abs(p.getY() - self.getY()) > 1.5) continue;
                    Vec3 at = Vec3.atBottomCenterOf(p);
                    if (!brain.zoneSafe(at) || !occluded(threats, at)) continue;
                    // 再往掩體內側退一格多，避免露頭露腳
                    Vec3 away = at.subtract(info.attackerPos).multiply(1, 0, 1).normalize();
                    BlockPos in = AiNavigator.standPos(self.serverLevel(), at.x + away.x * 1.2, at.y, at.z + away.z * 1.2);
                    if (in != null && Math.abs(in.getY() - p.getY()) <= 1 && occluded(threats, Vec3.atBottomCenterOf(in))) {
                        at = Vec3.atBottomCenterOf(in);
                    }
                    double score = r + Math.max(0, at.subtract(self.position()).normalize().dot(info.dir)) * 8; // 不朝敵人爬
                    for (AiPlayer m : mates) {
                        if (m != self && !BattleRoyaleMode.get().isDowned(m.getUUID())) score += Math.min(30, m.position().distanceTo(at)) * 0.2;
                    }
                    if (score < best) {
                        best = score;
                        crawlTo = at;
                    }
                }
            }
        }
        if (crawlTo != null) {
            brain.walkTo(crawlTo, 0.5);
            brain.sprint = false;
        }
        brain.state = "[倒地: 尋找完全遮蔽掩體]";
        return true;
    }

    /** 趴在這裡時，每個威脅位置到身體各處的視線都被方塊擋住。 */
    private boolean occluded(List<Vec3> threats, Vec3 at) {
        for (Vec3 eye : threats) {
            for (double[] o : new double[][] { { 0, 0.15 }, { 0, 0.55 }, { 0.35, 0.35 }, { -0.35, 0.35 } }) {
                Vec3 side = new Vec3(-(at.z - eye.z), 0, at.x - eye.x).normalize().scale(o[0]);
                if (brain.senses.canSee(eye, at.add(side).add(0, o[1], 0))) return false;
            }
        }
        return true;
    }

    // ── 站著的隊友 ───────────────────────────────────────────────────────────

    /** 處理倒地隊友。回傳 false = 讓出給戰鬥或其他行為。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        squad.downed.values().removeIf(d -> {
            if (br.isAliveParticipant(d.victim) && br.isDowned(d.victim)) return false;
            if (!br.isAliveParticipant(d.victim)) {
                AiMatchStatsTracker.giveUp(self.getUUID(), d.victim, AiMatchStatsTracker.GiveUp.VICTIM_DEAD, brain.now);
            }
            return true;
        });
        DownedAlertInfo info = null;
        for (DownedAlertInfo d : squad.downed.values()) {
            if (!d.victim.equals(self.getUUID())
                && (info == null || d.pos.distanceToSqr(self.position()) < info.pos.distanceToSqr(self.position()))) info = d;
        }
        if (info == null) return false;
        ServerPlayer mate = self.server.getPlayerList().getPlayer(info.victim);
        if (mate == null || mate.distanceTo(self) > 64) return false;
        long now = brain.now;
        info.pos = mate.position();
        // 報點的兇手情報分享給自己（15 秒內）
        AiSenses.Contact killer = info.attacker == null ? null : brain.senses.contacts.get(info.attacker);
        if (info.attacker != null && now - info.tick < 300 && killer == null && br.isAliveParticipant(info.attacker)) {
            brain.senses.report(info.attacker, info.attackerPos, info.tick);
        }
        if (killer != null && killer.visible) info.attackerPos = killer.pos;
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.EXPLOSION && h.pos().distanceToSqr(info.pos) < 10 * 10) {
                info.lastDanger = Math.max(info.lastDanger, h.tick());
            }
        }
        // 指派離得最近的站著隊友
        AiPlayer nearest = null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (!br.isDowned(m.getUUID()) && (nearest == null || m.distanceToSqr(mate) < nearest.distanceToSqr(mate))) nearest = m;
        }
        info.rescuer = nearest == null ? null : nearest.getUUID();
        boolean rescuer = self.getUUID().equals(info.rescuer);

        boolean attackerGone = info.attacker == null || !br.isAliveParticipant(info.attacker) || br.isDowned(info.attacker);
        boolean enemyNear = false;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.rough && now - c.seenTick < 100 && c.pos.distanceToSqr(info.pos) < CLEAR * CLEAR) enemyNear = true;
        }
        // 看得到敵人而且他威脅到倒地處（或他就是兇手）：先打
        if (target != null && target.visible && (target.id.equals(info.attacker) || target.pos.distanceToSqr(info.pos) < CLEAR * CLEAR
            || target.pos.distanceToSqr(self.position()) < CLEAR * CLEAR)) {
            if (rescuer) AiMatchStatsTracker.giveUp(self.getUUID(), info.victim, AiMatchStatsTracker.GiveUp.CLOSE_THREAT, now);
            return false;
        }

        Vec3 threatEye = info.attackerPos.add(0, 1.6, 0);
        Long smoked = squad.rescueSmoke.get(info.victim);
        boolean screened = attackerGone || !brain.senses.canSee(threatEye, info.pos.add(0, 0.5, 0))
            || (smoked != null && now - smoked >= 22 && now - smoked < 300);
        boolean quiet = now - info.lastDanger >= QUIET;
        if (!AiConfig.safeReviveEnabled()) { // 分析儀關掉「扶人前清點」：直接去扶
            enemyNear = false;
            screened = quiet = true;
        }
        int gun = brain.combat.bestGunSlot(24);

        // 第二階段：暴露中就建立掩護
        if (!screened && (smoked == null || now - smoked > 300)) {
            // 煙丟在倒地隊友身邊朝敵方 1.2 格；攻擊來源不明就丟腳下。要先靠到 6 格內才低拋
            Vec3 near = info.attacker == null ? info.pos : info.pos.add(info.dir.scale(1.2));
            boolean canSmoke = rescuer && AiItems.findThrowable(self, AiItems.SMOKE) >= 0;
            if (canSmoke && self.position().distanceToSqr(info.pos) > 6 * 6) {
                brain.travel(info.pos.add(info.dir.scale(-4)), 1.5);
                brain.state = "[救援前清點搜索] 靠近丟煙";
                return true;
            }
            if (self.position().distanceToSqr(info.pos) <= 28 * 28) {
                boolean placed = brain.support.useSpecialDecided(Set.of(SpecialType.SNOW_WALL), near)
                    || (canSmoke && brain.combat.throwSmoke(near));
                if (placed) {
                    squad.rescueSmoke.put(info.victim, now);
                    brain.state = "[救援前清點搜索] 放掩護";
                    return true;
                }
            }
        }
        if (rescuer && !screened && AiItems.findThrowable(self, AiItems.SMOKE) < 0) {
            AiMatchStatsTracker.giveUp(self.getUUID(), info.victim, AiMatchStatsTracker.GiveUp.NO_SMOKE, now);
        }
        // 第三階段：全部達標才扶
        if (rescuer && (attackerGone || !enemyNear) && screened && quiet && !brain.support.reviveDelayed()) {
            double dist = mate.distanceTo(self);
            brain.state = "扶起隊友";
            if (dist > 1.8) {
                brain.travel(info.pos, 1.5);
                return true;
            }
            brain.nav.stop();
            brain.snapLook(info.pos.add(0, 0.4, 0));
            br.startReviveByKey(self, mate, false);
            return true;
        }
        if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
        Vec3 look = info.attackerPos.distanceToSqr(info.pos) > 1 ? info.attackerPos.add(0, 1.4, 0) : info.pos.add(info.dir.scale(20));
        // 遠處高點架槍、沒有掩護手段：負責扶的人繞側翼壓制，不走進開闊地
        if (rescuer && !screened && !attackerGone && info.attackerPos.distanceToSqr(info.pos) > 24 * 24) {
            Vec3 flank = brain.zoneClamp(info.attackerPos.subtract(info.dir.yRot(1.0f).scale(22)));
            brain.travel(flank, 3);
            brain.state = "[救援前清點搜索] 繞側翼";
            return true;
        }
        // 靠到倒地者背敵側的掩體邊緣，盯著攻擊方向
        Vec3 post = info.pos.subtract(info.dir.scale(rescuer ? 5 : 7));
        BlockPos stand = AiNavigator.standPos(self.serverLevel(), post.x, info.pos.y, post.z);
        if (stand != null) post = Vec3.atBottomCenterOf(stand);
        brain.state = rescuer ? "[救援前清點搜索]" : "[架槍掩護救援]";
        if (self.position().distanceToSqr(info.pos) > 14 * 14 && !brain.nav.failed()) {
            brain.walkTo(brain.zoneClamp(post), 2);
            brain.lookAt(look);
            return true;
        }
        brain.holdStill();
        brain.wantCrouch = true;
        TaczBot.aim(self, true);
        brain.lookAt(look);
        return true;
    }
}
