package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.ui.CuboidRenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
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
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientZones {

    private static final class Zone {
        int shape; float r, h; int rgb; Vec3 c; long born, expire; int total;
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
        zn.born = tick;
        zn.expire = tick + ticks;
        zn.total = Math.max(1, ticks);
        // 同一位置同形狀的舊區域直接取代（保留 born 讓煙霧與光場動畫不跳針）
        if (zn.shape != 3 && zn.shape != 4) {
            for (Zone o : ZONES) {
                if (o.shape == zn.shape && o.c.distanceToSqr(zn.c) < 0.25 && Math.abs(o.r - zn.r) < 0.01) {
                    zn.born = o.born;
                    break;
                }
            }
            ZONES.removeIf(o -> o.shape == zn.shape && o.c.distanceToSqr(zn.c) < 0.25 && Math.abs(o.r - zn.r) < 0.01);
        }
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
    public static void onTick(ClientTickEvent.Post event) {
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

    private static final Identifier RAIN_TEX = Identifier.withDefaultNamespace("textures/environment/rain.png");
    private static final Identifier TACTICAL_SMOKE_TEX =
        Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "textures/particle/tactical_smoke.png");

    private record SmokePuff(double x, double y, double z, float halfSize, float shade, float alpha, double distSq) {}

    private static float hash01(long seed) {
        long x = seed * 0x9E3779B97F4A7C15L;
        x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
        x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
        return ((x >>> 40) & 0xFFFFFF) / (float) 0x1000000;
    }

    @SubscribeEvent
    public static void onRender(SubmitCustomGeometryEvent event) {
        if (ZONES.isEmpty() && LINES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getLevelRenderState().cameraRenderState.pos;
        boolean first = mc.options.getCameraType().isFirstPerson() && mc.player != null;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        List<Zone> smokeZones = null;
        boolean hasLightning = !LINES.isEmpty();
        for (Zone z : ZONES) {
            if (z.shape == 5 && z.rgb == 0xBBB) {
                if (smokeZones == null) smokeZones = new ArrayList<>();
                smokeZones.add(z);
            } else {
                hasLightning = true;
            }
        }

        if (hasLightning) {
            ps.pushPose();
            ps.translate(-cam.x, -cam.y, -cam.z);
            event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.lightning(), (pose, vc) -> {
                Matrix4f m = pose.pose();
                for (Zone z : ZONES) {
                    if (z.shape == 5 && z.rgb == 0xBBB) continue; // 煙幕彈改採立體體積雲霧面片，不畫扁平光柱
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
                    CuboidRenderUtil.addCuboidBeam(vc, m, l.a, l.b, CuboidRenderUtil.STANDARD_BEAM_HALF_WIDTH, cr, cg, cb, 0.88f);
                }
            });
            ps.popPose();
        }

        // v0.52.14：自繪棉花團狀立體戰術煙幕（2.4m~3.2m 雲團、半徑>=4.8m × 高>=3.5m 飽和覆蓋、近乎無向上飄散）
        var level = mc.level;
        if (level != null && smokeZones != null) {
            renderVolumetricSmoke(event, ps, level, cam, partial, smokeZones);
        }

        // 硫酸雨（特殊道具修復計畫 04）：人在酸雨範圍內且頭上無遮蔽時繪製深綠雨絲面片
        if (level == null) return;
        boolean in = false;
        for (Zone z : ZONES) {
            if (z.shape != 0 || z.rgb != 0x4C4 || z.r < 30f) continue;
            double dx = cam.x - z.c.x, dz = cam.z - z.c.z;
            if (dx * dx + dz * dz < z.r * z.r) { in = true; break; }
        }
        if (!in) return;
        float ft = ((tick % 20) + partial) / 20f;
        int cx0 = (int) Math.floor(cam.x), cz0 = (int) Math.floor(cam.z);
        event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.entityTranslucent(RAIN_TEX), (pose, vc) -> {
            float r = 20 / 255f, g = 120 / 255f, b = 30 / 255f;
            for (int ox = -9; ox <= 9; ox++) {
                for (int oz = -9; oz <= 9; oz++) {
                    double d2 = ox * ox + oz * oz;
                    if (d2 > 81) continue;
                    int x = cx0 + ox, zz = cz0 + oz;
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, zz);
                    double yMin = Math.max(top, cam.y - 8), yMax = cam.y + 10;
                    if (yMax - yMin < 1.0) continue; // 頭上有屋頂：這一格沒有雨
                    double px = x + 0.5 - cam.x, pz = zz + 0.5 - cam.z;
                    double len = Math.max(0.001, Math.hypot(px, pz));
                    double ax = -pz / len * 0.5, az = px / len * 0.5;
                    float alpha = (float) ((1.0 - d2 / 81.0) * 0.6 + 0.2);
                    int light = LightCoordsUtil.getLightCoords(level, new BlockPos(x, (int) yMax, zz));
                    float v0 = (float) yMin * 0.25f + ft, v1 = (float) yMax * 0.25f + ft;
                    rainVertex(vc, pose, (float) (px - ax), (float) (yMin - cam.y), (float) (pz - az), r, g, b, alpha, 0f, v1, light);
                    rainVertex(vc, pose, (float) (px + ax), (float) (yMin - cam.y), (float) (pz + az), r, g, b, alpha, 1f, v1, light);
                    rainVertex(vc, pose, (float) (px + ax), (float) (yMax - cam.y), (float) (pz + az), r, g, b, alpha, 1f, v0, light);
                    rainVertex(vc, pose, (float) (px - ax), (float) (yMax - cam.y), (float) (pz - az), r, g, b, alpha, 0f, v0, light);
                }
            }
        });
    }

    private static void rainVertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z,
                                   float r, float g, float b, float a, float u, float v, int light) {
        vc.addVertex(pose, x, y, z).setColor(r, g, b, a).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0f, 1f, 0f);
    }

    private static void renderVolumetricSmoke(SubmitCustomGeometryEvent event, PoseStack ps,
                                              net.minecraft.client.multiplayer.ClientLevel level,
                                              Vec3 cam, float partial, List<Zone> smokeZones) {
        List<SmokePuff> puffs = new ArrayList<>(smokeZones.size() * 64);
        int avgLight = 0xF000F0;
        for (Zone z : smokeZones) {
            float r = Math.max(4.8f, z.r);
            float h = Math.max(3.5f, z.h);
            float ageSec = ((tick - z.born) + partial) / 20f;
            float fadeIn = Math.min(1f, Math.max(0.15f, ageSec / 0.45f));
            float remain = (z.expire - tick - partial) / (float) Math.max(1, z.total);
            float fadeOut = Math.min(1f, Math.max(0.25f, remain * 2.2f));
            float zoneAlpha = 0.93f * fadeIn * fadeOut;
            avgLight = LightCoordsUtil.getLightCoords(level, BlockPos.containing(z.c.x, z.c.y + 1.2, z.c.z));

            long baseSeed = Double.doubleToLongBits(Math.round(z.c.x * 4.0) * 131.0 + Math.round(z.c.z * 4.0) * 977.0);
            final int count = 64;
            for (int i = 0; i < count; i++) {
                long s = baseSeed + i * 37L;
                float u0 = hash01(s + 1);
                float u1 = hash01(s + 2);
                float u2 = hash01(s + 3);
                float u3 = hash01(s + 4);
                // 26 顆集中核心遮斷視線 + 38 顆填滿外圈半徑 4.8m
                double radial = i < 26
                    ? (0.08 + 0.50 * Math.sqrt(u0)) * r
                    : (0.48 + 0.46 * Math.sqrt(u0)) * r;
                double ang = u1 * Math.PI * 2.0 + ageSec * (0.10 + 0.06 * u3) * ((i & 1) == 0 ? 1.0 : -1.0);
                // 近乎不向上飄散（純貼地壓低 + 微幅水平呼吸）
                double wx = z.c.x + Math.cos(ang) * radial;
                double wz = z.c.z + Math.sin(ang) * radial;
                double wy = z.c.y + 0.55 + u2 * (h - 0.90) + Math.sin(ageSec * 0.9 + i) * 0.05;
                float diameter = 2.4f + 0.8f * u3; // 2.4m ~ 3.2m
                float half = diameter * 0.5f;
                float shade = 0.85f + 0.12f * u2;
                double dx = wx - cam.x, dy = wy - cam.y, dz = wz - cam.z;
                puffs.add(new SmokePuff(dx, dy, dz, half, shade, zoneAlpha, dx * dx + dy * dy + dz * dz));
            }
        }
        if (puffs.isEmpty()) return;
        puffs.sort((a, b) -> Double.compare(b.distSq(), a.distSq())); // 由遠到近排序避免透明裁切
        final int light = avgLight;
        event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.entityTranslucent(TACTICAL_SMOKE_TEX), (pose, vc) -> {
            for (SmokePuff p : puffs) {
                double dist = Math.sqrt(p.distSq());
                if (dist < 0.05) continue;
                double fx = p.x() / dist, fy = p.y() / dist, fz = p.z() / dist;
                // 與視線垂直且正面朝向鏡頭 (-f) 的 CCW Billboard 右軸 (r) 與上軸 (u = r × f)
                double rx = -fz, rz = fx;
                double rLen = Math.hypot(rx, rz);
                if (rLen < 1e-4) {
                    rx = 1.0; rz = 0.0; rLen = 1.0;
                }
                rx /= rLen; rz /= rLen;
                double ux = -rz * fy;
                double uy = rz * fx - rx * fz;
                double uz = rx * fy;
                float hs = p.halfSize();
                float cr = p.shade(), cg = p.shade(), cb = Math.min(1f, p.shade() + 0.02f);
                float alpha = dist < 1.1 ? p.alpha() * 0.85f : p.alpha();

                float x0 = (float) (p.x() - rx * hs - ux * hs);
                float y0 = (float) (p.y() - uy * hs);
                float z0 = (float) (p.z() - rz * hs - uz * hs);
                float x1 = (float) (p.x() + rx * hs - ux * hs);
                float y1 = (float) (p.y() - uy * hs);
                float z1 = (float) (p.z() + rz * hs - uz * hs);
                float x2 = (float) (p.x() + rx * hs + ux * hs);
                float y2 = (float) (p.y() + uy * hs);
                float z2 = (float) (p.z() + rz * hs + uz * hs);
                float x3 = (float) (p.x() - rx * hs + ux * hs);
                float y3 = (float) (p.y() + uy * hs);
                float z3 = (float) (p.z() - rz * hs + uz * hs);

                rainVertex(vc, pose, x0, y0, z0, cr, cg, cb, alpha, 0f, 1f, light);
                rainVertex(vc, pose, x1, y1, z1, cr, cg, cb, alpha, 1f, 1f, light);
                rainVertex(vc, pose, x2, y2, z2, cr, cg, cb, alpha, 1f, 0f, light);
                rainVertex(vc, pose, x3, y3, z3, cr, cg, cb, alpha, 0f, 0f, light);
            }
        });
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
        vc.addVertex(m, (float) x, (float) y, (float) z).setColor(r, g, b, a);
    }

    /** AX-02：直立 3D 實厚長方體多邊形光柱（外側面＋內側面＋頂底封蓋）。 */
    private static void prism(VertexConsumer vc, Matrix4f m, Zone z, float r, float g, float b, float am, boolean caps) {
        int n = 12;
        float botA = Math.min(1f, 0.35f * am);
        float topA = Math.min(1f, caps ? 0.35f * am : 0.14f * am);
        double halfThick = caps ? Math.max(0.06, z.r * 0.22) : 0.06;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double x0 = z.c.x + Math.cos(a0) * z.r, z0 = z.c.z + Math.sin(a0) * z.r;
            double x1 = z.c.x + Math.cos(a1) * z.r, z1 = z.c.z + Math.sin(a1) * z.r;
            CuboidRenderUtil.addCuboidWallSegment(vc, m, x0, z0, x1, z1, z.c.y, z.c.y + z.h, halfThick, r, g, b, botA, topA, false);
            if (caps) { // 封閉實體頂蓋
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
    /** AX-02：地面圓盤轉為 3D 厚實底盤＋外圈長方體環牆。 */
    private static void disc(VertexConsumer vc, Matrix4f m, Zone z, float r, float g, float b) {
        int n = 24;
        double y = z.c.y + 0.04;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double x0 = z.c.x + Math.cos(a0) * z.r, z0 = z.c.z + Math.sin(a0) * z.r;
            double x1 = z.c.x + Math.cos(a1) * z.r, z1 = z.c.z + Math.sin(a1) * z.r;
            v(vc, m, z.c.x, y, z.c.z, r, g, b, 0.28f);
            v(vc, m, z.c.x, y, z.c.z, r, g, b, 0.28f);
            v(vc, m, x1, y, z1, r, g, b, 0.28f);
            v(vc, m, x0, y, z0, r, g, b, 0.28f);
            CuboidRenderUtil.addCuboidWallSegment(vc, m, x0, z0, x1, z1, y, y + 0.45, 0.06, r, g, b, 0.55f, 0.14f, false);
        }
    }

    /** AX-02：擴散衝擊波環全面改為六面封閉 3D 長方體環段（半寬 0.12、高 0.48），俯視側視皆清楚。 */
    private static void ringShape(VertexConsumer vc, Matrix4f m, Zone z, float rad, float r, float g, float b, float life) {
        int n = 28;
        double y = z.c.y + 0.08;
        float al = Math.min(1f, 0.9f * life + 0.05f);
        double outer = Math.max(0.15, rad);
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double x0 = z.c.x + Math.cos(a0) * outer, z0 = z.c.z + Math.sin(a0) * outer;
            double x1 = z.c.x + Math.cos(a1) * outer, z1 = z.c.z + Math.sin(a1) * outer;
            CuboidRenderUtil.addCuboidWallSegment(vc, m, x0, z0, x1, z1, y, y + 0.48, 0.12, r, g, b, al, al * 0.15f, false);
        }
    }
}
