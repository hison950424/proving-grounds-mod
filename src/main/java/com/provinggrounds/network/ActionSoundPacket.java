package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import com.provinggrounds.events.ActionSounds;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: ActionSoundPacket.java
 * 目的: 客戶端 → 伺服器。自己使用醫療品／預備投擲物時，動畫剛播了哪個聲音（給伺服器轉給旁人）。
 */
public record ActionSoundPacket(Identifier sound, float volume, float pitch) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ActionSoundPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "action_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ActionSoundPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ActionSoundPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeIdentifier(sound);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
    }

    public static ActionSoundPacket decode(RegistryFriendlyByteBuf buf) {
        return new ActionSoundPacket(buf.readIdentifier(), buf.readFloat(), buf.readFloat());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p != null) ActionSounds.relay(p, sound, volume, pitch);
        });
}

    public static void handle(ActionSoundPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
