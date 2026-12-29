package com.provinggrounds.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientCommandState;
import com.provinggrounds.modes.arena.CommandControl;
import com.provinggrounds.network.CommandStatePacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 檔案: ClientCommandRender.java
 * 目的: 自己指揮的 AI 的外框與頭上編號（只在客戶端、只有自己看得到；穿牆可見）。
 *   細外框＝用面向鏡頭的細線畫 AI 的碰撞箱邊緣（站多遠看起來都一樣細）；頭上是指揮編號；
 *   有位置的指令（守、進攻、撤退、投擲）在目標位置畫一個地面小方框與指令名稱。
 *   資料來自伺服器 {@link com.provinggrounds.network.CommandStatePacket}（只會包含自己指揮的 AI，別人看不到）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientCommandRender {

    private static final int COLOR = 0x40E0FF;
    /** 線寬（弧度，約 1～2 個螢幕像素）。 */
    private static final double LINE_PX = 0.0022;

    private ClientCommandRender() {}

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || !ClientCommandState.active()) return;
        List<CommandStatePacket.Ai> ais = ClientCommandState.ais();
        if (ais.isEmpty()) return;
        Camera cam = event.getCamera();
        Vec3 c = cam.getPosition();
        float pt = event.getPartialTick();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-c.x, -c.y, -c.z);
        Matrix4f m = ps.last().pose();

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest(); // 穿牆可見
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Set<String> markers = new HashSet<>();
        for (CommandStatePacket.Ai a : ais) {
            Player e = mc.level.getPlayerByUUID(a.id());
            if (e != null && e.isAlive() && !e.isSpectator()) {
                double dx = Mth.lerp(pt, e.xo, e.getX()) - e.getX(), dy = Mth.lerp(pt, e.yo, e.getY()) - e.getY(), dz = Mth.lerp(pt, e.zo, e.getZ()) - e.getZ();
                box(b, m, c, e.getBoundingBox().move(dx, dy, dz).inflate(0.04));
            }
            if (a.hasPoint() && markers.add(a.order() + ":" + a.x() + ":" + a.z())) {
                square(b, m, c, a.x(), a.y() + 0.05, a.z(), 0.7);
            }
        }
        BufferUploader.drawWithShader(b.end());
        RenderSystem.enableDepthTest();

        // 頭上編號與指令名稱（看板文字，穿牆可見）
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        Font font = mc.font;
        markers.clear();
        for (CommandStatePacket.Ai a : ais) {
            Player e = mc.level.getPlayerByUUID(a.id());
            if (e != null && e.isAlive() && !e.isSpectator()) {
                Vec3 head = new Vec3(Mth.lerp(pt, e.xo, e.getX()), Mth.lerp(pt, e.yo, e.getY()) + e.getBbHeight() + 0.55, Mth.lerp(pt, e.zo, e.getZ()));
                label(ps, buf, font, cam, head, "#" + a.number(), 0xFF000000 | COLOR, 0.03);
            }
            CommandControl.Type t = a.order() < 0 ? null : CommandControl.Type.byId(a.order());
            if (t != null && a.hasPoint() && markers.add(a.order() + ":" + a.x() + ":" + a.z())) {
                double dist = c.distanceTo(new Vec3(a.x(), a.y(), a.z()));
                label(ps, buf, font, cam, new Vec3(a.x(), a.y() + 1.3, a.z()), t.label + " " + Math.round(dist) + "m", 0xFF000000 | COLOR, 0.025);
            }
        }
        buf.endBatch();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        ps.popPose();
    }

    private static void label(PoseStack ps, MultiBufferSource.BufferSource buf, Font font, Camera cam, Vec3 at, String text, int color, double base) {
        double dist = cam.getPosition().distanceTo(at);
        ps.pushPose();
        ps.translate(at.x, at.y, at.z);
        ps.mulPose(cam.rotation());
        float sc = (float) (base * Math.max(1, dist / 12));
        ps.scale(-sc, -sc, sc);
        font.drawInBatch(text, -font.width(text) / 2f, 0, color, false, ps.last().pose(), buf, Font.DisplayMode.SEE_THROUGH, 0x50000000, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    /** 12 條邊。 */
    private static void box(BufferBuilder b, Matrix4f m, Vec3 cam, AABB a) {
        double[] xs = { a.minX, a.maxX }, ys = { a.minY, a.maxY }, zs = { a.minZ, a.maxZ };
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                ribbon(b, m, cam, xs[0], ys[i], zs[j], xs[1], ys[i], zs[j]); // 沿 X
                ribbon(b, m, cam, xs[i], ys[0], zs[j], xs[i], ys[1], zs[j]); // 沿 Y
                ribbon(b, m, cam, xs[i], ys[j], zs[0], xs[i], ys[j], zs[1]); // 沿 Z
            }
        }
    }

    private static void square(BufferBuilder b, Matrix4f m, Vec3 cam, double cx, double y, double cz, double r) {
        ribbon(b, m, cam, cx - r, y, cz - r, cx + r, y, cz - r);
        ribbon(b, m, cam, cx + r, y, cz - r, cx + r, y, cz + r);
        ribbon(b, m, cam, cx + r, y, cz + r, cx - r, y, cz + r);
        ribbon(b, m, cam, cx - r, y, cz + r, cx - r, y, cz - r);
    }

    /** 一段面向鏡頭的細線：寬度＝這段到鏡頭的距離 × LINE_PX，螢幕上的粗細固定。 */
    private static void ribbon(BufferBuilder b, Matrix4f m, Vec3 cam, double x0, double y0, double z0, double x1, double y1, double z1) {
        double mx = (x0 + x1) / 2 - cam.x, my = (y0 + y1) / 2 - cam.y, mz = (z0 + z1) / 2 - cam.z;
        double dist = Math.sqrt(mx * mx + my * my + mz * mz);
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        double sx = dy * mz - dz * my, sy = dz * mx - dx * mz, sz = dx * my - dy * mx; // 線方向 × 視線
        double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (len < 1e-6 || dist < 1e-3) return;
        double half = dist * LINE_PX / 2 / len;
        sx *= half; sy *= half; sz *= half;
        int r = COLOR >> 16 & 255, g = COLOR >> 8 & 255, bl = COLOR & 255, al = 230;
        b.vertex(m, (float) (x0 - sx), (float) (y0 - sy), (float) (z0 - sz)).color(r, g, bl, al).endVertex();
        b.vertex(m, (float) (x1 - sx), (float) (y1 - sy), (float) (z1 - sz)).color(r, g, bl, al).endVertex();
        b.vertex(m, (float) (x1 + sx), (float) (y1 + sy), (float) (z1 + sz)).color(r, g, bl, al).endVertex();
        b.vertex(m, (float) (x0 + sx), (float) (y0 + sy), (float) (z0 + sz)).color(r, g, bl, al).endVertex();
    }
}
