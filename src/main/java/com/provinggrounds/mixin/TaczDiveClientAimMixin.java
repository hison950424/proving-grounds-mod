package com.provinggrounds.mixin;

import com.provinggrounds.core.DiveLock;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: TaczDiveClientAimMixin.java
 * 目的: 計畫書 AN-01：客戶端飛撲滯空時不能開鏡（滑鼠、鍵盤、按住模式都經過 LocalPlayerAim.aim）；收鏡放行。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerAim", remap = false)
public abstract class TaczDiveClientAimMixin {

    @Inject(method = "aim", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noAimWhileDiving(boolean aiming, CallbackInfo ci) {
        if (aiming && DiveLock.weaponsLocked(Minecraft.getInstance().player)) ci.cancel();
    }
}
