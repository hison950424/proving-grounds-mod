package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.FireFieldEntity;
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
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 檔案: FireFieldRenderer.java（只在客戶端）
 * 目的: 燃燒彈火場的外觀：地面橘色光暈（平放大圓）＋最多 110 朵貼地火焰（只繞垂直軸面向鏡頭，4 格動畫跳動，最高 0.5 格）＋16 顆往上飄的火星。
 *   貼圖 textures/entity/fire_field.png（6 格 64x64：4 格火焰、1 格光暈、1 格火星；tools/make_fire_field_assets.py）。全亮（不受環境光影響）。
 *   最後 40 tick：外圈先熄、中心最後熄（每朵火焰縮小再消失）。
 */
public class FireFieldRenderer extends EntityRenderer<FireFieldEntity> {
    public static final ResourceLocation TEXTURE = new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/entity/fire_field.png");
    private static final float TILES = 6f;

    public FireFieldRenderer(EntityRendererProvider.Context ctx) { super(ctx); }

    @Override public boolean shouldRender(FireFieldEntity e, Frustum f, double x, double y, double z) { return true; }
    @Override public ResourceLocation getTextureLocation(FireFieldEntity e) { return TEXTURE; }

    @Override
    public void render(FireFieldEntity e, float yaw, float pt, PoseStack ps, MultiBufferSource buf, int light) {
        e.build();
        double ex = Mth.lerp(pt, e.xo, e.getX()), ey = Mth.lerp(pt, e.yo, e.getY()), ez = Mth.lerp(pt, e.zo, e.getZ());
        float age = e.age() + pt;
        float lifeFade = Mth.clamp(age / 6f, 0f, 1f);
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucentEmissive(TEXTURE));
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        int full = LightTexture.FULL_BRIGHT;
        // 地面光暈（整體隨最後熄滅一起變淡）
        float glow = lifeFade * Mth.clamp((FireFieldEntity.LIFE - age) / (float) FireFieldEntity.FADE, 0f, 1f) * (0.8f + 0.2f * Mth.sin(age * 0.7f));
        if (glow > 0.01f && !e.flames.isEmpty()) {
            ps.pushPose();
            ps.translate(0, 0.06, 0);
            ps.mulPose(Axis.XP.rotationDegrees(-90));
            ps.scale((float) FireFieldEntity.RADIUS * 2.1f, (float) FireFieldEntity.RADIUS * 2.1f, 1f);
            Matrix4f m = ps.last().pose(); Matrix3f n = ps.last().normal();
            quad(vc, m, n, -0.5f, -0.5f, 4, 0, 1, glow * 0.55f, full);
            quad(vc, m, n, 0.5f, -0.5f, 4, 1, 1, glow * 0.55f, full);
            quad(vc, m, n, 0.5f, 0.5f, 4, 1, 0, glow * 0.55f, full);
            quad(vc, m, n, -0.5f, 0.5f, 4, 0, 0, glow * 0.55f, full);
            ps.popPose();
        }
        for (FireFieldEntity.Flame f : e.flames) {
            // 外圈（q 大）先熄：熄滅開始時間 = LIFE - FADE * (1 - q) ... 中心最後
            float out = Mth.clamp((FireFieldEntity.LIFE - age) / (FireFieldEntity.FADE * (1.15f - 0.9f * f.q)), 0f, 1f);
            float s = Math.min(lifeFade, out);
            if (s <= 0.02f) continue;
            double dx = cam.x - f.x, dz = cam.z - f.z;
            float flick = 0.88f + 0.12f * Mth.sin(age * 0.9f + f.phase * 3f);
            int frame = (int) ((age * 0.6f + f.phase) % 4f);
            ps.pushPose();
            ps.translate(f.x - ex, f.y - ey, f.z - ez);
            ps.mulPose(Axis.YP.rotation((float) Math.atan2(dx, dz)));
            ps.scale(f.w * s * flick, f.h * s * flick, 1f);
            Matrix4f m = ps.last().pose(); Matrix3f n = ps.last().normal();
            quad(vc, m, n, -0.5f, 0f, frame, 0, 1, s, full);
            quad(vc, m, n, 0.5f, 0f, frame, 1, 1, s, full);
            quad(vc, m, n, 0.5f, 1f, frame, 1, 0, s, full);
            quad(vc, m, n, -0.5f, 1f, frame, 0, 0, s, full);
            ps.popPose();
        }
        float endFade = Mth.clamp((FireFieldEntity.LIFE - age) / 20f, 0f, 1f);
        for (FireFieldEntity.Spark sp : e.sparks) {
            float t = ((age + sp.phase) % 30f) / 30f;
            float a = (1f - t) * endFade * lifeFade;
            if (a <= 0.02f) continue;
            double dx = cam.x - sp.x, dz = cam.z - sp.z;
            ps.pushPose();
            ps.translate(sp.x + sp.dx * t - ex, sp.y + t * 0.9 - ey, sp.z + sp.dz * t - ez);
            ps.mulPose(Axis.YP.rotation((float) Math.atan2(dx, dz)));
            float size = 0.07f * (1f - 0.5f * t);
            ps.scale(size, size, 1f);
            Matrix4f m = ps.last().pose(); Matrix3f n = ps.last().normal();
            quad(vc, m, n, -0.5f, -0.5f, 5, 0, 1, a, full);
            quad(vc, m, n, 0.5f, -0.5f, 5, 1, 1, a, full);
            quad(vc, m, n, 0.5f, 0.5f, 5, 1, 0, a, full);
            quad(vc, m, n, -0.5f, 0.5f, 5, 0, 0, a, full);
            ps.popPose();
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, int tile, int uf, int vf, float alpha, int light) {
        float u = (tile + uf) / TILES;
        vc.vertex(m, x, y, 0f).color(255, 255, 255, (int) (Mth.clamp(alpha, 0f, 1f) * 255)).uv(u, vf).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(n, 0f, 0f, 1f).endVertex();
    }
}
