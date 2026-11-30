package com.provinggrounds.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: ServerStatsPacket.java
 * 目的: 伺服器 → 客戶端。全服累計數據（players 清單：每人一份 PlayerStats 的存檔格式，加上 id、level、parkour_best）。
 */
public record ServerStatsPacket(CompoundTag data) {

    public void encode(FriendlyByteBuf buf) { buf.writeNbt(data); }

    public static ServerStatsPacket decode(FriendlyByteBuf buf) {
        CompoundTag t = buf.readAnySizeNbt();
        return new ServerStatsPacket(t == null ? new CompoundTag() : t);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.ui.ServerStatsScreen.receive(data)));
        ctx.get().setPacketHandled(true);
    }
}
