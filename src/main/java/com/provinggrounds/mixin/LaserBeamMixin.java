package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.compat.ClientLaserBeam;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: LaserBeamMixin.java
 * 目的: Z-02 攔截 TACZ 雷射光束的頂點繪製（BeamRenderer.stringVertex），改由 ClientLaserBeam 畫：
 *       最長 8 格、實心方塊截斷（玻璃可穿）、5～8 格末端漸隱。
 *       沒裝 TACZ 或方法簽名對不上時整個略過（@Pseudo、require=0），維持 TACZ 原樣。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.model.functional.BeamRenderer", remap = false)
public abstract class LaserBeamMixin {

    @Inject(method = "stringVertex", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$clipLaser(float length, float width, VertexConsumer vc, PoseStack.Pose pose,
                                                  int r, int g, int b, boolean fadeOut, CallbackInfo ci) {
        if (ClientLaserBeam.draw(length, width, vc, pose, r, g, b)) ci.cancel();
    }
}
