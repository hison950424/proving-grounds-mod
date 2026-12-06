package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.WallClimb;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: WallClimbSyncPacket.java
 * 目的: 伺服器 → 全體客戶端：同步玩家正在翻爬前方台階／牆面的動畫進度與狀態（供第三人稱與 F3+B 顯示）。
 */
public record WallClimbSyncPacket(int entityId, Vec3 start, Vec3 target, float yaw, int stowTicks, int duration, int kind) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<WallClimbSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "wall_climb_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WallClimbSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), WallClimbSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeDouble(start.x);
        buf.writeDouble(start.y);
        buf.writeDouble(start.z);
        buf.writeDouble(target.x);
        buf.writeDouble(target.y);
        buf.writeDouble(target.z);
        buf.writeFloat(yaw);
        buf.writeVarInt(stowTicks);
        buf.writeVarInt(duration);
        buf.writeVarInt(kind);
    }

    public static WallClimbSyncPacket decode(RegistryFriendlyByteBuf buf) {
        return new WallClimbSyncPacket(
            buf.readVarInt(),
            new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
            new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
            buf.readFloat(),
            buf.readVarInt(),
            buf.readVarInt(),
            buf.readVarInt()
        );
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () ->
            com.provinggrounds.client.ClientPacketHandlers.handleWallClimbSync(entityId, start, target, yaw, stowTicks, duration, kind)));
}

    public static void handle(WallClimbSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
