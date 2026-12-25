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

import java.lang.reflect.Method;

/**
 * 檔案: ClientActionSound.java
 * 目的: 醫療品／投擲物預備聲音的客戶端部分（只在客戶端）：
 *   report：自己的動畫播了聲音（SoundPlayManagerMixin 呼叫）→ 回報伺服器。
 *   play：伺服器轉來別人的聲音 → 用 TACZ 的播放器在那個人身上播同一個聲音檔（單聲道，才有方向性）。只用反射。
 */
public final class ClientActionSound {

    private static Method playClientSound;
    private static boolean failed;

    private ClientActionSound() {}

    public static void report(Entity entity, ResourceLocation sound, float volume, float pitch) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || entity != p || sound == null || !p.isUsingItem()) return;
        if (!ActionSounds.isMedical(p.getUseItem()) && !ActionSounds.isThrowable(p.getUseItem())) return;
        PGNetwork.sendToServer(new ActionSoundPacket(sound, volume, pitch));
    }

    public static void play(ActionSoundSyncPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (failed || mc.level == null) return;
        Entity entity = mc.level.getEntity(packet.entityId());
        if (entity == null) return;
        try {
            if (playClientSound == null) {
                playClientSound = Class.forName("com.tacz.guns.client.sound.SoundPlayManager").getMethod("playClientSound",
                    Entity.class, ResourceLocation.class, float.class, float.class, int.class, boolean.class);
            }
            playClientSound.invoke(null, entity, packet.sound(), packet.volume(), packet.pitch(), packet.range(), true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            ProvingGroundsMod.LOGGER.warn("Action sound playback disabled: {}", e.toString());
        }
    }
}
