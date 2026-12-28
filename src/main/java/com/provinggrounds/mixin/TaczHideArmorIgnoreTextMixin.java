package com.provinggrounds.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: TaczHideArmorIgnoreTextMixin.java（客戶端）
 * 目的: 配件提示不再顯示「＋／－ 護甲穿透率」行（initComponents 直接略過，文字列表維持空的）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.resource.modifier.custom.ArmorIgnoreModifier$ArmorIgnoreJsonProperty", remap = false)
public abstract class TaczHideArmorIgnoreTextMixin {

    @Inject(method = "initComponents", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noText(CallbackInfo ci) {
        ci.cancel();
    }
}
