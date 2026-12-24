package com.provinggrounds.mixin;

import com.provinggrounds.special.client.ClientPrank;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: LocalPlayerCameraMixin.java
 * 目的: 「這不是我的視角」：鏡頭換到別人身上時，原版會認為本體不再被操控（不送位置、不能走路）。
 *   互換期間讓它照樣被操控（isControlledCamera = m_108636_，只在客戶端）；無人機遙控維持原版（本體不動）。
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerCameraMixin {

    @Inject(method = { "isControlledCamera", "m_108636_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$swapKeepsControl(CallbackInfoReturnable<Boolean> cir) {
        if (ClientPrank.swapActive()) cir.setReturnValue(true);
    }
}
