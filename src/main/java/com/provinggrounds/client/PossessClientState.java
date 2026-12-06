package com.provinggrounds.client;

import com.provinggrounds.network.PossessMenuPacket;
import com.provinggrounds.network.SyncPossessedTargetPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 檔案: PossessClientState.java
 * 目的: 客戶端：附身觀戰的狀態（計畫書 Y）。
 *   ① 目前附身目標的唯讀快照（伺服器每 2 tick 更新；超過 1.5 秒沒更新視為失效）。
 *   ② 大逃殺陣亡者的狀態（0 無、1 附身隊友中、2 在跑酷塔）與可觀戰隊友清單，給 M 選單用。
 *   ③ 第一人稱手持物代理：附身期間把快照的快捷欄／副手／選中格暫時寫進本地（旁觀者）玩家的背包，
 *      第一人稱渲染器就會畫出對方手上的東西；解除附身立即還原。這只動客戶端記憶體，不送任何操作給伺服器。
 */
public final class PossessClientState {

    @Nullable private static volatile SyncPossessedTargetPacket snapshot;
    private static volatile long updatedMs;
    private static volatile byte menuState;
    private static volatile List<PossessMenuPacket.Entry> mates = List.of();

    // 代理前的原始背包內容
    @Nullable private static ItemStack[] savedHotbar;
    private static ItemStack savedOffhand = ItemStack.EMPTY;
    private static int savedSelected;
    private static float aimSmooth;

    private PossessClientState() {}

    public static void apply(SyncPossessedTargetPacket p) {
        if (p.isClear()) {
            clear();
            return;
        }
        snapshot = p;
        updatedMs = System.currentTimeMillis();
    }

    public static void clear() {
        snapshot = null;
        aimSmooth = 0f;
        restoreProxy();
    }

    /** 登出或換世界時：全部歸零。 */
    public static void reset() {
        clear();
        menuState = 0;
        mates = List.of();
    }

    public static boolean isPossessing() {
        return current() != null;
    }

    @Nullable
    public static SyncPossessedTargetPacket current() {
        SyncPossessedTargetPacket s = snapshot;
        if (s == null) return null;
        if (System.currentTimeMillis() - updatedMs > 1500) {
            snapshot = null;
            aimSmooth = 0f;
            restoreProxy();
            return null;
        }
        return s;
    }

    public static void setMenu(PossessMenuPacket p) {
        menuState = p.state();
        mates = List.copyOf(p.entries());
        if (menuState == 0) clear();
    }

    public static byte menuState() { return menuState; }

    public static List<PossessMenuPacket.Entry> mates() { return mates; }

    // ── 第一人稱手持物代理 ──────────────────────────────────────────────────

    /** 每個客戶端 tick 呼叫：附身中就把對方的手持物寫進本地背包，否則還原。 */
    public static void tickProxy() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        SyncPossessedTargetPacket s = current();
        if (s == null || !mc.player.isSpectator()) {
            restoreProxy();
            return;
        }
        var inv = mc.player.getInventory();
        if (savedHotbar == null) {
            savedHotbar = new ItemStack[9];
            for (int i = 0; i < 9; i++) savedHotbar[i] = inv.getNonEquipmentItems().get(i).copy();
            savedOffhand = inv.getItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND).copy();
            savedSelected = inv.getSelectedSlot();
        }
        // AB-03 差異式代理：只有內容真的變了才換掉那一格，避免每 tick 新物件讓第一人稱手持物重新「舉起」而上下抖動
        for (int i = 0; i < 9; i++) {
            ItemStack want = i < s.hotbar().size() ? s.hotbar().get(i) : ItemStack.EMPTY;
            if (!sameStack(inv.getNonEquipmentItems().get(i), want)) inv.getNonEquipmentItems().set(i, want.copy());
        }
        if (!sameStack(inv.getItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND), s.offhand())) {
            inv.setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, s.offhand().copy());
        }
        int sel = Math.max(0, Math.min(8, s.selected()));
        if (inv.getSelectedSlot() != sel) inv.setSelectedSlot(sel);
        // 瞄準進度每個客戶端 tick 往伺服器快照靠近（快照 2 tick 一次，這裡補間）
        float goal = s.aiming() ? Math.max(0.02f, s.aimingProgress()) : 0f;
        aimSmooth += (goal - aimSmooth) * 0.5f;
        if (Math.abs(goal - aimSmooth) < 0.01f) aimSmooth = goal;
    }

    private static boolean sameStack(ItemStack a, ItemStack b) {
        return ItemStack.matches(a, b);
    }

    /** 目前平滑後的目標瞄準進度（0～1），給 FOV 事件用；沒附身回 0。 */
    public static float aimSmooth() { return current() == null ? 0f : aimSmooth; }

    /** 附身目標的皮膚（給第一人稱手臂用）；找不到回 null。 */
    @Nullable
    public static net.minecraft.client.player.AbstractClientPlayer targetPlayer() {
        SyncPossessedTargetPacket s = current();
        Minecraft mc = Minecraft.getInstance();
        if (s == null || mc.level == null) return null;
        return mc.level.getEntity(s.targetId()) instanceof net.minecraft.client.player.AbstractClientPlayer a ? a : null;
    }

    private static void restoreProxy() {
        Minecraft mc = Minecraft.getInstance();
        if (savedHotbar == null) return;
        if (mc.player != null) {
            var inv = mc.player.getInventory();
            for (int i = 0; i < 9; i++) inv.getNonEquipmentItems().set(i, savedHotbar[i]);
            inv.setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, savedOffhand);
            inv.setSelectedSlot(savedSelected);
        }
        savedHotbar = null;
        aimSmooth = 0f;
    }
}
