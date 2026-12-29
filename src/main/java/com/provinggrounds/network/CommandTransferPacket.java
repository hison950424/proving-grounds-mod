package com.provinggrounds.network;

import com.provinggrounds.modes.arena.CommandControl;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: CommandTransferPacket.java
 * 目的: 客戶端 → 伺服器：把自己指揮的全部 AI 交給同隊的一位隊友（真人）。驗證一律在 {@link CommandControl#transfer}。
 */
public record CommandTransferPacket(UUID to) {

    public void encode(FriendlyByteBuf buf) { buf.writeUUID(to); }

    public static CommandTransferPacket decode(FriendlyByteBuf buf) { return new CommandTransferPacket(buf.readUUID()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) CommandControl.transfer(p, to);
        });
        ctx.get().setPacketHandled(true);
    }
}
