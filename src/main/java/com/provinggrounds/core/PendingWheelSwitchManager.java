package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.br.BRDowned;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PendingWheelSwitchSyncPacket;
import com.provinggrounds.special.ActionLock;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: PendingWheelSwitchManager.java
 * 目的: 計畫書 AU-02 ～ AU-04 物品輪盤延遲切換佇列核心管理器（雙端同步、零 Client 依賴）：
 *   1. 使用醫療用品／[護甲電池]／投擲物／換彈／連射中，開啟輪盤選裝改為寫入待切換佇列，絕不打斷當前使用。
 *   2. 讀條跑滿、投擲物鬆手丟出（含數量歸零變空手）、換彈或開火結束的當 tick 立即執行輪盤切換。
 *   3. 選回同一物品、手動按 1～9／滾輪切槽、倒地、死亡、開啟容器、換維度、切模式或登出時同 tick 清除佇列。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PendingWheelSwitchManager {

    public enum SwitchDecision {
        EXECUTE_IMMEDIATE,
        QUEUE_PENDING,
        CANCEL_SAME_ITEM,
        NO_OP
    }

    public enum CancelReason {
        SAME_ITEM_SELECTED,
        MANUAL_HOTBAR_SWITCH,
        MANUAL_SCROLL_SWITCH,
        DOWNED,
        DEATH,
        CONTAINER_OPEN,
        DIMENSION_CHANGE,
        GAME_MODE_CHANGE,
        LOGOUT,
        MODE_INACTIVE
    }

    public record PendingSwitch(int targetSlot, int fromSlot, ItemStack targetTemplate) {}

    public record ClientPendingView(boolean active, int targetSlot, int fromSlot, ItemStack previewStack, long changedAtMs) {}

    private static final Map<UUID, PendingSwitch> SERVER_PENDING = new ConcurrentHashMap<>();
    private static volatile @Nullable ClientPendingView clientView;

    private PendingWheelSwitchManager() {}

    /** 純決策運算（供單元測試直接驗證 AU-02 / AU-03 規則）。 */
    public static SwitchDecision decideSelection(boolean validTarget, boolean activelyUsing, boolean sameAsActiveItem) {
        if (!validTarget) return SwitchDecision.NO_OP;
        if (sameAsActiveItem) return SwitchDecision.CANCEL_SAME_ITEM;
        return activelyUsing ? SwitchDecision.QUEUE_PENDING : SwitchDecision.EXECUTE_IMMEDIATE;
    }

    /** 純取消條件判定（AU-03 全域異常／手動取消清單）。 */
    public static boolean shouldCancelOn(CancelReason reason) {
        return reason != null;
    }

    /** 伺服器端收到輪盤選擇請求時的唯一入口（取代直接呼叫 p.stopUsingItem）。 */
    public static void handleWheelSelection(ServerPlayer p, int target, int fromSlot) {
        if (p == null || !HotbarRules.active(p) || ActionLock.brainwashed(p)) return;
        if ((target != HotbarRules.HEAL && target != HotbarRules.THROW) || fromSlot < 0 || fromSlot > 35) return;

        Inventory inv = p.getInventory();
        ItemStack chosen = inv.getItem(fromSlot);
        HotbarRules.Kind want = target == HotbarRules.HEAL ? HotbarRules.Kind.HEALING : HotbarRules.Kind.THROWABLE;
        boolean valid = !chosen.isEmpty() && HotbarRules.kind(chosen) == want;
        boolean activelyUsing = ItemUsageStateHelper.isActivelyUsingItem(p);
        boolean sameAsActive = valid && ItemUsageStateHelper.isSameAsActiveItem(p, target, fromSlot);

        switch (decideSelection(valid, activelyUsing, sameAsActive)) {
            case CANCEL_SAME_ITEM -> clearServer(p);
            case QUEUE_PENDING -> {
                ItemStack snapshot = chosen.copy();
                snapshot.setCount(1);
                SERVER_PENDING.put(p.getUUID(), new PendingSwitch(target, fromSlot, snapshot));
                PGNetwork.sendTo(p, new PendingWheelSwitchSyncPacket(true, target, fromSlot, chosen.copy()));
            }
            case EXECUTE_IMMEDIATE -> {
                clearServer(p);
                HotbarRules.wheelSelect(p, target, fromSlot);
            }
            case NO_OP -> {}
        }
    }

    /** 伺服器每 tick（必須於 HotbarRules.autoRefill 之前）檢查異常清除與完成執行點。 */
    public static void tickServer(ServerPlayer p) {
        if (p == null) return;
        PendingSwitch pending = SERVER_PENDING.get(p.getUUID());
        if (pending == null) return;

        if (!HotbarRules.active(p) || !p.isAlive() || p.isSpectator() || BRDowned.isDowned(p)
            || ActionLock.brainwashed(p) || p.containerMenu != p.inventoryMenu) {
            clearServer(p);
            return;
        }
        if (ItemUsageStateHelper.isActivelyUsingItem(p)) {
            return;
        }
        executePendingNow(p, pending);
    }

    /** 客戶端通知：剛剛結束射擊或換彈可立即結算（伺服器仍須自行核對已非使用中）。 */
    public static void tryExecuteReadyFromClient(ServerPlayer p) {
        if (p == null) return;
        PendingSwitch pending = SERVER_PENDING.get(p.getUUID());
        if (pending == null) return;
        if (!ItemUsageStateHelper.isActivelyUsingItem(p)) {
            executePendingNow(p, pending);
        }
    }

    private static void executePendingNow(ServerPlayer p, PendingSwitch pending) {
        SERVER_PENDING.remove(p.getUUID());
        int resolvedFrom = resolveSlot(p.getInventory(), pending.fromSlot(), pending.targetTemplate(), pending.targetSlot());
        if (resolvedFrom >= 0) {
            HotbarRules.wheelSelect(p, pending.targetSlot(), resolvedFrom);
        }
        PGNetwork.sendTo(p, new PendingWheelSwitchSyncPacket(false, pending.targetSlot(), pending.fromSlot(), pending.targetTemplate()));
    }

    private static int resolveSlot(Inventory inv, int preferredSlot, ItemStack template, int targetSlot) {
        HotbarRules.Kind want = targetSlot == HotbarRules.HEAL ? HotbarRules.Kind.HEALING : HotbarRules.Kind.THROWABLE;
        if (preferredSlot >= 0 && preferredSlot <= 35) {
            ItemStack at = inv.getItem(preferredSlot);
            if (!at.isEmpty() && HotbarRules.kind(at) == want && ItemStack.isSameItemSameComponents(at, template)) {
                return preferredSlot;
            }
        }
        for (int i = 0; i <= 35; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && HotbarRules.kind(s) == want && ItemStack.isSameItemSameComponents(s, template)) {
                return i;
            }
        }
        return -1;
    }

    public static void clearServer(@Nullable ServerPlayer p) {
        if (p == null) return;
        if (SERVER_PENDING.remove(p.getUUID()) != null) {
            PGNetwork.sendTo(p, new PendingWheelSwitchSyncPacket(false, -1, -1, ItemStack.EMPTY));
        }
    }

    public static void clearAllServer() {
        SERVER_PENDING.clear();
    }

    public static boolean hasPending(@Nullable UUID playerId) {
        return playerId != null && SERVER_PENDING.containsKey(playerId);
    }

    // ── AU-03 伺服器生命週期與異常狀態即時清理 ─────────────────────────────

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            clearServer(p);
            GunCompat.clearShootState(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            clearServer(p);
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            clearServer(p);
        }
    }

    @SubscribeEvent
    public static void onGameModeChange(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            clearServer(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            SERVER_PENDING.remove(p.getUUID());
            GunCompat.clearShootState(p.getUUID());
        }
    }

    // ── 客戶端同步快照（純資料，無 Client 類別依賴）──────────────────────────

    public static void applyClientSync(boolean active, int targetSlot, int fromSlot, ItemStack previewStack) {
        if (!active) {
            ClientPendingView prev = clientView;
            if (prev != null && prev.active()) {
                clientView = new ClientPendingView(false, prev.targetSlot(), prev.fromSlot(), prev.previewStack(), System.currentTimeMillis());
            } else {
                clientView = null;
            }
            return;
        }
        clientView = new ClientPendingView(true, targetSlot, fromSlot, previewStack == null ? ItemStack.EMPTY : previewStack, System.currentTimeMillis());
    }

    @Nullable
    public static ClientPendingView clientView() {
        return clientView;
    }

    public static boolean hasClientPending() {
        ClientPendingView v = clientView;
        return v != null && v.active();
    }

    public static void clearClient() {
        clientView = null;
    }
}
