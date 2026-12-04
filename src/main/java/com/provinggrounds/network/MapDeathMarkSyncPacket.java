package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: MapDeathMarkSyncPacket.java
 * 目的: 伺服器 → 客戶端（計畫書 V-06）。自己看得到的同隊隊友死亡位置（整份清單取代舊的）。
 *       只會送給陣亡者的同隊成員（含已陣亡觀戰中的隊友），敵隊收不到。
 */
public record MapDeathMarkSyncPacket(List<Mark> marks) {

    public record Mark(UUID owner, String name, double x, double z) {}

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(marks.size());
        for (Mark m : marks) {
            buf.writeUUID(m.owner());
            buf.writeUtf(m.name(), 32);
            buf.writeDouble(m.x());
            buf.writeDouble(m.z());
        }
    }

    public static MapDeathMarkSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 200);
        List<Mark> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(new Mark(buf.readUUID(), buf.readUtf(32), buf.readDouble(), buf.readDouble()));
        return new MapDeathMarkSyncPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.provinggrounds.ui.ClientPing.receiveDeaths(marks)));
        ctx.get().setPacketHandled(true);
    }
}
