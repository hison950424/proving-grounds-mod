package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: ClientZones.java
 * 目的: 計畫書 H 一-1：特殊道具區域的客戶端半透明幾何渲染（光柱、球體、地面圓盤；以及雷射線），取代伺服器粒子。
 *   資料來自 SpecialFxPacket.ZONE／LINE_A／LINE_B（見 special/ZoneFx）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientZones {

    private static final class Zone {
        int shape; float r, h; int rgb; Vec3 c; long expire; int total;
    }
    private static final class Line {
        Vec3 a, b; int rgb; long expire;
    }

    private static final List<Zone> ZONES = new ArrayList<>();
    private static final Map<Integer, Line> LINES = new HashMap<>();
    private static long tick;

    private ClientZones() {}

    public static void clear() { ZONES.clear(); LINES.clear(); }

    public static void addZone(int a, int ticks, double x, double y, double z) {
        Zone zn = new Zone();
        zn.shape = a & 7;
        zn.r = ((a >> 3) & 255) / 4f;
        zn.h = ((a >> 11) & 63) / 2f;
        zn.rgb = (a >>> 17) & 0xFFF;
        zn.c = new Vec3(x, y, z);
        zn.expire = tick + ticks;
        zn.total = Math.max(1, ticks);
        // 同一位置同形狀的舊區域直接取代（持續更新用，例如黑洞核心）
        if (zn.shape != 3 && zn.shape != 4) ZONES.removeIf(o -> o.shape == zn.shape && o.c.distanceToSqr(zn.c) < 0.25 && Math.abs(o.r - zn.r) < 0.01);
        ZONES.add(zn);
    }

    public static void lineStart(int id, int packed, double x, double y, double z) {
        Line l = LINES.computeIfAbsent(id, k -> new Line());
        l.a = new Vec3(x, y, z);
        l.expire = tick + (packed & 0xFFFF);
        l.rgb = (packed >>> 16) & 0xFFF;
    }

    public static void lineEnd(int id, double x, double y, double z) {
        Line l = LINES.get(id);
        if (l != null) l.b = new Vec3(x, y, z);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (Minecraft.getInstance().level == null) { clear(); return; }
        tick++;
        ZONES.removeIf(z -> z.expire <= tick);
        LINES.values().removeIf(l -> l.expire <= tick);
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || (ZONES.isEmpty() && LINES.isEmpty())) return;
        Minecraft mc = Minecraft.getInstance();
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.lightning();
        VertexConsumer vc = buffers.getBuffer(type);
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = ps.last().pose();
        for (Zone z : ZONES) {
            float cr = ((z.rgb >> 8) & 15) / 15f, cg = ((z.rgb >> 4) & 15) / 15f, cb = (z.rgb & 15) / 15f;
            float life = Math.max(0f, Math.min(1f, (z.expire - tick) / (float) z.total)); // 1 → 0
            switch (z.shape) {
                case 0 -> prism(vc, m, z, cr, cg, cb, 1f, false);
                case 1 -> sphere(vc, m, z, z.r, cr, cg, cb, 1f);
                case 3 -> sphere(vc, m, z, z.r * (float) Math.sqrt(1f - life), cr, cg, cb, 0.25f + 2.6f * life); // 由小變大、淡出
                case 4 -> ringShape(vc, m, z, z.r * (float) Math.sqrt(1f - life), cr, cg, cb, life);
                case 5 -> prism(vc, m, z, cr, cg, cb, 3.2f, true);
                case 6 -> sphere(vc, m, z, z.r, cr, cg, cb, 3.5f);
                default -> disc(vc, m, z, cr, cg, cb);
            }
        }
        for (Line l : LINES.values()) {
            if (l.a == null || l.b == null) continue;
            float cr = ((l.rgb >> 8) & 15) / 15f, cg = ((l.rgb >> 4) & 15) / 15f, cb = (l.rgb & 15) / 15f;
            ribbon(vc, m, l.a, l.b, 0.03f, cr, cg, cb);
        }
        ps.popPose();
        buffers.endBatch(type);
    }

    private static void v(VertexConsumer vc, Matrix4f m, double x, double y, double z, float r, float g, float b, float a) {
        vc.vertex(m, (float) x, (float) y, (float) z).color(r, g, b, a).endVertex();
    }

    /** 直立多邊形光柱（外側面片，雙面靠 lightning 不剔除）。 */
    private static void prism(VertexConsumer vc, Matrix4f m, Zone z, float r, float g, float b, float am, boolean caps) {
        int n = 12;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double x0 = z.c.x + Math.cos(a0) * z.r, z0 = z.c.z + Math.sin(a0) * z.r;
            double x1 = z.c.x + Math.cos(a1) * z.r, z1 = z.c.z + Math.sin(a1) * z.r;
            v(vc, m, x0, z.c.y, z0, r, g, b, Math.min(1f, 0.35f * am));
            v(vc, m, x1, z.c.y, z1, r, g, b, Math.min(1f, 0.35f * am));
            v(vc, m, x1, z.c.y + z.h, z1, r, g, b, Math.min(1f, caps ? 0.35f * am : 0.12f * am));
            v(vc, m, x0, z.c.y + z.h, z0, r, g, b, Math.min(1f, caps ? 0.35f * am : 0.12f * am));
            if (caps) { // 頂蓋
                v(vc, m, z.c.x, z.c.y + z.h, z.c.z, r, g, b, 0.8f);
                v(vc, m, z.c.x, z.c.y + z.h, z.c.z, r, g, b, 0.8f);
                v(vc, m, x1, z.c.y + z.h, z1, r, g, b, 0.8f);
                v(vc, m, x0, z.c.y + z.h, z0, r, g, b, 0.8f);
            }
        }
    }

    /** 經緯線球面（半透明）。 */
    private static void sphere(VertexConsumer vc, Matrix4f m, Zone z, float rad, float r, float g, float b, float am) {
        float al = Math.min(1f, 0.22f * am);
        int lat = 10, lon = 16;
        for (int i = 0; i < lat; i++) {
            double p0 = Math.PI * i / lat - Math.PI / 2, p1 = Math.PI * (i + 1) / lat - Math.PI / 2;
            for (int j = 0; j < lon; j++) {
                double t0 = Math.PI * 2 * j / lon, t1 = Math.PI * 2 * (j + 1) / lon;
                v(vc, m, z.c.x + rad * Math.cos(p0) * Math.cos(t0), z.c.y + rad * Math.sin(p0), z.c.z + rad * Math.cos(p0) * Math.sin(t0), r, g, b, al);
                v(vc, m, z.c.x + rad * Math.cos(p0) * Math.cos(t1), z.c.y + rad * Math.sin(p0), z.c.z + rad * Math.cos(p0) * Math.sin(t1), r, g, b, al);
                v(vc, m, z.c.x + rad * Math.cos(p1) * Math.cos(t1), z.c.y + rad * Math.sin(p1), z.c.z + rad * Math.cos(p1) * Math.sin(t1), r, g, b, al);
                v(vc, m, z.c.x + rad * Math.cos(p1) * Math.cos(t0), z.c.y + rad * Math.sin(p1), z.c.z + rad * Math.cos(p1) * Math.sin(t0), r, g, b, al);
            }
        }
    }

    /** 地面圓盤＋低矮外圈。 */
    private static void disc(VertexConsumer vc, Matrix4f m, Zone z, float r, float g, float b) {
        int n = 24;
        double y = z.c.y + 0.06;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double x0 = z.c.x + Math.cos(a0) * z.r, z0 = z.c.z + Math.sin(a0) * z.r;
            double x1 = z.c.x + Math.cos(a1) * z.r, z1 = z.c.z + Math.sin(a1) * z.r;
            v(vc, m, z.c.x, y, z.c.z, r, g, b, 0.30f);
            v(vc, m, z.c.x, y, z.c.z, r, g, b, 0.30f);
            v(vc, m, x1, y, z1, r, g, b, 0.30f);
            v(vc, m, x0, y, z0, r, g, b, 0.30f);
            v(vc, m, x0, y, z0, r, g, b, 0.5f);
            v(vc, m, x1, y, z1, r, g, b, 0.5f);
            v(vc, m, x1, y + 0.5, z1, r, g, b, 0.05f);
            v(vc, m, x0, y + 0.5, z0, r, g, b, 0.05f);
        }
    }

    /** 擴散衝擊波環：半徑 rad 的細環（寬 0.5、高 0.4），隨 life 淡出。 */
    private static void ringShape(VertexConsumer vc, Matrix4f m, Zone z, float rad, float r, float g, float b, float life) {
        int n = 28;
        double y = z.c.y + 0.1;
        float al = Math.min(1f, 0.9f * life + 0.05f);
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double ri = Math.max(0, rad - 0.5);
            v(vc, m, z.c.x + Math.cos(a0) * ri, y, z.c.z + Math.sin(a0) * ri, r, g, b, al * 0.4f);
            v(vc, m, z.c.x + Math.cos(a1) * ri, y, z.c.z + Math.sin(a1) * ri, r, g, b, al * 0.4f);
            v(vc, m, z.c.x + Math.cos(a1) * rad, y, z.c.z + Math.sin(a1) * rad, r, g, b, al);
            v(vc, m, z.c.x + Math.cos(a0) * rad, y, z.c.z + Math.sin(a0) * rad, r, g, b, al);
            v(vc, m, z.c.x + Math.cos(a0) * rad, y, z.c.z + Math.sin(a0) * rad, r, g, b, al);
            v(vc, m, z.c.x + Math.cos(a1) * rad, y, z.c.z + Math.sin(a1) * rad, r, g, b, al);
            v(vc, m, z.c.x + Math.cos(a1) * rad, y + 0.6, z.c.z + Math.sin(a1) * rad, r, g, b, 0f);
            v(vc, m, z.c.x + Math.cos(a0) * rad, y + 0.6, z.c.z + Math.sin(a0) * rad, r, g, b, 0f);
        }
    }

    /** 細長雙面緞帶（雷射線）。 */
    private static void ribbon(VertexConsumer vc, Matrix4f m, Vec3 a, Vec3 b, float w, float r, float g, float bl) {
        Vec3 d = b.subtract(a);
        Vec3 side = new Vec3(-d.z, 0, d.x);
        side = side.lengthSqr() < 1e-6 ? new Vec3(w, 0, 0) : side.normalize().scale(w);
        v(vc, m, a.x - side.x, a.y - w, a.z - side.z, r, g, bl, 0.9f);
        v(vc, m, a.x + side.x, a.y + w, a.z + side.z, r, g, bl, 0.9f);
        v(vc, m, b.x + side.x, b.y + w, b.z + side.z, r, g, bl, 0.9f);
        v(vc, m, b.x - side.x, b.y - w, b.z - side.z, r, g, bl, 0.9f);
    }
}
