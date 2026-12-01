package com.provinggrounds.modes.br.ai;

import com.provinggrounds.block.AltarBlockEntity;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.LrMedical;
import com.provinggrounds.compat.TaczBot;

import com.provinggrounds.data.AltarLedger;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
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
import java.util.Set;

/**
 * 檔案: AiSupport.java
 * 目的: AI 的生存與合作：撤到掩體吃補品、扶隊友、撿復活牌到祭壇、分享物資、使用特殊道具。
 *       全部呼叫玩家用的同一套入口（使用物品、F 鍵扶起、祭壇、特殊道具鍵）。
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

    AiSupport(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── 治療 ─────────────────────────────────────────────────────────────────

    /**
     * 需要治療就開始。看得到敵人時（血量低於 35%）：有掩體就退回掩體打藥；沒掩體但有煙幕彈就丟煙原地打藥；
     * 沒掩體又沒煙（或沒藥）就不逃，繼續全力開火。看不到敵人時血量低於 75% 就找掩護補血。
     */
    boolean startHealing(@Nullable AiSenses.Contact threat) {
        if (healing) return true;
        float hp = self.getHealth() / self.getMaxHealth();
        boolean visible = threat != null && threat.visible;
        if (hp >= (visible ? LOW_HEALTH : 0.75f) || AiItems.countMedical(self) == 0) return false;
        Vec3 spot = null;
        smokeUntil = 0;
        notBefore = 0;
        if (visible) {
            spot = brain.combat.coverPosition();
            if (spot == null) { // 沒掩體：只有下得了煙才打藥
                Vec3 from = threat.predicted(brain.now);
                if (specialIs(SpecialType.SMOKE_BURST) && useSpecial(Set.of(SpecialType.SMOKE_BURST), null)) {
                    notBefore = brain.now + 10;
                } else {
                    Vec3 toEnemy = new Vec3(from.x - self.getX(), 0, from.z - self.getZ()).normalize();
                    if (!brain.combat.throwSmoke(self.position().add(toEnemy.scale(0.8)))) return false;
                    notBefore = brain.now + 55; // 丟出去再等煙擴散
                }
                smokeUntil = brain.now + 260;
            }
        } else if (threat != null) {
            Vec3 from = threat.predicted(brain.now);
            spot = findCover(from);
            if (spot == null) spot = brain.zoneClamp(self.position().add(self.position().subtract(from).normalize().scale(10)));
            useSpecial(Set.of(SpecialType.SMOKE_BURST, SpecialType.SNOW_WALL), from);
        }
        healing = true;
        healStart = brain.now;
        useTicks = -1;
        cover = spot;
        coverUntil = brain.now + 80;
        return true;
    }

    /**
     * 毒圈裡跑不進安全區（照目前血量與速度會先倒地）、附近又沒有立即的敵人威脅：
     * 原地挑一個讀條來得及完成、淨回血最多的醫療品用掉，撐住再跑。
     */
    boolean startZoneHealing(Circle circle, @Nullable AiSenses.Contact threat) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        double dps = br.zoneDamagePerSecond();
        if (healing || dps <= 0) return false;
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

    boolean isHealing() { return healing; }

    /**
     * 圈外殘血保命：被看得到的敵人盯著時先往腳下丟煙／雪牆再打藥；沒被盯著就原地打。
     * 依 AI-2 → CAR → Surv12 挑第一個在倒地前讀得完的。
     */
    boolean startZonePriorityHeal(@Nullable AiSenses.Contact threat) {
        if (healing || self.getMaxHealth() - self.getHealth() < 5) return false;
        double dps = BattleRoyaleMode.get().zoneDamagePerSecond();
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
            } else if (brain.combat.throwSmoke(self.position())) {
                wait = 50;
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

    /** 拉扯躲好之後原地補血：優先 CAR，其次 AI-2，再來才是 Surv12。沒藥或不缺血回傳 false。 */
    boolean startKiteHeal() {
        if (healing || self.getMaxHealth() - self.getHealth() < 5) return false;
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
        // 打藥中只有敵人直接打到才中斷（毒圈扣血不算）；躲在自己放的煙裡時照打
        if (brain.lastEnemyHit > healStart && brain.now >= smokeUntil && useTicks > 0) {
            stopHealing();
            return false;
        }
        // 敵人又看得到我（煙散了、掩體失效）：停止打藥、立刻回去戰鬥
        boolean covered = brain.now < smokeUntil || (cover != null && brain.now < coverUntil);
        boolean shielded = cover == null && smokeUntil == 0 ? hiddenFrom(threat) : covered;
        if (threat != null && threat.visible && !shielded && brain.now > notBefore) {
            stopHealing();
            return false;
        }
        if (brain.now < notBefore) return true; // 等煙擴散
        if (cover != null && brain.now < coverUntil) {
            // 拿刀跑去掩體
            if (self.getInventory().getItem(HotbarRules.PISTOL).isEmpty()) cover = null;
            else brain.select(HotbarRules.PISTOL, AiBrain.Prio.USE);
            if (cover != null && !brain.walkTo(cover, 1.2)) return true;
            cover = null;
        }
        if (useTicks < 0) {
            int from = chooseMedicine();
            if (from < 0) {
                stopHealing();
                return false;
            }
            brain.select(HotbarRules.HEAL, AiBrain.Prio.USE);
            HotbarRules.wheelSelect(self, HotbarRules.HEAL, from);
            ItemStack s = self.getInventory().getItem(HotbarRules.HEAL);
            if (!AiItems.isMedical(s)) {
                stopHealing();
                return false;
            }
            medicine = s.copyWithCount(1);
            countBefore = s.getCount();
            useTotal = Math.max(20, LrMedical.useTicks(s));
            useTicks = 0;
            self.gameMode.useItem(self, self.serverLevel(), s, InteractionHand.MAIN_HAND);
            return true;
        }
        useTicks++;
        if (threat != null) brain.lookAt(threat.predicted(brain.now).add(0, 1.4, 0));
        ItemStack held = self.getInventory().getItem(HotbarRules.HEAL);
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

    private boolean hiddenFrom(@Nullable AiSenses.Contact threat) {
        return threat == null || hidden(threat.predicted(brain.now), self.position().add(0, 0.9, 0));
    }

    private void stopHealing() {
        healing = false;
        useTicks = -1;
        forcedMedicine = -1;
        cover = null;
        self.stopUsingItem();
    }

    /** 依缺血量挑醫療品。 */
    private int chooseMedicine() {
        if (forcedMedicine >= 0 && AiItems.isMedical(self.getInventory().getItem(forcedMedicine))) return forcedMedicine;
        float missing = self.getMaxHealth() - self.getHealth();
        if (missing < 5) return -1;
        Inventory inv = self.getInventory();
        int best = -1;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isMedical(s)) continue;
            double score = Math.abs(AiItems.healAmount(s) - missing);
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    /** 找附近一個敵人看不到的站位。 */
    @Nullable
    Vec3 findCover(Vec3 threat) {
        Vec3 eye = threat.add(0, 1.6, 0);
        for (int radius : new int[] { 3, 6, 10 }) {
            int start = self.getRandom().nextInt(12);
            for (int i = 0; i < 12; i++) {
                double a = (start + i) * Math.PI / 6;
                BlockPos p = AiNavigator.standPos(self.serverLevel(), self.getX() + Math.cos(a) * radius, self.getY(), self.getZ() + Math.sin(a) * radius);
                if (p == null || Math.abs(p.getY() - self.getY()) > 3) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (!brain.zoneSafe(at)) continue; // 掩體一律在安全區內
                HitResult hit = self.serverLevel().clip(new ClipContext(eye, at.add(0, 1.2, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self));
                if (hit.getType() != HitResult.Type.MISS) return at;
            }
        }
        return null;
    }

    boolean moveToCover(Vec3 threat) {
        if (cover == null || brain.now > coverUntil) {
            cover = findCover(threat);
            coverUntil = brain.now + 60;
        }
        if (cover == null) return false;
        return !brain.walkTo(cover, 1.0);
    }

    // ── 倒地與扶人 ───────────────────────────────────────────────────────────

    /** 倒地：放棄所有救援目標，只求活命——爬到敵人打不到的掩體後面躺好等隊友。 */
    void tickDowned() {
        stopHealing();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isSelfReviving(self.getUUID()) || br.isBeingRevived(self.getUUID())) { // 被扶中：完全不動
            cover = null;
            brain.nav.stop();
            return;
        }
        if (specialIs(SpecialType.FIRST_AID_SHOT)) {
            SpecialUse.onKey(self);
            return;
        }
        Vec3 threat = lastThreat();
        if (threat == null || hidden(threat, self.position().add(0, 0.4, 0))) {
            brain.nav.stop(); // 沒有威脅方向或已經在掩體後：不動，減少暴露
            return;
        }
        if (cover == null || brain.now > coverUntil || !hidden(threat, cover.add(0, 0.4, 0))) {
            cover = findCover(threat);
            coverUntil = brain.now + 100;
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
        java.util.UUID id = br.reviveTargetOf(self.getUUID());
        if (id == null) return false;
        ServerPlayer mate = self.server.getPlayerList().getPlayer(id);
        if (mate == null) return false;
        healing = false;
        self.stopUsingItem();
        TaczBot.aim(self, false);
        brain.nav.stop();
        brain.snapLook(mate.position().add(0, Math.min(0.5, mate.getBbHeight() * 0.5), 0));
        if (specialIs(SpecialType.FIRST_AID_SHOT)) SpecialUse.onKey(self);
        return true;
    }

    /** 扶倒地隊友；有威脅時先放煙幕／雪牆掩護。 */
    boolean tickRevive(@Nullable AiSenses.Contact threat) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (brain.now < nextRevive) return false;
        AiPlayer mate = null;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m != self && br.isDowned(m.getUUID()) && (mate == null || m.distanceTo(self) < mate.distanceTo(self))) mate = m;
        }
        if (mate == null) return false;
        double dist = mate.distanceTo(self);
        // 只派離倒地者最近的站著隊友去扶，其他人繼續警戒
        for (AiPlayer other : TeamBlackboard.mates(self)) {
            if (other != self && other != mate && !br.isDowned(other.getUUID()) && other.distanceTo(mate) < dist - 0.5) return false;
        }
        if (dist > 64 || (threat != null && threat.visible && dist > 12)) return false;
        // 先看倒地處危不危險：暴露在敵人槍線下就要先放煙
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        Long smoked = squad.rescueSmoke.get(mate.getUUID());
        boolean covered = smoked != null && brain.now - smoked < 300;
        Vec3 danger = dangerNear(mate);
        if (!covered && danger != null && !hidden(danger, mate.position().add(0, 0.5, 0)) && dist < 30) {
            boolean placed = specialIs(SpecialType.SNOW_WALL) && useSpecial(Set.of(SpecialType.SNOW_WALL), danger);
            if (!placed && dist < 5) placed = useSpecial(Set.of(SpecialType.SMOKE_BURST), null);
            if (!placed) placed = brain.combat.throwSmoke(mate.position());
            if (placed) {
                squad.rescueSmoke.put(mate.getUUID(), brain.now);
                return true;
            }
            // 沒有掩護手段：敵人在近處露臉就先打；剛剛還有槍聲、人影就等空檔
            if (threat != null && threat.visible && threat.pos.distanceToSqr(self.position()) < 25 * 25) return false;
            if (enemyActive(mate, 40)) return false;
        }
        if (smoked != null && brain.now - smoked < 50) { // 等煙散開再靠過去讀條
            if (dist > 4) brain.travel(mate.position(), 3);
            else brain.nav.stop();
            return true;
        }
        if (dist > 1.8) {
            brain.travel(mate.position(), 1.5);
            return true;
        }
        brain.nav.stop();
        Vec3 at = mate.position().add(0, Math.min(0.5, mate.getBbHeight() * 0.5), 0);
        brain.snapLook(at);
        br.startReviveByKey(self, mate, false);
        return true;
    }

    /** 倒地隊友附近最近的敵方威脅位置（5 秒內的目擊，或 3 秒內的槍聲）；沒有回傳 null。 */
    @Nullable
    private Vec3 dangerNear(ServerPlayer mate) {
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.rough && brain.now - c.seenTick < 100 && c.pos.distanceToSqr(mate.position()) < 45 * 45) return c.pos;
        }
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.GUNFIRE && brain.now - h.tick() < 60 && h.pos().distanceToSqr(mate.position()) < 30 * 30) return h.pos();
        }
        return null;
    }

    /** ticks 內倒地處附近還有敵人的動靜（看到人或聽到槍聲）。 */
    private boolean enemyActive(ServerPlayer mate, int ticks) {
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (brain.now - c.seenTick < ticks && c.pos.distanceToSqr(mate.position()) < 45 * 45) return true;
        }
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.GUNFIRE && brain.now - h.tick() < ticks && h.pos().distanceToSqr(mate.position()) < 30 * 30) return true;
        }
        return false;
    }

    /** 有隊友的復活牌要處理（手上有，或掉在地上）。 */
    boolean cardsPending() {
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
        Circle circle = BattleRoyaleMode.get().circle();
        return circle != null && circle.inFinal() && brain.loot.target() == null && BattleRoyaleMode.get().cardSecondsLeft(card) < 12;
    }

    /** 撿隊友的復活牌、帶到祭壇復活。 */
    boolean tickCards() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        Circle circle = br.circle();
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
            brain.snapLook(look);
            br.onAltarUse(self, altar);
            if (br.isReadingAltar(self.getUUID())) {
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
        SpecialType.RADAR_PULSE);

    /** AI 會用的特殊道具（不會用的不撿，免得佔住唯一的特殊道具欄）。 */
    static boolean canUse(@Nullable SpecialType type) {
        if (type == null) return false;
        return SCANNERS.contains(type) || switch (type) {
            case SMOKE_BURST, SNOW_WALL, SHIELD_BUBBLE, TOTEM, ROOT_ORB, GAS_GRENADE, WIND_BOMB, MAGNET_GRENADE, THOR_HAMMER,
                 THOR_HAMMER_PLUS, SPACE_SWAPPER, CRUDE_SWAPPER, BRAINWASH, BLIND_ORB, OVERHEAT_CURSE, MISFIRE_CURSE,
                 KNOCKBACK_SHIELD, FIRE_DRILL, LAND_MINE, FIRE_MINE, SHOCK_MINE, RECON_MINE, ZONE_SHELTER, ADRENALINE,
                 FIRST_AID_SHOT, ARMOR_REPAIR, ARMOR_REPAIR_PLUS, FLARE_GUN -> true;
            default -> false;
        };
    }

    void idle(@Nullable AiSenses.Contact target) {
        // 手上沒有敵人情報、落地裝備一下之後：開偵測器找人；偵查地雷放在路上
        boolean noIntel = target == null || (!target.visible && brain.now - target.seenTick > 100);
        if (noIntel && brain.now - brain.landedAt > 400) useSpecial(SCANNERS, null);
        if (noIntel && self.onGround() && brain.now - brain.landedAt > 400) useSpecial(Set.of(SpecialType.RECON_MINE), null);
        if (specialIs(SpecialType.ARMOR_REPAIR) || specialIs(SpecialType.ARMOR_REPAIR_PLUS)) {
            for (ItemStack s : self.getArmorSlots()) {
                if (s.isDamageableItem() && s.getDamageValue() > s.getMaxDamage() * 0.35) {
                    useSpecial(Set.of(SpecialType.ARMOR_REPAIR, SpecialType.ARMOR_REPAIR_PLUS), null);
                    break;
                }
            }
        }
        if (specialIs(SpecialType.FLARE_GUN)) useSpecial(Set.of(SpecialType.FLARE_GUN), null);
        if ((brain.now + self.getId()) % 100 == 0) share();
    }

    /** 把多餘的醫療品、對方槍的子彈、比對方好的備用護甲交給身邊的隊友。 */
    private void share() {
        Inventory inv = self.getInventory();
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate == self || mate.distanceTo(self) > 4 || BattleRoyaleMode.get().isDowned(mate.getUUID())) continue;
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
    boolean useSpecial(Set<SpecialType> types, @Nullable Vec3 target) {
        SpecialType type = SpecialItem.typeOf(SpecialSlot.get(self));
        if (type == null || !types.contains(type) || brain.now < nextSpecial) return false;
        if (target != null) {
            Vec3 d = target.add(0, 0.8, 0).subtract(self.getEyePosition());
            double h = Math.sqrt(d.x * d.x + d.z * d.z);
            float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
            float pitch = (float) -(Mth.atan2(d.y, h) * Mth.RAD_TO_DEG);
            self.setYRot(yaw);
            self.setXRot(pitch);
            self.setYHeadRot(yaw);
            brain.look(yaw, pitch);
        }
        nextSpecial = brain.now + 100;
        SpecialUse.onKey(self);
        return true;
    }

    void combatSpecials(AiSenses.Contact c, double dist) {
        Vec3 at = c.predicted(brain.now);
        if (self.getHealth() < 60 && useSpecial(Set.of(SpecialType.SHIELD_BUBBLE, SpecialType.TOTEM), null)) return;
        if (dist > 5 && dist < 30) {
            if (useSpecial(Set.of(SpecialType.ROOT_ORB, SpecialType.GAS_GRENADE, SpecialType.WIND_BOMB, SpecialType.MAGNET_GRENADE,
                SpecialType.THOR_HAMMER, SpecialType.THOR_HAMMER_PLUS), at)) return;
        }
        if (dist < 20) {
            useSpecial(Set.of(SpecialType.SPACE_SWAPPER, SpecialType.CRUDE_SWAPPER, SpecialType.BRAINWASH, SpecialType.BLIND_ORB,
                SpecialType.OVERHEAT_CURSE, SpecialType.MISFIRE_CURSE, SpecialType.KNOCKBACK_SHIELD), at);
        }
    }

    void pursuitSpecials(AiSenses.Contact c, Vec3 estimate, double dist) {
        if (brain.now - c.seenTick < 10) return;
        Vec3 ahead = estimate.add(c.vel.scale(20));
        if (dist < 30 && useSpecial(Set.of(SpecialType.GAS_GRENADE, SpecialType.ROOT_ORB, SpecialType.FIRE_DRILL, SpecialType.SNOW_WALL), ahead)) return;
        if (dist < 16) useSpecial(Set.of(SpecialType.LAND_MINE, SpecialType.FIRE_MINE, SpecialType.SHOCK_MINE, SpecialType.RECON_MINE), ahead);
    }

    void zoneSpecials() {
        useSpecial(Set.of(SpecialType.ZONE_SHELTER, SpecialType.ADRENALINE), null);
    }
}
