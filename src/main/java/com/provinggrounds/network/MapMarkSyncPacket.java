package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: MapMarkSyncPacket.java
 * 目的: 伺服器 → 客戶端。自己看得到的全部地圖標點（整份清單取代舊的；每人最多一個）。畫面由 ui/ClientPing、MapRender 處理。
 */
public record MapMarkSyncPacket(List<Mark> marks) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MapMarkSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "map_mark_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MapMarkSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MapMarkSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 一個地圖標點（世界座標，只有水平位置）。number = 擁有者在隊伍裡的編號（1 起）。 */
    public record Mark(UUID owner, String name, double x, double z, int number) {}

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(marks.size());
        for (Mark m : marks) {
            buf.writeUUID(m.owner());
            buf.writeUtf(m.name(), 32);
            buf.writeDouble(m.x());
            buf.writeDouble(m.z());
            buf.writeVarInt(m.number());
        }
    }

    public static MapMarkSyncPacket decode(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 1000);
        List<Mark> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Mark(buf.readUUID(), buf.readUtf(32), buf.readDouble(), buf.readDouble(), buf.readVarInt()));
        }
        return new MapMarkSyncPacket(list);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () -> com.provinggrounds.ui.ClientPing.receiveMarks(marks)));
}

    public static void handle(MapMarkSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
