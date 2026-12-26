package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.SmokeCloudEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 檔案: SmokeCloudRenderer.java（只在客戶端）
 * 目的: 自製煙霧彈的煙團：約 30 張大貼片（面向鏡頭），每張貼片生成時固定隨機選三張圖之一、隨機角度與大小，不會中途換圖（不閃爍）；
 *   流動感靠慢速旋轉與上下起伏。三張圖在同一張貼圖上，一次畫完。貼圖中心不透明、邊緣是點狀鏤空。淡入 0.5 秒、最後 2 秒淡出。
 */
public class SmokeCloudRenderer extends EntityRenderer<SmokeCloudEntity> {
    public static final ResourceLocation TEXTURE = new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/entity/smoke_cloud.png");

    public SmokeCloudRenderer(EntityRendererProvider.Context ctx) { super(ctx); }

    @Override public boolean shouldRender(SmokeCloudEntity e, Frustum f, double x, double y, double z) { return true; }
    @Override public ResourceLocation getTextureLocation(SmokeCloudEntity e) { return TEXTURE; }

    /** 淡入淡出係數 0..1（0.5 秒淡入、最後 2 秒淡出）。 */
    public static float fade(SmokeCloudEntity e, float pt) {
        float age = e.age() + pt;
        float in = Mth.clamp(age / 10f, 0f, 1f), out = Mth.clamp((SmokeCloudEntity.DURATION - age) / 40f, 0f, 1f);
        return Math.min(in, out);
    }

    @Override
    public void render(SmokeCloudEntity e, float yaw, float pt, PoseStack ps, MultiBufferSource buf, int light) {
        if (e.patches.isEmpty()) return;
        double ex = Mth.lerp(pt, e.xo, e.getX()), ey = Mth.lerp(pt, e.yo, e.getY()), ez = Mth.lerp(pt, e.zo, e.getZ());
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(TEXTURE));
        var camRot = Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
        int packed = LightTexture.pack(Math.max(LightTexture.block(light), 11), Math.max(LightTexture.sky(light), 11)); // 煙不會黑掉
        for (SmokeCloudEntity.Patch p : e.patches) {
            float a = e.tickCount - p.born + pt;                       // 貼片年齡（tick）
            float env = Math.min(Math.min(1f, a / 3f), Math.min(1f, (SmokeCloudEntity.PATCH_LIFE - a) / 3f));
            if (env <= 0.01f) continue;
            float time = a / 20f;
            int alpha = (int) (env * 0.96f * 255);
            ps.pushPose();
            ps.translate(p.x - ex, p.y - ey + Math.sin(time * 0.8 + p.bob) * 0.25, p.z - ez);
            ps.mulPose(camRot);
            ps.mulPose(Axis.ZP.rotation(p.ang0 + p.spin * time));
            float grow = 0.75f + 0.25f * env;
            ps.scale(p.size * grow, p.size * grow, 1f);
            Matrix4f m = ps.last().pose(); Matrix3f n = ps.last().normal();
            float u0 = p.tile / 3f, u1 = (p.tile + 1) / 3f;
            quad(vc, m, n, -0.5f, -0.5f, u0, 1f, alpha, packed);
            quad(vc, m, n, 0.5f, -0.5f, u1, 1f, alpha, packed);
            quad(vc, m, n, 0.5f, 0.5f, u1, 0f, alpha, packed);
            quad(vc, m, n, -0.5f, 0.5f, u0, 0f, alpha, packed);
            ps.popPose();
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v, int a, int light) {
        vc.vertex(m, x, y, 0f).color(255, 255, 255, a).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(n, 0f, 0f, 1f).endVertex();
    }
}
