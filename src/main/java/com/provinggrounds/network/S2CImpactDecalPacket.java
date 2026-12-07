package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 檔案: S2CImpactDecalPacket.java
 * 目的: 計畫書 v0.52.2 (3) 實彈命中實體方塊並停止（未穿透）時，通知客戶端於撞擊表面生成高溫冷卻漸變彈孔貼花。
 */
public record S2CImpactDecalPacket(
    double hitX,
    double hitY,
    double hitZ,
    float normalX,
    float normalY,
    float normalZ
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CImpactDecalPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "s2_c_impact_decal"));
    public static final StreamCodec<RegistryFriendlyByteBuf, S2CImpactDecalPacket> STREAM_CODEC =
        CustomPacketPayload.codec(S2CImpactDecalPacket::encode, S2CImpactDecalPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(S2CImpactDecalPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeDouble(pkt.hitX);
        buf.writeDouble(pkt.hitY);
        buf.writeDouble(pkt.hitZ);
        buf.writeFloat(pkt.normalX);
        buf.writeFloat(pkt.normalY);
        buf.writeFloat(pkt.normalZ);
    }

    public static S2CImpactDecalPacket decode(RegistryFriendlyByteBuf buf) {
        return new S2CImpactDecalPacket(
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat()
        );
    }

    public static void handle(S2CImpactDecalPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.getDist() == Dist.CLIENT) {
                com.provinggrounds.client.ClientGunEffectsRenderer.onServerImpactDecal(pkt);
            }
        });
    }
}
