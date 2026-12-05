package com.provinggrounds.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.data.BlockLedger;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 檔案: ClientLaserBeam.java
 * 目的: Z-02 TACZ 雷射光束重畫（只在客戶端，由 LaserBeamMixin 在 BeamRenderer.stringVertex 開頭呼叫）。
 *   規則：
 *     1. 最長 8 格（世界座標）；
 *     2. 沿光束方向做方塊射線檢測，遇到實心方塊就在碰撞點截斷（不穿牆）；
 *        遇到可打破的玻璃／玻璃片（BlockLedger.isMeleeBreakable）則穿過去繼續；
 *     3. 0～5 格維持完整不透明度，5～8 格線性漸減到 0（提早被牆截斷時，終點用該距離對應的透明度）。
 *   幾何（四面長方體、UV 由近到遠 0→1）完全沿用 TACZ 原本的 stringVertex。
 *   座標換算：光束的 PoseStack 在「相機空間」（第一人稱是視角空間、第三人稱含視角旋轉），
 *   乘上相機旋轉再加相機位置就是世界座標。
 */
public final class ClientLaserBeam {

    public static final float MAX_BLOCKS = 8.0f;
    public static final float FADE_START = 5.0f;
    private static final int MAX_PASS = 8;

    private ClientLaserBeam() {}

    /** @return true＝已自行畫完（呼叫端要取消 TACZ 原本的繪製）；false＝無法處理，照 TACZ 原樣畫 */
    public static boolean draw(float length, float width, VertexConsumer vc, PoseStack.Pose pose, int r, int g, int b) {
        try {
            return drawInner(length, width, vc, pose, r, g, b);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean drawInner(float length, float width, VertexConsumer vc, PoseStack.Pose pose, int r, int g, int b) {
        float localLen = Math.abs(length);
        if (localLen < 1.0e-4f) return true;
        Matrix4f m = pose.pose();
        Vector3f p0 = m.transformPosition(0, 0, 0, new Vector3f());
        Vector3f p1 = m.transformPosition(0, 0, length, new Vector3f());
        float worldLen = p0.distance(p1);
        float scale = worldLen / localLen; // 本地單位 → 世界格數
        if (scale < 1.0e-6f) return false;

        double dMax = Math.min(MAX_BLOCKS, worldLen);
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        Camera cam = mc.gameRenderer.getMainCamera();
        if (level != null && cam != null && cam.isInitialized()) {
            Quaternionf rot = cam.rotation();
            Vector3f o = rot.transform(new Vector3f(p0));
            Vector3f dv = rot.transform(new Vector3f(p1).sub(p0)).normalize();
            Vec3 start = cam.getPosition().add(o.x, o.y, o.z);
            Vec3 dir = new Vec3(dv.x, dv.y, dv.z);
            dMax = clip(level, mc.getCameraEntity(), start, dir, dMax);
        }
        if (dMax < 0.05) return true; // 貼牆：不畫

        float sign = Math.signum(length);
        float h = width / 2.0f;
        float end = (float) dMax;
        int light = net.minecraft.client.renderer.LightTexture.pack(15, 15);
        if (end <= FADE_START) {
            segment(vc, m, h, 0, end, sign, scale, 255, 255, end, r, g, b, light);
        } else {
            segment(vc, m, h, 0, FADE_START, sign, scale, 255, 255, end, r, g, b, light);
            segment(vc, m, h, FADE_START, end, sign, scale, 255, alphaAt(end), end, r, g, b, light);
        }
        return true;
    }

    /** 距離 d（格）對應的不透明度（0～255）：5 格以內滿，5～8 格線性到 0。 */
    public static int alphaAt(float d) {
        if (d <= FADE_START) return 255;
        float t = (d - FADE_START) / (MAX_BLOCKS - FADE_START);
        return Math.round(255 * Math.max(0f, 1f - t));
    }

    /** 沿射線走，回傳光束實際長度（格）：實心方塊截斷，可打破的玻璃穿透。 */
    private static double clip(Level level, Entity cam, Vec3 start, Vec3 dir, double max) {
        double traveled = 0;
        Vec3 from = start;
        double remain = max;
        for (int i = 0; i < MAX_PASS && remain > 0; i++) {
            BlockHitResult hit = level.clip(new ClipContext(from, from.add(dir.scale(remain)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, cam));
            if (hit.getType() == HitResult.Type.MISS) return max;
            double dd = hit.getLocation().distanceTo(from);
            BlockPos bp = hit.getBlockPos();
            if (BlockLedger.isMeleeBreakable(level.getBlockState(bp))) {
                double step = dd + 0.02;
                traveled += step;
                remain -= step;
                from = hit.getLocation().add(dir.scale(0.02));
                continue;
            }
            return Math.min(max, traveled + dd);
        }
        return max;
    }

    /** 畫一段（世界距離 [t0,t1]），六面封閉 3D 長方體；UV 的 u 依距離占總長比例。 */
    private static void segment(VertexConsumer vc, Matrix4f m, float h, float t0, float t1, float sign, float scale,
                                int a0, int a1, float total, int r, int g, int b, int light) {
        float z0 = sign * t0 / scale, z1 = sign * t1 / scale;
        float u0 = t0 / total, u1 = t1 / total;
        float[][] corners = { { -h, -h }, { -h, h }, { h, h }, { h, -h } };
        for (int f = 0; f < 4; f++) {
            float[] c1 = corners[f], c2 = corners[(f + 1) % 4];
            v(vc, m, c1[0], c1[1], z0, r, g, b, a0, u0, 0, light);
            v(vc, m, c2[0], c2[1], z0, r, g, b, a0, u0, 1, light);
            v(vc, m, c2[0], c2[1], z1, r, g, b, a1, u1, 1, light);
            v(vc, m, c1[0], c1[1], z1, r, g, b, a1, u1, 0, light);
        }
        // 起點與終點封口端蓋（AX-02：六面封閉長方體）
        v(vc, m, -h, -h, z0, r, g, b, a0, u0, 0, light);
        v(vc, m, h, -h, z0, r, g, b, a0, u0, 1, light);
        v(vc, m, h, h, z0, r, g, b, a0, u0, 1, light);
        v(vc, m, -h, h, z0, r, g, b, a0, u0, 0, light);

        v(vc, m, -h, h, z1, r, g, b, a1, u1, 0, light);
        v(vc, m, h, h, z1, r, g, b, a1, u1, 1, light);
        v(vc, m, h, -h, z1, r, g, b, a1, u1, 1, light);
        v(vc, m, -h, -h, z1, r, g, b, a1, u1, 0, light);
    }

    private static void v(VertexConsumer vc, Matrix4f m, float x, float y, float z, int r, int g, int b, int a,
                          float u, float vv, int light) {
        vc.vertex(m, x, y, z).color(r, g, b, a).uv(u, vv).uv2(light).endVertex();
    }
}
