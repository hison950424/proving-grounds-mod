package com.provinggrounds.mixin;

import com.mojang.blaze3d.platform.Window;
import com.provinggrounds.client.BorderlessWindowPolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: WindowFullscreenMixin.java
 * 目的: 強制無邊框全螢幕：原版要求進入全螢幕（F11、影像設定的全螢幕開關）時一律改成「不要全螢幕」，
 *   視窗不會切到獨占全螢幕而黑屏閃爍；無邊框鋪滿主螢幕由 client/BorderlessWindowEnforcer 負責（只在客戶端）。
 */
@Mixin(Window.class)
public abstract class WindowFullscreenMixin {

    @ModifyVariable(method = "setFullscreen(Z)V", at = @At("HEAD"), argsOnly = true)
    private boolean provinggrounds$keepBorderless(boolean fullscreen) {
        return BorderlessWindowPolicy.filterFullscreenRequest(fullscreen, BorderlessWindowPolicy.enabled());
    }
}
