package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.block.TombstoneBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.model.data.ModelData;

import java.util.List;

/**
 * 檔案: TombstoneRenderer.java（只在客戶端）
 * 目的: 墓碑外觀（方塊本身不畫，RenderShape.INVISIBLE）。平常不透明；玩家距離墓碑 3 格內，
 *   或準星正瞄著這座墓碑時，只在自己的畫面變成 65% 不透明度。所有模式共用同一種方塊，規則相同。
 *   模型照方塊狀態的烘焙模型畫；底面（貼地、被地板蓋住）略過以免與地板同平面閃爍。
 */
public final class TombstoneRenderer implements BlockEntityRenderer<TombstoneBlockEntity> {

    /** 靠近多少格內變半透明（使用者定案 3 格）。 */
    public static final double NEAR_RANGE = 3.0;
    /** 半透明時的不透明度。 */
    public static final float NEAR_ALPHA = 0.65f;

    private final BlockEntityRendererProvider.Context ctx;

    public TombstoneRenderer(BlockEntityRendererProvider.Context ctx) { this.ctx = ctx; }

    /** 純規則（可單測）：距離平方在範圍內，或正被準星指著，就要半透明。 */
    public static boolean shouldFade(double distSq, boolean aimed) {
        return aimed || distSq <= NEAR_RANGE * NEAR_RANGE;
    }

    @Override
    public void render(TombstoneBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        if (be.getLevel() == null) return;
        BlockState state = be.getBlockState();
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = be.getBlockPos();

        boolean fade = false;
        Player me = mc.player;
        if (me != null) {
            double dx = me.getX() - (pos.getX() + 0.5), dy = me.getY() - (pos.getY() + 0.5), dz = me.getZ() - (pos.getZ() + 0.5);
            boolean aimed = mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(pos);
            fade = shouldFade(dx * dx + dy * dy + dz * dz, aimed);
        }
        float alpha = fade ? NEAR_ALPHA : 1f;

        BakedModel model = ctx.getBlockRenderDispatcher().getBlockModel(state);
        RenderType type = fade ? RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS) : RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS);
        VertexConsumer vc = buf.getBuffer(type);
        RandomSource rand = RandomSource.create(42L);
        for (int i = 0; i <= 6; i++) {
            Direction side = i == 6 ? null : Direction.from3DDataValue(i);
            List<BakedQuad> quads = model.getQuads(state, side, rand, ModelData.EMPTY, null);
            for (BakedQuad q : quads) {
                if (q.getDirection() == Direction.DOWN) continue; // 底面貼地，不畫
                float shade = be.getLevel().getShade(q.getDirection(), q.isShade());
                vc.putBulkData(ps.last(), q, shade, shade, shade, alpha, light, OverlayTexture.NO_OVERLAY, false);
            }
        }
    }

    @Override
    public int getViewDistance() { return 128; }
}
