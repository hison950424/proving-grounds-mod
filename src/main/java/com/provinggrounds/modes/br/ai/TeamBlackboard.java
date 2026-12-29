package com.provinggrounds.modes.br.ai;

import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: TeamBlackboard.java
 * 目的: AI 小隊共享的資料：共同的跳傘落點，以及隊友「親眼看到或被打到」才有的情報（仍然反透視）。
 *   情報全隊都收得到。
 */
final class TeamBlackboard {

    /** 一筆分享情報。from = 分享者當時位置。 */
    record Report(AiSenses.Contact contact, UUID sender, Vec3 from) {}

    private static final Map<String, TeamBlackboard> SQUADS = new HashMap<>();
    private static long gameId;

    /** 共享物資記憶：箱子位置 → 指定去拿的隊友。 */
    final Map<net.minecraft.core.BlockPos, UUID> tips = new HashMap<>();

    /** 完全受困、走不出來的隊友（誰 → 位置）。 */
    final Map<UUID, Vec3> trapped = new HashMap<>();
    /** 隊友即將從外面爆破（受困者 → 爆點）。 */
    final Map<UUID, Vec3> incoming = new HashMap<>();

    // 存活人數與戰術性格
    SquadMode mode = SquadMode.FULL;
    private int alive = 1, size = 1;
    private long nextModeCheck;
    /** 交戰熱區記憶。 */
    final TeamDangerZoneMap dangers = new TeamDangerZoneMap();
    /** 最後交戰中心。 */
    @Nullable Vec3 lastCombatAt;
    /** 小隊最近一次丟撤退煙幕的時間與人。 */
    long lastSmoke;
    @Nullable UUID lastSmoker;
    // 閃後拉出（第 12 批，只有團隊模式用，見 AiCombo）：投擲者丟閃光、指定的突入者等爆炸後壓上
    @Nullable UUID comboThrower, comboPusher;
    @Nullable Vec3 comboAt;
    /** 配合開始時間（兼當編號）、爆炸時間（0＝閃光彈還沒出手）、配合結束時間、下次可再配合的時間。 */
    long comboStart, comboBurst, comboUntil, nextCombo;

    boolean comboLive(long now) { return comboAt != null && now <= comboUntil; }

    void clearCombo() {
        comboThrower = null;
        comboPusher = null;
        comboAt = null;
        comboBurst = 0;
    }
    // 敲鐘分工（第 30 批，緋櫻古城）：同隊一次一人去敲，敲響後隔一段時間才敲下一座
    @Nullable UUID bellRinger;
    long bellClaimUntil, nextBell;
    // 空降
    /** 每位隊員在落點房區裡分配到的降落位置。 */
    final Map<UUID, Vec3> spots = new HashMap<>();
    /** 比航線最近點早（正）或晚（負）幾 tick 跳機。 */
    final int jumpOffset = java.util.concurrent.ThreadLocalRandom.current().nextInt(-70, 71);

    /** 每 10 tick 重新統計還活著、站著的隊友。 */
    void refreshMode(AiPlayer self, long now) {
        if (now < nextModeCheck) return;
        nextModeCheck = now + 10;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        TeamManager teams = TeamManager.get();
        int total = 0, living = 0, standing = 0;
        for (var p : self.server.getPlayerList().getPlayers()) {
            if (!AiMatch.isParticipant(p.getUUID()) || (p != self && !teams.isSameTeam(p.getUUID(), self.getUUID()))) continue;
            total++;
            if (!AiMatch.isAliveParticipant(p.getUUID())) continue;
            living++;
            if (!AiMatch.isDowned(p.getUUID())) standing++;
        }
        size = Math.max(1, total);
        alive = living;
        // 團隊死鬥、佔點會重生、人數多：一律當滿編積極作戰（不套用大逃殺的獨狼／雙人保守規則）
        mode = AiMatch.arena() || standing >= 3 ? SquadMode.FULL : standing <= 1 ? SquadMode.SOLO : SquadMode.DUO;
    }

    String modeLabel() { return "[" + mode.label + " " + alive + "/" + size + "]"; }

    /** 小隊是否人數劣勢（有人陣亡或倒地）。 */
    boolean shortHanded() { return mode != SquadMode.FULL || alive < size; }

