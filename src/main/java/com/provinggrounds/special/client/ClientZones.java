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
        Vec3 a, b; int rgb; long expire; boolean box;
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
        l.box = (packed & com.provinggrounds.special.ZoneFx.LINE_BOX) != 0;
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
        updraftLift();
        LINES.values().removeIf(l -> l.expire <= tick);
    }

    private static int liftTicks;

    /** 升空風場（計畫書「特殊道具修復」19）：踏進青白光柱就自動往上加速升空；水平完全自由、離開光柱立刻恢復重力。玩家移動由客戶端決定，所以升力在這裡算。 */
    private static void updraftLift() {
        var p = Minecraft.getInstance().player;
        if (p == null || p.isSpectator() || p.getAbilities().flying) { liftTicks = 0; return; }
        boolean in = false;
        for (Zone z : ZONES) {
            if (z.shape != 0 || z.rgb != 0x6FF || z.h < 16.9f || z.r > 1.6f || z.r < 1.4f) continue;
            double dx = p.getX() - z.c.x, dz = p.getZ() - z.c.z;
            if (dx * dx + dz * dz <= 1.8 * 1.8 && p.getY() >= z.c.y - 0.5 && p.getY() <= z.c.y + z.h) { in = true; break; }
        }
        if (!in) { liftTicks = 0; return; }
        liftTicks++;
        Vec3 v = p.getDeltaMovement();
        double add = Math.min(0.2, 0.1 + 0.004 * liftTicks); // 越升越快
        p.setDeltaMovement(v.x, Math.min(0.75, v.y + add), v.z);
        p.fallDistance = 0;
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
        boolean first = mc.options.getCameraType().isFirstPerson() && mc.player != null;
        for (Zone z : ZONES) {
            if (first && z.r <= 2.6f && insideZone(z, cam)) continue; // 第一人稱：附在自己身上的特效不要擋在眼前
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
            if (l.box) box(vc, m, l.a, l.b, 0.03f, cr, cg, cb);
            else ribbon(vc, m, l.a, l.b, 0.03f, cr, cg, cb);
        }
        ps.popPose();
        buffers.endBatch(type);
    }

    private static final net.minecraft.resources.ResourceLocation RAIN_TEX = new net.minecraft.resources.ResourceLocation("textures/environment/rain.png");

    /**
     * 硫酸雨（特殊道具修復計畫 04）：人在酸雨範圍（半徑 35 的綠色大圓柱）內時，用原版下雨的貼圖與畫法（粒子 shader＋rain.png 的垂直雨絲面片），
     * 把顏色乘上深綠色（RGB 20,120,30）。只畫頭上沒有遮蔽的地方；離開範圍或區域結束（伺服器不再送區域）就立刻消失。
     */
    @SubscribeEvent
    public static void onAcidRain(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER || ZONES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        boolean in = false;
        for (Zone z : ZONES) {
            if (z.shape != 0 || z.rgb != 0x4C4 || z.r < 30f) continue;
            double dx = cam.x - z.c.x, dz = cam.z - z.c.z;
            if (dx * dx + dz * dz < z.r * z.r) { in = true; break; }
        }
        if (!in) return;
        com.mojang.blaze3d.systems.RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getParticleShader);
        com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, RAIN_TEX);
        com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        com.mojang.blaze3d.systems.RenderSystem.depthMask(false);
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        com.mojang.blaze3d.vertex.BufferBuilder bb = com.mojang.blaze3d.vertex.Tesselator.getInstance().getBuilder();
        bb.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.PARTICLE);
        float ft = ((tick % 20) + event.getPartialTick()) / 20f;
        int cx0 = (int) Math.floor(cam.x), cz0 = (int) Math.floor(cam.z);
        int count = 0;
        for (int ox = -9; ox <= 9; ox++) {
            for (int oz = -9; oz <= 9; oz++) {
                double d2 = ox * ox + oz * oz;
                if (d2 > 81) continue;
                int x = cx0 + ox, zz = cz0 + oz;
                int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, zz);
                double yMin = Math.max(top, cam.y - 8), yMax = cam.y + 10;
                if (yMax - yMin < 1.0) continue; // 頭上有屋頂：這一格沒有雨
                double px = x + 0.5 - cam.x, pz = zz + 0.5 - cam.z;
                double len = Math.max(0.001, Math.hypot(px, pz));
                double ax = -pz / len * 0.5, az = px / len * 0.5;
                float alpha = (float) ((1.0 - d2 / 81.0) * 0.6 + 0.2);
                int light = net.minecraft.client.renderer.LevelRenderer.getLightColor(level, new net.minecraft.core.BlockPos(x, (int) yMax, zz));
                float v0 = (float) yMin * 0.25f + ft, v1 = (float) yMax * 0.25f + ft;
                float r = 20 / 255f, g = 120 / 255f, b = 30 / 255f;
                bb.vertex(px - ax, yMin - cam.y, pz - az).uv(0f, v1).color(r, g, b, alpha).uv2(light).endVertex();
                bb.vertex(px + ax, yMin - cam.y, pz + az).uv(1f, v1).color(r, g, b, alpha).uv2(light).endVertex();
                bb.vertex(px + ax, yMax - cam.y, pz + az).uv(1f, v0).color(r, g, b, alpha).uv2(light).endVertex();
                bb.vertex(px - ax, yMax - cam.y, pz - az).uv(0f, v0).color(r, g, b, alpha).uv2(light).endVertex();
                count++;
            }
        }
        if (count > 0) com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(bb.end());
        else bb.end().release();
        mc.gameRenderer.lightTexture().turnOffLightLayer();
        com.mojang.blaze3d.systems.RenderSystem.depthMask(true);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    /** 鏡頭有沒有在這個區域裡面（圓柱／球）。 */
    private static boolean insideZone(Zone z, Vec3 cam) {
        double dx = cam.x - z.c.x, dz = cam.z - z.c.z;
        return switch (z.shape) {
            case 0, 5 -> dx * dx + dz * dz < z.r * z.r && cam.y >= z.c.y && cam.y <= z.c.y + z.h;
            case 1, 6 -> dx * dx + (cam.y - z.c.y) * (cam.y - z.c.y) + dz * dz < z.r * z.r;
            default -> false;
        };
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

    /** 正長方體光束（絆線雷射）：從 a 到 b、截面為邊長 2w 的正方形，四個側面加兩端端蓋，面朝外。 */
    private static void box(VertexConsumer vc, Matrix4f m, Vec3 a, Vec3 b, float w, float r, float g, float bl) {
        Vec3 d = b.subtract(a);
        if (d.lengthSqr() < 1e-6) return;
        d = d.normalize();
        Vec3 u = d.cross(new Vec3(0, 1, 0));
        u = u.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : u.normalize();
        Vec3 up = u.cross(d).normalize().scale(w);
        u = u.scale(w);
        Vec3[] c = { u.scale(-1).subtract(up), u.subtract(up), u.add(up), up.subtract(u) };
        for (int i = 0; i < 4; i++) {
            Vec3 p = c[i], q = c[(i + 1) % 4];
            float shade = i == 2 ? 1.0f : i == 0 ? 0.55f : 0.75f; // 上面亮、下面暗，看得出立體
            quad(vc, m, a.add(p), b.add(p), b.add(q), a.add(q), r * shade, g * shade, bl * shade);
        }
        quad(vc, m, a.add(c[0]), a.add(c[1]), a.add(c[2]), a.add(c[3]), r, g, bl);
        quad(vc, m, b.add(c[3]), b.add(c[2]), b.add(c[1]), b.add(c[0]), r, g, bl);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float r, float g, float b) {
        for (Vec3 p : new Vec3[] { p0, p1, p2, p3 }) v(vc, m, p.x, p.y, p.z, r, g, b, 0.8f);
    }

    /** 細長雙面緞帶（鉤索繩、毛線）。 */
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
