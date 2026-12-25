package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: ActionSoundSyncPacket.java
 * 目的: 伺服器 → 附近的客戶端。在某位玩家身上播放他的醫療品／投擲物預備聲音（range = 聽得到的距離）。
 */
public record ActionSoundSyncPacket(int entityId, ResourceLocation sound, float volume, float pitch, int range) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeResourceLocation(sound);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
        buf.writeVarInt(range);
    }

    public static ActionSoundSyncPacket decode(FriendlyByteBuf buf) {
        return new ActionSoundSyncPacket(buf.readVarInt(), buf.readResourceLocation(), buf.readFloat(), buf.readFloat(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.compat.ClientActionSound.play(this)));
        ctx.get().setPacketHandled(true);
    }
}
