package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import com.provinggrounds.client.ClientSpatialAudio;
import com.provinggrounds.core.SpatialFootstepMath;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: TacticalStepPacket.java
 * 目的: 伺服器傳遞其他玩家／AI 的腳步聲或落地聲事件給聽得到距離內的客戶端，
 *       由客戶端依據三段式非線性衰減、隔牆低通、高頻材質柔化與隊友／敵方倍率即時播音。
 */
public final class TacticalStepPacket implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<TacticalStepPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "tactical_step"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TacticalStepPacket> STREAM_CODEC =
        CustomPacketPayload.codec(TacticalStepPacket::encode, TacticalStepPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    private final int actorId;
    private final Identifier soundId;
    private final double x, y, z;
    private final byte poseOrdinal;
    private final byte relationOrdinal;
    private final boolean firstSprintStep;
    private final boolean highFreqMaterial;

    public TacticalStepPacket(int actorId, Identifier soundId, double x, double y, double z,
                              SpatialFootstepMath.PoseKind pose, SpatialFootstepMath.Relation relation,
                              boolean firstSprintStep, boolean highFreqMaterial) {
        this.actorId = actorId;
        this.soundId = soundId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.poseOrdinal = (byte) pose.ordinal();
        this.relationOrdinal = (byte) relation.ordinal();
        this.firstSprintStep = firstSprintStep;
        this.highFreqMaterial = highFreqMaterial;
    }

    public static void encode(TacticalStepPacket msg, RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(msg.actorId);
        buf.writeIdentifier(msg.soundId);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeByte(msg.poseOrdinal);
        buf.writeByte(msg.relationOrdinal);
        buf.writeBoolean(msg.firstSprintStep);
        buf.writeBoolean(msg.highFreqMaterial);
    }

    public static TacticalStepPacket decode(RegistryFriendlyByteBuf buf) {
        int actorId = buf.readVarInt();
        Identifier sound = buf.readIdentifier();
        double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
        SpatialFootstepMath.PoseKind[] poses = SpatialFootstepMath.PoseKind.values();
        SpatialFootstepMath.Relation[] rels = SpatialFootstepMath.Relation.values();
        int pOrd = Math.max(0, Math.min(poses.length - 1, buf.readByte() & 0xFF));
        int rOrd = Math.max(0, Math.min(rels.length - 1, buf.readByte() & 0xFF));
        boolean firstSprint = buf.readBoolean();
        boolean highFreq = buf.readBoolean();
        return new TacticalStepPacket(actorId, sound, x, y, z, poses[pOrd], rels[rOrd], firstSprint, highFreq);
    }

    public static void handle(TacticalStepPacket msg, IPayloadContext ctx) {
        SpatialFootstepMath.PoseKind[] poses = SpatialFootstepMath.PoseKind.values();
        SpatialFootstepMath.Relation[] rels = SpatialFootstepMath.Relation.values();
        SpatialFootstepMath.PoseKind pose = poses[Math.max(0, Math.min(poses.length - 1, msg.poseOrdinal & 0xFF))];
        SpatialFootstepMath.Relation rel = rels[Math.max(0, Math.min(rels.length - 1, msg.relationOrdinal & 0xFF))];
        ctx.enqueueWork(() -> PgDist.runClient( () -> () ->
            ClientSpatialAudio.play(msg.actorId, msg.soundId, msg.x, msg.y, msg.z,
                pose, rel, msg.firstSprintStep, msg.highFreqMaterial)));
}
}
