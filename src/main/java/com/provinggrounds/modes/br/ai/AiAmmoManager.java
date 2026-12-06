package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AiAmmoManager.java
 * 目的: 大逃殺 AI 子彈的單一管理中心（計畫書 U）：
 *   U-01 只拿自己兩把主武器用得到的口徑，單一口徑備彈上限 = 彈匣容量 × 6（箱內可部分拿取）；
 *   U-02 換槍／開箱後把用不到的口徑、超出上限的部分丟在腳下；
 *   U-03 脫戰且隊友在 6 格內時，把富餘同口徑備彈分一半給缺彈隊友（總量守恆）。
 *   所有背包遍歷與口徑判斷集中在這裡，其他檔案只呼叫這裡。
 * 執行者: 各 AI 的 brain 呼叫（self = AI 本人）。
 */
final class AiAmmoManager {

    static final int MAG_LIMIT = 6, DEFAULT_MAG = 30, SHARE_COOLDOWN = 60;
    private static final double SHARE_RANGE = 6.0, SAFE_RANGE = 16.0;

    /** 均分冷卻：AI → 可再均分的 tick。對局換新時清空。 */
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static long cooldownGame = -1;

    private AiAmmoManager() {}

    /** 新的一局開始（或場上換局）時清空冷卻。 */
    static void clear() {
        COOLDOWN.clear();
    }

    private static void syncGame() {
        long id = BattleRoyaleMode.get().currentGameId();
        if (id != cooldownGame) {
            COOLDOWN.clear();
            cooldownGame = id;
        }
    }

    /** 單彈匣容量；讀不到時用預設 30。 */
    static int magSize(ItemStack gun) {
        int m = GunCompat.magazineSize(gun);
        return m > 0 ? m : DEFAULT_MAG;
    }

    /** 兩把主武器裡有任何一把用得到這種子彈。 */
    static boolean needed(AiPlayer p, ItemStack ammo) {
        return cap(p, ammo) > 0;
    }

