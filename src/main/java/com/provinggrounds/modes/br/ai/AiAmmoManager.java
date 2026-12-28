package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.AmmoCategories;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiAmmoManager.java
 * 目的: 大逃殺 AI 子彈的單一管理中心：
 *   1. 只拿自己兩把主武器用得到的口徑，單一口徑備彈上限 = 彈匣容量 × 6（箱內可部分拿取）；
 *   2. 換槍、開箱後把用不到的口徑與超出上限的部分丟掉（附近隊友要的就帶去給他）；
 *   3. 脫戰且隊友在 6 格內時，把富餘的同口徑備彈分一半給缺彈隊友（總量不變）；
 *   4. 後期補彈：第 2 圈開始縮圈起，備彈不到一組就補一組。
 * 執行者: 伺服器，各 AI 的 brain 呼叫。
 */
final class AiAmmoManager {

    static final int MAG_LIMIT = 6, DEFAULT_MAG = 30;
    private static final int SHARE_COOLDOWN = 60;
    private static final double SHARE_RANGE = 6.0, SAFE_RANGE = 16.0;

    /** 均分冷卻：AI → 可再均分的 tick。換一局時清空。 */
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static long cooldownGame = -1;

    private AiAmmoManager() {}

    // ── 規則（純計算） ───────────────────────────────────────────────────────

    /** 備彈上限；讀不到彈匣容量時用預設 30。 */
    static int limit(int magazine) { return (magazine > 0 ? magazine : DEFAULT_MAG) * MAG_LIMIT; }

    /** rich 該分幾發給 poor：rich 要超過 2 個彈匣、poor 要不到 1 個彈匣，分到兩人一樣多為止，不超過對方上限。 */
    static int shareAmount(int rich, int poor, int poorCap) {
        int mag = poorCap / MAG_LIMIT;
        if (poorCap <= 0 || rich <= mag * 2 || poor >= mag) return 0;
        return Math.max(0, Math.min((rich - poor) / 2, poorCap - poor));
    }

    // ── 上限 ─────────────────────────────────────────────────────────────────

