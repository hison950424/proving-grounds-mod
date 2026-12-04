package com.provinggrounds.mixin;

import com.provinggrounds.core.AirStrafePhysics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: AirStepHeightMixin.java
 * 目的: 計畫書 Phase 1 [P1-02] #4（雙端）：
 *   主動跳躍滯空期間暫時將 stepHeight（maxUpStep = m_274421_）歸零（0.0F），落地後自動恢復正常 0.6F，
 *   徹底杜絕以低跳躍高度藉 step-up 跳上 1.5 格高樓梯或半磚組合。
 */
@Mixin(LivingEntity.class)
public abstract class AirStepHeightMixin {

    @Inject(method = { "maxUpStep", "m_274421_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$zeroStepWhileAirJumping(CallbackInfoReturnable<Float> cir) {
        if (!((Object) this instanceof Player p)) return;
        if (p.level().isClientSide) {
            boolean[] zero = new boolean[1];
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                zero[0] = com.provinggrounds.ui.ClientAirStrafe.shouldZeroClientStepHeight(p));
            if (zero[0]) {
                cir.setReturnValue(0.0F);
            }
            return;
        }
        if (AirStrafePhysics.shouldZeroServerStepHeight(p)) {
            cir.setReturnValue(0.0F);
        }
    }
}
