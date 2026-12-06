package com.provinggrounds.special;

import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 檔案: SpecialPreviewManager.java
 * 目的: 計畫書 AX-03 特殊道具二段式預瞄狀態管理器（伺服器核心，零客戶端類別依賴）：
 *   - 記錄玩家是否正處於手持特殊道具預瞄狀態，以及預瞄前所持有之一般快捷欄索引（0..8）；
 *   - 與 DiveLock 聯動（手持特殊道具期間禁止槍械開火／開鏡與近戰揮擊，確保雙手狀態一致）；
 *   - 當玩家取消預瞄（滾輪／數字鍵切回）或確認施放完成後，立刻清除預瞄並切回原本武器，並廣播第三人稱手持狀態同步封包。
 */
public final class SpecialPreviewManager {

    private record PreviewEntry(SpecialType type, int returnSlot, long startedTick) {}

    private static final Map<UUID, PreviewEntry> SERVER_PREVIEWS = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> SERVER_PIN_PULLED = ConcurrentHashMap.newKeySet();
    private static volatile @Nullable Function<Player, SpecialType> clientPreviewProvider;
    private static volatile @Nullable java.util.function.Predicate<Player> clientPinProvider;

    private SpecialPreviewManager() {}

    /** 由客戶端模組註冊本地／遠端預瞄查詢回呼（避免核心類別直接引用客戶端類別）。 */
    public static void setClientPreviewProvider(Function<Player, SpecialType> provider) {
        clientPreviewProvider = provider;
    }

    public static void setClientPinProvider(java.util.function.Predicate<Player> provider) {
        clientPinProvider = provider;
    }

    /** 雙端通用：是否正處於手持投擲類特殊道具長按右鍵拔銷預備狀態（相容 AU 輪盤延遲切換）。 */
    public static boolean isPinPulled(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        if (p.level().isClientSide()) {
            var fn = clientPinProvider;
            return fn != null && fn.test(p);
        }
        return SERVER_PIN_PULLED.contains(p.getUUID());
    }

    public static void setPinPulled(ServerPlayer p, boolean pulled) {
        if (p == null) return;
        if (pulled && SERVER_PREVIEWS.containsKey(p.getUUID())) {
            SERVER_PIN_PULLED.add(p.getUUID());
        } else {
            SERVER_PIN_PULLED.remove(p.getUUID());
        }
    }

    /** 雙端通用：該實體是否正處於手持特殊道具預瞄狀態（封鎖槍械開火／開鏡與近戰揮擊）。 */
    public static boolean isPreviewing(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        if (p.level().isClientSide()) {
            Function<Player, SpecialType> fn = clientPreviewProvider;
            return fn != null && fn.apply(p) != null;
        }
        return SERVER_PREVIEWS.containsKey(p.getUUID());
    }

    @Nullable
    public static SpecialType serverPreviewType(UUID id) {
        PreviewEntry e = SERVER_PREVIEWS.get(id);
        return e != null ? e.type() : null;
    }

    public static boolean startPreview(ServerPlayer p, SpecialType type) {
        int slot = SpecialPreviewSpec.isNormalHotbarSlot(p.getInventory().getSelectedSlot()) ? p.getInventory().getSelectedSlot() : 0;
        SERVER_PREVIEWS.put(p.getUUID(), new PreviewEntry(type, slot, p.level().getServer().getTickCount()));
        p.stopUsingItem();
        com.provinggrounds.compat.GunCompat.cancelGunAction(p);
        broadcast(p, type);
        return true;
    }

    public static void cancelPreview(ServerPlayer p, boolean restoreSlot) {
        SERVER_PIN_PULLED.remove(p.getUUID());
        PreviewEntry prev = SERVER_PREVIEWS.remove(p.getUUID());
        if (prev == null) return;
        if (restoreSlot && SpecialPreviewSpec.isNormalHotbarSlot(prev.returnSlot())) {
            p.getInventory().setSelectedSlot(prev.returnSlot());
            p.connection.send(new ClientboundSetHeldSlotPacket(prev.returnSlot()));
        }
        broadcast(p, null);
    }

    public static int completeAndConsumeReturnSlot(ServerPlayer p) {
        SERVER_PIN_PULLED.remove(p.getUUID());
        PreviewEntry prev = SERVER_PREVIEWS.remove(p.getUUID());
        broadcast(p, null);
        return prev != null && SpecialPreviewSpec.isNormalHotbarSlot(prev.returnSlot()) ? prev.returnSlot() : -1;
    }

    public static void tickServer(ServerPlayer p) {
        PreviewEntry entry = SERVER_PREVIEWS.get(p.getUUID());
        if (entry == null) return;
        ItemStack stack = SpecialSlot.get(p);
        SpecialType current = SpecialItem.typeOf(stack);
        if (!p.isAlive() || p.isSpectator()
            || current != entry.type()
            || ActionLock.blocksSpecial(p)
            || com.provinggrounds.core.DiveLock.locked(p)
            || KnockbackShield.active(p)) {
            cancelPreview(p, false);
        }
    }

    public static void resetAll(@Nullable MinecraftServer server) {
        if (server != null) {
            for (UUID id : SERVER_PREVIEWS.keySet()) {
                ServerPlayer sp = server.getPlayerList().getPlayer(id);
                if (sp != null) broadcast(sp, null);
            }
        }
        SERVER_PREVIEWS.clear();
        SERVER_PIN_PULLED.clear();
    }

    private static void broadcast(ServerPlayer p, @Nullable SpecialType type) {
        PGNetwork.sendToAll(SpecialFxPacket.of(SpecialFxPacket.PREVIEW_SYNC, p.getId(), SpecialPreviewSpec.encodeSyncCode(type)));
    }
}
