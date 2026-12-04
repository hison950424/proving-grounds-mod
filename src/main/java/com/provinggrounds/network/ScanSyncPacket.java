package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: ScanSyncPacket.java
 * 目的: 伺服器 → 客戶端。敵人偵測器的目標位置（每 2 tick 更新）：
 *   tier 1 = 只顯示方位、2 = 加水平距離、3 = 再加高度差；blast = 爆破系列（全場都看得到）。空清單 = 清掉提示。
 */
public record ScanSyncPacket(List<Entry> entries) {

    public record Entry(double x, double y, double z, int tier, boolean blast) {}

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            buf.writeDouble(e.x());
            buf.writeDouble(e.y());
            buf.writeDouble(e.z());
            buf.writeByte(e.tier());
            buf.writeBoolean(e.blast());
        }
    }

    public static ScanSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 64);
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(new Entry(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readByte(), buf.readBoolean()));
        return new ScanSyncPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.special.client.ClientScanner.set(this)));
        ctx.get().setPacketHandled(true);
    }
}
