package com.provinggrounds.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: TaczHideArmorIgnoreMixin.java（客戶端）
 * 目的: 槍的物品提示不再顯示「Minecraft 盔甲穿透率」（第 8 批；本模組的護甲是護盾制，穿甲率沒有意義）。
 *   TACZ 的 ClientGunTooltip 在「額外傷害資訊」區依序畫 穿甲率、爆頭倍率、重量 三行（高度由行數決定），
 *   不能只跳過一行，所以在文字組好之後把後兩行往上移一格、最後一行換成空白——爆頭倍率與重量照常顯示。
 *   沒裝 TACZ 或欄位對不上時略過（@Pseudo、require = 0）。
 *   改裝畫面圖表與配件提示行由 TaczHideArmorIgnoreModifierMixin／TaczHideArmorIgnoreTextMixin 處理。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.tooltip.ClientGunTooltip", remap = false)
public abstract class TaczHideArmorIgnoreMixin {

    @Shadow(remap = false) private MutableComponent armorIgnore;
    @Shadow(remap = false) private MutableComponent headShotMultiplier;
    @Shadow(remap = false) private MutableComponent weight;

    @Inject(method = "getText", at = @At("RETURN"), remap = false, require = 0)
    private void provinggrounds$hideArmorIgnore(CallbackInfo ci) {
        if (armorIgnore == null || headShotMultiplier == null || weight == null) return; // 沒顯示額外傷害資訊
        armorIgnore = headShotMultiplier;
        headShotMultiplier = weight;
        weight = Component.empty();
    }
}
