package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.events.ActionSounds;
import com.provinggrounds.network.ActionSoundPacket;
import com.provinggrounds.network.ActionSoundSyncPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

/**
 * 檔案: ClientActionSound.java
 * 目的: 醫療品／投擲物預備聲音的客戶端轉送與空間播放（只在客戶端，使用原版 SoundEvent 播放在目標實體位置）。
 */
public final class ClientActionSound {

    private ClientActionSound() {}

    public static void report(Entity entity, ResourceLocation sound, float volume, float pitch) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || entity != p || sound == null || !p.isUsingItem()) return;
        if (!ActionSounds.isMedical(p.getUseItem()) && !ActionSounds.isThrowable(p.getUseItem())) return;
        PGNetwork.sendToServer(new ActionSoundPacket(sound, volume, pitch));
    }

    public static void play(ActionSoundSyncPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Entity entity = mc.level.getEntity(packet.entityId());
        if (entity == null || packet.sound() == null) return;
        var sound = net.minecraftforge.registries.ForgeRegistries.SOUND_EVENTS.getValue(packet.sound());
        if (sound == null) return;
        mc.level.playLocalSound(entity.getX(), entity.getY(), entity.getZ(), sound,
            net.minecraft.sounds.SoundSource.PLAYERS, packet.volume(), packet.pitch(), false);
    }
}
