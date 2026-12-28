package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.block.HealPackSpawnerBlock;
import com.provinggrounds.block.HealPackSpawnerBlockEntity;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** 補血包生成器上方浮著的補血包（外觀同 FlatItemRenderer 的迷你死鬥補血包，但不縮小）。只在客戶端。 */
public final class HealPackSpawnerRenderer implements BlockEntityRenderer<HealPackSpawnerBlockEntity> {

    private final ItemRenderer items;
    private final ItemStack pack = new ItemStack(PGBlocks.HEAL_PACK.get());

    public HealPackSpawnerRenderer(BlockEntityRendererProvider.Context ctx) { items = ctx.getItemRenderer(); }

    @Override
    public void render(HealPackSpawnerBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        if (be.getLevel() == null || !be.getBlockState().getValue(HealPackSpawnerBlock.READY)) return;
        float t = be.getLevel().getGameTime() % 24000L + partial;
        ps.pushPose();
        ps.translate(0.5, 1.55 + 0.08 * Math.sin(t * 0.12), 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(t * 3f));
        ps.scale(1.1f, 1.1f, 1.1f);
        items.renderStatic(pack, ItemDisplayContext.FIXED, LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().above()),
            OverlayTexture.NO_OVERLAY, ps, buf, be.getLevel(), 0);
        ps.popPose();
    }
}
