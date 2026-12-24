package com.provinggrounds.mixin;

import com.provinggrounds.core.DiveLock;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: LrDiveClientMeleeMixin.java
 * 目的: 計畫書 AN-01：飛撲滯空時客戶端不送出 lrtactical 近戰（不出現假的揮刀動畫）。
 */
@Pseudo
@Mixin(targets = "me.xjqsh.lrtactical.client.input.AttackKeys", remap = false)
public abstract class LrDiveClientMeleeMixin {

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$noHeldMelee(TickEvent.ClientTickEvent event, CallbackInfo ci) {
        if (DiveLock.fireLocked(Minecraft.getInstance().player)) ci.cancel();
    }

    @Inject(method = "onNormalAttack", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$noNormalMelee(InputEvent.MouseButton.Post event, CallbackInfo ci) {
        if (DiveLock.fireLocked(Minecraft.getInstance().player)) ci.cancel();
    }

    @Inject(method = "onSpAttack", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$noSpecialMelee(InputEvent.MouseButton.Post event, CallbackInfo ci) {
        if (DiveLock.fireLocked(Minecraft.getInstance().player)) ci.cancel();
    }
}
