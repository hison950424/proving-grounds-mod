package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.TacticalThirdPersonPose.PoseKind;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 檔案: S2CTacticalPosePacket.java
 * 目的: 伺服器 → 追蹤端客戶端：同步玩家即時第三人稱戰術姿勢（持槍待機／疾跑／開鏡／投擲／治療／近戰揮砍）。
 */
public record S2CTacticalPosePacket(int entityId, byte poseOrdinal, float aimProgress, float actionProgress)
    implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CTacticalPosePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "s2_c_tactical_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, S2CTacticalPosePacket> STREAM_CODEC =
        CustomPacketPayload.codec(S2CTacticalPosePacket::encode, S2CTacticalPosePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(S2CTacticalPosePacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(pkt.entityId);
        buf.writeByte(pkt.poseOrdinal);
        buf.writeFloat(pkt.aimProgress);
        buf.writeFloat(pkt.actionProgress);
    }

    public static S2CTacticalPosePacket decode(RegistryFriendlyByteBuf buf) {
        return new S2CTacticalPosePacket(
            buf.readVarInt(),
            buf.readByte(),
            buf.readFloat(),
            buf.readFloat()
        );
    }

    public static void handle(S2CTacticalPosePacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(() -> () ->
            com.provinggrounds.client.ClientPacketHandlers.handleTacticalPoseSync(
                pkt.entityId,
                PoseKind.fromOrdinal(pkt.poseOrdinal),
                pkt.aimProgress,
                pkt.actionProgress)));
    }
}