    // 指揮官與總指令
    /** 小隊指揮官；只剩一人站著時沒有指揮官。 */
    @Nullable UUID leader;
    /** 指揮官發布的大方向（建議，不是命令）與建議地點。 */
    @Nullable SquadIntent intent;
    @Nullable Vec3 intentPoint;
    private long nextIntent;
    /** 指派去撿牌復活隊友的人。 */
    @Nullable UUID assignee;
    private long nextElect;

    /** 每 10 tick 檢查指揮官：陣亡、倒地、斷線就從站著的隊員挑裝備與血量最好的接任；開局（還在空中）由 1 號擔任。 */
    void elect(AiPlayer self, long now) {
        if (now < nextElect) return;
        nextElect = now + 10;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        List<AiPlayer> standing = mates(self);
        standing.removeIf(m -> AiMatch.isDowned(m.getUUID()));
        if (standing.size() < 2) {
            leader = null;
            intent = null;
            intentPoint = null;
            assignee = null;
            return;
        }
        if (leader != null && standing.stream().anyMatch(m -> m.getUUID().equals(leader))) return;
        AiPlayer best = standing.get(0);
        if (!AiMatch.isOnPlane(best.getUUID()) && !AiMatch.isAirborne(best.getUUID())) {
            for (AiPlayer m : standing) if (m.fitness() > best.fitness()) best = m;
        }
        leader = best.getUUID();
        nextIntent = 0;
    }

    /** 指揮官每 10 tick 看全隊裝備與血量，決定大方向。 */
    boolean intentDue(long now) {
        if (now < nextIntent) return false;
        nextIntent = now + 10;
        return true;
    }

    boolean follower(UUID id) { return leader != null && !leader.equals(id); }

    // 交叉火力
    @Nullable private UUID crossEnemy, suppressor;
    private Vec3 suppressDir = new Vec3(1, 0, 0);
    private long crossUntil, nextAssign;
    private final Map<UUID, Integer> sides = new HashMap<>();
    /** 這輪被指派側翼包抄的人（最多 2 位）；其他非壓制手的人留在掩體對槍。 */
    private final java.util.Set<UUID> flankers = new java.util.HashSet<>();
    /** 殘血或補血／換彈中的敵人：全隊優先集火（有效 4 秒）。 */
    @Nullable private UUID focusTarget;
    private long focusUntil;
    static final int FOCUS_TICKS = 80;

    // 戰後舔包
    long lootStart, lootDeadline;
    boolean lootArrived;
    // 受創推出的懷疑威脅區域（全隊共享）
    @Nullable Vec3 threatCenter;
    double threatRadius;
    boolean threatSilenced;
    long threatUntil;
    /** 側翼包抄的人 → 左（1）或右（-1）。 */
    final Map<UUID, Integer> zoneFlankers = new HashMap<>();

    /** 小隊共享敵情記憶表（約 18 秒）。 */
    final SquadIntel enemies = new SquadIntel();

    // 進攻戰術
    @Nullable AiPlaybook.Play play;
    @Nullable Vec3 playTarget;
    /** 立體夾擊的高點。 */
    @Nullable Vec3 playHigh;
    // 交替掩護撤退：殿後的人、先跑的人、要點射的方向
    @Nullable UUID guard, guardRunner;
    @Nullable Vec3 guardAt;
    long guardUntil;
    // 沉默摸背：集火目標與倒數結束時間
    @Nullable UUID backstabTarget;
    long backstabAt;
    Vec3 playFrom = Vec3.ZERO;
    long playStart, playUntil, playGo, nextPlay;

    /** 決賽圈忍耐中盯著的第三方交火點（THIRD_PARTY_TARGET）。 */
    @Nullable Vec3 thirdPartyTarget;
    long thirdPartyUntil, releaseUntil;
    /** 收割時全隊集火的人。 */
    @Nullable UUID releaseFocus;

    /** 小隊已搜完的建築編號。 */
    final java.util.Set<Integer> searched = new java.util.HashSet<>();

    /** 倒地報點（倒地者 → 情報）。 */
    final Map<UUID, DownedAlertInfo> downed = new HashMap<>();

    /** 倒地隊友身上最近一次放煙的時間。 */
    final Map<UUID, Long> rescueSmoke = new HashMap<>();
    /** 煙丟歪、已經補丟過一次的倒地者。 */
    final java.util.Set<UUID> rescueRetried = new java.util.HashSet<>();

