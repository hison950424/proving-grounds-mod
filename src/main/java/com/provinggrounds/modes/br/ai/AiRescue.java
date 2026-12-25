package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.SpecialType;
import com.provinggrounds.core.ProneManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 檔案: AiRescue.java
 * 目的: 倒地救援（先過安全閘門才扶）。
 *   倒地瞬間報點給小隊；倒地者爬到「所有已知威脅都看不到整個身體」的掩體後方，抵達後回報可以安全救援。
 *   安全閘門：倒地處沒有任何已知威脅看得到（方塊與煙幕會擋），而且 3.5 格內有掩體或煙遮住威脅方向
 *   （或倒地者回報已完全隱蔽）。暴露時由身上有煙的人丟煙，煙真的擋住視線後才讓唯一指定的救援者進去；
 *   沒煙又沒掩體就放棄當下救援、照一般戰鬥狀態行動。
 *   防下水餃：救援途中或讀條時被打倒，那一帶列為救援禁區一段時間。全隊同一時間只有一人執行救援。
 */
public final class AiRescue {

    /** 安全：倒地處這個距離內不能有最近看到過的敵人。 */
    private static final double CLEAR = 20;
    /** 安全：多久沒再中彈（2.5 秒）。 */
    private static final int QUIET = 50;
    /** 倒地通報後敵人位置轉成隊伍危險區域（半徑 12 格、10 秒）；決定應對方式後主動應對的最長時間。 */
    static final double DANGER_RADIUS = 12.0;
    static final int DANGER_TICKS = 200, PLAN_ACTIVE_TICKS = 160;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Vec3 crawlTo;
    private long nextCrawlSearch;
    // 倒地尋點分幀進度：下一個候選點（-1 = 沒在找）與目前最好的
    private int crawlNext = -1;
    private double crawlBest;
    @Nullable private Vec3 crawlCandidate;
    private Vec3 crawlOrigin = Vec3.ZERO;
    // 遮蔽檢查結果快取
    private long checkedAt = -1000;
    private Vec3 checkedPos = Vec3.ZERO;
    private boolean checkedHere, checkedTarget;
    private String label = "";
    private long labelTick = -1000;
    private long nextPush;

    AiRescue(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 隊員被擊倒（BattleRoyaleMode 呼叫）：寫報點；若他是在救援途中或讀條時倒的，把那一帶列為禁區。 */
    public static void onDowned(ServerPlayer victim, DamageSource source) {
        if (AiManager.all().isEmpty()) return;
        long now = victim.server.getTickCount();
        Entity attacker = source.getEntity() == victim ? null : source.getEntity();
        // 先在消音遠射清除 attacker 之前判定是不是敵方玩家造成的
        boolean enemyCaused = attacker instanceof ServerPlayer killer && killer != victim
            && !com.provinggrounds.core.TeamManager.get().isSameTeam(killer.getUUID(), victim.getUUID());
        Vec3 from = attacker != null ? attacker.position() : source.getSourcePosition();
        Vec3 at = victim.position();
        boolean jittered = false;
        if (from == null) from = at;
        if (attacker instanceof ServerPlayer shooter && shooter.distanceTo(victim) > AiSuppression.CONFUSE_RANGE
            && com.provinggrounds.compat.GunCompat.isSilenced(shooter.getMainHandItem())) {
            // 消音遠射：真實方向加上依強度的較大誤差，不再用亂數方向
            Vec3 d = AiTuning.jitter(from.subtract(at), AiTuning.silencedError(AiDifficultyResolver.getEffectiveTier(victim.getUUID())), victim.getRandom());
            if (d == null) d = new Vec3(1, 0, 0);
            from = at.add(d.scale(20));
            attacker = null;
            jittered = true;
        }
        // 報點位置改為「依強度誤差jittered的方向」：15 格內開火者可精準鎖定，更遠的不給精準座標
        // 超過 15 格不給精準距離：方向偏轉一次後固定放在 20 格外；消音情況前面已jittered，不再偏轉第二次
        if (!jittered && from != at && at.distanceTo(from) > 15) {
            Vec3 d = AiTuning.jitter(from.subtract(at), AiTuning.hitError(AiDifficultyResolver.getEffectiveTier(victim.getUUID())), victim.getRandom());
            if (d != null) from = at.add(d.scale(20));
        }
        Vec3 dir = new Vec3(from.x - at.x, 0, from.z - at.z);
        dir = dir.lengthSqr() < 0.01 ? new Vec3(0, 0, 1) : dir.normalize();
        long bleed;
        try {
            bleed = (long) (PGConfig.SERVER.brDownedHealth.get() / PGConfig.SERVER.brBleedPerSecond.get() * 20);
        } catch (IllegalStateException e) {
            bleed = 2000;
        }
        TeamBlackboard squad = TeamBlackboard.of(victim.getUUID());
        if (attacker instanceof ServerPlayer enemy) squad.enemies.note(enemy.getUUID(), from, 2, 1, now); // 兇手寫進敵情表
        // 報點內容：攻擊者的距離與槍種；叫醒同隊站著的 AI 重新評估
        double range = attacker != null ? attacker.distanceTo(victim) : from.distanceTo(at);
        String weapon = attacker instanceof ServerPlayer shooter && AiItems.isGun(shooter.getMainHandItem())
            ? AiItems.gunType(shooter.getMainHandItem()) : "";
        for (AiPlayer ai : AiManager.all()) {
            if (ai != victim && com.provinggrounds.core.TeamManager.get().isSameTeam(ai.getUUID(), victim.getUUID())) ai.wakeForCallout(now);
        }
        // 指定的救援者在趕路或讀條時倒下：這一帶是死地
        if (victim.getUUID().equals(squad.rescuer) && now - squad.rescueActive < 100) {
            squad.forbidden.add(new TeamBlackboard.Forbidden(at, now, now + AiConfig.forbiddenTicks()));
            squad.rescuer = null;
            squad.rescueVictim = null;
        }
        DownedAlertInfo made = new DownedAlertInfo(victim.getUUID(), at, now + bleed, dir,
            attacker instanceof ServerPlayer p ? p.getUUID() : null, from, now, range, weapon);
        made.enemyCaused = enemyCaused;
        squad.downed.put(victim.getUUID(), made);
    }

    /** 自己中彈：倒在附近的隊友那裡還不安全。 */
    void noteHit() {
        for (DownedAlertInfo info : TeamBlackboard.of(self.getUUID()).downed.values()) {
            if (info.pos.distanceToSqr(self.position()) < 6 * 6) info.lastDanger = self.server.getTickCount();
        }
    }

    /** 正在讀條拉人（這時倒下要算救援失敗）。 */
    void noteReading() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        squad.rescuer = self.getUUID();
        squad.rescueActive = self.server.getTickCount();
    }

