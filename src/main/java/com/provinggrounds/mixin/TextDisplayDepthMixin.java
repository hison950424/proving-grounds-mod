package com.provinggrounds.mixin;

import com.provinggrounds.ui.PgRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: TextDisplayDepthMixin.java
 * 目的: 修正原版文字展示實體（text_display，含浮空文字）的半透明背景寫入深度，把之後才畫的東西（掉落物、實體、半透明方塊）蓋掉的問題（只在客戶端）。
 *   做法：renderInner 的 MultiBufferSource 換成包裝版，要 textBackground 時給「不寫深度」的同款繪製類型（PgRenderTypes）。
 *   方法名稱同時寫開發名與 SRG 名（renderInner = m_276924_），不使用 refmap。
 */
@Mixin(targets = "net.minecraft.client.renderer.entity.DisplayRenderer$TextDisplayRenderer")
public abstract class TextDisplayDepthMixin {

    @ModifyVariable(method = {
        "renderInner(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/world/entity/Display$TextDisplay$TextRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
        "m_276924_(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/world/entity/Display$TextDisplay$TextRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V"
    }, at = @At("HEAD"), argsOnly = true, remap = false)
    private MultiBufferSource provinggrounds$noDepthBackground(MultiBufferSource src) {
        return type -> src.getBuffer(type == RenderType.textBackground() ? PgRenderTypes.textBackgroundNoDepth() : type);
    }
}