    // 救援分工：全隊同一時間只有一位救援者
    @Nullable UUID rescuer, rescueVictim;
    long nextRescueAssign;
    /** 救援者最後一次在趕路或讀條的時間。 */
    long rescueActive = -1000;
    /** 救援失敗的死地：中心、建立時間、到期時間。 */
    record Forbidden(Vec3 center, long since, long until) {}
    final List<Forbidden> forbidden = new ArrayList<>();

    /** 隊長（第一位站著的隊員）每秒分配一次：共同目標、一名正面壓制手，其他人往兩側包抄。 */
    void coordinate(AiPlayer self, long now) {
        if (now < nextAssign) return;
        List<AiPlayer> standing = mates(self);
        standing.removeIf(m -> AiMatch.isDowned(m.getUUID()));
        // 有指揮官時只有指揮官分配集火與包抄
        if (standing.isEmpty() || (leader != null ? !self.getUUID().equals(leader) : standing.get(0) != self)) return;
        nextAssign = now + 20;
        if (standing.size() < 2) {
            crossUntil = 0;
            return;
        }
        // 目標：原本的還看得到就沿用，否則挑任何隊員看得到、最近的
        UUID chosen = null;
        AiPlayer front = null;
        AiSenses.Contact seen = null;
        double best = Double.MAX_VALUE;
        for (AiPlayer m : standing) {
            for (AiSenses.Contact c : m.contacts().values()) {
                if (!c.visible || c.shared || TeamManager.get().isSameTeam(c.id, m.getUUID())) continue;
                // 正面架槍手優先挑離掩體最近的人（沒有掩體的人加罰分）
                Vec3 spot = m.coverSpot();
                double coverPenalty = spot == null ? 25 : Math.min(25, spot.distanceTo(m.position()) * 2);
                double score = c.pos.distanceTo(m.position()) + coverPenalty - (c.id.equals(crossEnemy) ? 200 : 0)
                    - (m.getUUID().equals(leader) ? 120 : 0) // 指揮官看到的敵人優先
                    - (m.getUUID().equals(suppressor) ? 100 : 0);
                if (score < best) {
                    best = score;
                    chosen = c.id;
                    front = m;
                    seen = c;
                }
            }
        }
        if (front == null) return; // 暫時沒人看到：沿用到過期
        crossEnemy = chosen;
        crossUntil = now + 100;
        Vec3 dir = new Vec3(front.getX() - seen.pos.x, 0, front.getZ() - seen.pos.z);
        if (dir.lengthSqr() > 0.01) suppressDir = dir.normalize();
        if (!front.getUUID().equals(suppressor)) sides.clear();
        suppressor = front.getUUID();
        int next = 1;
        List<AiPlayer> others = new ArrayList<>();
        Map<UUID, Double> angle = new HashMap<>();
        for (AiPlayer m : standing) {
            if (m == front) continue;
            Vec3 mine = new Vec3(m.getX() - seen.pos.x, 0, m.getZ() - seen.pos.z);
            double cross = suppressDir.z * mine.x - suppressDir.x * mine.z; // 目前偏向哪一側
            if (!sides.containsKey(m.getUUID())) {
                sides.put(m.getUUID(), Math.abs(cross) > 6 ? (cross > 0 ? 1 : -1) : next);
                next = -next;
            }
            others.add(m);
            angle.put(m.getUUID(), Math.abs(cross)); // 離正面軸線越遠，側翼角度越好
        }
        // 同一時間最多 2 位側翼，其餘留在掩體對槍
        others.sort(java.util.Comparator.comparingDouble((AiPlayer m) -> -angle.get(m.getUUID())));
        flankers.clear();
        for (int i = 0; i < Math.min(2, others.size()); i++) flankers.add(others.get(i).getUUID());
    }

    /** 這個人這輪是不是側翼包抄手（只有兩人以上交戰同一目標時才有分工）。 */
    boolean isFlanker(UUID id, long now) { return now < crossUntil && flankers.contains(id); }

    /** 兩人以上正在對付同一個目標、而且這個人不是側翼：留在掩體正面壓制。 */
    boolean mustHoldCover(UUID id, @Nullable UUID enemy, long now) {
        return now < crossUntil && enemy != null && enemy.equals(crossEnemy) && !flankers.contains(id);
    }

