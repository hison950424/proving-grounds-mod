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
            for (int i = 0; i < 9; i++) savedHotbar[i] = inv.items.get(i).copy();
            savedOffhand = inv.offhand.get(0).copy();
            savedSelected = inv.selected;
        }
        for (int i = 0; i < 9; i++) inv.items.set(i, i < s.hotbar().size() ? s.hotbar().get(i).copy() : ItemStack.EMPTY);
        inv.offhand.set(0, s.offhand().copy());
        inv.selected = Math.max(0, Math.min(8, s.selected()));
    }

    private static void restoreProxy() {
        Minecraft mc = Minecraft.getInstance();
        if (savedHotbar == null) return;
        if (mc.player != null) {
            var inv = mc.player.getInventory();
            for (int i = 0; i < 9; i++) inv.items.set(i, savedHotbar[i]);
            inv.offhand.set(0, savedOffhand);
            inv.selected = savedSelected;
        }
        savedHotbar = null;
    }
}
