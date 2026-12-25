package com.provinggrounds.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: ObjectAnimationRunnerMixin.java
 * 目的: 讓醫療品的使用動畫跟讀條時間同速（客戶端）：TACZ 動畫每次前進的時間交給 ClientMedicalAnim 調整。
 *   沒裝 TACZ 或版本改了方法時直接略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.api.client.animation.ObjectAnimationRunner", remap = false)
public abstract class ObjectAnimationRunnerMixin {

    @ModifyVariable(method = "updateProgress(J)V", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private long provinggrounds$matchMedicalUseSpeed(long deltaNs) {
        return com.provinggrounds.compat.ClientMedicalAnim.scale(this, deltaNs);
    }
}
