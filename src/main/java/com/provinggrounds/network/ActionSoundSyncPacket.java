package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: ActionSoundSyncPacket.java
 * 目的: 伺服器 → 附近的客戶端。在某位玩家身上播放他的醫療品／投擲物預備聲音（range = 聽得到的距離）。
 */
public record ActionSoundSyncPacket(int entityId, Identifier sound, float volume, float pitch, int range) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ActionSoundSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "action_sound_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ActionSoundSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), ActionSoundSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeIdentifier(sound);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
        buf.writeVarInt(range);
    }

    public static ActionSoundSyncPacket decode(RegistryFriendlyByteBuf buf) {
        return new ActionSoundSyncPacket(buf.readVarInt(), buf.readIdentifier(), buf.readFloat(), buf.readFloat(), buf.readVarInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.client.ClientActionSound.play(this)));
}

    public static void handle(ActionSoundSyncPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
