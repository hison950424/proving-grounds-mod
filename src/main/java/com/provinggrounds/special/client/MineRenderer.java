package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.special.entity.MineEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 檔案: MineRenderer.java
 * 目的: 地雷的外觀（只在客戶端）：只有放置者與隊友看得到，其他人什麼都不畫。
 *   用原版地毯當外觀（不需要另外做材質）：偵查 = 藍、地雷 = 棕、燃燒 = 橘、震爆 = 白，縮小成 0.6 格。
 */
public class MineRenderer extends EntityRenderer<MineEntity, MineRenderer.MineRenderState> {

    private static final BlockDisplayContext BLOCK_CTX = BlockDisplayContext.create();
    private final BlockModelResolver blockModelResolver;

    public MineRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0f;
        this.blockModelResolver = ctx.getBlockModelResolver();
    }

    @Override
    public MineRenderState createRenderState() {
        return new MineRenderState();
    }

    @Override
    public void extractRenderState(MineEntity e, MineRenderState state, float partialTicks) {
        super.extractRenderState(e, state, partialTicks);
        state.visible = e.visibleTo(Minecraft.getInstance().player);
        if (!state.visible) {
            state.blockModel.clear();
            return;
        }
        BlockState carpet = switch (e.mineType()) {
            case RECON_MINE -> Blocks.CARPET.blue().defaultBlockState();
            case FIRE_MINE -> Blocks.CARPET.orange().defaultBlockState();
            case SHOCK_MINE -> Blocks.CARPET.white().defaultBlockState();
            case STATIC_COIL -> Blocks.CARPET.lightBlue().defaultBlockState();
            case FLASH_TRIPWIRE -> Blocks.CARPET.red().defaultBlockState();
            case QUAKE_TRIPWIRE -> Blocks.CARPET.purple().defaultBlockState();
            case ROOT_TRIPWIRE -> Blocks.CARPET.cyan().defaultBlockState();
            default -> Blocks.CARPET.brown().defaultBlockState();
        };
        this.blockModelResolver.update(state.blockModel, carpet, BLOCK_CTX);
    }

    @Override
    public void submit(MineRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (!state.visible) return;
        pose.pushPose();
        pose.scale(0.6f, 1.5f, 0.6f);
        pose.translate(-0.5, 0, -0.5);
        state.blockModel.submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        pose.popPose();
    }

    @Override
    public boolean shouldRender(MineEntity e, Frustum f, double x, double y, double z, float partialTicks) {
        return e.visibleTo(Minecraft.getInstance().player) && super.shouldRender(e, f, x, y, z, partialTicks);
    }

    public static class MineRenderState extends EntityRenderState {
        public boolean visible;
        public final BlockModelRenderState blockModel = new BlockModelRenderState();
    }
}