    /** 標記優先集火目標（4 秒）。 */
    void markFocus(UUID enemy, long now) {
        focusTarget = enemy;
        focusUntil = now + FOCUS_TICKS;
    }

    /** 有效的優先集火目標；沒有回傳 null。 */
    @Nullable
    UUID priorityFocus(long now) { return now < focusUntil ? focusTarget : null; }

    /** 目前小隊集火的目標；沒有回傳 null。 */
    @Nullable
    UUID focusEnemy(long now) { return now < crossUntil ? crossEnemy : null; }

    /** 0 = 不用包抄（壓制手、沒分工、目標不同）；±1 = 往哪一側包抄。 */
    int flankSide(UUID self, @Nullable UUID enemy, long now) {
        if (now >= crossUntil || enemy == null || !enemy.equals(crossEnemy) || self.equals(suppressor) || !flankers.contains(self)) return 0;
        return sides.getOrDefault(self, 0);
    }

    /** 敵人 → 正面壓制手的水平方向。 */
    Vec3 suppressDir() { return suppressDir; }

    // 勸架
    @Nullable Vec3 fight;
    Vec3 flank = Vec3.ZERO;
    long fightExpires, lastShot, strikeAt = -1, nextFight;
    // 舔包警戒
    /** 最後一次有隊員看到敵人的時間。 */
    long lastCombat;
    @Nullable net.minecraft.core.BlockPos lootSite;
    UUID looter;
    long siteExpires;
    final java.util.Set<net.minecraft.core.BlockPos> looted = new java.util.HashSet<>();

    // 優勢窗口
    long advantageUntil;
    @Nullable Vec3 advantageAt;
    String advantageWhy = "";
    // 角色分工
    final Map<UUID, TeamTactics.Role> roles = new HashMap<>();
    long rolesUntil;
    // 統一撤退集結點
    @Nullable Vec3 retreatAnchorPos;
    long retreatUntil, retreatPlanned = -1000;
    /** 集結點掩體後每位隊員自己的站位（相距 1.5～2 格）。 */
    final Map<UUID, Vec3> retreatSlots = new HashMap<>();
    // 隊友剛中彈的大概威脅位置（壓制手回擊用）
    long mateHitAt = -1000;
    @Nullable Vec3 mateHitFrom;

    /** 本隊決定跳機的時間（-1 = 還沒到）；指揮官下次選落點的時間。 */
    long dropTick = -1, nextLandingPick;
    /** 本隊的跳傘落點。 */
    @Nullable Vec3 landing;
    private final Map<UUID, Report> reports = new HashMap<>();

    // 隊友受擊時喊的大概方向
    @Nullable private Vec3 alertPoint;

    private UUID alertSender;
    private long alertTick;

    void alert(AiPlayer sender, Vec3 point, long now) {
        alertPoint = point;

        alertSender = sender.getUUID();
        alertTick = now;
    }

    /** 隊友 5 秒內受擊的大概位置。 */
    @Nullable
    Vec3 alertFor(AiPlayer self, long now) {
        if (alertPoint == null || now - alertTick > 100 || self.getUUID().equals(alertSender)) return null;
        return alertPoint;
    }

    // ── 警戒扇區分工 ────────────────────────────────────────────

    /** 正在「警戒中、沒交戰」的隊員 → 最近一次回報的 tick 與位置。 */
    private final Map<UUID, Long> watchTick = new HashMap<>();
    private final Map<UUID, Vec3> watchPos = new HashMap<>();
    /** 小隊最近一次有人看到敵人／受擊／收到通報的 tick（這之後 SECTOR_RELEASE tick 內不分散）。 */
    private long engagedTick = -1000;
    private float sectorBase;
    private long sectorBaseAt = -1000;
    static final int SECTOR_RELEASE = 60;

    /** 有隊員交戰、被打或收到通報：立即解除分散，轉入協同作戰。 */
    void noteEngaged(long now) { engagedTick = now; }

    void noteWatching(AiPlayer self, long now) {
        watchTick.put(self.getUUID(), now);
        watchPos.put(self.getUUID(), self.position());
    }

