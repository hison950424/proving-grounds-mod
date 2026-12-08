package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.TacticalThirdPersonPose.PoseKind;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 檔案: C2STacticalPosePacket.java
 * 目的: 客戶端 → 伺服器：僅於戰術姿勢或動作進度變動時回報，伺服器輕量轉發給周圍玩家同步第三人稱模型姿勢。
 */
public record C2STacticalPosePacket(byte poseOrdinal, float aimProgress, float actionProgress)
    implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2STacticalPosePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_tactical_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2STacticalPosePacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2STacticalPosePacket::encode, C2STacticalPosePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(C2STacticalPosePacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeByte(pkt.poseOrdinal);
        buf.writeFloat(pkt.aimProgress);
        buf.writeFloat(pkt.actionProgress);
    }

    public static C2STacticalPosePacket decode(RegistryFriendlyByteBuf buf) {
        return new C2STacticalPosePacket(
            buf.readByte(),
            buf.readFloat(),
            buf.readFloat()
        );
    }

    public static void handle(C2STacticalPosePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                PoseKind kind = PoseKind.fromOrdinal(pkt.poseOrdinal);
                float aim = Math.max(0.0f, Math.min(1.0f, pkt.aimProgress));
                float act = Math.max(0.0f, Math.min(1.0f, pkt.actionProgress));
                PacketDistributor.sendToPlayersTrackingEntity(sp,
                    new S2CTacticalPosePacket(sp.getId(), (byte) kind.ordinal(), aim, act));
            }
        });
    }
}