    /** 這種子彈的備彈上限（用得到它的槍裡，彈匣最大的那把 × 6）；用不到回傳 0。 */
    static int cap(AiPlayer p, ItemStack ammo) {
        if (ammo.isEmpty() || !ammo.is(GunCompat.AMMO)) return 0;
        int best = 0;
        boolean floor = BattleRoyaleMode.get().aiAmmoFloorActive();
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = p.getInventory().getItem(g);
            if (AiItems.isGun(gun) && PgGunOps.isAmmoFor(gun, ammo)) best = Math.max(best, magSize(gun) * MAG_LIMIT);
        }
        if (floor) { // AF-01：保底補給期間，快捷欄任何槍用得到的口徑都要留，上限至少兩組（不足一組時補一組，不會被當超額丟掉）
            for (int g = 0; g < 9; g++) {
                ItemStack gun = p.getInventory().getItem(g);
                if (AiItems.isGun(gun) && PgGunOps.isAmmoFor(gun, ammo)) best = Math.max(best, ammo.getMaxStackSize() * 2);
            }
        }
        return best;
    }

    /** 兩疊子彈算同一口徑：兩把槍對它們的接受結果完全相同。 */
    private static boolean sameCaliber(AiPlayer p, ItemStack a, ItemStack b) {
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = p.getInventory().getItem(g);
            if (!AiItems.isGun(gun)) continue;
            if (PgGunOps.isAmmoFor(gun, a) != PgGunOps.isAmmoFor(gun, b)) return false;
        }
        return true;
    }

    /** 身上（可用格子）和這種子彈同口徑的總數。 */
    static int held(AiPlayer p, ItemStack ammo) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (AiItems.usable(p, i) && s.is(GunCompat.AMMO) && sameCaliber(p, s, ammo)) n += s.getCount();
        }
        return n;
    }

    /** 還能再拿幾發（用不到或已滿回傳 0）。 */
    static int remaining(AiPlayer p, ItemStack ammo) {
        int cap = cap(p, ammo);
        return cap <= 0 ? 0 : Math.max(0, cap - held(p, ammo));
    }

    /** 能不能撿這疊（地面掉落物／隊友給的）：口徑對而且還沒滿。 */
    static boolean accepts(AiPlayer p, ItemStack ammo) {
        return remaining(p, ammo) > 0;
    }

    // ── AF-01 保底彈藥 ───────────────────────────────────────────────────────

    /**
     * 計畫書 AF-01：第 2 圈開始縮圈起到對局結束，每 20 tick（以及手上那把槍空膛又沒備彈時每 5 tick）巡一次：
     * 快捷欄每把需要實體彈藥的 原生槍，對應口徑備彈（整個背包、不含槍膛）不到一組（彈藥資料的堆疊上限）就直接給一整組。
     * 同口徑的多把槍只給一次。滿格時先合併；仍放不下就丟一個非關鍵雜物（不丟：槍、彈藥、補品、投擲物、近戰、背包、特殊物品）騰格。
     * 只加不減：搜箱、撿墓碑彈藥與隊友均分（U-03）照舊運作。
     */
    static void guaranteeFloor(AiBrain brain) {
        AiPlayer self = brain.self;
        if (!BattleRoyaleMode.get().aiAmmoFloorActive() || BattleRoyaleMode.get().isDowned(self.getUUID())) return;
        long now = brain.now;
        ItemStack held = self.getMainHandItem();
        boolean urgent = AiItems.isGun(held) && PgGunOps.loaded(held) == 0 && (now + self.getId()) % 5 == 0;
        if ((now + self.getId()) % 20 != 0 && !urgent) return;
        java.util.Set<String> done = new java.util.HashSet<>();
        for (int g = 0; g < 9; g++) {
            ItemStack gun = self.getInventory().getItem(g);
            if (!AiItems.isGun(gun)) continue;
            ItemStack pack = PgGunOps.fullStackFor(gun);
            String ammoKey = pack.isEmpty() ? "" : String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(pack.getItem()));
            if (pack.isEmpty() || !done.add(ammoKey)) continue; // 查不到口徑就略過
            if (AiItems.reserve(self, gun) >= pack.getCount()) continue;
            give(brain, pack);
        }
    }

    private static void give(AiBrain brain, ItemStack pack) {
        AiPlayer self = brain.self;
        HotbarRules.insert(self, pack);
        if (pack.isEmpty()) return;
        // 滿格：丟一個雜物騰出格子再放一次
        Inventory inv = self.getInventory();
        for (int i = 35; i >= 9; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || s.isEmpty() || isKeeper(self, s)) continue;
            com.provinggrounds.core.PgServerCompat.dropItem(self, inv.removeItemNoUpdate(i), false);
            HotbarRules.insert(self, pack);
            break;
        }
        if (!pack.isEmpty()) HotbarRules.dropAtFeet(self, pack); // 仍放不下：落在腳下（不吞掉）
    }

    /** 關鍵物品：槍、任何子彈、補品、投擲物、近戰、背包、特殊物品。 */
    private static boolean isKeeper(AiPlayer p, ItemStack s) {
        if (AiItems.isGun(s) || s.is(GunCompat.AMMO) || s.is(GunCompat.MELEE)) return true;
        HotbarRules.Kind k = HotbarRules.kind(s);
        return k == HotbarRules.Kind.HEALING || k == HotbarRules.Kind.THROWABLE || k == HotbarRules.Kind.BACKPACK
            || k == HotbarRules.Kind.SPECIAL || k == HotbarRules.Kind.SHIELD || k == HotbarRules.Kind.LARGE || k == HotbarRules.Kind.PISTOL;
    }

    // ── U-02 清理 ────────────────────────────────────────────────────────────

    /** 沒在忙才丟（不在交戰、打藥、開箱、投擲）。 */
    private static boolean calm(AiBrain brain) {
        AiPlayer self = brain.self;
        if (self.isUsingItem() || brain.support.isHealing() || brain.combat.throwing() || brain.closeThreat() || brain.loot.opening()) return false;
        return !enemyNear(brain);
    }

    private static boolean enemyNear(AiBrain brain) {
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (c.pos.distanceTo(brain.self.position()) < SAFE_RANGE) return true;
        }
        return false;
    }

    /**
     * 丟掉用不到口徑的子彈與同口徑超出上限的部分；一次只丟一組，回傳有沒有丟。
     * 沒有任何槍時不動（還沒決定要什麼口徑）。
     */
    static boolean purgeUnusedAndExcessAmmo(AiBrain brain) {
        AiPlayer self = brain.self;
        if (!calm(brain)) return false;
        boolean anyGun = false;
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) anyGun |= AiItems.isGun(self.getInventory().getItem(g));
        if (!anyGun) return false;
        Inventory inv = self.getInventory();
        for (int i = 35; i >= 0; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || s.isEmpty() || !s.is(GunCompat.AMMO) || brain.loot.reserved(s)) continue;
            int cap = cap(self, s);
            if (cap <= 0) {
                brain.bag.discard(s, s.getCount());
                return true;
            }
            int excess = held(self, s) - cap;
            if (excess > 0) {
                brain.bag.discard(s, Math.min(excess, s.getCount()));
                return true;
            }
        }
        return false;
    }

    // ── U-03 均分 ────────────────────────────────────────────────────────────

    /** 脫戰、6 格內有同口徑缺彈的隊友時，把富餘備彈均分。每次最多轉一組。 */
    static boolean tryRedistributeWithSquad(AiBrain brain) {
        AiPlayer self = brain.self;
        syncGame();
        long now = self.level().getServer().getTickCount();
        if (COOLDOWN.getOrDefault(self.getUUID(), 0L) > now || !calm(brain)) return false;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isDowned(self.getUUID())) return false;
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate == self || mate.distanceTo(self) > SHARE_RANGE || br.isDowned(mate.getUUID())) continue;
            if (COOLDOWN.getOrDefault(mate.getUUID(), 0L) > now || mateEngaged(mate)) continue;
            if (transfer(self, mate) || transfer(mate, self)) {
                COOLDOWN.put(self.getUUID(), now + SHARE_COOLDOWN);
                COOLDOWN.put(mate.getUUID(), now + SHARE_COOLDOWN);
                return true;
            }
        }
        return false;
    }

    private static boolean mateEngaged(AiPlayer mate) {
        for (AiSenses.Contact c : mate.contacts().values()) {
            if (c.pos.distanceTo(mate.position()) < SAFE_RANGE) return true;
        }
        return false;
    }

    /** rich 把同口徑富餘的一半轉給 poor；條件不符回傳 false。先扣來源、成功才寫入接收端，總量守恆。 */
    private static boolean transfer(AiPlayer rich, AiPlayer poor) {
        Inventory inv = rich.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(rich, i) || s.isEmpty() || !s.is(GunCompat.AMMO)) continue;
            int cap = cap(poor, s);
            if (cap <= 0 || cap(rich, s) <= 0) continue;
            int mag = cap / MAG_LIMIT;
            int richCount = held(rich, s), poorCount = held(poor, s);
            if (richCount <= mag * 2 || poorCount >= mag) continue;
            int amount = Math.min((richCount - poorCount) / 2, cap - poorCount);
            if (amount <= 0) continue;
            ItemStack template = s.copyWithCount(1);
            int taken = take(rich, template, amount);
            if (taken <= 0) continue;
            ItemStack part = template.copyWithCount(taken);
            HotbarRules.insert(poor, part);
            if (!part.isEmpty()) HotbarRules.dropAtFeet(poor, part); // 接收端放不下：落在接收端腳下，不吞掉
            return true;
        }
        return false;
    }

    /** 從 p 的可用格子扣掉最多 amount 發同種子彈，回傳實際扣掉的數量。 */
    private static int take(AiPlayer p, ItemStack template, int amount) {
        Inventory inv = p.getInventory();
        int left = amount;
        for (int i = 35; i >= 0 && left > 0; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(p, i) || s.isEmpty() || !ItemStack.isSameItemSameComponents(s, template)) continue;
            int n = Math.min(left, s.getCount());
            s.shrink(n);
            if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
            left -= n;
        }
        return amount - left;
    }
}
