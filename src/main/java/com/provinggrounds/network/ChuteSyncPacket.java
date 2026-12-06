package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 檔案: ChuteSyncPacket.java
 * 目的: 伺服器 → 客戶端：現在「降落傘打開中」的玩家（實體編號）。計畫書 6 D4：跳傘不再用降落傘物品，
 *   所以客戶端改看這份清單畫傘衣、舉手（ParachuteRenderer、HumanoidArmsMixin）。有變化才送。
 */
public record ChuteSyncPacket(int[] ids) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ChuteSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "chute_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ChuteSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ChuteSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    /** 客戶端：打開降落傘中的實體編號。 */
    private static volatile Set<Integer> open = Set.of();

    /** 大逃殺與非大逃殺重新跳傘皆可顯示傘衣。 */
    public static boolean isOpen(int entityId) { return open.contains(entityId); }

    public static void clear() { open = Set.of(); }

    public void encode(RegistryFriendlyByteBuf buf) { buf.writeVarIntArray(ids); }

    public static ChuteSyncPacket decode(RegistryFriendlyByteBuf buf) { return new ChuteSyncPacket(buf.readVarIntArray(1024)); }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Set<Integer> s = new HashSet<>();
            for (int id : ids) s.add(id);
            open = Set.copyOf(s);
        });
}

    public static void handle(ChuteSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
