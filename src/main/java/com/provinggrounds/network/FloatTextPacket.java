package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.admin.AdminTools;
import com.provinggrounds.admin.FloatText;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: FloatTextPacket.java
 * 目的: 浮空文字（計畫書 B6）的兩個方向：
 *   伺服器 → 客戶端（text = null）：開啟「輸入文字」畫面；
 *   客戶端 → 伺服器（text = 輸入內容）：建立文字。伺服器重新檢查權限與長度，不信任客戶端。
 */
public record FloatTextPacket(String text, boolean open) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<FloatTextPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "float_text"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FloatTextPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), FloatTextPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    private static final int MAX_BYTES = FloatText.MAX_LENGTH * 4 + 16;

    public static FloatTextPacket openScreen() { return new FloatTextPacket("", true); }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(open);
        buf.writeUtf(text, MAX_BYTES);
    }

    public static FloatTextPacket decode(RegistryFriendlyByteBuf buf) {
        boolean open = buf.readBoolean();
        return new FloatTextPacket(buf.readUtf(MAX_BYTES), open);
    }

    private void handleInst(IPayloadContext ctx) {
        IPayloadContext c = ctx;
        c.enqueueWork(() -> {
            if (open) {
                PgDist.runClient( () -> com.provinggrounds.ui.FloatTextScreen::open);
                return;
            }
            ServerPlayer p = (c.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null) return;
            if (!AdminTools.allowed(p)) {
                p.sendSystemMessage(AdminTools.err("沒有權限。"));
                return;
            }
            p.sendSystemMessage(FloatText.create(p, text));
        });
}

    public static void handle(FloatTextPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
