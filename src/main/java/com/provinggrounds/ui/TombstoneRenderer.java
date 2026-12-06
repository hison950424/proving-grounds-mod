package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.provinggrounds.block.TombstoneBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: TombstoneRenderer.java
 * 目的: 計畫書 AE-02：墓碑改由方塊實體渲染器畫（TombstoneBlock.getRenderShape = INVISIBLE），
 *   本地玩家準星正指著這座墓碑，或眼睛／腳離墓碑中心 <= 2.5 格時，模型不透明度 0.30；否則 1.00。
 *   只影響畫面，不影響碰撞、互動與子彈。
 */
public class TombstoneRenderer implements BlockEntityRenderer<TombstoneBlockEntity, TombstoneRenderer.TombstoneRenderState> {

    public static final float NEAR_DISTANCE = 2.5f;
    public static final float FADED_ALPHA = 0.30f;
    private static final BlockDisplayContext BLOCK_CTX = BlockDisplayContext.create();
    private final BlockModelResolver blockModelResolver;

    public TombstoneRenderer(BlockEntityRendererProvider.Context ctx) {
        this.blockModelResolver = Minecraft.getInstance().getBlockModelResolver();
    }

    @Override
    public TombstoneRenderState createRenderState() {
        return new TombstoneRenderState();
    }

    @Override
    public void extractRenderState(TombstoneBlockEntity be, TombstoneRenderState state, float partialTick,
                                   Vec3 cameraPos, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTick, cameraPos, breakProgress);
        BlockState bs = be.getBlockState();
        Minecraft mc = Minecraft.getInstance();
        float alpha = alphaFor(mc, be.getBlockPos());
        state.alpha = alpha;
        state.fadedParts.clear();
        if (alpha < 1f) {
            state.blockModel.clear();
            var model = mc.getModelManager().getBlockStateModelSet().get(bs);
            if (be.getLevel() instanceof net.minecraft.client.renderer.block.BlockAndTintGetter batg) {
                model.collectParts(batg, be.getBlockPos(), bs, RandomSource.create(42L), state.fadedParts);
            } else {
                model.collectParts(RandomSource.create(42L), state.fadedParts);
            }
        } else {
            this.blockModelResolver.update(state.blockModel, bs, BLOCK_CTX);
        }
    }

    @Override
    public void submit(TombstoneRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.alpha >= 1f) {
            state.blockModel.submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
            return;
        }
        if (state.fadedParts.isEmpty()) return;
        QuadInstance qi = new QuadInstance();
        qi.setColor(ARGB.colorFromFloat(state.alpha, 1f, 1f, 1f));
        qi.setLightCoords(state.lightCoords);
        qi.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        collector.submitCustomGeometry(pose, RenderTypes.entityTranslucent(TextureAtlas.LOCATION_BLOCKS), (p, vc) -> {
            for (BlockStateModelPart part : state.fadedParts) {
                for (BakedQuad q : part.getQuads(null)) vc.putBakedQuad(p, q, qi);
                for (Direction d : Direction.values()) {
                    for (BakedQuad q : part.getQuads(d)) vc.putBakedQuad(p, q, qi);
                }
            }
        });
    }

    private static float alphaFor(Minecraft mc, BlockPos pos) {
        if (mc.player == null) return 1f;
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK && bhr.getBlockPos().equals(pos)) return FADED_ALPHA;
        Vec3 center = Vec3.atCenterOf(pos);
        double lim = NEAR_DISTANCE * NEAR_DISTANCE;
        if (mc.player.getEyePosition().distanceToSqr(center) <= lim || mc.player.position().distanceToSqr(center) <= lim) return FADED_ALPHA;
        return 1f;
    }

    public static class TombstoneRenderState extends BlockEntityRenderState {
        public float alpha = 1f;
        public final BlockModelRenderState blockModel = new BlockModelRenderState();
        public final List<BlockStateModelPart> fadedParts = new ArrayList<>();
    }
}
