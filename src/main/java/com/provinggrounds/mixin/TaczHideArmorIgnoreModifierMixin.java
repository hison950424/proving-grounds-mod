package com.provinggrounds.mixin;

import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: TaczHideArmorIgnoreModifierMixin.java（客戶端）
 * 目的: 隱藏改裝畫面的「護甲穿透率」圖表（getPropertyDiagramsData 回空、列數 0）。
 *   本模組的護甲是護盾制，穿甲率沒有意義。沒裝 TACZ 或方法對不上時略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.resource.modifier.custom.ArmorIgnoreModifier", remap = false)
public abstract class TaczHideArmorIgnoreModifierMixin {

    @Inject(method = "getPropertyDiagramsData", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noDiagram(CallbackInfoReturnable<List<?>> cir) {
        cir.setReturnValue(List.of());
    }

    @Inject(method = "getDiagramsDataSize", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noDiagramSize(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(0);
    }
}
