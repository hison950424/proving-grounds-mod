package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: SizeSyncPacket.java
 * 目的: 伺服器 → 客戶端。目前體型被放大／縮小的玩家（含 AI）與倍率；不在清單裡的就是正常大小。
 */
public record SizeSyncPacket(Map<UUID, Float> scales) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(scales.size());
        scales.forEach((id, f) -> {
            buf.writeUUID(id);
            buf.writeFloat(f);
        });
    }

    public static SizeSyncPacket decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        Map<UUID, Float> map = new HashMap<>();
        for (int i = 0; i < n; i++) {
            UUID id = buf.readUUID();
            map.put(id, buf.readFloat());
        }
        return new SizeSyncPacket(map);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.special.client.ClientPlan15.applySizes(this)));
        ctx.get().setPacketHandled(true);
    }
}
