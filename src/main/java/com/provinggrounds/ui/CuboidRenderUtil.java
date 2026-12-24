package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * 檔案: CuboidRenderUtil.java
 * 目的: 計畫書 AX-02（只在客戶端）統一六面封閉 3D 長方體（Cuboid）渲染工具：
 *   - 導引線／光束（0.08 × 0.08 格標準截面積＋兩端封蓋）
 *   - 具實體厚度之 3D 長方體牆段／圓弧柱段（外側面、內側面、頂蓋、底蓋、兩端封口）
 *   - 軸對齊 3D 長方體框體／光柱（含 Step 2 特殊道具 3D 預覽共用）
 *   徹底淘汰任何單面／雙面片狀（Quad / Ribbon）繪製，從俯視、側視或貼地視角皆清晰立體、不消失。
 */
public final class CuboidRenderUtil {

    /** AX-02 標準導引線半寬（2 * 0.04 = 0.08 格）。 */
    public static final float STANDARD_BEAM_HALF_WIDTH = 0.04f;

    private CuboidRenderUtil() {}

    /** 六面封閉 3D 長方體光束（浮點色彩 0..1），含 4 側面與起終兩端封口端蓋。 */
    public static void addCuboidBeam(VertexConsumer vc, Matrix4f m, Vec3 a, Vec3 b, float halfWidth,
                                     float r, float g, float bl, float alpha) {
        Vec3 d = b.subtract(a);
        if (d.lengthSqr() < 1.0e-8) return;
        d = d.normalize();
        Vec3 u = d.cross(new Vec3(0, 1, 0));
        u = u.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : u.normalize();
        Vec3 up = u.cross(d).normalize().scale(halfWidth);
        u = u.scale(halfWidth);

        Vec3[] c = { u.scale(-1).subtract(up), u.subtract(up), u.add(up), up.subtract(u) };
        for (int i = 0; i < 4; i++) {
            Vec3 p = c[i], q = c[(i + 1) % 4];
            float shade = i == 2 ? 1.0f : i == 0 ? 0.60f : 0.80f;
            quad(vc, m, a.add(p), b.add(p), b.add(q), a.add(q), r * shade, g * shade, bl * shade, alpha);
        }
        quad(vc, m, a.add(c[0]), a.add(c[1]), a.add(c[2]), a.add(c[3]), r, g, bl, alpha);
        quad(vc, m, b.add(c[3]), b.add(c[2]), b.add(c[1]), b.add(c[0]), r, g, bl, alpha);
    }

    /** 六面封閉 3D 長方體光束（整數 0..255 RGBA）。 */
    public static void addCuboidBeamRgb(VertexConsumer vc, Matrix4f m, double x0, double y0, double z0,
                                        double x1, double y1, double z1, float halfWidth, int rgb, float alpha) {
        float r = ((rgb >> 16) & 0xFF) / 255f;
        float g = ((rgb >> 8) & 0xFF) / 255f;
        float b = (rgb & 0xFF) / 255f;
        addCuboidBeam(vc, m, new Vec3(x0, y0, z0), new Vec3(x1, y1, z1), halfWidth, r, g, b, alpha);
    }

    /** 六面封閉具厚度 3D 垂直長方體牆段（(x0,z0)->(x1,z1)、高度 [y0,y1]、法向半厚度 halfThick）。 */
    public static void addCuboidWallSegment(VertexConsumer vc, Matrix4f m,
                                            double x0, double z0, double x1, double z1,
                                            double y0, double y1, double halfThick,
                                            float r, float g, float bl, float botAlpha, float topAlpha, boolean endCaps) {
        double dx = x1 - x0, dz = z1 - z0;
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-5) return;
        double nx = (-dz / len) * halfThick;
        double nz = (dx / len) * halfThick;

