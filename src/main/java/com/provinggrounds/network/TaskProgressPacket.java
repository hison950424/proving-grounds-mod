package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientTaskProgress;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: TaskProgressPacket.java
 * 目的: 伺服器 → 客戶端。同步地圖生成／修復光照／繪製俯視圖／掃描等耗時工作的目前步驟與百分比進度條。
 */
public record TaskProgressPacket(boolean active, String title, String stage, float progress, boolean done) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<TaskProgressPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "task_progress"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskProgressPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), TaskProgressPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeUtf(title == null ? "" : title, 64);
        buf.writeUtf(stage == null ? "" : stage, 128);
        buf.writeFloat(progress);
        buf.writeBoolean(done);
    }

    public static TaskProgressPacket decode(RegistryFriendlyByteBuf buf) {
        return new TaskProgressPacket(
            buf.readBoolean(),
            buf.readUtf(64),
            buf.readUtf(128),
            buf.readFloat(),
            buf.readBoolean()
        );
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientTaskProgress.update(this));
}

    public static void handle(TaskProgressPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
