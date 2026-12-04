package com.provinggrounds.network;

import com.provinggrounds.client.ClientModeAudio;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: TacticalAudioPacket.java
 * 目的: Phase 4 [P4-03] 伺服器 → 客戶端，由 ClientModeAudio 依事件類型套用統一防刺耳調音：
 *   - KIND_UPGRADE: 槍王之王升階／特殊道具啟動（音量 <= 0.70、Pitch 0.92，不壓低腳步）
 *   - KIND_ZONE_ALARM: 縮圈警報（音量 <= 0.60、Pitch 0.84、近 3 秒交火自動衰減 50%）
 *   - KIND_SETTLEMENT: 勝負／回合結算（音量 <= 0.65、Pitch 0.88，立刻切斷殘留連殺與警報音）
 */
public final class TacticalAudioPacket {

    public static final byte KIND_UPGRADE = 1;
    public static final byte KIND_ZONE_ALARM = 2;
    public static final byte KIND_SETTLEMENT = 3;

    private final byte kind;
    private final ResourceLocation soundId;
    private final float volume;

    public TacticalAudioPacket(byte kind, SoundEvent sound, float volume) {
        this(kind, BuiltInRegistries.SOUND_EVENT.getKey(sound), volume);
    }

    public TacticalAudioPacket(byte kind, ResourceLocation soundId, float volume) {
        this.kind = kind;
        this.soundId = soundId != null ? soundId : new ResourceLocation("minecraft", "block.note_block.bell");
        this.volume = volume;
    }

    public static void encode(TacticalAudioPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.kind);
        buf.writeResourceLocation(msg.soundId);
        buf.writeFloat(msg.volume);
    }

    public static TacticalAudioPacket decode(FriendlyByteBuf buf) {
        return new TacticalAudioPacket(buf.readByte(), buf.readResourceLocation(), buf.readFloat());
    }

    public static void handle(TacticalAudioPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
            ClientModeAudio.playServerEvent(msg.kind, msg.soundId, msg.volume)));
        ctx.get().setPacketHandled(true);
    }
}
