package com.provinggrounds.mixin;

import com.provinggrounds.special.ActionLock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: GameRendererBobMixin.java
 * 目的: 欸伺服器卡了：關掉走路晃動（bobView = m_109138_，只在客戶端；不改玩家的「畫面晃動」設定）。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererBobMixin {

    @Inject(method = { "bobView", "m_109138_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$noBobWhileLagged(CallbackInfo ci) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && ActionLock.lagged(p)) ci.cancel();
    }
}
