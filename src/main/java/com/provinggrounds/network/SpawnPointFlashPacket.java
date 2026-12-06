package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: SpawnPointFlashPacket.java
 * 目的: 伺服器 → 客戶端。剛被「箱子生成點刪除工具」刪掉的位置，客戶端閃紅色方框 3 秒（可穿牆看到），
 *       讓管理員知道刪掉的是哪一個。
 */
public record SpawnPointFlashPacket(BlockPos pos) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpawnPointFlashPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "spawn_point_flash"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpawnPointFlashPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpawnPointFlashPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
    }

    public static SpawnPointFlashPacket decode(RegistryFriendlyByteBuf buf) {
        return new SpawnPointFlashPacket(buf.readBlockPos());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.ui.SpawnPointRenderer.flash(pos)));
}

    public static void handle(SpawnPointFlashPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
