package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.PortBlocks;
import com.provinggrounds.special.entity.ReconBalloonEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * 檔案: ReconBalloonRenderer.java（第 29 批，只在客戶端）
 * 目的: 畫萬象大陸的無人偵查氣球（方塊模型 block/recon_balloon，3 格高，素材 tools/make_port_assets.py）與連到氣球站的繩索。
 */
public class ReconBalloonRenderer extends EntityRenderer<ReconBalloonEntity> {

    public static final ResourceLocation MODEL = new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/recon_balloon");

    public ReconBalloonRenderer(EntityRendererProvider.Context ctx) { super(ctx); }

    @Override
    @SuppressWarnings("deprecation")
    public ResourceLocation getTextureLocation(ReconBalloonEntity e) { return TextureAtlas.LOCATION_BLOCKS; }

    @Override
    public void render(ReconBalloonEntity e, float yaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        Minecraft mc = Minecraft.getInstance();
        var vc = buf.getBuffer(Sheets.cutoutBlockSheet());
        float rope = (float) (Mth.lerp(partial, e.yo, e.getY()) - e.baseY());
        for (float y = 0; y < rope; y += 1f) { // 一格一段，貼圖才不會拉長
            float len = Math.min(1f, rope - y);
            CargoShipRenderer.cuboid(ps, vc, CargoShipRenderer.sprite(mc, PortBlocks.Part.DECK), -0.04f, -y - len, -0.04f, 0.04f, -y, 0.04f, light);
        }
        ps.pushPose();
        ps.translate(-0.5, 1.0, -0.5); // 模型用滿 -16～32，籃子底部在 -16
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), vc, null, mc.getModelManager().getModel(MODEL), 1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY);
        ps.popPose();
        super.render(e, yaw, partial, ps, buf, light);
    }
}
