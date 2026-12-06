package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: MapTeleportPacket.java
 * 目的: 客戶端 → 伺服器。管理員於大地圖／地圖預覽右鍵點選座標後請求傳送（僅限權限等級 2 以上管理員）。
 */
public record MapTeleportPacket(int x, int z) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MapTeleportPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "map_teleport"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MapTeleportPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MapTeleportPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(z);
    }

    public static MapTeleportPacket decode(RegistryFriendlyByteBuf buf) {
        return new MapTeleportPacket(buf.readInt(), buf.readInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer player = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (player == null || !com.provinggrounds.core.PgServerCompat.hasOp(player)) return;
            if (Math.abs(x) > 29_999_000 || Math.abs(z) > 29_999_000) return;

            ServerLevel level = player.level().getServer().overworld();
            ChunkAccess chunk = level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, true);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
            if (y <= level.getMinY() + 1) {
                y = Math.max(level.getSeaLevel() + 10, 80);
            }
            int maxY = level.getMaxY() - 2;
            for (int step = 0; step < 16 && y < maxY; step++) {
                BlockPos feet = new BlockPos(x, y, z);
                BlockPos head = feet.above();
                if (!!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty() && !!level.getBlockState(head).getCollisionShape(level, head).isEmpty()) {
                    break;
                }
                y++;
            }

            player.fallDistance = 0.0f;
            player.setDeltaMovement(Vec3.ZERO);
            com.provinggrounds.core.PgServerCompat.teleport(player, level, x + 0.5, y, z + 0.5, player.getYRot(), player.getXRot());
            player.sendSystemMessage(Component.literal("[PG] 已傳送至 (" + x + ", " + y + ", " + z + ")")
                .withStyle(ChatFormatting.GREEN));
        });
}

    public static void handle(MapTeleportPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