    /**
     * 這名隊員的負責方位角（Minecraft 偏航角）；不用分散時回傳 null。
     * 條件：同隊至少 2 名「警戒中」的存活 AI、最近 SECTOR_RELEASE tick 內沒人交戰。
     * 角度：依 UUID 排序取順位 i，n 人均分 → 第 i 人負責 基準 + i × 360 / n（2 人 0/180、3 人 0/120/240、4 人 0/90/180/270）。
     * 基準軸＝警戒隊員的中心指向主威脅方向（最近交火點 → 隊友通報點 → 下一個圈中心），三者都沒有就 0。
     */
    @Nullable
    Float sectorYaw(AiPlayer self, long now) {
        if (now - engagedTick < SECTOR_RELEASE) return null;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        List<UUID> ids = new ArrayList<>();
        for (Map.Entry<UUID, Long> e : watchTick.entrySet()) {
            if (now - e.getValue() <= 10 && AiMatch.isAliveParticipant(e.getKey()) && !AiMatch.isDowned(e.getKey())
                && watchPos.get(e.getKey()).distanceToSqr(self.position()) < 30 * 30) ids.add(e.getKey()); // 分散在遠處的人各看各的
        }
        if (ids.size() < 2 || !ids.contains(self.getUUID())) return null;
        java.util.Collections.sort(ids);
        int n = ids.size(), idx = ids.indexOf(self.getUUID());
        if (now - sectorBaseAt >= 40) {
            sectorBaseAt = now;
            double cx = 0, cz = 0;
            for (UUID id : ids) {
                Vec3 p = watchPos.get(id);
                if (p != null) { cx += p.x; cz += p.z; }
            }
            cx /= n;
            cz /= n;
            Vec3 threat = lastCombatAt != null ? lastCombatAt : alertPoint;
            double tx, tz;
            boolean has = true;
            if (threat != null) { tx = threat.x; tz = threat.z; }
            else if (AiMatch.circle() != null) { tx = AiMatch.circle().nextX(); tz = AiMatch.circle().nextZ(); }
            else { tx = cx; tz = cz; has = false; }
            sectorBase = has && (tx - cx) * (tx - cx) + (tz - cz) * (tz - cz) > 1
                ? (float) (Math.atan2(tz - cz, tx - cx) * 57.29577951308232) - 90f : 0f;
        }
        return sectorOf(sectorBase, idx, n);
    }

    /** n 人均分四面八方時，第 idx 人負責的方位角。 */
    static float sectorOf(float base, int idx, int n) { return base + idx * (360f / n); }

    static TeamBlackboard of(UUID member) {
        long now = AiMatch.currentGameId();
        if (now != gameId) {
            SQUADS.clear();
            gameId = now;
        }
        return SQUADS.computeIfAbsent(TeamManager.get().teamKey(member), k -> new TeamBlackboard());
    }

    /** 把自己親眼看到的情報告訴隊友。 */
    void report(AiPlayer sender, AiSenses.Contact seen) {
        if (TeamManager.get().isSameTeam(seen.id, sender.getUUID())) return; // 敵我不分時認錯的隊友，不通報
        Report old = reports.get(seen.id);
        if (old != null && old.contact().seenTick >= seen.seenTick) return;
        reports.put(seen.id, new Report(seen.copyShared(), sender.getUUID(), sender.position()));
    }

    /** 收隊友的情報（比自己知道的新才收）。 */
    void receive(AiPlayer self, Map<UUID, AiSenses.Contact> contacts, long now) {
        reports.values().removeIf(r -> now - r.contact().seenTick > 200 || !AiMatch.isAliveParticipant(r.contact().id));
        for (Report r : reports.values()) {
            if (r.sender().equals(self.getUUID())) continue;

            AiSenses.Contact mine = contacts.get(r.contact().id);
            if (mine == null || (!mine.visible && mine.seenTick < r.contact().seenTick)) {
                contacts.put(r.contact().id, r.contact().copyShared());
            }
        }
    }

    /** 同隊還活著的 AI 隊友（含自己），固定順序。 */
    static List<AiPlayer> mates(AiPlayer self) {
        List<AiPlayer> out = new ArrayList<>();
        for (var p : self.serverLevel().players()) {
            if (p instanceof AiPlayer ai && AiMatch.isAliveParticipant(ai.getUUID())
                && (ai == self || TeamManager.get().isSameTeam(ai.getUUID(), self.getUUID()))) {
                out.add(ai);
            }
        }
        out.sort(java.util.Comparator.comparing(AiPlayer::getUUID));
        return out;
    }
}
