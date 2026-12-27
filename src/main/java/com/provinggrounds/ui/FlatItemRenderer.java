package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** 檔案: FlatItemRenderer.java　目的: 計劃書 38：掉落物平躺在地上，不浮動、不旋轉（取代原版掉落物繪製）。 */
public final class FlatItemRenderer extends EntityRenderer<ItemEntity> {

    private final ItemRenderer itemRenderer;

    public FlatItemRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.itemRenderer = ctx.getItemRenderer();
        this.shadowRadius = 0.12f;
    }

    @Override
    public void render(ItemEntity e, float yaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        ItemStack st = e.getItem();
        if (st.isEmpty()) return;
        BakedModel model = itemRenderer.getModel(st, e.level(), null, e.getId());
        if (st.hasTag() && st.getTag().getBoolean("pg_healpack")) { // 迷你死鬥補血包：浮在地上、上下飄動、慢轉，10 秒（200 tick）逐漸縮小
            float t = e.getAge() + partial;
            float k = Math.max(0.05f, 1f - t / 200f);
            ps.pushPose();
            ps.translate(0.0, 0.55 + 0.08 * Math.sin(t * 0.12), 0.0);
            ps.mulPose(Axis.YP.rotationDegrees(t * 3f));
            ps.scale(1.1f * k, 1.1f * k, 1.1f * k);
            itemRenderer.render(st, ItemDisplayContext.FIXED, false, ps, buf, light, OverlayTexture.NO_OVERLAY, model);
            ps.popPose();
            return;
        }
        float g;
        try { g = com.provinggrounds.config.PGClientConfig.CLIENT.groundItemScale.get().floatValue(); } catch (RuntimeException ex) { g = 0.5f; }
        float s = 1.5f * g; // 0.89.5：原本固定 1.5 倍；整體再乘設定 ground_item_scale（預設 0.5）
        boolean solid = model.isGui3d() && !model.isCustomRenderer();
        ps.pushPose();
        // 立體方塊類（半磚、壓力板、箱子…）：不翻倒，依模型實際包圍盒墊高到底面貼地；扁平 2D 物品照舊平躺
        ps.translate(0.0, solid ? 0.02 + liftOf(st, model) * s : 0.03, 0.0);
        ps.mulPose(Axis.YP.rotationDegrees((e.getId() * 47) % 360)); // 每個掉落物固定朝向，不旋轉
        if (!solid) ps.mulPose(Axis.XP.rotationDegrees(-90f));        // 平躺貼地
        ps.scale(s, s, s);
        itemRenderer.render(st, ItemDisplayContext.FIXED, false, ps, buf, light, OverlayTexture.NO_OVERLAY, model);
        ps.popPose();
        super.render(e, yaw, partial, ps, buf, light);
    }

    private static final java.util.Map<net.minecraft.world.item.Item, Float> LIFT = new java.util.HashMap<>();

    /** 立體模型在 FIXED 變換下、縮放前的底面高度取負（要墊多高才貼地）。 */
    private static float liftOf(ItemStack st, BakedModel model) {
        Float c = LIFT.get(st.getItem());
        if (c != null) return c;
        float lift = 0.25f;
        try {
            var rnd = net.minecraft.util.RandomSource.create(42L);
            java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> qs = new java.util.ArrayList<>(model.getQuads(null, null, rnd));
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) qs.addAll(model.getQuads(null, d, rnd));
            float minY = 9f; boolean any = false;
            for (var q : qs) {
                int[] v = q.getVertices();
                for (int i = 0; i + 1 < v.length; i += 8) { minY = Math.min(minY, Float.intBitsToFloat(v[i + 1])); any = true; }
            }
            if (any) {
                var t = model.getTransforms().fixed;
                float minWorld = (minY - 0.5f) * t.scale.y() + t.translation.y();
                lift = Math.max(0f, -minWorld);
            }
        } catch (RuntimeException ex) { lift = 0.25f; }
        LIFT.put(st.getItem(), lift);
        return lift;
    }

    @Override
    public ResourceLocation getTextureLocation(ItemEntity e) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
