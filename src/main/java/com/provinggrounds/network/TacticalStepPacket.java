package com.provinggrounds.network;

import com.provinggrounds.client.ClientSpatialAudio;
import com.provinggrounds.core.SpatialFootstepMath;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: TacticalStepPacket.java
 * 目的: 伺服器傳遞其他玩家／AI 的腳步聲或落地聲事件給聽得到距離內的客戶端，
 *       由客戶端依據三段式非線性衰減、隔牆低通、高頻材質柔化與隊友／敵方倍率即時播音。
 */
public final class TacticalStepPacket {

    private final int actorId;
    private final ResourceLocation soundId;
    private final double x, y, z;
    private final byte poseOrdinal;
    private final byte relationOrdinal;
    private final boolean firstSprintStep;
    private final boolean highFreqMaterial;

    public TacticalStepPacket(int actorId, ResourceLocation soundId, double x, double y, double z,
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

    public static void encode(TacticalStepPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.actorId);
        buf.writeResourceLocation(msg.soundId);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeByte(msg.poseOrdinal);
        buf.writeByte(msg.relationOrdinal);
        buf.writeBoolean(msg.firstSprintStep);
        buf.writeBoolean(msg.highFreqMaterial);
    }

    public static TacticalStepPacket decode(FriendlyByteBuf buf) {
        int actorId = buf.readVarInt();
        ResourceLocation sound = buf.readResourceLocation();
        double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
        SpatialFootstepMath.PoseKind[] poses = SpatialFootstepMath.PoseKind.values();
        SpatialFootstepMath.Relation[] rels = SpatialFootstepMath.Relation.values();
        int pOrd = Math.max(0, Math.min(poses.length - 1, buf.readByte() & 0xFF));
        int rOrd = Math.max(0, Math.min(rels.length - 1, buf.readByte() & 0xFF));
        boolean firstSprint = buf.readBoolean();
        boolean highFreq = buf.readBoolean();
        return new TacticalStepPacket(actorId, sound, x, y, z, poses[pOrd], rels[rOrd], firstSprint, highFreq);
    }

    public static void handle(TacticalStepPacket msg, Supplier<NetworkEvent.Context> ctx) {
        SpatialFootstepMath.PoseKind[] poses = SpatialFootstepMath.PoseKind.values();
        SpatialFootstepMath.Relation[] rels = SpatialFootstepMath.Relation.values();
        SpatialFootstepMath.PoseKind pose = poses[Math.max(0, Math.min(poses.length - 1, msg.poseOrdinal & 0xFF))];
        SpatialFootstepMath.Relation rel = rels[Math.max(0, Math.min(rels.length - 1, msg.relationOrdinal & 0xFF))];
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
            ClientSpatialAudio.play(msg.actorId, msg.soundId, msg.x, msg.y, msg.z,
                pose, rel, msg.firstSprintStep, msg.highFreqMaterial)));
        ctx.get().setPacketHandled(true);
    }
}
