package com.provinggrounds.mixin;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: SoundPlayManagerMixin.java
 * 目的: TACZ 播放動畫音效時通知 ClientActionSound（客戶端），讓醫療品／投擲物預備聲音能轉給旁人。不改變原本的播放。
 *   沒裝 TACZ 或版本改了方法時直接略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.sound.SoundPlayManager", remap = false)
public abstract class SoundPlayManagerMixin {

    @Inject(method = "playAnimationSound", at = @At("HEAD"), remap = false, require = 0)
    private static void provinggrounds$reportActionSound(Entity entity, ResourceLocation sound, float volume, float pitch,
                                                         int distance, CallbackInfoReturnable<Object> cir) {
        com.provinggrounds.compat.ClientActionSound.report(entity, sound, volume, pitch);
    }
}