    private long pathChecked = -1000;
    @Nullable private Vec3 exposedAt;

    /** 有快流血死亡的隊友在附近、沒有別人認領救援：可以打斷手邊行動去搶拉。 */
    boolean emergencyPull() {
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (squad.downed.isEmpty() || (squad.rescuer != null && !squad.rescuer.equals(self.getUUID()))) return false;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        for (DownedAlertInfo d : squad.downed.values()) {
            if (!d.victim.equals(self.getUUID()) && br.isDowned(d.victim) && dying(d)
                && d.pos.distanceToSqr(self.position()) < 24 * 24) return true;
        }
        return false;
    }

    /** 流血快死了（預設剩 5 秒內）。 */
    boolean dying(DownedAlertInfo info) { return info.bleedUntil - brain.now <= AiConfig.emergencyBleedTicks(); }

    /** 讀條中：快拉起來了就撐完；否則有威脅重新看得到倒地者（含煙快散掉）就中斷。 */
    boolean shouldAbortReading(DownedAlertInfo info) {
        if (!AiConfig.safeReviveEnabled() || dying(info)
            || BattleRoyaleMode.get().reviveTicksLeft(info.victim) <= AiConfig.abortSmokeTicks()) return false;
        Vec3 body = info.pos.add(0, 0.5, 0);
        for (Vec3 eye : threatEyes(info)) {
            if (!brain.senses.stillBlocked(eye, body, AiConfig.abortSmokeTicks())) return true;
        }
        return false;
    }

    /** 走過去的路上有沒有連續一段暴露在敵方槍線（每 2.5 格抽樣）；有就回傳那段中點。 */
    @Nullable
    private Vec3 exposedStretch(DownedAlertInfo info, List<Vec3> threats) {
        if (brain.now - pathChecked < 20) return exposedAt;
        pathChecked = brain.now;
        exposedAt = null;
        if (threats.isEmpty()) return null;
        List<Vec3> route = brain.nav.route(info.pos, brain.now);
        if (route.isEmpty()) route = List.of(info.pos);
        Vec3 from = self.position();
        double run = 0;
        Vec3 start = null;
        for (Vec3 node : route) {
            double length = from.distanceTo(node);
            for (double d = 0; d < length; d += 2.5) {
                Vec3 p = from.lerp(node, d / length);
                if (exposed(threats, p)) {
                    if (start == null) start = p;
                    run += 2.5;
                    if (run >= AiConfig.pathExposedLimit() + 1) return exposedAt = start.lerp(p, 0.5);
                } else {
                    run = 0;
                    start = null;
                }
            }
            from = node;
        }
        return null;
    }

    /** 附近有隊友倒地（這時沒藥的人不盲目撤退，就地架槍掩護）。 */
    boolean involved() {
        for (DownedAlertInfo d : TeamBlackboard.of(self.getUUID()).downed.values()) {
            if (!d.victim.equals(self.getUUID()) && d.pos.distanceToSqr(self.position()) < 40 * 40) return true;
        }
        return false;
    }

    /** 監控器文字（沒有內容回傳空字串）。 */
    String label() { return self.server.getTickCount() - labelTick <= 20 ? label : ""; }

    private void show(String text) {
        label = text;
        labelTick = self.server.getTickCount();
    }

    // ── 倒地的人 ─────────────────────────────────────────────────────────────

    @Nullable
    DownedAlertInfo own() { return TeamBlackboard.of(self.getUUID()).downed.get(self.getUUID()); }

