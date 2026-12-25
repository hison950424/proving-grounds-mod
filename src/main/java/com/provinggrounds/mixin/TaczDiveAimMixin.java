package com.provinggrounds.mixin;

import com.provinggrounds.core.DiveLock;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: TaczDiveAimMixin.java
 * 目的: 計畫書 AN-01：伺服器端飛撲滯空時丟掉 TACZ 的開鏡要求（玩家封包與 AI 都走這裡）；收鏡放行。
 *   沒裝 TACZ 或對不上時整個略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityAim", remap = false)
public abstract class TaczDiveAimMixin {

    @Shadow(remap = false) @Final private LivingEntity shooter;

    @Inject(method = "aim", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noAimWhileDiving(boolean aiming, CallbackInfo ci) {
        if (aiming && (DiveLock.weaponsLocked(shooter)
            || shooter.hasEffect(com.provinggrounds.special.SpecialRegistry.NO_ADS.get()))) ci.cancel(); // 盲狙大師也走這裡
    }
}
