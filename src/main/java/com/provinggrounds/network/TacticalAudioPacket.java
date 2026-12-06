package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import com.provinggrounds.client.ClientModeAudio;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: TacticalAudioPacket.java
 * 目的: Phase 4 [P4-03] 伺服器 → 客戶端，由 ClientModeAudio 依事件類型套用統一防刺耳調音：
 *   - KIND_UPGRADE: 槍王之王升階／特殊道具啟動（音量 <= 0.70、Pitch 0.92，不壓低腳步）
 *   - KIND_ZONE_ALARM: 縮圈警報（音量 <= 0.60、Pitch 0.84、近 3 秒交火自動衰減 50%）
 *   - KIND_SETTLEMENT: 勝負／回合結算（音量 <= 0.65、Pitch 0.88，立刻切斷殘留連殺與警報音）
 */
public final class TacticalAudioPacket implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<TacticalAudioPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "tactical_audio"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TacticalAudioPacket> STREAM_CODEC =
        CustomPacketPayload.codec(TacticalAudioPacket::encode, TacticalAudioPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final byte KIND_UPGRADE = 1;
    public static final byte KIND_ZONE_ALARM = 2;
    public static final byte KIND_SETTLEMENT = 3;

    private final byte kind;
    private final Identifier soundId;
    private final float volume;

    public TacticalAudioPacket(byte kind, SoundEvent sound, float volume) {
        this(kind, BuiltInRegistries.SOUND_EVENT.getKey(sound), volume);
    }

    public TacticalAudioPacket(byte kind, Identifier soundId, float volume) {
        this.kind = kind;
        this.soundId = soundId != null ? soundId : Identifier.fromNamespaceAndPath("minecraft", "block.note_block.bell");
        this.volume = volume;
    }

    public static void encode(TacticalAudioPacket msg, RegistryFriendlyByteBuf buf) {
        buf.writeByte(msg.kind);
        buf.writeIdentifier(msg.soundId);
        buf.writeFloat(msg.volume);
    }

    public static TacticalAudioPacket decode(RegistryFriendlyByteBuf buf) {
        return new TacticalAudioPacket(buf.readByte(), buf.readIdentifier(), buf.readFloat());
    }

    public static void handle(TacticalAudioPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () ->
            ClientModeAudio.playServerEvent(msg.kind, msg.soundId, msg.volume)));
}
}
