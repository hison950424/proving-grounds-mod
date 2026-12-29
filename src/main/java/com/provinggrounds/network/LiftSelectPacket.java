package com.provinggrounds.network;

import com.provinggrounds.lift.Lifts;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客戶端 → 伺服器（第 28 批）：在電梯平台的面板上選了樓層（master＝電梯主格、stop＝停靠高度；伺服器再驗證人在平台上）。 */
public record LiftSelectPacket(BlockPos master, int stop) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(master);
        buf.writeVarInt(stop);
    }

    public static LiftSelectPacket decode(FriendlyByteBuf buf) { return new LiftSelectPacket(buf.readBlockPos(), buf.readVarInt()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) Lifts.select(p, master, stop);
        });
        ctx.get().setPacketHandled(true);
    }
}