    /** 倒地爬向完全遮住身體的掩體。回傳 false = 沒有報點，交給原本的躲藏方式。 */
    boolean tickDownedCrawl() {
        DownedAlertInfo info = own();
        if (info == null) return false;
        info.pos = self.position();
        List<Vec3> threats = threatEyes(info);
        if (threats.isEmpty()) threats.add(info.attackerPos.add(0, 1.6, 0));
        // 遮蔽檢查結果快取：沒移動就沿用幾 tick
        if (brain.now - checkedAt >= AiConfig.searchCacheTicks() || checkedPos.distanceToSqr(self.position()) > 0.7 * 0.7) {
            checkedAt = brain.now;
            checkedPos = self.position();
            checkedHere = occluded(threats, self.position()) && covered(threats, self.position());
            checkedTarget = crawlTo == null || (occluded(threats, crawlTo) && solidCovered(threats, crawlTo, 2.0));
        }
        boolean here = checkedHere;
        boolean arrived = crawlTo == null || crawlTo.distanceToSqr(self.position()) <= 0.8 * 0.8;
        if (here && arrived) { // 整個身體都在掩體後：停下，通知隊友可以來扶
            crawlTo = null;
            brain.nav.stop();
            brain.lookAt(info.attackerPos.add(0, 0.6, 0));
            info.shelteredAt = brain.now;
            brain.state = "[倒地: 已完全隱蔽]";
            show("[倒地狀態: 已完全隱蔽待援]");
            return true;
        }
        info.shelteredAt = -1000;
        if (crawlTo != null && !checkedTarget) { // 被繞側翼：這個點不安全了
            crawlTo = null;
            nextCrawlSearch = 0;
        }
        if (crawlTo == null && (crawlNext >= 0 || brain.now >= nextCrawlSearch)) searchCrawlSpot(info, threats);
        if (crawlTo != null) {
            brain.walkTo(crawlTo, 0.5);
            brain.sprint = false;
        } else { // 附近找不到遮蔽：先往背敵方向爬
            Vec3 away = brain.zoneClamp(self.position().subtract(info.dir.scale(8)));
            brain.walkTo(away, 1);
            brain.sprint = false;
        }
        brain.state = "[倒地: 尋找完全遮蔽掩體]";
        show("[倒地狀態: 尋找完全視線遮蔽掩體]");
        return true;
    }

    /** 分幀找完全遮蔽的爬行目的地：射線用完就停，下一 tick 接著找；全部掃完才定案。 */
    private void searchCrawlSpot(DownedAlertInfo info, List<Vec3> threats) {
        long now = brain.now;
        if (crawlNext < 0 || crawlOrigin.distanceToSqr(self.position()) > 4 * 4) {
            crawlNext = 0;
            crawlOrigin = self.position();
            crawlBest = Double.MAX_VALUE;
            crawlCandidate = null;
        }
        nextCrawlSearch = now + 20;
        double[] radii = { 1.5, 3, 4.5, 6, 8, 10, 13, 15 };
        List<AiPlayer> mates = TeamBlackboard.mates(self);
        while (crawlNext < radii.length * 12) {
            if (!brain.rays.available(now)) return;
            int n = crawlNext++;
            double r = radii[n / 12];
            double a = (n % 12) * Math.PI / 6;
            BlockPos p = AiNavigator.standPos(self.serverLevel(), crawlOrigin.x + Math.cos(a) * r, crawlOrigin.y,
                crawlOrigin.z + Math.sin(a) * r);
            if (p == null || Math.abs(p.getY() - crawlOrigin.y) > 1.5) continue;
            Vec3 at = Vec3.atBottomCenterOf(p);
            if (!brain.zoneSafe(at) || !solidCovered(threats, at, 2.0) || !occluded(threats, at)) continue;
            // 再往掩體內側退一格多，避免露頭露腳
            Vec3 away = at.subtract(info.attackerPos).multiply(1, 0, 1).normalize();
            BlockPos in = AiNavigator.standPos(self.serverLevel(), at.x + away.x * 1.2, at.y, at.z + away.z * 1.2);
            if (in != null && Math.abs(in.getY() - p.getY()) <= 1 && solidCovered(threats, Vec3.atBottomCenterOf(in), 2.0)
                && occluded(threats, Vec3.atBottomCenterOf(in))) {
                at = Vec3.atBottomCenterOf(in);
            }
            double score = r + Math.max(0, at.subtract(crawlOrigin).normalize().dot(info.dir)) * 8; // 不朝敵人爬
            for (AiPlayer m : mates) {
                if (m != self && !BattleRoyaleMode.get().isDowned(m.getUUID())) score += Math.min(30, m.position().distanceTo(at)) * 0.2;
            }
            if (score < crawlBest) {
                crawlBest = score;
                crawlCandidate = at;
            }
        }
        crawlNext = -1;
        crawlTo = crawlCandidate;
        checkedTarget = true;
    }

    /** 趴在這裡時，每個威脅位置到身體各處的視線都被擋住。 */
    private boolean occluded(List<Vec3> threats, Vec3 at) {
        for (Vec3 eye : threats) {
            for (double[] o : new double[][] { { 0, 0.15 }, { 0, 0.55 }, { 0.35, 0.35 }, { -0.35, 0.35 } }) {
                Vec3 side = new Vec3(-(at.z - eye.z), 0, at.x - eye.x).normalize().scale(o[0]);
                brain.rays.spend(brain.now, 1);
                if (!brain.senses.safelyBlocked(eye, at.add(side).add(0, o[1], 0))) return false;
            }
        }
        return true;
    }

    /** 每個威脅方向 reach 格內都有至少矮掩體（對倒地身高；假掩體不算）。 */
    private boolean solidCovered(List<Vec3> threats, Vec3 at, double reach) {
        for (Vec3 eye : threats) {
            if (!AiCover.hidesDowned(self.serverLevel(), at, eye, reach)) return false;
        }
        return true;
    }

    /** 每個威脅方向在這個點旁邊都有有效實心掩體，或穿不過可靠的煙。 */
    private boolean covered(List<Vec3> threats, Vec3 pos) {
        double radius = AiConfig.reviveCoverRadius();
        Vec3 body = pos.add(0, 0.5, 0);
        for (Vec3 eye : threats) {
            if (AiCover.hidesDowned(self.serverLevel(), pos, eye, radius)) continue;
            Vec3 toward = eye.subtract(body).multiply(1, 0, 1);
            if (toward.lengthSqr() < 0.01) return false;
            Vec3 edge = body.add(toward.normalize().scale(radius));
            // 沒有實心掩體：可靠的煙蓋住也算（旁邊有沒有假掩體不影響），而且煙要真的罩在人身上
            if (!brain.senses.smokeScreens(body, edge) || !brain.senses.smokeCovers(pos)) return false;
        }
        return true;
    }

