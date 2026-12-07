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
 * 檔案: S2CBulletTracePacket.java
 * 目的: 計畫書 v0.52.0 (11-14) 伺服器開火後同步精準彈道向量、起點與武器視覺特徵給鄰近客戶端，
 *   確保客戶端槍口火光、槍管煙霧、3D 退殼與長條方柱型曳光軌跡與伺服器物理彈道 100% 所見即所得（WYSIWYG）。
 */
public record S2CBulletTracePacket(
    int shooterEntityId,
    String weaponId,
    String shellItemId,
    double originX,
    double originY,
    double originZ,
    double velX,
    double velY,
    double velZ,
    double gravity,
    double airDrag,
    int tracerColorRgb,
    float tracerLength,
    float tracerWidth,
    boolean suppressed,
    boolean firstPellet,
    float barrelHeat
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CBulletTracePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "s2_c_bullet_trace"));
    public static final StreamCodec<RegistryFriendlyByteBuf, S2CBulletTracePacket> STREAM_CODEC =
        CustomPacketPayload.codec(S2CBulletTracePacket::encode, S2CBulletTracePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(S2CBulletTracePacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(pkt.shooterEntityId);
        buf.writeUtf(pkt.weaponId, 64);
        buf.writeUtf(pkt.shellItemId, 64);
        buf.writeDouble(pkt.originX);
        buf.writeDouble(pkt.originY);
        buf.writeDouble(pkt.originZ);
        buf.writeDouble(pkt.velX);
        buf.writeDouble(pkt.velY);
        buf.writeDouble(pkt.velZ);
        buf.writeDouble(pkt.gravity);
        buf.writeDouble(pkt.airDrag);
        buf.writeInt(pkt.tracerColorRgb);
        buf.writeFloat(pkt.tracerLength);
        buf.writeFloat(pkt.tracerWidth);
        buf.writeBoolean(pkt.suppressed);
        buf.writeBoolean(pkt.firstPellet);
        buf.writeFloat(pkt.barrelHeat);
    }

    public static S2CBulletTracePacket decode(RegistryFriendlyByteBuf buf) {
        return new S2CBulletTracePacket(
            buf.readVarInt(),
            buf.readUtf(64),
            buf.readUtf(64),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readInt(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readBoolean(),
            buf.readBoolean(),
            buf.readFloat()
        );
    }

    public static void handle(S2CBulletTracePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.getDist() == Dist.CLIENT) {
                com.provinggrounds.client.ClientGunEffectsRenderer.onServerBulletTrace(pkt);
            }
        });
    }
}
