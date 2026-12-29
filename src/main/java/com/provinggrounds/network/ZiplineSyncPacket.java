package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/** 伺服器 → 所有客戶端（第 26 批）：現在掛在滑索上的玩家（實體編號），客戶端據此畫雙手舉過頭。有變化才送。 */
public record ZiplineSyncPacket(int[] ids) {

    private static volatile Set<Integer> riding = Set.of();

    public static boolean isRiding(int entityId) { return riding.contains(entityId); }

    public static void clear() { riding = Set.of(); }

    public void encode(FriendlyByteBuf buf) { buf.writeVarIntArray(ids); }

    public static ZiplineSyncPacket decode(FriendlyByteBuf buf) { return new ZiplineSyncPacket(buf.readVarIntArray(1024)); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            Set<Integer> s = new HashSet<>();
            for (int id : ids) s.add(id);
            riding = Set.copyOf(s);
        });
        ctx.get().setPacketHandled(true);
    }
}