    // ── 威脅與安全判定 ───────────────────────────────────────────────────────

    /**
     * 對這個倒地點有威脅的「眼睛位置」：小隊敵情表裡信心值夠高的每一筆（約最近 14 秒內出現過），
     * 信心高的排前面。只用情報，不讀敵人真實座標。
     */
    private List<Vec3> threatEyes(DownedAlertInfo info) {
        long now = brain.now;
        double range = AiConfig.reviveThreatRange();
        List<SquadIntel.SharedIntelEntry> known = new ArrayList<>(
            TeamBlackboard.of(self.getUUID()).enemies.active(now, AiConfig.intelMinConfidence()));
        known.sort(Comparator.comparingDouble((SquadIntel.SharedIntelEntry e) -> -e.confidence(now)));
        List<Vec3> out = new ArrayList<>();
        for (SquadIntel.SharedIntelEntry e : known) {
            if (e.lastKnownPos.distanceToSqr(info.pos) < range * range) out.add(e.lastKnownPos.add(0, 1.6, 0));
        }
        // 槍線記憶（只有方向）：10 秒內打過我們的方向也算威脅
        for (ThreatLanes.Lane lane : brain.threat.lanes.active(now)) {
            Vec3 eye = info.pos.add(lane.dir.scale(30)).add(0, 1.6, 0);
            boolean dup = false;
            for (Vec3 o : out) {
                Vec3 d = o.subtract(info.pos);
                if (ThreatLanes.angleDeg(new Vec3(d.x, 0, d.z), lane.dir) < ThreatLanes.MERGE_DEG) { dup = true; break; }
            }
            if (!dup) out.add(eye);
        }
        // 兇手不明（消音冷槍）：剛倒下的幾秒把猜的方向當威脅
        if (out.isEmpty() && info.attacker == null && now - info.tick < 300) out.add(info.attackerPos.add(0, 1.6, 0));
        return out;
    }

    /** 有任何威脅看得到倒地的身體。 */
    private boolean exposed(List<Vec3> threats, Vec3 pos) {
        for (Vec3 eye : threats) {
            if (!brain.senses.safelyBlocked(eye, pos.add(0, 0.3, 0)) || !brain.senses.safelyBlocked(eye, pos.add(0, 0.9, 0))) return true;
        }
        return false;
    }

    private void gaveUp(DownedAlertInfo info, AiMatchStatsTracker.GiveUp reason) {
        AiMatchStatsTracker.giveUp(self.getUUID(), info.victim, reason, brain.now);
    }

    /** 純規則：沒有已知威脅時能不能扶——倒地處 80 tick（4 秒）沒新傷害、救援者 60 tick（3 秒）沒中彈、受擊方向被擋住。 */
    static boolean quiet(long now, long lastDanger, long lastSelfHit, boolean shielded) {
        return now - lastDanger >= 80 && (lastSelfHit < 0 || now - lastSelfHit >= 60) && shielded;
    }

    /** 純規則：沒有已知威脅時要不要求遮蔽——敵人打倒的才要，且最近 10 秒（200 tick）內有新傷害；毒圈、摔落沒有來源方向。 */
    static boolean needShield(boolean enemyCaused, long now, long lastDanger) {
        return enemyCaused && now - lastDanger <= 200;
    }

    private boolean safeToRevive(DownedAlertInfo info) {
        if (!AiConfig.safeReviveEnabled()) return true; // 開關關閉：不做安全閘門（原本的清點條件仍在）
        List<Vec3> threats = threatEyes(info);
        if (threats.isEmpty()) {
            // 沒有已知敵人不代表安全：還要倒地處 4 秒內沒新傷害、自己 3 秒內沒中彈、受擊方向有掩體或煙
            if (dying(info)) return true;
            Vec3 toward = info.pos.add(info.dir.scale(20)).add(0, 1.6, 0);
            boolean shielded = brain.senses.safelyBlocked(toward, info.pos.add(0, 0.9, 0)) || brain.senses.smokeCovers(info.pos);
            return quiet(brain.now, info.lastDanger, brain.lastEnemyHit, shielded || !needShield(info.enemyCaused, brain.now, info.lastDanger));
        }
        // 瀕死緊急放寬：只要有矮掩體擋著，或一顆煙罩在人身上就搶拉
        if (dying(info) && (solidCovered(threats, info.pos, 2.0) || brain.senses.smokeCovers(info.pos))) return true;
        if (!exposed(threats, info.pos) && (brain.now - info.shelteredAt < 20 || covered(threats, info.pos))) return true;
        return shelteredEnough(info, threats);
    }

    /**
     * 14 格內沒有已知敵人，而且倒地隊友跟所有已知敵人之間都被方塊完全擋住，
     * 或在室內又沒有人看得到他：不用煙也可以直接去扶。
     */
    private boolean shelteredEnough(DownedAlertInfo info, List<Vec3> threats) {
        for (Vec3 eye : threats) if (eye.distanceToSqr(info.pos) <= 14 * 14) return false;
        boolean indoors = !self.serverLevel().canSeeSky(BlockPos.containing(info.pos).above());
        return (indoors && !exposed(threats, info.pos)) || AiCover.shieldedDowned(self.serverLevel(), self, info.pos, threats);
    }

