package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.item.GrenadeEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;

/** 飛行中的手榴彈：畫 3D 模型並依速度翻滾（原本的投擲物渲染器是永遠面向鏡頭的 2D 圖，看起來會飄）。 */
public class GrenadeRenderer extends EntityRenderer<GrenadeEntity> {
    private final net.minecraft.client.renderer.entity.ItemRenderer items;

    public GrenadeRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.items = ctx.getItemRenderer();
        this.shadowRadius = 0.08f;
    }

    @Override
    public void render(GrenadeEntity e, float yaw, float pt, PoseStack ps, MultiBufferSource buf, int light) {
        ps.pushPose();
        ps.translate(0, 0.1, 0);
        float speed = (float) e.getDeltaMovement().length();
        float spin = (e.tickCount + pt) * (speed > 0.05f ? 38f : 0f); // 靜止就不轉
        ps.mulPose(Axis.YP.rotationDegrees(e.getYRot()));
        ps.mulPose(Axis.XP.rotationDegrees(spin));
        ps.scale(0.45f, 0.45f, 0.45f);
        items.renderStatic(e.getItem(), ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY, ps, buf, e.level(), e.getId());
        ps.popPose();
        super.render(e, yaw, pt, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(GrenadeEntity e) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
