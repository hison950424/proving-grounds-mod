package com.provinggrounds.mixin;

import com.provinggrounds.core.WallClimb;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: LocalPlayerPushMixin.java
 * 目的: 巨大化、無實體化與攀爬／窺探（AX-01）：身體貼牆或微穿進方塊邊緣時，禁止原版把自己「擠出方塊」（moveTowardsClosestSpace = m_108704_，只在客戶端），
 *   避免與攀爬插值互相拉扯導致第一人稱鏡頭劇烈抖動。
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerPushMixin {

    @Inject(method = { "moveTowardsClosestSpace(DD)V", "m_108704_(DD)V" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$noPushWhileClimbing(double x, double z, CallbackInfo ci) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        if (SpecialHooks.isGiant(self) || SpecialHooks.isEthereal(self) || WallClimb.isClientClimbing(self.getId())) {
            ci.cancel();
        }
    }
}
