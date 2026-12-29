package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.block.ZiplineAnchorBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * 檔案: ZiplineRenderer.java（第 26 批，只在客戶端）
 * 目的: 畫滑索的纜線：兩端馬達座之間一條拉直的細帶（永遠朝向鏡頭的窄帶，一條帶子兩面都看得到）。
 *   只由座標較小（asLong 較小）的那端畫，避免一條線畫兩次；另一端沒載入時不畫。
 */
public final class ZiplineRenderer implements BlockEntityRenderer<ZiplineAnchorBlockEntity> {

    private static final double MAX_DIST = 192.0;
    private static final float HALF_WIDTH = 0.035f;
    private static final int SAMPLES = 8;

    public ZiplineRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public boolean shouldRenderOffScreen(ZiplineAnchorBlockEntity be) { return true; }

    @Override
    public int getViewDistance() { return (int) MAX_DIST; }

    @Override
    public void render(ZiplineAnchorBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockPos partner = be.partner();
        if (partner == null) return;
        BlockPos me = be.getBlockPos();
        if (me.asLong() >= partner.asLong()) return; // 只由較小的那端畫
        if (be.getLevel() == null || !be.getLevel().isLoaded(partner)) return;
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 a = Vec3.atCenterOf(me), b = Vec3.atCenterOf(partner);
        if (cam.distanceToSqr(a.add(b).scale(0.5)) > (MAX_DIST + a.distanceTo(b) * 0.5) * (MAX_DIST + a.distanceTo(b) * 0.5)) return;

        Vec3 d = b.subtract(a);
        Vec3 dir = d.normalize();
        Matrix4f m = pose.last().pose();
        VertexConsumer vc = buffers.getBuffer(RenderType.leash());
        int fullBright = 0xF000F0;
        float[] first = null;
        float[] last = null;
        for (int i = 0; i <= SAMPLES; i++) {
            double t = i / (double) SAMPLES;
            Vec3 p = a.add(d.scale(t));
            Vec3 toCam = cam.subtract(p);
            Vec3 side = dir.cross(toCam);
            if (side.lengthSqr() < 1.0e-6) side = dir.cross(new Vec3(0, 1, 0));
            side = side.normalize().scale(HALF_WIDTH);
            float[] v1 = { (float) (p.x - a.x + 0.5 - side.x), (float) (p.y - a.y + 0.5 - side.y), (float) (p.z - a.z + 0.5 - side.z) };
            float[] v2 = { (float) (p.x - a.x + 0.5 + side.x), (float) (p.y - a.y + 0.5 + side.y), (float) (p.z - a.z + 0.5 + side.z) };
            if (first == null) {
                first = v1;
                put(vc, m, v1, fullBright); // 起點重複一次（與前一條帶之間成退化三角形）
            }
            put(vc, m, v1, fullBright);
            put(vc, m, v2, fullBright);
            last = v2;
        }
        if (last != null) put(vc, m, last, fullBright); // 終點重複一次
    }

    private static void put(VertexConsumer vc, Matrix4f m, float[] v, int light) {
        // 深灰帶一點藍的鋼纜
        vc.vertex(m, v[0], v[1], v[2]).color(70, 78, 92, 255).uv2(light).endVertex();
    }
}
