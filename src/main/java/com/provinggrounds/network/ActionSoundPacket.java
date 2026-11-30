package com.provinggrounds.network;

import com.provinggrounds.events.ActionSounds;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: ActionSoundPacket.java
 * 目的: 客戶端 → 伺服器。自己使用醫療品／預備投擲物時，動畫剛播了哪個聲音（給伺服器轉給旁人）。
 */
public record ActionSoundPacket(ResourceLocation sound, float volume, float pitch) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeResourceLocation(sound);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
    }

    public static ActionSoundPacket decode(FriendlyByteBuf buf) {
        return new ActionSoundPacket(buf.readResourceLocation(), buf.readFloat(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) ActionSounds.relay(p, sound, volume, pitch);
        });
        ctx.get().setPacketHandled(true);
    }
}
