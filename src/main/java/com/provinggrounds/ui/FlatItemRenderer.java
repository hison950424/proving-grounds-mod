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
        ps.pushPose();
        ps.translate(0.0, 0.03, 0.0);
        ps.mulPose(Axis.YP.rotationDegrees((e.getId() * 47) % 360)); // 每個掉落物固定朝向，不旋轉
        ps.mulPose(Axis.XP.rotationDegrees(-90f));                    // 平躺貼地
        ps.scale(1.5f, 1.5f, 1.5f);
        itemRenderer.render(st, ItemDisplayContext.FIXED, false, ps, buf, light, OverlayTexture.NO_OVERLAY, model);
        ps.popPose();
        super.render(e, yaw, partial, ps, buf, light);
    }

    @Override
    public ResourceLocation getTextureLocation(ItemEntity e) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
