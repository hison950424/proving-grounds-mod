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
import java.util.function.Supplier;

/**
 * 檔案: ScanSyncPacket.java
 * 目的: 伺服器 → 客戶端。敵人偵測器的目標位置（每 2 tick 更新）：
 *   tier 1 = 只顯示方位、2 = 加水平距離、3 = 再加高度差；blast = 爆破系列（全場都看得到）。空清單 = 清掉提示。
 */
public record ScanSyncPacket(List<Entry> entries) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ScanSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "scan_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ScanSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ScanSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public record Entry(double x, double y, double z, int tier, boolean blast) {}

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            buf.writeDouble(e.x());
            buf.writeDouble(e.y());
            buf.writeDouble(e.z());
            buf.writeByte(e.tier());
            buf.writeBoolean(e.blast());
        }
    }

    public static ScanSyncPacket decode(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 64);
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(new Entry(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readByte(), buf.readBoolean()));
        return new ScanSyncPacket(list);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.special.client.ClientScanner.set(this)));
}

    public static void handle(ScanSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
