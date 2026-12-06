package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientSpawnShield;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: SpawnShieldPacket.java
 * 目的: 計畫書 AP-08：伺服器告訴玩家自己的重生區保護開／關。
 */
public record SpawnShieldPacket(boolean active) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpawnShieldPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "spawn_shield"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpawnShieldPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpawnShieldPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(active);
    }

    public static SpawnShieldPacket decode(RegistryFriendlyByteBuf buf) {
        return new SpawnShieldPacket(buf.readBoolean());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientSpawnShield.set(active));
}

    public static void handle(SpawnShieldPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
