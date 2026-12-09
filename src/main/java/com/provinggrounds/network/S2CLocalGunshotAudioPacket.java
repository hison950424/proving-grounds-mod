package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientSpatialAudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 檔案: S2CLocalGunshotAudioPacket.java
 * 備註: 本人槍聲已改由客戶端扣扳機當下播放，伺服器不再送出此封包（保留註冊以免改動協議版本）。
 * 目的: 雙軌音效分離 — 開槍者本人專用第一人稱非空間衰減槍聲（Attenuation.NONE + relative=true），
 *       徹底消除高速移動／橫移／跳躍時 OpenAL 左右聲道偏移與音量衰減飄移。
 */
public record S2CLocalGunshotAudioPacket(Identifier soundId, float volume, float pitch) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CLocalGunshotAudioPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "local_gunshot_audio"));

    public static final StreamCodec<RegistryFriendlyByteBuf, S2CLocalGunshotAudioPacket> STREAM_CODEC =
        CustomPacketPayload.codec(S2CLocalGunshotAudioPacket::encode, S2CLocalGunshotAudioPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(S2CLocalGunshotAudioPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeIdentifier(pkt.soundId);
        buf.writeFloat(pkt.volume);
        buf.writeFloat(pkt.pitch);
    }

    public static S2CLocalGunshotAudioPacket decode(RegistryFriendlyByteBuf buf) {
        return new S2CLocalGunshotAudioPacket(buf.readIdentifier(), buf.readFloat(), buf.readFloat());
    }

    public static void handle(S2CLocalGunshotAudioPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(() -> () ->
            ClientSpatialAudio.playLocalShooterFireSound(pkt.soundId, pkt.volume, pkt.pitch)));
    }
}
