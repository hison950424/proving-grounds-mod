package com.provinggrounds.special;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 檔案: SpecialPreviewManager.java
 * 目的: 誰正把特殊道具拿在手上（伺服器權威）。快捷欄選的格子不會變，只是手上改顯示特殊道具、武器鎖住（DiveLock.weaponsLocked）；
 *   收起後原本的武器立刻能用。拿起／收起會廣播給其他人換第三人稱模型。
 *   本人的客戶端先行預測，伺服器只在「不准拿、被迫收起、施放成功」時通知本人收起。
 *   AI 不走這裡：直接呼叫 SpecialUse.useNow。
 */
public final class SpecialPreviewManager {

    private static final Map<UUID, SpecialType> HOLDING = new ConcurrentHashMap<>();
    /** 客戶端查詢本人是否拿著（由 SpecialPreviewClient 註冊，避免共用類別引用客戶端類別）。 */
    private static volatile Predicate<Player> clientHolding = p -> false;

    private SpecialPreviewManager() {}

    public static void setClientProvider(Predicate<Player> provider) { clientHolding = provider; }

    /** 雙端：這個人是不是正拿著特殊道具（客戶端只認得自己）。 */
    public static boolean isPreviewing(@Nullable Entity e) {
        if (!(e instanceof Player p)) return false;
        return p.level().isClientSide() ? clientHolding.test(p) : HOLDING.containsKey(p.getUUID());
    }

    static void start(ServerPlayer p, SpecialType type) {
        HOLDING.put(p.getUUID(), type);
        p.stopUsingItem();
        GunCompat.cancelGunAction(p); // 收鏡、取消換彈
        broadcast(p, type, false);
    }

    /** 收起。tellSelf = 要不要通知本人（本人自己按的就不用）。 */
    public static void end(ServerPlayer p, boolean tellSelf) {
        if (HOLDING.remove(p.getUUID()) != null) broadcast(p, null, tellSelf);
        else if (tellSelf) reject(p);
    }

    /** 不准拿起：叫本人的客戶端收回去。 */
    static void reject(ServerPlayer p) { PGNetwork.sendTo(p, packet(p, null)); }

    /** 拿著的期間每 tick 檢查：死亡、道具換了、開始身法或被鎖住就收起。 */
    static void tick(ServerPlayer p) {
        SpecialType type = HOLDING.get(p.getUUID());
        if (type == null) return;
        if (!p.isAlive() || KnockbackShield.active(p) || SpecialItem.typeOf(SpecialSlot.get(p)) != type
            || SpecialUse.blockReason(p) != null) end(p, true);
    }

    static void resetAll(@Nullable MinecraftServer server) {
        if (server != null) {
            for (UUID id : List.copyOf(HOLDING.keySet())) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) end(p, true);
            }
        }
        HOLDING.clear();
    }

    private static SpecialFxPacket packet(ServerPlayer p, @Nullable SpecialType type) {
        return SpecialFxPacket.of(SpecialFxPacket.PREVIEW_SYNC, p.getId(), SpecialPreviewSpec.encodeSyncCode(type));
    }

    private static void broadcast(ServerPlayer p, @Nullable SpecialType type, boolean tellSelf) {
        SpecialFxPacket pkt = packet(p, type);
        for (ServerPlayer t : p.server.getPlayerList().getPlayers()) if (t != p || tellSelf) PGNetwork.sendTo(t, pkt);
    }
}
