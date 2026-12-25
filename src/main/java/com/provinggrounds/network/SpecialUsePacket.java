package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: SpecialUsePacket.java
 * 目的: 客戶端 → 伺服器。特殊道具的操作（伺服器在 SpecialUse.onAction 驗證）：
 *   KEY     按了特殊道具鍵但不是拿起：擊退盾衝撞、傳送珠傳送，或問伺服器為什麼不能用；
 *   HOLD    把特殊道具拿到手上；CANCEL 收起；CONFIRM 右鍵施放手上的特殊道具。
 */
public record SpecialUsePacket(byte action) {

    public static final byte KEY = 0, HOLD = 1, CANCEL = 2, CONFIRM = 3;

    public void encode(FriendlyByteBuf buf) { buf.writeByte(action); }

    public static SpecialUsePacket decode(FriendlyByteBuf buf) { return new SpecialUsePacket(buf.readByte()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        ctx.get().enqueueWork(() -> { if (p != null) com.provinggrounds.special.SpecialUse.onAction(p, action); });
        ctx.get().setPacketHandled(true);
    }
}
