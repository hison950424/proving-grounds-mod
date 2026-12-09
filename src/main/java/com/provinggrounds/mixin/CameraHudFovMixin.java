package com.provinggrounds.mixin;

import com.provinggrounds.ui.ClientGunHudAndAds;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: CameraHudFovMixin.java
 * 目的: 26.3 的 Camera 每幀先算世界 FOV（calculateFov）再算第一人稱手持物 FOV（calculateHudFov），
 *   兩者都會觸發同一個 ViewportEvent.ComputeFov。這裡在算手持物 FOV 期間立一個旗標，
 *   讓 ClientGunHudAndAds.onComputeFov 分得出來：開鏡瞄具可以用專屬的槍身 FOV 倍率（sockets.optic_viewmodel_fov），
 *   讓瞄具視窗在畫面上夠大，世界的縮放倍率不變。
 */
@Mixin(Camera.class)
public abstract class CameraHudFovMixin {

    @Inject(method = "calculateHudFov", at = @At("HEAD"))
    private void provinggrounds$hudFovBegin(float partialTicks, CallbackInfoReturnable<Float> cir) {
        ClientGunHudAndAds.setComputingHudFov(true);
    }

    @Inject(method = "calculateHudFov", at = @At("RETURN"))
    private void provinggrounds$hudFovEnd(float partialTicks, CallbackInfoReturnable<Float> cir) {
        ClientGunHudAndAds.setComputingHudFov(false);
    }
}
