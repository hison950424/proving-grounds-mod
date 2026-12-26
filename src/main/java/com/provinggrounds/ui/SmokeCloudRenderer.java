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
    private static int patches() {
        try { return com.provinggrounds.config.PGClientConfig.CLIENT.smokePatches.get(); } catch (RuntimeException e) { return 30; }
    }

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
        float fade = fade(e, pt);
        if (fade <= 0.01f) return;
        float time = (e.age() + pt) / 20f;
        RandomSource rnd = RandomSource.create(e.getId() * 7919L + 13);
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(TEXTURE));
        var camRot = Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
        int packed = LightTexture.pack(Math.max(LightTexture.block(light), 11), Math.max(LightTexture.sky(light), 11)); // 煙不會黑掉
        int alpha = (int) (fade * 0.96f * 255);
        double R = SmokeCloudEntity.RADIUS * 0.85;
        int count = patches();
        for (int i = 0; i < count; i++) {
            // 每張貼片的固定隨機屬性：位置（球內、上下壓扁）、大小、使用哪張圖、起始角度、旋轉速度、起伏相位
            // 方向用費氏螺旋均勻分佈（各角度沒有缺口）；一半在外殼（半徑 75%～100%，從外面看不到裡面），其餘在內部
            double cos = 1 - 2 * (i + 0.5) / count, th = i * 2.399963 + rnd.nextDouble() * 0.5;
            double rr = (i % 2 == 0) ? R * (0.75 + 0.25 * rnd.nextDouble()) : R * 0.7 * Math.cbrt(rnd.nextDouble()), sin = Math.sqrt(1 - cos * cos);
            double ox = rr * sin * Math.cos(th), oz = rr * sin * Math.sin(th), oy = 2.0 + rr * cos * 0.55;
            float size = 3.4f + rnd.nextFloat() * 1.8f;
            int tile = rnd.nextInt(3);
            float ang0 = rnd.nextFloat() * Mth.TWO_PI, spin = (rnd.nextFloat() - 0.5f) * 0.5f, bob = rnd.nextFloat() * Mth.TWO_PI;
            float grow = 0.55f + 0.45f * fade;
            ps.pushPose();
            ps.translate(ox, oy + Math.sin(time * 0.8 + bob) * 0.25, oz);
            ps.mulPose(camRot);
            ps.mulPose(Axis.ZP.rotation(ang0 + spin * time));
            ps.scale(size * grow, size * grow, 1f);
            Matrix4f m = ps.last().pose(); Matrix3f n = ps.last().normal();
            float u0 = tile / 3f, u1 = (tile + 1) / 3f;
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
