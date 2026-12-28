package com.provinggrounds.modes.arena;

import com.provinggrounds.compat.AmmoCategories;
import com.provinggrounds.compat.GunCompat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AmmoReserve.java
 * 目的: 有限備彈（第 8 批）。團隊死鬥、佔點、槍王之王、大廳迷你死鬥不再發無限彈藥箱，改發真的子彈物品：
 *   - 備彈 = 每把槍「彈匣容量（含擴容配件）× 2.5，無條件進位」，不含槍內已裝填的；兩把吃同一種子彈的槍各算各的、加起來。
 *   - 每把槍第一次出現在身上時發一份（以槍 ID 記在 STOCKED，開局與整套換新時清空）。
 *   - 擊殺、助攻、重生各把備彈補到剛好一份的量，不疊加（{@link #add}）。
 *   - AI 維持無限：某種子彈備彈歸零就補一份（{@link #tick} 的 ai 參數）。
 * 訓練場與大逃殺不走這裡。
 * 執行者: 伺服器。
 */
public final class AmmoReserve {

    /** 每份備彈是幾個彈匣。 */
    public static final double MAGS = 2.5;
    /** 讀不到彈匣容量時用的預設值。 */
    private static final int DEFAULT_MAG = 30;

    /** 玩家 → 已經發過備彈的槍 ID。 */
    private static final Map<UUID, Set<String>> STOCKED = new HashMap<>();

    private AmmoReserve() {}

    // ── 規則（純計算，單元測試用）────────────────────────────────────────────

    /** 一把槍的一份備彈：彈匣容量 × 2.5，無條件進位（容量至少算 1）。 */
    public static int reserveFor(int magazine) {
        int mag = Math.max(1, magazine);
        return (int) Math.ceil(mag * MAGS);
    }

    // ── 查詢 ─────────────────────────────────────────────────────────────────

    /** 這把槍的一份備彈。 */
    public static int need(ItemStack gun) {
        int mag = GunCompat.magazineWithAttachments(gun);
        if (mag <= 0) mag = com.provinggrounds.compat.TaczBot.magCapacity(gun);
        if (mag <= 0) mag = DEFAULT_MAG;
        return reserveFor(mag);
    }

    /** 身上（背包與游標上）的槍。 */
    private static List<ItemStack> guns(ServerPlayer p) {
        List<ItemStack> out = new ArrayList<>();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (GunCompat.gunId(s) != null) out.add(s);
        }
        ItemStack held = p.containerMenu.getCarried();
        if (GunCompat.gunId(held) != null) out.add(held);
        return out;
    }

    /** 身上這種子彈的總數。 */
    public static int have(ServerPlayer p, ResourceLocation ammoId) {
        String key = ammoId.toString();
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(GunCompat.AMMO) && key.equals(AmmoCategories.ammoIdOfAmmoStack(s))) n += s.getCount();
        }
        return n;
    }

    // ── 發放 ─────────────────────────────────────────────────────────────────

    /** 發 count 發 ammoId 的子彈：先併進同種的疊，再放主背包空格（避開快捷欄），最後才放快捷欄；全滿就丟在腳邊。 */
    private static void give(ServerPlayer p, ResourceLocation ammoId, int count) {
        for (ItemStack st : AmmoCategories.ammoStacks(ammoId, count)) {
            Inventory inv = p.getInventory();
            for (int i = 0; i < 36 && !st.isEmpty(); i++) { // 併進同種的疊
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || !ItemStack.isSameItemSameTags(s, st)) continue;
                int room = s.getMaxStackSize() - s.getCount();
                if (room <= 0) continue;
                int move = Math.min(room, st.getCount());
                s.grow(move);
                st.shrink(move);
            }
            for (int pass = 0; pass < 2 && !st.isEmpty(); pass++) { // 空格：先 9～35，再 0～8
                int from = pass == 0 ? 9 : 0, to = pass == 0 ? 36 : 9;
                for (int i = from; i < to && !st.isEmpty(); i++) {
                    if (!inv.getItem(i).isEmpty()) continue;
                    inv.setItem(i, st.copy());
                    st.setCount(0);
                }
            }
            if (!st.isEmpty()) p.drop(st, false);
        }
        p.inventoryMenu.broadcastChanges();
    }

    /**
     * 擊殺、助攻、重生的補給：把備彈補到剛好「一份」的量（不疊加）。
     * 每種子彈的目標量＝吃這種子彈的每把槍各一份的總和，身上不足的部分補上，已經夠的不再發。身上沒有槍就什麼都不發。
     */
    public static void add(ServerPlayer p) {
        if (p == null || !p.isAlive() || p.isSpectator()) return;
        Map<ResourceLocation, Integer> want = new HashMap<>();
        for (ItemStack gun : guns(p)) {
            ResourceLocation ammo = AmmoCategories.ammoIdOfGunStack(gun);
            if (ammo != null) want.merge(ammo, need(gun), Integer::sum);
        }
        for (Map.Entry<ResourceLocation, Integer> en : want.entrySet()) {
            int missing = en.getValue() - have(p, en.getKey());
            if (missing > 0) give(p, en.getKey(), missing);
        }
    }

    /**
     * 每秒（以及準備、重生時）呼叫：
     *   - 收掉創造彈藥箱（訓練場帶進來的也算）；
     *   - 身上出現沒發過備彈的槍，就發一份；
     *   - ai = true（AI 維持無限）：某種子彈備彈歸零，就補一份。
     */
    public static void tick(ServerPlayer p, boolean ai) {
        if (p == null || !p.isAlive() || p.isSpectator()) return;
        stripCreativeBoxes(p);
        Set<String> done = STOCKED.computeIfAbsent(p.getUUID(), k -> new HashSet<>());
        Set<String> refilled = new HashSet<>(); // 這一輪已經補過的子彈種類
        for (ItemStack gun : guns(p)) {
            ResourceLocation ammo = AmmoCategories.ammoIdOfGunStack(gun);
            if (ammo == null) continue;
            ResourceLocation gid = GunCompat.gunId(gun);
            if (gid != null && done.add(gid.toString())) {
                give(p, ammo, need(gun));
                refilled.add(ammo.toString());
            } else if (ai && !refilled.contains(ammo.toString()) && have(p, ammo) <= 0) {
                give(p, ammo, need(gun));
                refilled.add(ammo.toString());
            }
        }
    }

    /** 整套換新或開局：清掉身上所有備彈與創造彈藥箱，已發記錄歸零（接著 tick 會重發）。 */
    public static void reset(ServerPlayer p) {
        STOCKED.remove(p.getUUID());
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && (s.is(GunCompat.AMMO) || isCreativeBox(s))) inv.setItem(i, ItemStack.EMPTY);
        }
    }

    /** 只清「已發記錄」（進場地、離開對局等）。 */
    public static void forget(UUID id) { STOCKED.remove(id); }

    // ── 創造彈藥箱 ───────────────────────────────────────────────────────────

    /** TACZ 彈藥箱：有 AllTypeCreative 標籤的才是無限的（一般彈藥箱裝的是真的子彈，不處理）。 */
    public static boolean isCreativeBox(ItemStack s) {
        if (s.isEmpty() || !s.hasTag() || !s.getTag().getBoolean("AllTypeCreative")) return false;
        ResourceLocation key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem());
        return key != null && key.toString().equals("tacz:ammo_box");
    }

    private static void stripCreativeBoxes(ServerPlayer p) {
        Inventory inv = p.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isCreativeBox(inv.getItem(i))) { inv.setItem(i, ItemStack.EMPTY); changed = true; }
        }
        if (changed) p.inventoryMenu.broadcastChanges();
    }

    /** 這把槍吃哪種子彈（給測試與 UI 用）。 */
    @Nullable
    public static ResourceLocation ammoOf(ItemStack gun) { return AmmoCategories.ammoIdOfGunStack(gun); }
}
