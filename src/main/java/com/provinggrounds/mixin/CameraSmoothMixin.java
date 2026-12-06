package com.provinggrounds.mixin;

import com.provinggrounds.ui.StairCamera;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: CameraSmoothMixin.java
 * 目的: 計畫書 Phase 1 [P1-02] #1/#2/#3（只在客戶端）：
 *   於 Camera.alignWithEntity 結尾套用 3 ticks 第一人稱相機 Y 軸線性平滑，
 *   並執行趴下爬往樓梯／半磚時的體素碰撞箱防穿模校正。
 */
@Mixin(Camera.class)
public abstract class CameraSmoothMixin {

    @Shadow
    private boolean detached;

    @Inject(method = "alignWithEntity(F)V", at = @At("TAIL"))
    private void provinggrounds$smoothAndUnclipStairCamera(float partialTick, CallbackInfo ci) {
        if (!this.detached) {
            StairCamera.applyToCamera((Camera) (Object) this);
        }
    }
}