    /** 這種子彈的備彈上限（用得到它的槍裡彈匣最大的那把 × 6）；用不到回傳 0。 */
    static int cap(AiPlayer p, ItemStack ammo) {
        if (ammo.isEmpty() || !ammo.is(GunCompat.AMMO)) return 0;
        boolean floor = BattleRoyaleMode.get().aiAmmoFloorActive();
        int best = 0;
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = p.getInventory().getItem(g);
            if (!AiItems.isGun(gun) || !TaczBot.isAmmoFor(gun, ammo)) continue;
            best = Math.max(best, limit(GunCompat.magazineSize(gun)));
            if (floor) best = Math.max(best, ammo.getMaxStackSize() * 2); // 補彈期間：補進來的一組不能又被當成超量丟掉
        }
        return best;
    }

    /** 兩疊子彈算同一口徑：兩把槍對它們的接受結果完全相同。 */
    private static boolean sameCaliber(AiPlayer p, ItemStack a, ItemStack b) {
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = p.getInventory().getItem(g);
            if (AiItems.isGun(gun) && TaczBot.isAmmoFor(gun, a) != TaczBot.isAmmoFor(gun, b)) return false;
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

    /** 口徑對而且還沒滿。 */
    static boolean accepts(AiPlayer p, ItemStack ammo) { return remaining(p, ammo) > 0; }

    // ── 後期補彈 ─────────────────────────────────────────────────────────────

    /** 每秒（手上的槍完全沒子彈時每 5 tick）檢查一次：主武器備彈不到一組就補一整組，同口徑只補一次。 */
    static void guaranteeFloor(AiBrain brain) {
        AiPlayer self = brain.self;
        long turn = brain.now + self.getId();
        if (turn % 5 != 0 || !BattleRoyaleMode.get().aiAmmoFloorActive()) return;
        ItemStack hand = self.getMainHandItem();
        if (turn % 20 != 0 && !(AiItems.isGun(hand) && !AiItems.hasAmmo(self, hand))) return;
        Set<String> done = new HashSet<>();
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = self.getInventory().getItem(g);
            if (!AiItems.isGun(gun)) continue;
            ItemStack pack = AmmoCategories.fullStackFor(gun);
            if (pack.isEmpty() || !done.add(pack.getTag().getString("AmmoId"))) continue; // 查不到口徑的特殊武器略過
            if (AiItems.reserve(self, gun) < pack.getCount()) give(brain, pack);
        }
    }

    private static void give(AiBrain brain, ItemStack pack) {
        AiPlayer self = brain.self;
        HotbarRules.insert(self, pack);
        if (pack.isEmpty()) return;
        // 滿格：丟一個雜物騰出格子再放一次。仍放不下就算了（丟在地上會每秒生出一疊）
        Inventory inv = self.getInventory();
        for (int i = 35; i >= 5; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || s.isEmpty() || keeper(s) || brain.loot.reserved(s)) continue;
            ItemEntity thrown = self.drop(inv.removeItemNoUpdate(i), false, true);
            if (thrown != null) brain.bag.remember(thrown);
            HotbarRules.insert(self, pack);
            return;
        }
    }

    /** 不能為了騰格子丟掉的：槍、子彈、補品與電池、投擲物、近戰、背包、特殊物品、復活牌。 */
    private static boolean keeper(ItemStack s) {
        return AiItems.isGun(s) || s.is(GunCompat.AMMO) || s.is(com.provinggrounds.registry.PGBlocks.REVIVE_CARD.get())
            || HotbarRules.kind(s) != HotbarRules.Kind.OTHER;
    }

    // ── 清理 ─────────────────────────────────────────────────────────────────

    /** 丟掉用不到的口徑與超出上限的部分，一次一疊；回傳有沒有丟。還沒有槍時不動。（安全空檔由 AiBag 判斷） */
    static boolean purge(AiBrain brain) {
        AiPlayer self = brain.self;
        Inventory inv = self.getInventory();
        if (brain.loot.opening()
            || (!AiItems.isGun(inv.getItem(HotbarRules.LARGE_A)) && !AiItems.isGun(inv.getItem(HotbarRules.LARGE_B)))) return false;
        for (int i = 35; i >= 0; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !s.is(GunCompat.AMMO) || brain.loot.reserved(s)) continue;
            int cap = cap(self, s);
            int excess = cap <= 0 ? s.getCount() : held(self, s) - cap;
            if (excess <= 0) continue;
            brain.bag.discard(s, Math.min(excess, s.getCount()));
            return true;
        }
        return false;
    }

    // ── 均分 ─────────────────────────────────────────────────────────────────

    /** 6 格內有同口徑缺彈的隊友時均分備彈；每次最多轉一種。 */
    static boolean share(AiBrain brain) {
        AiPlayer self = brain.self;
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (AiMatch.currentGameId() != cooldownGame) {
            COOLDOWN.clear();
            cooldownGame = AiMatch.currentGameId();
        }
        long now = brain.now;
        if (COOLDOWN.getOrDefault(self.getUUID(), 0L) > now || brain.loot.opening()) return false;
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate == self || mate.distanceTo(self) > SHARE_RANGE || AiMatch.isDowned(mate.getUUID()) || !self.hasLineOfSight(mate)
                || COOLDOWN.getOrDefault(mate.getUUID(), 0L) > now || engaged(mate)) continue;
            if (transfer(self, mate) || transfer(mate, self)) {
                COOLDOWN.put(self.getUUID(), now + SHARE_COOLDOWN);
                COOLDOWN.put(mate.getUUID(), now + SHARE_COOLDOWN);
                return true;
            }
        }
        return false;
    }

    private static boolean engaged(AiPlayer mate) {
        return mate.contacts().values().stream().anyMatch(c -> c.pos.distanceTo(mate.position()) < SAFE_RANGE);
    }

    /** rich 把富餘的一半轉給 poor。先扣來源再放進接收端，放不下的落在接收端腳邊，總量不變。 */
    private static boolean transfer(AiPlayer rich, AiPlayer poor) {
        Inventory inv = rich.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(rich, i) || !s.is(GunCompat.AMMO)) continue;
            int amount = shareAmount(held(rich, s), held(poor, s), cap(poor, s));
            if (amount <= 0) continue;
            ItemStack part = s.copyWithCount(1);
            part.setCount(take(rich, part, amount));
            if (part.isEmpty()) continue;
            HotbarRules.insert(poor, part);
            if (!part.isEmpty()) HotbarRules.dropAtFeet(poor, part);
            return true;
        }
        return false;
    }

    /** 從可用格子扣掉最多 amount 發同種子彈，回傳實際扣掉的數量。 */
    private static int take(AiPlayer p, ItemStack template, int amount) {
        Inventory inv = p.getInventory();
        int left = amount;
        for (int i = 35; i >= 0 && left > 0; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(p, i) || s.isEmpty() || !ItemStack.isSameItemSameTags(s, template)) continue;
            int n = Math.min(left, s.getCount());
            s.shrink(n);
            if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
            left -= n;
        }
        return amount - left;
    }
}
