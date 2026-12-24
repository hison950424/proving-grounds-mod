package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 檔案: ClientFireWall.java
 * 目的: 計畫書 H 二-9：火牆的客戶端渲染（取代伺服器粒子）。類世界邊界的連續垂直牆面：100% 不透明（Alpha=1.0）、雙面、
 *   以熔岩貼圖打底＋火焰貼圖斜向輪流流動。伺服器每 tick 用 SpecialFxPacket.WALL 傳一個新牆點（a = 牆編號、b = 剩餘 tick）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientFireWall {

    private static final class CWall {
        final List<Vec3> points = new ArrayList<>();
        long expire;
    }

    private static final Map<Integer, CWall> WALLS = new HashMap<>();
    private static long clientTick;
    private static final ResourceLocation LAVA = new ResourceLocation("minecraft", "block/lava_still");
    private static final ResourceLocation FIRE0 = new ResourceLocation("minecraft", "block/fire_0");
    private static final ResourceLocation FIRE1 = new ResourceLocation("minecraft", "block/fire_1");
    private static final float HEIGHT = 4f;

    private ClientFireWall() {}

    public static void addPoint(int id, int remaining, double x, double y, double z) {
        CWall w = WALLS.computeIfAbsent(id, k -> new CWall());
        w.points.add(new Vec3(x, y, z));
        w.expire = clientTick + remaining;
    }

    public static void clear() { WALLS.clear(); }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (Minecraft.getInstance().level == null) { WALLS.clear(); return; }
        clientTick++;
        for (Iterator<CWall> it = WALLS.values().iterator(); it.hasNext(); ) {
            if (it.next().expire <= clientTick) it.remove();
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || WALLS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        var atlas = mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite lava = atlas.apply(LAVA), fire0 = atlas.apply(FIRE0), fire1 = atlas.apply(FIRE1);
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
        VertexConsumer vc = buffers.getBuffer(type);
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        int flow = (int) (clientTick / 3);
        for (CWall w : WALLS.values()) {
            List<Vec3> pts = w.points;
            for (int i = 0; i < pts.size() - 1; i += 3) {
                Vec3 a = pts.get(i), b = pts.get(Math.min(i + 3, pts.size() - 1));
                if (a == b) continue;
                for (int j = 0; j < (int) HEIGHT; j++) {
                    quad(vc, pose, a, b, j, lava, 0f);
                    TextureAtlasSprite f = ((i / 3 + j + flow) & 1) == 0 ? fire0 : fire1; // 斜向輪流流動
                    quad(vc, pose, a, b, j, f, 0.01f);
                }
            }
        }
        ps.popPose();
        buffers.endBatch(type);
    }

    /** AX-02：一格（1 格寬 × 1 格高 × 厚 0.24 格）的六面封閉 3D 長方體火牆方柱（四側面＋頂蓋＋底蓋）；off = 微小外推避免重疊閃爍。 */
    private static void quad(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, int row, TextureAtlasSprite s, float off) {
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        double dx = b.x - a.x, dz = b.z - a.z;
        double len = Math.hypot(dx, dz);
        float nx = len < 1e-6 ? 0f : (float) (-dz / len), nz = len < 1e-6 ? 1f : (float) (dx / len);
        float halfT = 0.12f + off;
        float ox = nx * halfT, oz = nz * halfT;
        float tx = len < 1e-6 ? 1f : (float) (dx / len), tz = len < 1e-6 ? 0f : (float) (dz / len);
        float x0 = (float) a.x, z0 = (float) a.z, x1 = (float) b.x, z1 = (float) b.z;
        float y0a = (float) a.y + row, y0b = (float) b.y + row;
        float y1a = y0a + 1f, y1b = y0b + 1f;
        float u0 = s.getU0(), u1 = s.getU1(), v0 = s.getV0(), v1 = s.getV1();
        for (int side = 0; side < 2; side++) {
            float sg = side == 0 ? 1f : -1f;
            float px = ox * sg, pz = oz * sg;
            v(vc, m, n, x0 + px, y0a, z0 + pz, u0, v1, nx * sg, 0f, nz * sg);
            v(vc, m, n, x1 + px, y0b, z1 + pz, u1, v1, nx * sg, 0f, nz * sg);
            v(vc, m, n, x1 + px, y1b, z1 + pz, u1, v0, nx * sg, 0f, nz * sg);
            v(vc, m, n, x0 + px, y1a, z0 + pz, u0, v0, nx * sg, 0f, nz * sg);
        }
        v(vc, m, n, x0 + ox, y1a, z0 + oz, u0, v0, 0f, 1f, 0f);
        v(vc, m, n, x1 + ox, y1b, z1 + oz, u1, v0, 0f, 1f, 0f);
        v(vc, m, n, x1 - ox, y1b, z1 - oz, u1, v1, 0f, 1f, 0f);
        v(vc, m, n, x0 - ox, y1a, z0 - oz, u0, v1, 0f, 1f, 0f);

        v(vc, m, n, x0 - ox, y0a, z0 - oz, u0, v1, 0f, -1f, 0f);
        v(vc, m, n, x1 - ox, y0b, z1 - oz, u1, v1, 0f, -1f, 0f);
        v(vc, m, n, x1 + ox, y0b, z1 + oz, u1, v0, 0f, -1f, 0f);
        v(vc, m, n, x0 + ox, y0a, z0 + oz, u0, v0, 0f, -1f, 0f);

        v(vc, m, n, x0 - ox, y0a, z0 - oz, u0, v1, -tx, 0f, -tz);
        v(vc, m, n, x0 + ox, y0a, z0 + oz, u1, v1, -tx, 0f, -tz);
        v(vc, m, n, x0 + ox, y1a, z0 + oz, u1, v0, -tx, 0f, -tz);
        v(vc, m, n, x0 - ox, y1a, z0 - oz, u0, v0, -tx, 0f, -tz);

        v(vc, m, n, x1 + ox, y0b, z1 + oz, u0, v1, tx, 0f, tz);
        v(vc, m, n, x1 - ox, y0b, z1 - oz, u1, v1, tx, 0f, tz);
        v(vc, m, n, x1 - ox, y1b, z1 - oz, u1, v0, tx, 0f, tz);
        v(vc, m, n, x1 + ox, y1b, z1 + oz, u0, v0, tx, 0f, tz);
    }

    private static void v(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float z, float u, float vv,
                          float nx, float ny, float nz) {
        vc.vertex(m, x, y, z).color(255, 255, 255, 255).uv(u, vv).overlayCoords(OverlayTexture.NO_OVERLAY)
            .uv2(15728880).normal(n, nx, ny, nz).endVertex();
    }
}
