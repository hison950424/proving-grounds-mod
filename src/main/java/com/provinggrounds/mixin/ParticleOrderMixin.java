package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ui.ClientParticleOrder;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: ParticleOrderMixin.java（客戶端，0.88.35）
 * 目的: 配合 {@link ClientParticleOrder}：粒子已在半透明方塊之前畫過時，略過 LevelRenderer.renderLevel 裡原本較晚的那次。
 *   SRG 名與開發名各寫一份（無 refmap），Forge 的 ParticleEngine.render 是帶 Frustum 的六參數版本。require = 0：對不上就維持原樣。
 */
@Mixin(value = LevelRenderer.class, remap = false)
public abstract class ParticleOrderMixin {

    private static final String RENDER = "Lnet/minecraft/client/particle/ParticleEngine;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V";

    @Redirect(method = "m_109599_", at = @At(value = "INVOKE", target = RENDER, remap = false), remap = false, require = 0)
    private void provinggrounds$particlesSrg(ParticleEngine engine, PoseStack ps, MultiBufferSource.BufferSource buf, LightTexture light, Camera cam, float pt, Frustum fr) {
        if (!ClientParticleOrder.consume()) engine.render(ps, buf, light, cam, pt, fr);
    }

    @Redirect(method = "renderLevel", at = @At(value = "INVOKE", target = RENDER, remap = false), remap = false, require = 0)
    private void provinggrounds$particlesDev(ParticleEngine engine, PoseStack ps, MultiBufferSource.BufferSource buf, LightTexture light, Camera cam, float pt, Frustum fr) {
        if (!ClientParticleOrder.consume()) engine.render(ps, buf, light, cam, pt, fr);
    }
}