        Vec3 o0b = new Vec3(x0 + nx, y0, z0 + nz), o1b = new Vec3(x1 + nx, y0, z1 + nz);
        Vec3 o1t = new Vec3(x1 + nx, y1, z1 + nz), o0t = new Vec3(x0 + nx, y1, z0 + nz);
        Vec3 i0b = new Vec3(x0 - nx, y0, z0 - nz), i1b = new Vec3(x1 - nx, y0, z1 - nz);
        Vec3 i1t = new Vec3(x1 - nx, y1, z1 - nz), i0t = new Vec3(x0 - nx, y1, z0 - nz);

        // 外側面與內側面
        quadGrad(vc, m, o0b, o1b, o1t, o0t, r, g, bl, botAlpha, topAlpha);
        quadGrad(vc, m, i1b, i0b, i0t, i1t, r * 0.88f, g * 0.88f, bl * 0.88f, botAlpha, topAlpha);
        // 頂蓋與底蓋
        quad(vc, m, o0t, o1t, i1t, i0t, r, g, bl, topAlpha);
        quad(vc, m, i0b, i1b, o1b, o0b, r * 0.70f, g * 0.70f, bl * 0.70f, botAlpha);
        if (endCaps) {
            quadGrad(vc, m, i0b, o0b, o0t, i0t, r * 0.82f, g * 0.82f, bl * 0.82f, botAlpha, topAlpha);
            quadGrad(vc, m, o1b, i1b, i1t, o1t, r * 0.82f, g * 0.82f, bl * 0.82f, botAlpha, topAlpha);
        }
    }

    /** 六面封閉軸對齊 3D 長方體。 */
    public static void addCuboidBox(VertexConsumer vc, Matrix4f m,
                                    double minX, double minY, double minZ,
                                    double maxX, double maxY, double maxZ,
                                    float r, float g, float b, float alpha) {
        Vec3 c000 = new Vec3(minX, minY, minZ), c100 = new Vec3(maxX, minY, minZ);
        Vec3 c110 = new Vec3(maxX, maxY, minZ), c010 = new Vec3(minX, maxY, minZ);
        Vec3 c001 = new Vec3(minX, minY, maxZ), c101 = new Vec3(maxX, minY, maxZ);
        Vec3 c111 = new Vec3(maxX, maxY, maxZ), c011 = new Vec3(minX, maxY, maxZ);
        quad(vc, m, c000, c100, c110, c010, r * 0.85f, g * 0.85f, b * 0.85f, alpha); // -Z
        quad(vc, m, c101, c001, c011, c111, r * 0.85f, g * 0.85f, b * 0.85f, alpha); // +Z
        quad(vc, m, c001, c000, c010, c011, r * 0.78f, g * 0.78f, b * 0.78f, alpha); // -X
        quad(vc, m, c100, c101, c111, c110, r * 0.78f, g * 0.78f, b * 0.78f, alpha); // +X
        quad(vc, m, c010, c110, c111, c011, r, g, b, alpha);                          // +Y 頂面最亮
        quad(vc, m, c001, c101, c100, c000, r * 0.65f, g * 0.65f, b * 0.65f, alpha); // -Y
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                             float r, float g, float b, float a) {
        vc.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, a).endVertex();
        vc.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, a).endVertex();
        vc.vertex(m, (float) p2.x, (float) p2.y, (float) p2.z).color(r, g, b, a).endVertex();
        vc.vertex(m, (float) p3.x, (float) p3.y, (float) p3.z).color(r, g, b, a).endVertex();
    }

    private static void quadGrad(VertexConsumer vc, Matrix4f m, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                                 float r, float g, float b, float aBot, float aTop) {
        vc.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, aBot).endVertex();
        vc.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, aBot).endVertex();
        vc.vertex(m, (float) p2.x, (float) p2.y, (float) p2.z).color(r, g, b, aTop).endVertex();
        vc.vertex(m, (float) p3.x, (float) p3.y, (float) p3.z).color(r, g, b, aTop).endVertex();
    }
}