    /** 這個倒地點在不在生效中的救援禁區裡（順便解除條件已達成的禁區）。 */
    private boolean forbidden(TeamBlackboard squad, DownedAlertInfo info) {
        if (!AiConfig.safeReviveEnabled()) return false;
        long now = brain.now;
        double radius = AiConfig.forbiddenRadius();
        squad.forbidden.removeIf(f -> now >= f.until());
        for (var it = squad.forbidden.iterator(); it.hasNext();) {
            TeamBlackboard.Forbidden f = it.next();
            if (f.center().distanceToSqr(info.pos) > radius * radius) continue;
            if (now - f.since() >= 60) { // 剛倒下的 3 秒不解除
                List<Vec3> threats = threatEyes(info);
                double release = AiConfig.forbiddenReleaseRange();
                boolean clear = threats.stream().noneMatch(e -> e.distanceToSqr(f.center()) < release * release);
                Long smoked = squad.rescueSmoke.get(info.victim);
                boolean screened = smoked != null && now - smoked >= 22 && now - smoked < 300 && !exposed(threats, info.pos)
                    && brain.senses.smokeCovers(info.pos);
                if (clear || screened) {
                    it.remove();
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    // ── 分工 ─────────────────────────────────────────────────────────────────

    /** 全隊同一時間只指派一位救援者與一位要扶的人：血量健康、離得近、沒在包抄的優先。 */
    private void assign(TeamBlackboard squad) {
        long now = brain.now;
        if (now < squad.nextRescueAssign) return;
        squad.nextRescueAssign = now + 10;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        AiPlayer current = squad.rescuer == null ? null : AiManager.get(squad.rescuer);
        if (current != null && br.reviveTargetOf(current.getUUID()) != null) return; // 讀條中不換人
        DownedAlertInfo bestInfo = null;
        AiPlayer best = null;
        double bestScore = Double.MAX_VALUE;
        for (DownedAlertInfo d : squad.downed.values()) {
            boolean blocked = forbidden(squad, d);
            boolean safe = !blocked && safeToRevive(d);
            for (AiPlayer m : TeamBlackboard.mates(self)) {
                if (br.isDowned(m.getUUID()) || m.getUUID().equals(d.victim) || m.distanceToSqr(d.pos) > 64 * 64) continue;
                float ratio = m.getHealth() / m.getMaxHealth();
                double score = Math.sqrt(m.distanceToSqr(d.pos)) - ratio * 20 + (m.pushing() ? 30 : 0)
                    - (TeamTactics.role(m) == TeamTactics.Role.MEDIC_REARGUARD ? 20 : 0)
                    + (ratio < AiConfig.retreatRatio() ? 40 : 0) + (blocked ? 200 : safe ? 0 : 60)
                    - (m.getUUID().equals(squad.rescuer) && d.victim.equals(squad.rescueVictim) ? 8 : 0); // 避免一直換人
                if (score < bestScore) {
                    bestScore = score;
                    best = m;
                    bestInfo = d;
                }
            }
        }
        squad.rescuer = best == null ? null : best.getUUID();
        squad.rescueVictim = bestInfo == null ? null : bestInfo.victim;
        if (bestInfo != null) bestInfo.rescuer = squad.rescuer;
    }

    /** 負責丟掩護煙的人：身上有煙幕彈或雪牆、離倒地點最近的站著隊員。 */
    @Nullable
    private AiPlayer smoker(DownedAlertInfo info) {
        AiPlayer best = null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (BattleRoyaleMode.get().isDowned(m.getUUID()) || m.distanceToSqr(info.pos) > 40 * 40
                || (AiItems.findThrowable(m, AiItems.SMOKE) < 0 && com.provinggrounds.special.SpecialItem.typeOf(
                    com.provinggrounds.special.SpecialSlot.get(m)) != SpecialType.SNOW_WALL)) continue;
            if (best == null || m.distanceToSqr(info.pos) < best.distanceToSqr(info.pos)) best = m;
        }
        return best;
    }

    /** 朝倒地隊友與威脅連線前面一點丟煙；太遠先靠到丟得到的距離。 */
    private boolean throwCover(TeamBlackboard squad, DownedAlertInfo info, List<Vec3> threats) {
        Vec3 toward = threats.isEmpty() ? info.dir : threats.get(0).subtract(info.pos).multiply(1, 0, 1).normalize();
        Vec3 at = info.pos.add(toward.scale(AiConfig.reviveSmokeOffset()));
        if (self.position().distanceToSqr(info.pos) > 28 * 28) {
            brain.travel(info.pos.add(self.position().subtract(info.pos).normalize().scale(24)), 2);
        } else if (brain.support.useSpecialDecided(Set.of(SpecialType.SNOW_WALL), at) || brain.combat.throwSmoke(at)) {
            squad.rescueSmoke.put(info.victim, brain.now);
        } else {
            return false;
        }
        brain.state = "[救援: 丟掩護煙]";
        return true;
    }

    // ── 站著的隊友 ───────────────────────────────────────────────────────────

    /** 處理倒地隊友。回傳 false = 讓出給戰鬥或其他行為。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        if (self.pranks.brainwashed()) return false; // 洗腦：不能按互動鍵扶人
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        squad.downed.values().removeIf(d -> {
            if (br.isAliveParticipant(d.victim) && br.isDowned(d.victim)) return false;
            if (!br.isAliveParticipant(d.victim)) {
                AiMatchStatsTracker.giveUp(self.getUUID(), d.victim, AiMatchStatsTracker.GiveUp.VICTIM_DEAD, brain.now);
            }
            return true;
        });
        if (squad.downed.isEmpty()) return false;
        for (DownedAlertInfo d : squad.downed.values()) { // 隊友爬到哪裡（自己人的位置本來就看得到）
            ServerPlayer p = self.server.getPlayerList().getPlayer(d.victim);
            if (p != null) d.pos = p.position();
        }
        assign(squad);
        DownedAlertInfo info = squad.rescueVictim == null ? null : squad.downed.get(squad.rescueVictim);
        if (info == null || info.victim.equals(self.getUUID())) return false;
        ServerPlayer mate = self.server.getPlayerList().getPlayer(info.victim);
        if (mate == null || mate.distanceTo(self) > 64) return false;
        long now = brain.now;
        info.pos = mate.position();
        // 報點的兇手情報（倒地那一刻的位置）分享給自己，15 秒內有效；之後只靠自己人看到、聽到的更新
        AiSenses.Contact killer = info.attacker == null ? null : brain.senses.contacts.get(info.attacker);
        if (info.attacker != null && now - info.tick < 300 && killer == null && br.isAliveParticipant(info.attacker)) {
            brain.senses.report(info.attacker, info.attackerPos, info.tick);
        }
        if (killer != null && killer.visible) info.attackerPos = killer.pos;
        boolean reading = br.reviveTargetOf(self.getUUID()) != null;
        // 狙擊應變中：倒地者未瀕死、且倒地處沒被擋住射手方向，就不開始扶也不走向暴露的倒地點（讓給躲狙守掩體）
        // 只擋「走過去扶」；丟煙照常進行（S2），之後的流程用 approachBlocked 擋掉靠近與開始扶
        Vec3 sniper = brain.antiSniper.threatAt();
        boolean approachBlocked = false;
        if (!reading && sniper != null && !dying(info)
            && !brain.senses.safelyBlocked(sniper.add(0, 1.6, 0), info.pos.add(0, 0.9, 0))) {
            show("[救援判定: 狙擊應變中-暫不暴露]");
            approachBlocked = true;
        }
        if (info.plan == null) { // 收到通報後，過了強度的反應時間才決定怎麼應對
            if (!reading && !AiReactionHelper.check(self, AiReactionHelper.Channel.SQUAD_CALLOUT, true, now)) return false;
            AiReactionHelper.release(self, AiReactionHelper.Channel.SQUAD_CALLOUT);
            decide(squad, info, now);
        }
        if (!reading && !dying(info) && now - info.decidedAt < PLAN_ACTIVE_TICKS && info.plan == DownedAlertInfo.Plan.NEAR
            && counterAttack(info, now)) return false; // 近距反打：交給戰鬥
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.EXPLOSION && h.pos().distanceToSqr(info.pos) < 10 * 10) {
                info.lastDanger = Math.max(info.lastDanger, h.tick());
            }
        }
        boolean rescuer = self.getUUID().equals(squad.rescuer);
        boolean blocked = forbidden(squad, info);
        // 近處有直接看得到的敵人：先打（救援優先級一律較低）
        double close = dying(info) ? 12 : AiConfig.reviveCloseThreat();
        double near = dying(info) ? 12 : CLEAR;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (c.visible && !br.isDowned(c.id) && c.pos.distanceToSqr(self.position()) < close * close) {
                if (rescuer) gaveUp(info, AiMatchStatsTracker.GiveUp.CLOSE_THREAT);
                return false;
            }
        }
        if (target != null && target.visible && ((!dying(info) && target.id.equals(info.attacker))
            || target.pos.distanceToSqr(info.pos) < near * near)) {
            if (rescuer) gaveUp(info, AiMatchStatsTracker.GiveUp.CLOSE_THREAT);
            return false;
        }

        List<Vec3> threats = threatEyes(info);
        boolean safe = safeToRevive(info);
        Long smoked = squad.rescueSmoke.get(info.victim);
        boolean smokePending = smoked != null && now - smoked < 80; // 飛行、引爆、展開中
        boolean smokeUp = smoked != null && now - smoked >= 22 && now - smoked < 300;

        // 暴露中：身上有煙的人丟煙（不必是救援者）
        AiPlayer smoker = safe ? null : smoker(info);
        if (smoker == self) {
            boolean fresh = smoked == null || now - smoked > 200; // 還沒丟過，或上一顆快散了
            // 丟歪了（引爆後沒罩住人）：允許補丟一顆
            boolean missed = !fresh && now - smoked > 40 && !brain.senses.smokeCovers(info.pos) && !squad.rescueRetried.contains(info.victim);
            if (fresh || missed) {
                show("[救援判定: 暴露禁區-等待煙幕]");
                if (throwCover(squad, info, threats)) {
                    if (missed) squad.rescueRetried.add(info.victim);
                    else squad.rescueRetried.remove(info.victim);
                    return true;
                }
            }
        }
        if (blocked) {
            show("[救援鎖定: 觸發防下水餃禁區(" + AiConfig.forbiddenTicks() / 20 + "s)-轉為掩體反打]");
            if (rescuer) gaveUp(info, AiMatchStatsTracker.GiveUp.FORBIDDEN);
            return false;
        }
        if (!rescuer) return overwatch(squad, info, target);
        if (!safe) {
            if (smokePending || (smoker != null && (smoked == null || smoker != self))) {
                show("[救援判定: 暴露禁區-等待煙幕]");
            } else {
                show("[救援判定: 等待倒地爬入掩體]");
                gaveUp(info, AiMatchStatsTracker.GiveUp.NO_SMOKE);
            }
            // 沒生效前絕不走進去：看得到敵人交給戰鬥
            // 自己這裡不暴露就留在附近架槍，不跑去搜刮
            return target == null && (smokePending || !exposed(threats, self.position())) && holdPostUnlessEnemy(info, target);
        }
        boolean quiet = now - info.lastDanger >= QUIET;
        if ((quiet || dying(info)) && !approachBlocked && !brain.support.reviveDelayed()) { // 敵人視線已由安全閘門（敵情表）把關
            // 走過去的路會長段暴露：先丟煙遮路，沒煙就等
            Vec3 gap = AiConfig.safeReviveEnabled() && !dying(info) && mate.distanceTo(self) > 3 ? exposedStretch(info, threats) : null;
            if (gap != null) {
                show("[救援判定: 路徑暴露-先遮蔽]");
                if (smoker == null && AiItems.findThrowable(self, AiItems.SMOKE) >= 0 && (smoked == null || now - smoked > 100)
                    && brain.combat.throwSmoke(gap)) {
                    squad.rescueSmoke.put(info.victim, now);
                    return true;
                }
                if (!shelteredEnough(info, threats)) return holdPostUnlessEnemy(info, target); // 隊友已躲好：沒煙也直接過去
            }
            show(smokeUp ? "[救援判定: 煙幕掩護生效-執行安全救援]" : "[救援判定: 掩體遮蔽-執行安全救援]");
            squad.rescueActive = now;
            brain.state = "扶起隊友";
            CoverPlan plan = coverPlan(info, threats);
            if (plan != null) { // 倒地者旁邊有掩體：先到掩體後方，一格高掩體要趴下才讀條
                boolean atCover = self.position().distanceToSqr(plan.stand()) <= 0.9 * 0.9 || mate.distanceTo(self) <= 1.2;
                if (!atCover) {
                    show("[救援判定: 移動至掩體後方]");
                    brain.walkTo(plan.stand(), 0.5);
                    brain.sprint = false;
                    if (self.position().distanceToSqr(info.pos) < 5 * 5) brain.wantCrouch = true;
                    return true;
                }
                if (plan.prone()) {
                    brain.wantProne = true;
                    proneFor = info.victim;
                    if (now - proneWaitSince > 200) proneWaitSince = now;
                    if (!ProneManager.isProne(self.getUUID()) && now - proneWaitSince < 40) { // 等趴下完成（冷卻或頭頂太矮時最多等 2 秒）
                        show("[救援判定: 一格高掩體-趴下]");
                        brain.holdStill();
                        return true;
                    }
                    show("[救援判定: 一格高掩體-趴下救援]");
                } else {
                    brain.wantCrouch = true;
                    show("[救援判定: 兩格以上掩體-蹲姿救援]");
                }
            }
            if (mate.distanceTo(self) > 1.8) {
                brain.travel(info.pos, 1.5);
                return true;
            }
            if (brain.support.reviveDanger(dying(info))) { // 開始條件與扶人中的中斷條件一致，避免扶一下放一下
                show("[救援判定: 遇險-暫不開始扶]");
                return false; // 敵人、中彈或雷火毒：交給戰鬥與閃避流程，不原地架槍（S1）
            }
            brain.nav.stop();
            brain.snapLookPrecise(info.pos.add(0, 0.4, 0));
            br.startReviveByKey(self, mate, false);
            return true;
        }
        show("[救援判定: 等待槍線安靜]");
        return holdPostUnlessEnemy(info, target);
    }

    /**
     * 非瀕死時看得到敵人（或剛看到 80 tick 內）就讓出控制權給戰鬥，不蹲著架槍不還手（S1）。
     * 瀕死搶拉不受影響。
     */
    private boolean holdPostUnlessEnemy(DownedAlertInfo info, @Nullable AiSenses.Contact target) {
        if (!dying(info) && target != null && (target.visible || brain.now - target.seenTick < 80)) return false;
        return holdPost(info);
    }

    private long proneWaitSince = -1000;
    /** 趴在一格高掩體後面扶的人（讀條期間要一直趴著）。 */
    @Nullable private java.util.UUID proneFor;

    boolean proneReading(java.util.UUID victim) { return victim.equals(proneFor) && ProneManager.isProne(self.getUUID()); }

    /** 第一個反應過來的隊友決定應對方式：分流、指派火力壓制，並把報點位置標成小隊危險區域。 */
    private void decide(TeamBlackboard squad, DownedAlertInfo info, long now) {
        DownedAlertInfo.Plan plan = DownedAlertInfo.classify(info.attacker != null, info.range, info.weapon);
        info.plan = plan;
        info.decidedAt = now;
        if (plan == DownedAlertInfo.Plan.MID) {
            List<AiPlayer> others = TeamBlackboard.mates(self);
            others.removeIf(m -> BattleRoyaleMode.get().isDowned(m.getUUID()) || m.getUUID().equals(info.victim));
            if (others.size() >= 2) { // 2 人以上：1 人火力壓制、另 1 人封煙救援
                others.removeIf(m -> m.getUUID().equals(squad.rescuer));
                others.sort(Comparator.comparingDouble(m -> m.position().distanceToSqr(info.attackerPos)));
                if (!others.isEmpty()) info.suppressor = others.get(0).getUUID();
            }
        }
        squad.dangers.add(info.attackerPos, now, DANGER_RADIUS, DANGER_TICKS);
        show(switch (plan) {
            case FAR -> "[倒地通報: 遠距威脅-封煙防狙擊]";
            case NEAR -> "[倒地通報: 近距突擊-架槍反打]";
            case MID -> info.suppressor != null ? "[倒地通報: 中距對峙-壓制＋封煙救援]" : "[倒地通報: 中距對峙-尋求掩體周旋]";
        });
    }

    /** 近距反打：兇手還在附近就先處理他（丟閃光彈或手榴彈逼退，或交給戰鬥）。回傳 false = 他已經不是威脅。 */
    private boolean counterAttack(DownedAlertInfo info, long now) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (info.attacker == null || !br.isAliveParticipant(info.attacker) || br.isDowned(info.attacker)) return false;
        double d = self.position().distanceTo(info.attackerPos);
        if (now >= nextPush && d >= 9 && d <= 28 && !brain.combat.throwing()
            && (brain.combat.startThrow(AiItems.FLASH, info.attackerPos) || brain.combat.startThrow(AiItems.EXPLOSIVES, info.attackerPos))) {
            nextPush = now + 100;
            show("[倒地通報: 近距突擊-投擲物逼退]");
            return true;
        }
        show("[倒地通報: 近距突擊-架槍反打]");
        return true;
    }

    /** 遠距狙擊：不在開闊地架槍，先躲進掩體。回傳 false = 附近沒有掩體。 */
    private boolean hideFromSniper(DownedAlertInfo info) {
        if (info.plan != DownedAlertInfo.Plan.FAR || brain.now - info.decidedAt >= PLAN_ACTIVE_TICKS) return false;
        if (brain.support.moveToCover(info.attackerPos)) {
            brain.forceRun();
        } else if (brain.support.hasCover() || brain.support.coverPending()) {
            brain.holdStill();
            brain.lookAt(info.attackerPos.add(0, 1.4, 0));
        } else {
            brain.antiSniper.engage(info.attackerPos, brain.now, false); // 空曠處：蛇行閃避，煙留給救援
            return false;
        }
        show("[倒地通報: 遠距威脅-找掩體]");
        brain.state = "[倒地通報: 找掩體防狙擊]";
        return true;
    }

    /** 救援站位：站在掩體後方的哪一點、要不要趴下（掩體只有 1 格高）。 */
    private record CoverPlan(Vec3 stand, boolean prone) {}

    /**
     * 倒地者朝威脅方向 2.5 格內有實心掩體時：掩體高 1 格 → 趴下救援，2 格以上 → 蹲姿；
     * 站位選在倒地者「背對威脅」那一側或兩旁（都在掩體後面）。沒有掩體回傳 null（照原本的方式救）。
     */
    @Nullable
    private CoverPlan coverPlan(DownedAlertInfo info, List<Vec3> threats) {
        if (threats.isEmpty()) return null;
        var lv = self.serverLevel();
        Vec3 v = info.pos;
        Vec3 eye = threats.get(0);
        for (Vec3 t : threats) if (t.distanceToSqr(v) < eye.distanceToSqr(v)) eye = t;
        Vec3 d = new Vec3(eye.x - v.x, 0, eye.z - v.z);
        if (d.lengthSqr() < 0.25) return null;
        d = d.normalize();
        int height = 0;
        for (double t = 0.7; t <= 2.5 && height == 0; t += 0.5) {
            BlockPos c = BlockPos.containing(v.x + d.x * t, v.y + 0.1, v.z + d.z * t);
            int h = 0;
            while (h < 3 && lv.getBlockState(c.above(h)).isCollisionShapeFullBlock(lv, c.above(h))) h++;
            height = h;
        }
        if (height == 0) return null;
        Vec3 perp = new Vec3(-d.z, 0, d.x);
        for (Vec3 off : new Vec3[] { d.scale(-1.0), perp, perp.scale(-1) }) {
            BlockPos p = AiNavigator.standPos(lv, v.x + off.x, v.y, v.z + off.z);
            if (p != null && Math.abs(p.getY() - v.y) <= 1) return new CoverPlan(Vec3.atBottomCenterOf(p), height == 1);
        }
        return null;
    }

    /** 其他隊員：看得到敵人就交給戰鬥（掩體對槍或包抄）；否則在外圍架槍。大編制只留少數人，不圍在倒地者身邊。 */
    private boolean overwatch(TeamBlackboard squad, DownedAlertInfo info, @Nullable AiSenses.Contact target) {
        if (target != null && (target.visible || brain.now - target.seenTick < 80)) return false;
        List<AiPlayer> mates = TeamBlackboard.mates(self);
        mates.removeIf(m -> BattleRoyaleMode.get().isDowned(m.getUUID()) || m.getUUID().equals(squad.rescuer));
        boolean suppressor = self.getUUID().equals(info.suppressor);
        if (suppressor) show("[倒地通報: 火力壓制掩護]");
        if (!suppressor && mates.size() + 1 > AiConfig.groupSize()) {
            mates.sort(Comparator.comparingDouble(m -> m.distanceToSqr(info.pos)));
            if (mates.indexOf(self) >= AiConfig.reviveOverwatch()) return false;
        }
        if (self.position().distanceToSqr(info.pos) > 24 * 24) return false; // 太遠的人做自己的事
        if (hideFromSniper(info)) return true;
        return holdPost(info);
    }

    /** 靠在背敵側幾格外架槍盯著攻擊方向。 */
    private boolean holdPost(DownedAlertInfo info) {
        int gun = brain.combat.bestGunSlot(24);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
        Vec3 look = info.attackerPos.distanceToSqr(info.pos) > 1 ? info.attackerPos.add(0, 1.4, 0) : info.pos.add(info.dir.scale(20));
        boolean rescuer = self.getUUID().equals(info.rescuer);
        Vec3 post = info.pos.subtract(info.dir.scale(rescuer ? 5 : 7));
        BlockPos stand = AiNavigator.standPos(self.serverLevel(), post.x, info.pos.y, post.z);
        if (stand != null) post = Vec3.atBottomCenterOf(stand);
        brain.state = rescuer ? "[救援: 等待安全]" : "[架槍掩護救援]";
        double d = self.position().distanceToSqr(info.pos);
        // 太遠就靠近、貼太近就退開；掩護點本身暴露時不過去
        if ((d > 14 * 14 || (!rescuer && d < 4 * 4)) && !brain.nav.failed() && !exposed(threatEyes(info), post)) {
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
