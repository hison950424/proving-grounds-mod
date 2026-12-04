package com.provinggrounds.mixin;

import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: LocalPlayerPushMixin.java
 * 目的: 巨大化、幽靈化：身體穿進牆壁時，客戶端不要把自己「擠出方塊」（moveTowardsClosestSpace = m_108704_，只在客戶端）。
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerPushMixin {

    @Inject(method = { "moveTowardsClosestSpace(DD)V", "m_108704_(DD)V" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$giantNoPush(double x, double z, CallbackInfo ci) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        if (SpecialHooks.isGiant(self) || SpecialHooks.isEthereal(self)) ci.cancel();
    }
}
