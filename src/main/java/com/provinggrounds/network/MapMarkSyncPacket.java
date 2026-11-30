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
 * 檔案: MapMarkSyncPacket.java
 * 目的: 伺服器 → 客戶端。自己看得到的全部地圖標點（整份清單取代舊的；每人最多一個）。畫面由 ui/ClientPing、MapRender 處理。
 */
public record MapMarkSyncPacket(List<Mark> marks) {

    /** 一個地圖標點（世界座標，只有水平位置）。number = 擁有者在隊伍裡的編號（1 起）。 */
    public record Mark(UUID owner, String name, double x, double z, int number) {}

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(marks.size());
        for (Mark m : marks) {
            buf.writeUUID(m.owner());
            buf.writeUtf(m.name(), 32);
            buf.writeDouble(m.x());
            buf.writeDouble(m.z());
            buf.writeVarInt(m.number());
        }
    }

    public static MapMarkSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 1000);
        List<Mark> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Mark(buf.readUUID(), buf.readUtf(32), buf.readDouble(), buf.readDouble(), buf.readVarInt()));
        }
        return new MapMarkSyncPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.provinggrounds.ui.ClientPing.receiveMarks(marks)));
        ctx.get().setPacketHandled(true);
    }
}
