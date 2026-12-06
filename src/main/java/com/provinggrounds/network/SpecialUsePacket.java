package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: SpecialUsePacket.java
 * 目的: 客戶端 → 伺服器。玩家按下「使用特殊物品」鍵（預設 Q）或二段預瞄取消／確認施放封包。
 */
public record SpecialUsePacket(byte action) {

    public static final byte ACTION_KEY        = 0;
    public static final byte ACTION_CANCEL     = 1;
    public static final byte ACTION_CONFIRM    = 2;
    public static final byte ACTION_PIN_START  = 3;
    public static final byte ACTION_PIN_CANCEL = 4;

    public static SpecialUsePacket key() { return new SpecialUsePacket(ACTION_KEY); }
    public static SpecialUsePacket cancel() { return new SpecialUsePacket(ACTION_CANCEL); }
    public static SpecialUsePacket confirm() { return new SpecialUsePacket(ACTION_CONFIRM); }
    public static SpecialUsePacket pinStart() { return new SpecialUsePacket(ACTION_PIN_START); }
    public static SpecialUsePacket pinCancel() { return new SpecialUsePacket(ACTION_PIN_CANCEL); }

    public void encode(FriendlyByteBuf buf) { buf.writeByte(action); }

    public static SpecialUsePacket decode(FriendlyByteBuf buf) { return new SpecialUsePacket(buf.readByte()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (p != null) {
                com.provinggrounds.modes.BattleRoyaleMode.get().interruptProgress(p);
                com.provinggrounds.special.SpecialUse.onAction(p, action);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
