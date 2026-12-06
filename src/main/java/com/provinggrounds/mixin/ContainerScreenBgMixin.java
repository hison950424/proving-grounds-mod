package com.provinggrounds.mixin;

import com.provinggrounds.ui.ChestSideLayout;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ContainerScreenBgMixin.java
 * 目的: 計畫書 7 A4：箱子畫面改成「背包＋箱子」兩塊（ChestSideLayout）時，取消原版的箱子背景貼圖，改畫我們自己的面板（只在客戶端）。
 */
@Mixin(ContainerScreen.class)
public abstract class ContainerScreenBgMixin {

    @Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
            at = @At("HEAD"), cancellable = true)
    private void provinggrounds$sideLayoutBg(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial, CallbackInfo ci) {
        ContainerScreen self = (ContainerScreen) (Object) this;
        if (!ChestSideLayout.active(self)) return;
        ChestSideLayout.drawBackground(self, g, mouseX, mouseY);
        ci.cancel();
    }
}
