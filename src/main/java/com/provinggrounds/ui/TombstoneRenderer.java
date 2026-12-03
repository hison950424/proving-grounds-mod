package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.block.TombstoneBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;

/**
 * 檔案: TombstoneRenderer.java
 * 目的: 計畫書 AE-02：墓碑改由方塊實體渲染器畫（TombstoneBlock.getRenderShape = INVISIBLE），
 *   本地玩家準星正指著這座墓碑，或眼睛／腳離墓碑中心 <= 2.5 格時，模型不透明度 0.30；否則 1.00。
 *   只影響畫面，不影響碰撞、互動與子彈。
 */
public class TombstoneRenderer implements BlockEntityRenderer<TombstoneBlockEntity> {

    public static final float NEAR_DISTANCE = 2.5f;
    public static final float FADED_ALPHA = 0.30f;

    public TombstoneRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(TombstoneBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getBlockRenderer().getBlockModel(state);
        float alpha = alphaFor(mc, be.getBlockPos());
        RenderType type = alpha < 1f ? RenderType.translucent() : RenderType.cutout();
        VertexConsumer vc = buffers.getBuffer(type);
        if (alpha < 1f) vc = new AlphaConsumer(vc, alpha);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, state, model, 1f, 1f, 1f, light, overlay, ModelData.EMPTY, type);
    }

    private static float alphaFor(Minecraft mc, BlockPos pos) {
        if (mc.player == null) return 1f;
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK && bhr.getBlockPos().equals(pos)) return FADED_ALPHA;
        Vec3 center = Vec3.atCenterOf(pos);
        double lim = NEAR_DISTANCE * NEAR_DISTANCE;
        if (mc.player.getEyePosition().distanceToSqr(center) <= lim || mc.player.position().distanceToSqr(center) <= lim) return FADED_ALPHA;
        return 1f;
    }

    /** 只把輸出的 alpha 乘上固定係數（量體模型的頂點寫入預設 alpha = 1）。 */
    private static final class AlphaConsumer implements VertexConsumer {
        private final VertexConsumer d;
        private final float a;

        AlphaConsumer(VertexConsumer d, float a) { this.d = d; this.a = a; }

        @Override public VertexConsumer vertex(double x, double y, double z) { d.vertex(x, y, z); return this; }
        @Override public VertexConsumer color(int r, int g, int b, int al) { d.color(r, g, b, Math.round(al * a)); return this; }
        @Override public VertexConsumer uv(float u, float v) { d.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { d.overlayCoords(u, v); return this; }
        @Override public VertexConsumer uv2(int u, int v) { d.uv2(u, v); return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { d.normal(x, y, z); return this; }
        @Override public void endVertex() { d.endVertex(); }
        @Override public void defaultColor(int r, int g, int b, int al) { d.defaultColor(r, g, b, al); }
        @Override public void unsetDefaultColor() { d.unsetDefaultColor(); }
    }
}
