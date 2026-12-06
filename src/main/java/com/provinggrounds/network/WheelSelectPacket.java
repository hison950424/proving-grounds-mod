package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.PendingWheelSwitchManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: WheelSelectPacket.java
 * 目的: 客戶端 → 伺服器。補品／投擲物輪盤選好種類（計畫書 B2 + AU-02 / AU-03）：
 *   target = 3（第 4 格，補品）或 4（第 5 格，投擲物）；
 *   fromSlot >= 0 交由 PendingWheelSwitchManager 判定即時切換或延遲排程；
 *   fromSlot = CANCEL_PENDING (-2) 取消待切換佇列；CLIENT_READY_EXECUTE (-3) 通知伺服器開火／使用剛結束可立即結算。
 */
public record WheelSelectPacket(int target, int fromSlot) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<WheelSelectPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "wheel_select"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WheelSelectPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), WheelSelectPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 舊版相容標記（不再打斷當前使用中物品）。 */
    public static final int OPENED = -1;
    /** AU-03：手動按 1～9／滾輪切槽或選回同物品時取消待切換佇列。 */
    public static final int CANCEL_PENDING = -2;
    /** AU-02：客戶端偵測鬆開開火鍵／動作結束時立即請求結算待切換佇列。 */
    public static final int CLIENT_READY_EXECUTE = -3;

    public static WheelSelectPacket cancelPending() {
        return new WheelSelectPacket(0, CANCEL_PENDING);
    }

    public static WheelSelectPacket clientReady() {
        return new WheelSelectPacket(0, CLIENT_READY_EXECUTE);
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeByte(target);
        buf.writeByte(fromSlot);
    }

    public static WheelSelectPacket decode(RegistryFriendlyByteBuf buf) {
        return new WheelSelectPacket(buf.readByte(), buf.readByte());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null) return;
            if (fromSlot == OPENED) return; // AU-02：開啟輪盤絕不打斷當前物品使用
            if (fromSlot == CANCEL_PENDING) {
                PendingWheelSwitchManager.clearServer(p);
                return;
            }
            if (fromSlot == CLIENT_READY_EXECUTE) {
                PendingWheelSwitchManager.tryExecuteReadyFromClient(p);
                return;
            }
            PendingWheelSwitchManager.handleWheelSelection(p, target, fromSlot);
        });
}

    public static void handle(WheelSelectPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
