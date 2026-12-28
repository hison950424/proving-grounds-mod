package com.provinggrounds.modes.br.ai;

import com.provinggrounds.block.AltarBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.LrMedical;
import com.provinggrounds.compat.TaczBot;

import com.provinggrounds.core.ProneManager;
import com.provinggrounds.data.AltarLedger;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.AssaultSpecials;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialType;
import com.provinggrounds.special.SpecialUse;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 檔案: AiSupport.java
 * 目的: AI 的生存與合作：撤到掩體吃補品、扶隊友、撿復活牌到祭壇、分享物資、使用特殊道具。
 *       全部呼叫玩家用的同一套入口（使用物品、F 鍵扶起、祭壇；特殊道具直接施放，不用先拿起）。
 */
final class AiSupport {

    private final AiBrain brain;
    private final AiPlayer self;

    /** 血量低於這個比例算殘血。 */
    private static final float LOW_HEALTH = 0.35f;
    // 治療
    private boolean healing;
    private long smokeUntil, notBefore;
    @Nullable private Vec3 cover;
    private long coverUntil;
    private int useTicks = -1;
    private int useTotal;
    private int countBefore;
    private ItemStack medicine = ItemStack.EMPTY;
    /** 毒圈打藥時指定要用的那一格（-1 = 照缺血量挑）。 */
    private int forcedMedicine = -1;
    private long healStart;
    // 其他
    private long nextSpecial;
    private long nextRevive;

    /** 原地打藥（尋點超時保底）：離威脅夠遠時就算看得到也繼續讀。 */
    private boolean inPlace;
    /** 到掩體定位後蹲著讀條。 */
    private boolean healCrouch;
    /** 目前走向的掩體是對哪個威脅位置找的。 */
    private Vec3 coverThreat = Vec3.ZERO;
    /** 最後一次打藥結束（尋點超時從這之後重新算）。 */
    long healEndedAt = -1000;
    /** 本次補給是否先用護甲電池、是否在安全狀態（安全時缺 1 點就補）。 */
    private boolean preferBattery, healSafe, preferCore;
    /** 最後一次判定「空地沒有掩體也沒有煙、不能站樁補血」的時間（仲裁器看這個決定改邊退邊打）。 */
    long openFieldAt = -1000;
    static final int OPEN_FIELD_COOLDOWN = 40;
    /** 撤向掩體的前幾 tick：敵人還看得到就側身壓制後退，不把後背丟給他。 */
    static final int SIDESTEP_TICKS = 30;
    // 掩體定位微調
    @Nullable private Vec3 stopKey, stopPoint;
    private boolean nudged;
    private long nearSince = -1, stopStep = -1000;
    // 自認安全卻被同一槍線打到：往深處再退
    static final int SAFE_WINDOW = 40, DEEPEN_MAX = 2;
    static final double DEEPEN_STEP = 0.5, SAME_LANE_DEG = 35;
    private long safeTick = -1000;
    private Vec3 safeFrom = Vec3.ZERO;
    private int deepen;
    private boolean deepenPending;

