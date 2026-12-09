package com.provinggrounds.mixin;

import com.provinggrounds.ui.ClientGunHudAndAds;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: GameRendererAdsBlurMixin.java
 * 目的: 高倍鏡開鏡到位時，把周邊模糊後處理（provinggrounds:ads_blur_1..3）加進原版本幀要套用的後處理清單。
 *   原版 GameRenderer.update 每幀先清空 requestedPostEffects 再放入結尾效果、玩家效果與旁觀者效果；
 *   這裡在它尾端追加，之後 extract／render 照原版流程載入並在畫完世界（含第一人稱手持物）後、畫 HUD 前套用。
 *   shader 載入失敗時原版會把它記進 failedPostEffects 並略過，不會當機。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererAdsBlurMixin {

    @Inject(method = "update", at = @At("TAIL"))
    private void provinggrounds$adsPeripheralBlur(DeltaTracker deltaTracker, CallbackInfo ci) {
        Identifier effect = ClientGunHudAndAds.currentAdsBlurEffect();
        if (effect != null) {
            ((GameRenderer) (Object) this).getRequestedPostEffects().add(effect);
        }
    }
}
