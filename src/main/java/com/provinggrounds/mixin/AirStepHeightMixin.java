package com.provinggrounds.mixin;

import com.provinggrounds.core.AirStrafePhysics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: AirStepHeightMixin.java
 * 目的: 計畫書 Phase 1 [P1-02] #4（雙端）：
 *   主動跳躍滯空期間暫時將 stepHeight（maxUpStep）歸零（0.0F），落地後自動恢復正常 0.6F，
 *   徹底杜絕以低跳躍高度藉 step-up 跳上 1.5 格高樓梯或半磚組合。
 */
@Mixin(LivingEntity.class)
public abstract class AirStepHeightMixin {

    @Inject(method = "maxUpStep", at = @At("HEAD"), cancellable = true)
    private void provinggrounds$zeroStepWhileAirJumping(CallbackInfoReturnable<Float> cir) {
        if (!((Object) this instanceof Player p)) return;
        if (p.level().isClientSide()) {
            if (FMLEnvironment.getDist() == Dist.CLIENT
                && com.provinggrounds.ui.ClientAirStrafe.shouldZeroClientStepHeight(p)) {
                cir.setReturnValue(0.0F);
            }
            return;
        }
        if (AirStrafePhysics.shouldZeroServerStepHeight(p)) {
            cir.setReturnValue(0.0F);
        }
    }
}