    AiSupport(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── 治療 ─────────────────────────────────────────────────────────────────

    /**
     * 需要治療就開始。看得到敵人時（血量低於 35%）：10 格內有實心掩體就退過去打藥；沒掩體但有煙幕彈就丟煙原地打藥；
     * 沒掩體又沒煙（或沒藥）就不逃，繼續全力開火。看不到敵人時血量低於 75% 就找掩護補血，這裡本來就安全則原地蹲著打。
     */
    boolean startHealing(@Nullable AiSenses.Contact threat) {
        if (healing) return true;
        if (com.provinggrounds.special.ActionLock.cloaked(self)) return false; // 隱形斗篷期間不能用物品
        if (breacher() != null || ProneManager.isMidairDiving(self) || self.pranks.brainwashed()) return false; // 敵人貼臉：先打；洗腦：切不到藥
        float hp = self.getHealth() / self.getMaxHealth();
        double missingShield = com.provinggrounds.core.EvoShieldSystem.totalMissingShield(self);
        boolean visible = threat != null && threat.visible;
        // 安全狀態（看不到敵人、近 5 秒沒被敵人打到）：護盾與血量都補滿；交戰中維持原本門檻
        boolean safe = !visible && (brain.lastEnemyHit < 0 || brain.now - brain.lastEnemyHit > 100);
        boolean wantHeal = AiItems.countMedical(self) > 0
            && (safe ? self.getMaxHealth() - self.getHealth() >= 1 : hp < (visible ? LOW_HEALTH : 0.75f));
        boolean wantBattery = AiItems.countBatteries(self) > 0
            && missingShield >= (safe ? 1.0 : visible ? 35.0 : 20.0);
        // 進化核心：安全（看不到敵人、近 5 秒沒被打）、可以用、身上有就讀條（約 1.7 秒）
        preferCore = safe && AiItems.findCore(self) >= 0 && com.provinggrounds.core.EvoShieldSystem.coreUsable(self);
        preferBattery = wantBattery; // 電池優先於回血
        healSafe = safe;
        if (!wantHeal && !wantBattery && !preferCore) return false;
        if (preferCore && !wantHeal && !wantBattery && threat != null) return false; // 只為了讀核心：還有記得的敵人就不冒險
        if (brain.now - openFieldAt < OPEN_FIELD_COOLDOWN) return false; // 剛判定過空地沒辦法補：先邊退邊打
        Vec3 spot = null;
        smokeUntil = 0;
        notBefore = 0;
        if (visible) {
            Vec3 from = threat.predicted(brain.now);
            spot = brain.combat.coverPosition();
            if (spot == null) spot = findCoverNow(from);
            if (spot == null) { // 沒掩體：只有下得了煙才打藥
                if (specialIs(SpecialType.SMOKE_BURST) && useSpecial(Set.of(SpecialType.SMOKE_BURST), null)) {
                    notBefore = brain.now + 10;
                } else {
                    if (!brain.combat.throwSmoke(brain.combat.selfScreen(from))) {
                        openFieldAt = brain.now;
                        return false;
                    }
                    notBefore = brain.now + 22; // 低拋＋0.5 秒引爆
                }
                smokeUntil = brain.now + 260;
            }
        } else if (threat != null) {
            Vec3 from = threat.predicted(brain.now);
            spot = findCoverNow(from); // 開始打藥是一次性決定：當場找完
            if (spot == null && !safeHere(threatEyes(from))) { // 找不到掩體、這裡也不安全：不背對敵人逃跑、也不站樁
                openFieldAt = brain.now;
                return false;
            }
            useSpecialDecided(Set.of(SpecialType.SMOKE_BURST, SpecialType.SNOW_WALL), from);
        }
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        inPlace = spot == null && smokeUntil == 0; // 這裡本來就安全（看不到或夠遠）：原地蹲著打
        healCrouch = inPlace;
        cover = spot;
        coverThreat = threat == null ? Vec3.ZERO : threat.predicted(brain.now);
        coverUntil = brain.now + 80;
        return true;
    }

    // ── 打藥保底與貼臉反打 ────────────────────────────────────────────────────

    /** 自己親眼看到、貼到臉上的敵人（沒有回傳 null）。 */
    @Nullable
    AiSenses.Contact breacher() {
        double range = AiConfig.healBreachRange();
        if (range <= 0) return null;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        AiSenses.Contact best = null;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.visible || c.shared || AiMatch.isDowned(c.id) || c.pos.distanceToSqr(self.position()) > range * range) continue;
            if (best == null || c.pos.distanceToSqr(self.position()) < best.pos.distanceToSqr(self.position())) best = c;
        }
        return best;
    }

    /** 正在讀條（或原地準備讀條），不是還在跑向掩體。 */
    boolean reading() { return healing && (useTicks >= 0 || cover == null); }

    /** 威脅的眼睛位置：指定的主要威脅，加上小隊敵情表裡信心夠高、在範圍內的（最多再三筆）。只用情報。 */
    private List<Vec3> threatEyes(@Nullable Vec3 primary) {
        List<Vec3> out = new ArrayList<>();
        if (primary != null) out.add(primary.add(0, 1.6, 0));
        long now = brain.now;
        double range = AiConfig.reviveThreatRange();
        List<SquadIntel.SharedIntelEntry> known = new ArrayList<>(
            TeamBlackboard.of(self.getUUID()).enemies.active(now, AiConfig.coverThreatConfidence()));
        known.sort(Comparator.comparingDouble((SquadIntel.SharedIntelEntry e) -> -e.confidence(now)));
        int added = 0;
        for (SquadIntel.SharedIntelEntry e : known) {
            if (added >= 3) break;
            if (e.lastKnownPos.distanceToSqr(self.position()) > range * range
                || (primary != null && e.lastKnownPos.distanceToSqr(primary) < 3 * 3)) continue;
            out.add(e.lastKnownPos.add(0, 1.6, 0));
            added++;
        }
        // 槍線記憶（只有方向）：沒有已知主要威脅就拿主要槍線當第一筆，其餘依序補上
        for (ThreatLanes.Lane lane : brain.threat.lanes.active(now)) {
            Vec3 eye = self.position().add(lane.dir.scale(30)).add(0, 1.6, 0);
            boolean dup = false;
            for (Vec3 o : out) {
                Vec3 d = o.subtract(self.getEyePosition());
                if (ThreatLanes.angleDeg(new Vec3(d.x, 0, d.z), lane.dir) < ThreatLanes.MERGE_DEG) { dup = true; break; }
            }
            if (dup) continue;
            out.add(eye);
            if (out.size() >= 5) break;
        }
        return out;
    }

    /** 保底條件：目前位置對每筆威脅都沒有直視，或最近的威脅超過安全距離。 */
    private boolean safeHere(List<Vec3> eyes) {
        double far = AiConfig.healSafeDistance();
        Vec3 body = self.position().add(0, AiConfig.coverCrouchHeight(), 0);
        boolean allFar = true, allBlocked = true;
        for (Vec3 eye : eyes) {
            if (eye.distanceToSqr(self.getEyePosition()) <= far * far) allFar = false;
            if (!AiCover.blocked(self.serverLevel(), self, eye, body)) allBlocked = false;
        }
        return allFar || allBlocked;
    }

    /** 撤退找掩體找太久：目前位置還算安全就原地蹲下打藥。 */
    boolean startHealHere(@Nullable AiSenses.Contact threat) {
        if (com.provinggrounds.special.ActionLock.cloaked(self)) return false;
        if (ProneManager.isMidairDiving(self) || self.pranks.brainwashed()) return false; // 飛撲中不能打藥；洗腦：切不到藥
        if (healing || self.getMaxHealth() - self.getHealth() < 5 || AiItems.countMedical(self) == 0 || breacher() != null) return false;
        if (!safeHere(threatEyes(threat != null && threat.visible ? threat.predicted(brain.now) : null))) return false;
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        smokeUntil = 0;
        notBefore = 0;
        cover = null;
        inPlace = true;
        healCrouch = true;
        brain.nav.stop();
        return true;
    }

    /**
     * 走到掩體停靠點。到容許半徑內後用扇形三射線檢查，沒遮全就往掩體內側微調最多一次。
     * 回傳 true = 定位完成（不代表一定遮得住）。
     */
    boolean approachCover(Vec3 spot, Vec3 threat) {
        long now = brain.now;
        if (stopKey == null || stopKey.distanceToSqr(spot) > 0.01 || now - stopStep > 20) {
            stopKey = spot;
            stopPoint = spot;
            nudged = false;
            deepen = 0;
            deepenPending = false;
            nearSince = -1;
        }
        stopStep = now;
        Vec3 to = stopPoint == null ? spot : stopPoint;
        double dx = to.x - self.getX(), dz = to.z - self.getZ(), dy = Math.abs(to.y - self.getY());
        double h = Math.sqrt(dx * dx + dz * dz);
        double radius = nudged ? 0.3 : AiConfig.coverArriveRadius();
        if (h > radius || dy >= 1.8) {
            if (h < 1.6 && dy < 0.6) { // 最後一小段直接踩過去（尋路只到方塊中心附近）
                if (nearSince < 0) nearSince = now;
                if (now - nearSince > 20) return true; // 一直踩不到：就地算到位
                brain.move = new Vec3(dx / h, 0, dz / h);
                brain.sprint = false;
                brain.precisionStep = true;
                brain.moving();
            } else {
                nearSince = -1;
                brain.walkTo(to, radius);
            }
            return false;
        }
        Vec3 eye = threat.add(0, 1.6, 0);
        boolean covered = AiCover.fanBlocked(self.serverLevel(), self, self.position(), eye, AiConfig.coverCrouchHeight());
        if (covered && !deepenPending) {
            noteSafe(now, threat);
            return true;
        }
        if (!nudged) {
            // 被同一槍線打到要求再深入：每次多退 DEEPEN_STEP，不然照一般內縮深度
            double depth = deepenPending ? DEEPEN_STEP : AiConfig.coverInsetDepth();
            Vec3 deeper = AiCover.inset(self.serverLevel(), self, self.position(), eye, depth);
            if (deeper.distanceToSqr(self.position()) > 0.1 * 0.1 && brain.zoneSafe(deeper)) {
                nudged = true;
                deepenPending = false;
                stopPoint = deeper;
                nearSince = -1;
                return false;
            }
        }
        deepenPending = false; // 後面沒空間：就留在原地
        if (covered) noteSafe(now, threat);
        return true;
    }

    /** 記下「剛判定安全」的時間與當時的威脅位置（被打到時判斷是不是同一條槍線）。 */
    private void noteSafe(long now, Vec3 threat) {
        safeTick = now;
        safeFrom = threat;
    }

    /**
     * 自認安全（掩體停靠點已通過檢查）卻又被打到：如果來向與當時的威脅同一條槍線（夾角 {@link #SAME_LANE_DEG} 內），
     * 就往掩體深處再退一點（每個停靠點最多 {@link #DEEPEN_MAX} 次）。dir 是已套誤差的水平槍線方向。
     */
    void noteHitWhileSafe(Vec3 dir, long now) {
        if (now - safeTick > SAFE_WINDOW || deepen >= DEEPEN_MAX || stopKey == null || deepenPending) return;
        Vec3 toThreat = safeFrom.subtract(self.position()).multiply(1, 0, 1);
        Vec3 flat = dir.multiply(1, 0, 1);
        if (toThreat.lengthSqr() < 0.01 || flat.lengthSqr() < 0.01) return;
        if (ThreatLanes.angleDeg(toThreat, flat) > SAME_LANE_DEG) return;
        deepen++;
        deepenPending = true;
        nudged = false;
        safeTick = -1000;
    }

    /**
     * 毒圈裡跑不進安全區（照目前血量與速度會先倒地）、附近又沒有立即的敵人威脅：
     * 原地挑一個讀條來得及完成、淨回血最多的醫療品用掉，撐住再跑。
     */
    boolean startZoneHealing(Circle circle, @Nullable AiSenses.Contact threat) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        double dps = AiMatch.zoneDamagePerSecond();
        if (healing || dps <= 0 || self.pranks.brainwashed()) return false;
        if (threat != null && (threat.visible || (brain.now - threat.seenTick < 60 && threat.pos.distanceToSqr(self.position()) < 15 * 15))) return false;
        if (brain.senses.alert != null && brain.now - brain.senses.alert.tick() < 40) return false;
        double survive = self.getHealth() / dps; // 幾秒後倒地
        double need = Math.max(0, circle.distanceOutside(self.getX(), self.getZ())) / 5.0 + 1; // 持刀奔跑約每秒 5 格
        if (need < survive) return false;
        double missing = self.getMaxHealth() - self.getHealth();
        Inventory inv = self.getInventory();
        int best = -1;
        double bestGain = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
            double seconds = Math.max(20, LrMedical.useTicks(s)) / 20.0;
            if (seconds + 0.5 >= survive) continue; // 讀不完
            double gain = Math.min(AiItems.healAmount(s), missing + dps * seconds) - dps * seconds;
            if (gain > bestGain + 0.01) {
                bestGain = gain;
                best = i;
            }
        }
        // 打完也跑不進圈就別站著讀條，直接跑
        if (best < 0 || !AiZoneRun.healSaves(self.getHealth(), self.getMaxHealth(), dps, need, medicines(-1))) return false;
        forcedMedicine = best;
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        smokeUntil = 0;
        notBefore = 0;
        cover = null;
        brain.nav.stop();
        return true;
    }

    /** 身上的醫療品（每個一筆）；skip = 這一格少算一個（正在用的那個）。 */
    private List<AiZoneRun.Med> medicines(int skip) {
        List<AiZoneRun.Med> out = new ArrayList<>();
        Inventory inv = self.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
            int count = s.getCount() - (i == skip ? 1 : 0);
            for (int n = 0; n < count; n++) out.add(new AiZoneRun.Med(Math.max(20, LrMedical.useTicks(s)) / 20.0, AiItems.healAmount(s)));
        }
        return out;
    }

    /** 圈外打藥中：把手上這個讀完再跑，進不進得了圈（runSeconds = 跑進圈要幾秒）。 */
    boolean finishingSaves(double dps, double runSeconds) {
        if (!healing) return false;
        boolean started = useTicks >= 0; // 開始讀條後藥已經換到補品格
        int slot = started ? HotbarRules.HEAL : forcedMedicine;
        if (slot < 0) return false;
        ItemStack s = self.getInventory().getItem(slot);
        if (!AiItems.isMedical(s)) return false;
        double left = (started ? useTotal - useTicks : Math.max(20, LrMedical.useTicks(s)) + Math.max(0, notBefore - brain.now)) / 20.0;
        double hp = self.getHealth() - Math.max(0, left) * dps;
        return hp > 0 && AiZoneRun.healSaves(Math.min(self.getMaxHealth(), hp + AiItems.healAmount(s)), self.getMaxHealth(), dps, runSeconds,
            medicines(slot));
    }

    boolean isHealing() { return healing; }

    /** 貼臉威脅：中斷正在進行的非緊急打藥。 */
    void interruptHealing() {
        if (healing) stopHealing();
    }

    /** 被致盲或震暈：打藥中斷。 */
    void abortHealing() {
        if (healing) stopHealing();
    }

    /**
     * 圈外殘血保命：被看得到的敵人盯著時先往腳下丟煙／雪牆再打藥；沒被盯著就原地打。
     * 依 AI-2 → CAR → Surv12 挑第一個在倒地前讀得完的。
     */
    boolean startZonePriorityHeal(@Nullable AiSenses.Contact threat) {
        if (healing || self.pranks.brainwashed() || self.getMaxHealth() - self.getHealth() < 5 || breacher() != null) return false;
        double dps = AiMatch.zoneDamagePerSecond();
        double survive = dps > 0 ? self.getHealth() / dps : Double.MAX_VALUE;
        Inventory inv = self.getInventory();
        int best = -1;
        float bestAmount = Float.MAX_VALUE;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
            if (Math.max(20, LrMedical.useTicks(s)) / 20.0 + 0.3 >= survive) continue;
            float amount = AiItems.healAmount(s);
            if (amount < bestAmount) { // 回復量小＝讀條短
                bestAmount = amount;
                best = i;
            }
        }
        if (best < 0) return false;
        long wait = 0, smoke = 0;
        if (threat != null && threat.visible) {
            if (specialIs(SpecialType.SNOW_WALL) && useSpecial(Set.of(SpecialType.SNOW_WALL), threat.predicted(brain.now))) {
                wait = 10;
            } else if (specialIs(SpecialType.SMOKE_BURST) && useSpecial(Set.of(SpecialType.SMOKE_BURST), null)) {
                wait = 10;
            } else if (brain.combat.throwSmoke(brain.combat.selfScreen(threat.predicted(brain.now)))) {
                wait = 22;
            } else {
                return false; // 沒東西擋：先打或先跑
            }
            smoke = 260;
        }
        forcedMedicine = best;
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        notBefore = brain.now + wait;
        smokeUntil = smoke == 0 ? 0 : brain.now + smoke;
        cover = null;
        brain.nav.stop();
        return true;
    }

    /** 假撤退反殺：原地打回復量最小（讀條最短）的藥。沒藥或不缺血回傳 false。 */
    boolean startQuickHeal() {
        if (healing || self.pranks.brainwashed() || self.getMaxHealth() - self.getHealth() < 5 || breacher() != null) return false;
        Inventory inv = self.getInventory();
        int best = -1;
        float bestAmount = Float.MAX_VALUE;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
            float amount = AiItems.healAmount(s);
            if (amount < bestAmount) {
                bestAmount = amount;
                best = i;
            }
        }
        if (best < 0) return false;
        forcedMedicine = best;
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        smokeUntil = 0;
        notBefore = 0;
        cover = null;
        brain.nav.stop();
        return true;
    }

    /** 拉扯躲好之後原地補血：優先 CAR，其次 AI-2，再來才是 Surv12。沒藥或不缺血回傳 false。 */
    boolean startKiteHeal() {
        if (healing || self.pranks.brainwashed() || self.getMaxHealth() - self.getHealth() < 5 || breacher() != null) return false;
        Inventory inv = self.getInventory();
        int best = -1, bestRank = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
            float amount = AiItems.healAmount(s);
            // 只缺一點血時用 AI-2（20），不浪費讀條久的大包
            int rank = self.getMaxHealth() - self.getHealth() <= 25 && amount == 20 ? 4 : amount == 50 ? 3 : amount == 20 ? 2 : 1;
            if (rank > bestRank) {
                bestRank = rank;
                best = i;
            }
        }
        if (best < 0) return false;
        forcedMedicine = best;
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        smokeUntil = 0;
        notBefore = 0;
        cover = null;
        brain.nav.stop();
        return true;
    }

    /** 治療流程進行中回傳 true。 */
    boolean tickHealing(@Nullable AiSenses.Contact threat) {
        if (!healing) return false;
        // 讀條不會因為受傷被打斷（與玩家一致）；AI 自己決定放下藥反擊（貼臉、突襲）才會停
        // 敵人又看得到我（煙散了、掩體失效）：停止打藥、立刻回去戰鬥
        boolean covered = brain.now < smokeUntil || (cover != null && brain.now < coverUntil);
        boolean shielded = cover == null && smokeUntil == 0 ? hiddenFrom(threat) : covered;
        if (inPlace && threat != null) { // 原地保底打藥：離得夠遠就繼續讀
            double far = AiConfig.healSafeDistance();
            shielded |= threat.pos.distanceToSqr(self.position()) > far * far;
        }
        if (threat != null && threat.visible && !shielded && brain.now > notBefore) {
            stopHealing();
            return false;
        }
        if (brain.now < notBefore) return true; // 等煙擴散
        if (cover != null && brain.now - healStart > AiConfig.healTimeoutTicks()
            && safeHere(threatEyes(threat != null && threat.visible ? threat.predicted(brain.now) : null))) {
            cover = null; // 跑太久：目前位置安全就原地打
            inPlace = true;
            healCrouch = true;
            brain.nav.stop();
        }
        if (cover != null && brain.now < coverUntil) {
            // 前 1.5 秒敵人還看得到時：槍口對著敵人邊側身後退邊點射壓制，不把後背丟給敵人；之後才拿刀快跑
            boolean sideStep = threat != null && threat.visible && brain.now - healStart < SIDESTEP_TICKS
                && brain.combat.bestGunSlot(threat.pos.distanceTo(self.position())) >= 0;
            if (sideStep) {
                brain.combat.suppress(threat);
            } else if (self.getInventory().getItem(HotbarRules.PISTOL).isEmpty()) {
                cover = null;
            } else {
                brain.select(HotbarRules.PISTOL, AiBrain.Prio.USE);
            }
            if (cover != null && !approachCover(cover, coverThreat) && !brain.nav.failed()) return true;
            healCrouch = true;
            cover = null;
            brain.acceptRefusal(); // 掩體走不到就原地（下面會檢查有沒有遮蔽）
        }
        if (healCrouch) brain.forceCrouch = true;
        if (useTicks < 0) {
            if (self.pranks.brainwashed()) { // 還沒拿出藥就被洗腦
                stopHealing();
                return false;
            }
            // 無掩體不開補：要確認自己跟已知敵人之間有實心方塊擋著（或有自己放的煙、或是毒圈保命等特例）才掏藥
            if (forcedMedicine < 0 && !inPlace && smokeUntil == 0 && !shieldedNow(threat)) {
                openFieldAt = brain.now;
                stopHealing();
                return false;
            }
            int from = chooseMedicine();
            if (from < 0) {
                stopHealing();
                return false;
            }
            brain.select(HotbarRules.HEAL, AiBrain.Prio.USE);
            HotbarRules.wheelSelect(self, HotbarRules.HEAL, from);
            ItemStack s = self.getInventory().getItem(HotbarRules.HEAL);
            if (!AiItems.isMedical(s) && !AiItems.isBattery(s) && !AiItems.isCore(s)) {
                stopHealing();
                return false;
            }
            medicine = s.copyWithCount(1);
            countBefore = s.getCount();
            useTotal = AiItems.isBattery(s) || AiItems.isCore(s) ? s.getUseDuration() : Math.max(20, LrMedical.useTicks(s));
            useTicks = 0;
            self.gameMode.useItem(self, self.serverLevel(), s, InteractionHand.MAIN_HAND);
            return true;
        }
        useTicks++;
        if (threat != null) brain.lookAt(threat.predicted(brain.now).add(0, 1.4, 0));
        if (threat != null) crouchBehind(threat.predicted(brain.now));
        else if (brain.threat.valid()) crouchBehind(brain.threat.pos);
        ItemStack held = self.getInventory().getItem(HotbarRules.HEAL);
        if (AiItems.isCore(medicine)) { // 進化核心：讀條到時間自己消耗；身上換走、不能用了才停
            if (!self.isUsingItem() || !AiItems.isCore(held) || !com.provinggrounds.core.EvoShieldSystem.coreUsable(self)) stopHealing();
            return true;
        }
        if (AiItems.isBattery(medicine)) {
            if (!self.isUsingItem() || com.provinggrounds.core.EvoShieldSystem.totalMissingShield(self) <= 1e-3 || !AiItems.isBattery(held)) {
                stopHealing();
            }
            return true;
        }
        boolean consumed = held.isEmpty() || held.getCount() < countBefore || !ItemStack.isSameItemSameTags(held, medicine);
        if (consumed) {
            stopHealing();
        } else if (useTicks > useTotal + 10) {
            // 模組沒有自己結算時：讀條時間已到，照同樣數值消耗一個並回血
            float amount = AiItems.healAmount(held);
            self.stopUsingItem();
            if (amount > 0) {
                held.shrink(1);
                self.heal(amount);
            }
            stopHealing();
        }
        return true;
    }

    /** 自己跟所有已知敵人之間都有方塊擋住。沒有已知威脅回傳 true。 */
    private boolean shieldedNow(@Nullable AiSenses.Contact threat) {
        return AiCover.shielded(self.serverLevel(), self, self.position(),
            threatEyes(threat != null && (threat.visible || brain.now - threat.seenTick < 100) ? threat.predicted(brain.now) : null));
    }

    private boolean hiddenFrom(@Nullable AiSenses.Contact threat) {
        return threat == null || hidden(threat.predicted(brain.now), self.position().add(0, 0.9, 0));
    }

    private void stopHealing() {
        healing = false;
        useTicks = -1;
        forcedMedicine = -1;
        cover = null;
        inPlace = false;
        healCrouch = false;
        healEndedAt = brain.now;
        self.stopUsingItem();
    }

    /** 依缺血量挑醫療品；若優先缺護盾或無缺血則選護甲電池。 */
    private int chooseMedicine() {
        if (preferCore && forcedMedicine < 0) {
            int core = AiItems.findCore(self);
            if (core >= 0) return core;
        }
        if (forcedMedicine >= 0 && (AiItems.isMedical(self.getInventory().getItem(forcedMedicine))
                || AiItems.isBattery(self.getInventory().getItem(forcedMedicine)))) return forcedMedicine;
        float missing = self.getMaxHealth() - self.getHealth();
        Inventory inv = self.getInventory();
        // 優先級：護甲電池 > 回血
        if (preferBattery) {
            for (int i = 0; i < 36; i++) {
                if (AiItems.usable(self, i) && AiItems.isBattery(inv.getItem(i))) return i;
            }
        }
        int best = -1;
        double bestScore = Double.MAX_VALUE;
        if (missing >= (healSafe ? 1 : 5)) {
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
                double score = Math.abs(AiItems.healAmount(s) - missing);
                if (score < bestScore) {
                    bestScore = score;
                    best = i;
                }
            }
        }
        if (best >= 0) return best;
        if (com.provinggrounds.core.EvoShieldSystem.totalMissingShield(self) >= (healSafe ? 1.0 : 15.0)) {
            for (int i = 0; i < 36; i++) {
                if (AiItems.usable(self, i) && AiItems.isBattery(inv.getItem(i))) return i;
            }
        }
        return -1;
    }

    private static final int[] COVER_RINGS = { 3, 6, 10 };

    /** 一次掩體搜尋的進度（射線用完就停在這裡，下一 tick 接著找）與結果快取。 */
    static final class CoverScan {
        private Vec3 threat = Vec3.ZERO, origin = Vec3.ZERO;
        private List<Vec3> eyes = List.of();
        private double minDist;
        private int next, start, goodAt = -1;
        @Nullable private Cover best;
        private boolean running;
        private long doneAt = -1000, lastStep = -1000;
        @Nullable private Vec3 result;

        /** 還沒找完（回傳的 null 不代表附近沒有掩體）。 */
        boolean pending() { return running; }
    }

    /** 一般用的掩體搜尋進度。 */
    private final CoverScan scan = new CoverScan();
    /** 第二組搜尋進度：兩個呼叫端交替、威脅方向不同時各用各的，不互相打斷重頭掃（S3）。 */
    private final CoverScan scanAlt = new CoverScan();
    private CoverScan lastScan = scan;

    boolean coverPending() { return lastScan.pending(); }

    /** 找附近一個敵人看不到的站位。回傳 null 而 coverPending() 為 true 代表還在分幀搜尋。 */
    @Nullable
    Vec3 findCover(Vec3 threat) {
        CoverScan s = scan;
        if (scan.running && brain.now - scan.lastStep <= 10 && scan.threat.distanceToSqr(threat) >= 4 * 4) s = scanAlt;
        lastScan = s;
        return findCover(s, threat, 0);
    }

    /**
     * 純規則：新威脅相對自己的水平方向與舊威脅夾角是否超過門檻（度）。
     * 任一方向太近（不到 0.5 格）算沒有方向資訊，不作廢。
     */
    static boolean threatTurned(Vec3 self, Vec3 oldThreat, Vec3 newThreat, double degrees) {
        double ax = oldThreat.x - self.x, az = oldThreat.z - self.z;
        double bx = newThreat.x - self.x, bz = newThreat.z - self.z;
        double la = Math.hypot(ax, az), lb = Math.hypot(bx, bz);
        if (la < 0.5 || lb < 0.5) return false;
        double cos = (ax * bx + az * bz) / (la * lb);
        return cos < Math.cos(Math.toRadians(degrees));
    }

    /** minDist = 掩體離威脅至少幾格。 */
    @Nullable
    Vec3 findCover(CoverScan s, Vec3 threat, double minDist) {
        long now = brain.now;
        boolean same = s.threat.distanceToSqr(threat) < 4 * 4 && s.origin.distanceToSqr(self.position()) < 3 * 3
            && Math.abs(s.minDist - minDist) < 3;
        if (same && !s.running && now - s.doneAt < AiConfig.searchCacheTicks()) return s.result; // 快取
        if (!same || !s.running || now - s.lastStep > 10) { // 重新開始
            s.threat = threat;
            s.eyes = threatEyes(threat);
            s.origin = self.position();
            s.minDist = minDist;
            s.next = 0;
            s.goodAt = -1;
            s.best = null;
            s.start = self.getRandom().nextInt(12);
            s.running = true;
        }
        s.lastStep = now;
        while (s.next < COVER_RINGS.length * 12) {
            if (!brain.rays.available(now)) return null; // 射線用完：下一 tick 繼續
            Cover c = coverCandidate(s.origin, s.eyes, s.start, s.next++);
            if (c == null || c.stop.distanceTo(s.threat) < s.minDist) continue;
            if (c.blocked >= c.total) return done(s, c.stop); // 全部槍線都擋得住
            if (s.best == null || c.blocked > s.best.blocked) s.best = c;
            if (s.goodAt < 0 && enoughCover(s.best.blocked, c.total)) s.goodAt = s.next; // 已找到擋住兩筆以上的：再多看一圈
            if (s.goodAt >= 0 && s.next >= s.goodAt + EXTRA_LAP) break;
        }
        return done(s, s.best == null ? null : s.best.stop); // 沒有全擋的：用擋住最多（至少擋住主要威脅）的
    }

    @Nullable
    private Vec3 done(CoverScan s, @Nullable Vec3 result) {
        s.running = false;
        s.doneAt = brain.now;
        s.result = result;
        return result;
    }

    /** 找到擋住至少兩筆槍線的掩體後，再多看幾個候選點（一圈 12 個）沒有更好的就收工。 */
    private static final int EXTRA_LAP = 12;

    /** 純規則：多方向槍線時，已擋住 2 筆以上（而且不是只有 1 筆槍線）就算夠好。 */
    static boolean enoughCover(int blocked, int total) {
        return total >= 2 && blocked >= 2;
    }

    /** 不分幀一次找完（只給受擊、開始打藥、致盲這種偶發的一次性決定用）。 */
    @Nullable
    Vec3 findCoverNow(Vec3 threat) {
        List<Vec3> eyes = threatEyes(threat);
        Vec3 origin = self.position();
        int start = self.getRandom().nextInt(12);
        Cover best = null;
        int goodAt = -1;
        for (int i = 0; i < COVER_RINGS.length * 12; i++) {
            Cover c = coverCandidate(origin, eyes, start, i);
            if (c == null) continue;
            if (c.blocked >= c.total) return c.stop;
            if (best == null || c.blocked > best.blocked) best = c;
            if (goodAt < 0 && enoughCover(best.blocked, c.total)) goodAt = i;
            if (goodAt >= 0 && i >= goodAt + EXTRA_LAP) break;
        }
        return best == null ? null : best.stop;
    }

    /**
     * 第 index 個候選點合格就回傳停靠點（已往掩體內側縮）。eyes 第一筆是主要威脅。
     * 先做不花射線的檢查，再要求每筆威脅的扇形三射線都被擋住。
     */
    /** 掩體候選：停靠點、擋住幾筆威脅（第一筆主要威脅一定要擋住）、共幾筆。 */
    private record Cover(Vec3 stop, int blocked, int total) {}

    @Nullable
    private Cover coverCandidate(Vec3 origin, List<Vec3> eyes, int start, int index) {
        int radius = COVER_RINGS[index / 12];
        double a = (start + index % 12) * Math.PI / 6;
        BlockPos p = AiNavigator.standPos(self.serverLevel(), origin.x + Math.cos(a) * radius, origin.y, origin.z + Math.sin(a) * radius);
        if (p == null || Math.abs(p.getY() - origin.y) > 3) return null;
        Vec3 at = Vec3.atBottomCenterOf(p);
        if (!brain.zoneSafe(at) || brain.board.banned(p, brain.now)) return null; // 掩體一律在安全區內、不挑走不到的
        Vec3 eye = eyes.get(0);
        Vec3 stop = AiCover.inset(self.serverLevel(), self, at, eye);
        if (!brain.zoneSafe(stop)) stop = at;
        // 打藥、撤退、躲藏至少要矮掩體（蹲著遮得住）
        AiCover.CoverTier tier = AiCover.tierAt(self.serverLevel(), stop, eye, 2.0, AiConfig.coverCrouchHeight());
        if (tier.ordinal() < AiCover.CoverTier.TIER_1_CROUCH.ordinal()) return null;
        // 全身掩體看站姿眼高，矮掩體看蹲姿眼高
        double height = tier == AiCover.CoverTier.TIER_2_FULL ? AiCover.STAND_EYE : AiConfig.coverCrouchHeight();
        int blocked = 0;
        for (int i = 0; i < eyes.size(); i++) {
            brain.rays.spend(brain.now, 6); // 扇形三條＋肩膀左右與腿腳三條
            if (AiCover.fanBlocked(self.serverLevel(), self, stop, eyes.get(i), height)) blocked++;
            else if (i == 0) return null; // 主要威脅一定要擋住
        }
        return new Cover(stop, blocked, eyes.size());
    }

    boolean hasCover() { return cover != null; }

    @Nullable
    Vec3 coverPos() { return cover; }

    boolean moveToCover(Vec3 threat) {
        // 換方向的新威脅：舊掩體多半擋不到，作廢重找，不要先走過去才發現（S3）
        if (cover != null && brain.now <= coverUntil
            && threatTurned(self.position(), coverThreat, threat, AiTuning.COVER_REDIRECT_DEGREES)) {
            cover = null;
        }
        if (cover == null || brain.now > coverUntil) {
            Vec3 found = findCover(threat);
            if (!coverPending()) { // 還在找：先沿用舊的掩體
                cover = found;
                coverThreat = threat;
                coverUntil = brain.now + 60;
            }
        }
        if (cover == null) return false;
        boolean arrived = approachCover(cover, threat);
        if (arrived) {
            crouchBehind(threat);
            Vec3 eye = threat.add(0, 1.6, 0);
            if (!AiCover.fanBlocked(self.serverLevel(), self, self.position(), eye, AiConfig.coverCrouchHeight())) {
                brain.forceCrouch = true; // 沒遮全：蹲低
                if (!hidden(threat, self.position().add(0, AiConfig.coverCrouchHeight(), 0))) coverUntil = brain.now; // 正中都擋不住：重找
            }
        }
        return !arrived;
    }

    /** 目前位置對這個威脅只有矮掩體時蹲下。 */
    void crouchBehind(Vec3 threat) {
        if (AiCover.tierAt(self.serverLevel(), self.position(), threat.add(0, 1.6, 0), 2.0, AiConfig.coverCrouchHeight())
            == AiCover.CoverTier.TIER_1_CROUCH) brain.forceCrouch = true;
    }

    // ── 倒地與扶人 ───────────────────────────────────────────────────────────

    /** 倒地：放棄所有救援目標，只求活命——爬到敵人打不到的掩體後面躺好等隊友。 */
    void tickDowned() {
        brain.combat.dropThrow(); // 掐著雷倒地：鬆手掉在腳邊
        stopHealing();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (AiMatch.isSelfReviving(self.getUUID()) || AiMatch.isBeingRevived(self.getUUID())) { // 被扶中：完全不動
            cover = null;
            brain.nav.stop();
            return;
        }
        if (specialIs(SpecialType.FIRST_AID_SHOT)) {
            SpecialUse.useNow(self);
            return;
        }
        if (brain.rescue.tickDownedCrawl()) return; // 有報點：爬向背敵側的掩體
        Vec3 threat = lastThreat();
        if (threat == null || hidden(threat, self.position().add(0, 0.4, 0))) {
            brain.nav.stop(); // 沒有威脅方向或已經在掩體後：不動，減少暴露
            return;
        }
        if (cover == null || brain.now > coverUntil || !hidden(threat, cover.add(0, 0.4, 0))) {
            Vec3 found = findCover(threat);
            if (!coverPending()) { // 還在找：先沿用舊的
                cover = found;
                coverUntil = brain.now + 100;
            }
        }
        if (cover != null) {
            brain.walkTo(cover, 0.5);
            brain.sprint = false;
        }
    }

    /** 敵人最後被看到（或打過來）的大概位置。 */
    @Nullable
    private Vec3 lastThreat() {
        AiSenses.Contact latest = null;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (brain.now - c.seenTick < 200 && (latest == null || c.seenTick > latest.seenTick)) latest = c;
        }
        if (latest != null) return latest.pos;
        AiSenses.Alert a = brain.senses.alert;
        return a == null ? null : self.position().add(a.dir().scale(20));
    }

    private boolean hidden(Vec3 threat, Vec3 point) {
        return self.serverLevel().clip(new ClipContext(threat.add(0, 1.6, 0), point,
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).getType() != HitResult.Type.MISS;
    }

    void delayRevive(long until) {
        nextRevive = until;
    }

    /** 正在扶隊友：每 tick 站定、準心固定對著隊友，直到扶起完成或中斷。 */
    boolean tickReviveLock() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        java.util.UUID id = AiMatch.reviveTargetOf(self.getUUID());
        if (id == null) return false;
        ServerPlayer mate = self.server.getPlayerList().getPlayer(id);
        if (mate == null) return false;
        DownedAlertInfo info = TeamBlackboard.of(self.getUUID()).downed.get(id);
        if (reviveDanger(info != null && brain.rescue.dying(info))) { // 扶人中遇到危險：立刻放手，讓閃避與反擊接手（瀕死者只有雷、火、毒才放手）
            AiMatch.interruptProgress(self);
            delayRevive(brain.now + 40);
            return false;
        }
        if (healing) stopHealing();
        self.stopUsingItem();
        TaczBot.aim(self, false);
        brain.nav.stop();
        brain.rescue.noteReading();
        if (brain.rescue.proneReading(id)) brain.wantProne = true;
        if (info != null) {
            if (!brain.wantProne) crouchBehind(info.attackerPos); // 矮掩體後蹲著拉人
            if (brain.arbitrator.abortReading(info)) { // 煙快散或敵人繞出視線：主動中斷
                AiMatch.interruptProgress(self);
                delayRevive(brain.now + 40);
                return false;
            }
        }
        brain.snapLookPrecise(mate.position().add(0, Math.min(0.5, mate.getBbHeight() * 0.5), 0));
        // 讀條中只轉頭（身體與準心仍對著隊友，不影響讀條）：左右小幅掃視周圍
        self.setYHeadRot(self.getYRot() + (float) Math.sin(brain.now * 0.09 + self.getId()) * 40f);
        if (specialIs(SpecialType.FIRST_AID_SHOT)) SpecialUse.useNow(self);
        return true;
    }

    /**
     * 扶人的危險判斷（開始與中斷共用）：手榴彈快落下、著火中毒、直接中彈、看到敵人進入 25 格。
     * 倒地者瀕死（dying）時只有雷、火、毒會中斷，「看得到敵人」與「剛中彈」不放手。
     */
    boolean reviveDanger(boolean dying) {
        long now = brain.now;
        boolean hazard = self.isOnFire() || self.hasEffect(net.minecraft.world.effect.MobEffects.POISON) || self.hasEffect(net.minecraft.world.effect.MobEffects.WITHER);
        boolean grenade = now % 2 == 0 && brain.hearing.grenadeThreat();
        boolean hit = brain.lastEnemyHit >= 0 && now - brain.lastEnemyHit <= 10;
        boolean seen = false;
        if (!dying) {
            for (AiSenses.Contact c : brain.senses.contacts.values()) {
                if (c.visible && !c.shared && !c.rough && c.pos.distanceToSqr(self.position()) <= 25 * 25) { seen = true; break; }
            }
        }
        return dangerRule(dying, hazard || grenade, hit, seen);
    }

    /** 純規則：hazard＝雷、火、毒；瀕死時只有 hazard 會中斷。 */
    static boolean dangerRule(boolean dying, boolean hazard, boolean hit, boolean seen) {
        return hazard || (!dying && (hit || seen));
    }

    boolean reviveDelayed() { return brain.now < nextRevive; }

    /** 有隊友的復活牌要處理（手上有，或掉在地上）。 */
    boolean cardsPending() {
        if (AiMatch.arena()) return false; // 復活牌只有大逃殺有
        BattleRoyaleMode br = BattleRoyaleMode.get();
        return br.teamHeldCards(self.getUUID()) > 0 || !br.teamGroundCards(self.getUUID()).isEmpty();
    }

    /** 前往祭壇的最低自衛門檻：一把主武器＋至少一個彈匣的備彈，加上任一件護甲（或血量 60% 以上且有藥）。 */
    boolean combatReady() {
        boolean gun = false;
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack s = self.getInventory().getItem(slot);
            if (!AiItems.isGun(s) || AiItems.gunType(s).equals("pistol")) continue;
            int magazine = Math.max(1, GunCompat.magazineSize(s));
            if (AiItems.reserve(self, s) >= magazine) gun = true;
        }
        if (!gun) return false;
        for (ItemStack s : self.getArmorSlots()) if (s.getItem() instanceof ArmorItem) return true;
        return self.getHealth() >= self.getMaxHealth() * 0.6f && AiItems.countMedical(self) >= 1;
    }

    /** 最後一圈、沒箱子可搜、牌快過期：允許沒裝備硬撿。 */
    private boolean desperate(Vec3 card) {
        Circle circle = AiMatch.circle();
        return circle != null && circle.inFinal() && brain.loot.target() == null && BattleRoyaleMode.get().cardSecondsLeft(card) < 12;
    }

    /** 撿隊友的復活牌、帶到祭壇復活。 */
    boolean tickCards() {
        if (AiMatch.arena()) return false;
        if (self.pranks.brainwashed()) return false; // 洗腦：不能撿牌與讀祭壇
        BattleRoyaleMode br = BattleRoyaleMode.get();
        Circle circle = AiMatch.circle();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        if (br.teamHeldCards(self.getUUID()) > 0) {
            if (!combatReady()) return false;
            BlockPos altar = nearestAltar(br.getMap(), circle);
        if (altar != null && !self.serverLevel().isLoaded(altar)) {
            brain.travelFlat(Vec3.atBottomCenterOf(altar), 4);
            return true;
        }
            if (altar == null) return false;
            Vec3 at = Vec3.atBottomCenterOf(altar);
            double h = Math.sqrt(Math.pow(at.x - self.getX(), 2) + Math.pow(at.z - self.getZ(), 2));
            Vec3 look = at.add(0, 0.8, 0);
            if (h > 2.4 || !seesAltar(altar, look)) {
                brain.travel(at, h > 2.4 ? 1.8 : 1.0);
                return true;
            }
            if (self.serverLevel().getBlockEntity(altar) instanceof AltarBlockEntity a && !a.isReady()) return false;
            // 站定、對準、開始讀條，之後由 INTERACTING_ALTAR 鎖定接手
            brain.nav.stop();
            brain.move = Vec3.ZERO;
            brain.holdStill();
            brain.snapLookPrecise(look);
            br.onAltarUse(self, altar);
            if (AiMatch.isReadingAltar(self.getUUID())) {
                brain.board.altar = altar.immutable();
                brain.board.altarStart = brain.now;
            }
            return true;
        }
        for (Vec3 card : br.teamGroundCards(self.getUUID())) {
            if (card.distanceTo(self.position()) >= 70 || (circle != null && circle.isOutside(card.x, card.z))) continue;
            boolean ready = combatReady();
            if (!ready && !desperate(card)) continue;
            TeamDangerZoneMap.Zone zone = squad.dangers.at(card.x, card.z, brain.now);
            if (zone != null && squad.mode != SquadMode.FULL && brain.now - zone.lastActivity < 200) {
                watchZone(zone.center);
                return true;
            }
            // 摸牌前放煙掩護
            if ((zone != null || !ready) && card.distanceTo(self.position()) < 14) {
                Long smoked = squad.rescueSmoke.get(self.getUUID());
                if ((smoked == null || brain.now - smoked > 400) && brain.combat.throwSmoke(card)) {
                    squad.rescueSmoke.put(self.getUUID(), brain.now);
                    return true;
                }
            }
            brain.travel(card, 0.4);
            return true;
        }
        return false;
    }

    /** 熱區裡還有動靜：退到熱區外 32 格架槍觀察。 */
    private void watchZone(Vec3 center) {
        Vec3 away = new Vec3(self.getX() - center.x, 0, self.getZ() - center.z);
        away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
        double dist = Math.hypot(self.getX() - center.x, self.getZ() - center.z);
        if (dist < 30 || dist > 40) {
            Vec3 spot = center.add(away.scale(33));
            brain.travelFlat(spot, 2);
            return;
        }
        int gun = brain.combat.bestGunSlot(32);
        if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
        brain.holdStill();
        brain.wantCrouch = true;
        brain.lookAt(new Vec3(center.x, self.getEyeY(), center.z));
    }

    private boolean seesAltar(BlockPos altar, Vec3 look) {
        var hit = self.serverLevel().clip(new ClipContext(self.getEyePosition(), look, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(altar) || hit.getBlockPos().equals(altar.above());
    }

    @Nullable
    private BlockPos nearestAltar(@Nullable MapRegistry.BRMap map, @Nullable Circle circle) {
        if (map == null) return null;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : AltarLedger.get(self.server).entries()) {
            double mx = pos.getX() - map.centerX, mz = pos.getZ() - map.centerZ;
            if (mx * mx + mz * mz > (map.radius + 32) * (map.radius + 32)) continue;
            if (circle != null && circle.started() && circle.isOutside(pos.getX(), pos.getZ())) continue;
            if (TeamBlackboard.of(self.getUUID()).dangers.inside(pos.getX(), pos.getZ(), brain.now)) continue; // 剛打過的祭壇不回去
            double d = pos.distSqr(self.blockPosition());
            if (d < bestDist) {
                bestDist = d;
                best = pos;
            }
        }
        return best;
    }

    // ── 閒置：修護甲、分享物資 ───────────────────────────────────────────────

    private static final Set<SpecialType> SCANNERS = Set.of(SpecialType.ENEMY_SCANNER_BASIC, SpecialType.ENEMY_SCANNER,
        SpecialType.ENEMY_SCANNER_PLUS, SpecialType.BLAST_SCANNER_BASIC, SpecialType.BLAST_SCANNER, SpecialType.BLAST_SCANNER_PLUS,
        SpecialType.RADAR_PULSE, SpecialType.DRONE, SpecialType.XRAY);

    /** AI 會用的特殊道具（不會用的不撿，免得佔住唯一的特殊道具欄）。 */
    static boolean canUse(@Nullable SpecialType type) {
        if (type == null) return false;
        return SCANNERS.contains(type) || switch (type) {
            case SMOKE_BURST, SNOW_WALL, SHIELD_BUBBLE, TOTEM, ROOT_ORB, GAS_GRENADE, WIND_BOMB, MAGNET_GRENADE, THOR_HAMMER,
                 THOR_HAMMER_PLUS, SPACE_SWAPPER, CRUDE_SWAPPER, BRAINWASH, BLIND_ORB, OVERHEAT_CURSE, MISFIRE_CURSE,
                 KNOCKBACK_SHIELD, FIRE_DRILL, LAND_MINE, FIRE_MINE, SHOCK_MINE, RECON_MINE, ZONE_SHELTER, ADRENALINE,
                 FIRST_AID_SHOT, ARMOR_REPAIR, ARMOR_REPAIR_PLUS, FLARE_GUN,
                 DASH, GRAPPLE_HOOK, GIANT_FORM, SHRINK_FORM, UPDRAFT, SPRING_PAD,
                 BOMB_PACK, DRAGON_BOMB, CHICKEN_STRIKE, BLACK_HOLE, FREEZE_BOMB, FIRE_WALL, STATIC_COIL, SONIC_BOMB,
                 SLOW_BALL, STINK_BOMB, ACID_RAIN, SNOW_STORM, QUICK_CEMENT, FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE,
                 AIMBOT, REFLECT_SHIELD, FAKE_CORPSE, FAKE_SOUND, FAKE_FLARE,
                 BIG_HEAD, KEYBOARD_WET, GO_TO_SLEEP, BLIND_SNIPER, HEAVY_GUN, EMPTY_MAG, HIGH_SENSITIVITY, FLOOR_LOOK, SERVER_LAG,
                 SHOELACE, VIEW_SWAP,
                 PHASE_TUNNEL, INVIS_CLOAK, SILENT_BOOTS, SPRING_SHOES, DECOY, RECALL, RECALL_PLUS, COCKROACH, LOOK_UP_ONE,
                 FAKE_CRATE_LOW, FAKE_CRATE_MID, FAKE_CRATE_HIGH -> true;
            default -> false;
        };
    }

    void idle(@Nullable AiSenses.Contact target) {
        // 手上沒有敵人情報、落地裝備一下之後：開偵測器找人；偵查地雷放在路上
        boolean noIntel = target == null || (!target.visible && brain.now - target.seenTick > 100);
        if (noIntel && brain.now - brain.landedAt > 400) useSpecial(SCANNERS, null);
        if (noIntel && self.onGround() && brain.now - brain.landedAt > 400) useSpecial(Set.of(SpecialType.RECON_MINE), null);
        if (specialIs(SpecialType.ARMOR_REPAIR) || specialIs(SpecialType.ARMOR_REPAIR_PLUS)) {
            if (com.provinggrounds.core.EvoShieldSystem.totalMissingShield(self) >= 20.0 || self.getHealth() < self.getMaxHealth() * 0.6) { // 護盾或血量缺很多才用（鳳凰修復包要讀條，只在閒置時用）
                useSpecial(Set.of(SpecialType.ARMOR_REPAIR, SpecialType.ARMOR_REPAIR_PLUS), null);
            }
        }
        if (specialIs(SpecialType.FLARE_GUN)) useSpecial(Set.of(SpecialType.FLARE_GUN), null);
        if (noIntel && brain.now - brain.landedAt > 400) useSpecial(Set.of(SpecialType.FAKE_FLARE), null);
        if (noIntel && self.onGround() && brain.now - brain.landedAt > 400 && !self.serverLevel().canSeeSky(self.blockPosition())) { // 假箱放在室內才像真的
            useSpecial(Set.of(SpecialType.FAKE_CRATE_LOW, SpecialType.FAKE_CRATE_MID, SpecialType.FAKE_CRATE_HIGH), null);
        }
        if (healing) useSpecial(Set.of(SpecialType.FAKE_SOUND), null); // 打藥時用假聲把敵人引開
        if (noIntel && !healing) planTripwire();
        if ((brain.now + self.getId()) % 100 == 0 && !AiMatch.arena()) share(); // 團隊模式的裝備與份數由模式管，不互相送
    }

    /** 把多餘的醫療品、對方槍的子彈、比對方好的備用護甲交給身邊的隊友。 */
    private void share() {
        Inventory inv = self.getInventory();
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate == self || mate.distanceTo(self) > 4 || AiMatch.isDowned(mate.getUUID())) continue;
            boolean mateNeedsMed = AiItems.countMedical(mate) == 0 && AiItems.countMedical(self) >= 2;
            for (int i = 3; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || !AiItems.usable(self, i)) continue;
                if (mateNeedsMed && AiItems.isMedical(s)) {
                    brain.loot.give(mate, s, 1);
                    return; // 一次丟一件
                } else if (matchesGun(self, s) && starving(mate, s) && s.getCount() > 1) { // 同口徑只在隊友快沒子彈時分一半
                    brain.loot.give(mate, s, s.getCount() / 2);
                    return;
                } else if (!matchesGun(self, s) && matchesGun(mate, s) && AiLoot.wants(mate, s)) {
                    brain.loot.give(mate, s, s.getCount());
                    return;
                } else if (s.getItem() instanceof ArmorItem && AiLoot.wants(mate, s)) {
                    brain.loot.give(mate, s, 1);
                    return;
                }
            }
        }
    }

    /** 隊友拿著吃這種子彈的槍，備彈不到一個彈匣。 */
    private static boolean starving(AiPlayer p, ItemStack ammo) {
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            ItemStack gun = p.getInventory().getItem(slot);
            if (TaczBot.isAmmoFor(gun, ammo) && AiItems.reserve(p, gun) < Math.max(5, GunCompat.magazineSize(gun))) return true;
        }
        return false;
    }

    private static boolean matchesGun(AiPlayer p, ItemStack ammo) {
        for (int slot = HotbarRules.LARGE_A; slot <= HotbarRules.LARGE_B; slot++) {
            if (TaczBot.isAmmoFor(p.getInventory().getItem(slot), ammo)) return true;
        }
        return false;
    }


    // ── 特殊道具 ─────────────────────────────────────────────────────────────

    private boolean specialIs(SpecialType type) {
        return SpecialItem.typeOf(SpecialSlot.get(self)) == type;
    }

    /** 身上的特殊道具在清單裡就使用（target != null 時先朝那裡瞄）。 */
    boolean useSpecial(Set<SpecialType> types, @Nullable Vec3 target) { return useSpecial(types, target, true); }

    /** 只會問一次的決策（救援、拉扯、開始打藥）用：不再等保命道具的反應時間，否則永遠等不到第二次詢問。 */
    boolean useSpecialDecided(Set<SpecialType> types, @Nullable Vec3 target) { return useSpecial(types, target, false); }

    /** 保命類道具：交火中施放前要先過依強度的反應時間。 */
    private static final Set<SpecialType> DEFENSIVE = Set.of(SpecialType.SNOW_WALL, SpecialType.SMOKE_BURST, SpecialType.QUICK_CEMENT,
        SpecialType.REFLECT_SHIELD, SpecialType.SHIELD_BUBBLE, SpecialType.TOTEM, SpecialType.FAKE_CORPSE,
        SpecialType.UPDRAFT, SpecialType.SPRING_PAD);

    private boolean useSpecial(Set<SpecialType> types, @Nullable Vec3 target, boolean gated) {
        SpecialType type = SpecialItem.typeOf(SpecialSlot.get(self));
        if (type == null || !types.contains(type) || brain.now < nextSpecial) return false;
        if (!brain.gadgets.safe(type, target)) return false; // 會波及自己或隊友：先留著
        if (gated && DEFENSIVE.contains(type)) {
            if (!AiReactionHelper.check(self, AiReactionHelper.Channel.GADGET_DEFENSE, true, brain.now)) return false;
            AiReactionHelper.release(self, AiReactionHelper.Channel.GADGET_DEFENSE);
        }
        if (target != null) {
            // 落地才觸發的球瞄腳邊，其他瞄身體；投擲類照初速抬高，才不會半路就掉下來
            boolean feet = AiGadgets.lobbed(type) && !type.isTripwire() && type != SpecialType.BOMB_PACK;
            Vec3 d = target.add(0, feet ? 0.3 : 0.8, 0).subtract(self.getEyePosition());
            double h = Math.sqrt(d.x * d.x + d.z * d.z);
            float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
            float pitch = AiGadgets.pitch(type, h, d.y);
            self.setYRot(yaw);
            self.setXRot(pitch);
            self.setYHeadRot(yaw);
            brain.look(yaw, pitch);
        }
        boolean used = SpecialUse.useNow(self);
        nextSpecial = brain.now + (used ? 100 : 20); // 沒用成（條件不符、冷卻中）：不當作用過，過一下再試
        return used;
    }

    /** 丟出去的炸彈包：看得到的敵人靠近炸彈，或丟出 2 秒後引爆（每 tick）。 */
    void tickBomb() {
        var bomb = AssaultSpecials.bombOf(self);
        if (bomb == null || !specialIs(SpecialType.BOMB_PACK)) return;
        boolean near = false;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (c.visible && c.pos.distanceToSqr(bomb.position()) < 9) near = true;
        }
        if (near || bomb.tickCount > 40) SpecialUse.useNow(self);
    }

    private static final Set<SpecialType> TRIPWIRES = Set.of(SpecialType.FLASH_TRIPWIRE, SpecialType.QUAKE_TRIPWIRE, SpecialType.ROOT_TRIPWIRE);
    /** 第二個節點要丟的位置與時間；上一條絆線的位置（不要兩條拉在同一處）。 */
    @Nullable private Vec3 secondNode, lastWire;
    private long secondNodeAt;

    /** 沒有敵情、人在室內：找兩面 4.5 格內、相距 1.5～9.5 格的牆拉一條絆線。 */
    private void planTripwire() {
        SpecialType type = SpecialItem.typeOf(SpecialSlot.get(self));
        if (type == null || !type.isTripwire()) return;
        if (secondNode != null) {
            if (brain.now < secondNodeAt) return;
            if (brain.now - secondNodeAt < 40) useSpecial(TRIPWIRES, secondNode.subtract(0, 0.8, 0)); // useSpecial 會瞄高 0.8 格
            secondNode = null;
            return;
        }
        if (brain.now < nextSpecial || !self.onGround() || self.serverLevel().canSeeSky(self.blockPosition())
            || (lastWire != null && lastWire.distanceToSqr(self.position()) < 12 * 12)) return;
        Vec3 eye = self.getEyePosition();
        Vec3[] hits = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            Vec3 dir = new Vec3(Math.cos(i * Math.PI / 4), -0.15, Math.sin(i * Math.PI / 4)).normalize();
            HitResult h = self.serverLevel().clip(new ClipContext(eye, eye.add(dir.scale(4.5)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
            if (h.getType() != HitResult.Type.MISS) hits[i] = h.getLocation();
        }
        for (int i = 0; i < 8; i++) {
            for (int k = 2; k <= 4; k++) { // 相隔 90～180 度
                Vec3 a = hits[i], b = hits[(i + k) % 8];
                if (a == null || b == null || a.distanceTo(b) < 1.5 || a.distanceTo(b) > 9.5) continue;
                if (!useSpecial(TRIPWIRES, a.subtract(0, 0.8, 0))) return;
                secondNode = b;
                lastWire = self.position();
                secondNodeAt = nextSpecial = brain.now + 12;
                return;
            }
        }
        nextSpecial = brain.now + 40; // 這裡沒有合適的牆，晚點再找
    }

    /** 批 14 的攻擊、控場道具。 */
    private boolean assaultSpecials(AiSenses.Contact c, double dist, Vec3 at) {
        if (dist > 4 && dist < 22 && useSpecial(Set.of(SpecialType.FIRE_WALL), at)) return true;
        if (dist > 8 && dist < 24 && useSpecial(Set.of(SpecialType.CHICKEN_STRIKE), at)) return true;
        if (dist > 9 && dist < 30 && useSpecial(Set.of(SpecialType.STINK_BOMB, SpecialType.DRAGON_BOMB, SpecialType.SLOW_BALL, SpecialType.SONIC_BOMB,
            SpecialType.FREEZE_BOMB, SpecialType.BLACK_HOLE, SpecialType.STATIC_COIL, SpecialType.BOMB_PACK), at)) return true;
        if (c.visible && dist > 6 && dist < 40 && self.getHealth() < self.getMaxHealth() * 0.6f) { // 中彈後在身前 3 格立矮牆
            Vec3 to = at.subtract(self.position()).multiply(1, 0, 1).normalize();
            if (useSpecial(Set.of(SpecialType.QUICK_CEMENT), self.position().add(to.scale(3)).subtract(0, 0.8, 0))) return true;
        }
        if (dist < 30 && self.getHealth() < self.getMaxHealth() * 0.6f && useSpecial(Set.of(SpecialType.SNOW_STORM), null)) return true;
        return dist < 30 && !self.serverLevel().canSeeSky(self.blockPosition().above()) && useSpecial(Set.of(SpecialType.ACID_RAIN), null); // 自己有屋頂才下
    }

    void combatSpecials(AiSenses.Contact c, double dist) {
        Vec3 at = c.predicted(brain.now);
        if (self.getHealth() < 60 && useSpecial(Set.of(SpecialType.SHIELD_BUBBLE, SpecialType.TOTEM, SpecialType.REFLECT_SHIELD), null)) return;
        if (self.getHealth() < 50 && useSpecial(Set.of(SpecialType.FAKE_CORPSE), null)) { // 快撐不住：裝死脫身，隱身期間先不開槍
            brain.combat.holdFire(80);
            return;
        }
        if (self.getHealth() < self.getMaxHealth() * 0.45f && self.onGround()
            && useSpecial(Set.of(SpecialType.UPDRAFT, SpecialType.SPRING_PAD), self.position())) return; // 殘血：丟在腳下脫身
        if (assaultSpecials(c, dist, at)) return;
        if (dist < 14 && c.visible && useSpecial(Set.of(SpecialType.GRAPPLE_HOOK), at)) return;
        if (dist < 45 && useSpecial(Set.of(SpecialType.GIANT_FORM, SpecialType.SHRINK_FORM, SpecialType.AIMBOT), null)) return;
        if (prankSpecials(c, dist)) return;
        if (dist > 10 && useSpecial(Set.of(SpecialType.DASH), at)) return;
        if (dist > 5 && dist < 30) {
            if (useSpecial(Set.of(SpecialType.ROOT_ORB, SpecialType.GAS_GRENADE, SpecialType.WIND_BOMB, SpecialType.MAGNET_GRENADE,
                SpecialType.THOR_HAMMER, SpecialType.THOR_HAMMER_PLUS), at)) return;
        }
        if (dist < 20) {
            useSpecial(Set.of(SpecialType.SPACE_SWAPPER, SpecialType.CRUDE_SWAPPER, SpecialType.BRAINWASH, SpecialType.BLIND_ORB,
                SpecialType.OVERHEAT_CURSE, SpecialType.MISFIRE_CURSE, SpecialType.KNOCKBACK_SHIELD), at);
        }
    }

    /** 干擾類：都不用瞄準。範圍型會影響自己，所以只在看得到敵人、距離夠近時用。 */
    private boolean prankSpecials(AiSenses.Contact c, double dist) {
        if (dist < 45 && useSpecial(Set.of(SpecialType.SHOELACE), null)) return true;
        if (dist < 25 && useSpecial(Set.of(SpecialType.VIEW_SWAP), null)) return true;
        if (!c.visible) return false;
        if (dist < 18 && useSpecial(Set.of(SpecialType.COCKROACH, SpecialType.LOOK_UP_ONE), null)) return true;
        if (dist < 20 && useSpecial(Set.of(SpecialType.FLOOR_LOOK, SpecialType.HIGH_SENSITIVITY, SpecialType.SERVER_LAG), null)) return true;
        if (dist < 18 && useSpecial(Set.of(SpecialType.BIG_HEAD), null)) return true;
        if (dist < 15 && useSpecial(Set.of(SpecialType.KEYBOARD_WET, SpecialType.HEAVY_GUN, SpecialType.EMPTY_MAG, SpecialType.BLIND_SNIPER), null)) return true;
        return dist < 8 && self.getHealth() > self.getMaxHealth() * 0.6f && useSpecial(Set.of(SpecialType.GO_TO_SLEEP), null);
    }

    void pursuitSpecials(AiSenses.Contact c, Vec3 estimate, double dist) {
        if (brain.now - c.seenTick < 10) return;
        brain.gadgets.armRecall(c);
        Vec3 ahead = estimate.add(c.vel.scale(20));
        if (dist < 45 && useSpecial(Set.of(SpecialType.SHOELACE), null)) return;
        if (dist < 30 && useSpecial(Set.of(SpecialType.GAS_GRENADE, SpecialType.ROOT_ORB, SpecialType.FIRE_DRILL, SpecialType.SNOW_WALL), ahead)) return;
        if (dist < 16) useSpecial(Set.of(SpecialType.LAND_MINE, SpecialType.FIRE_MINE, SpecialType.SHOCK_MINE, SpecialType.RECON_MINE), ahead);
        if (dist > 10) useSpecial(Set.of(SpecialType.DASH), ahead);
    }

    void zoneSpecials() {
        useSpecial(Set.of(SpecialType.ZONE_SHELTER, SpecialType.ADRENALINE, SpecialType.SILENT_BOOTS), null);
    }
}
