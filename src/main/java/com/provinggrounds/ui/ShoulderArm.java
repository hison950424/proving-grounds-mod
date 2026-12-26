package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 檔案: ShoulderArm.java（只在客戶端，計畫書 48）
 * 目的: 第一人稱手臂的共同畫法：手臂從固定的肩點出發，所有動作都是「繞肩點旋轉整隻手臂」，手臂長度不變（構不到就只是方向到不了）。
 *   肩點在畫面外（鏡頭平面上），所以任何一格都看不到手臂後端。以後新增的手部動畫都用 {@link #reach}／{@link #draw}。
 *   座標＝第一人稱手部空間（x 往右為正，y 往上，z 往前為負）；左手的 x 傳負值（鏡射）。
 *   手臂的肩端永遠釘在肩點；呼叫端傳的 (x,y,z) 沿用舊的「手臂放置點」關鍵位置，只用來決定手臂指向哪裡。
 */
public final class ShoulderArm {
    /** 肩點（右手；左手 x 取負）。起始估計，實測再調。 */
    public static final float SHOULDER_X = 0.6f, SHOULDER_Y = -0.5f, SHOULDER_Z = 0.0f;
    // 原版右臂幾何（算出來的）：肩端在放置點座標系的位置 GS、掌心端相對放置點 HAND、臂長 LEN；左手 x 鏡射。
    private static final float GS_X = -0.155f, GS_Y = -0.231f, GS_Z = 0.195f;
    private static final float HAND_X = 0.095f, HAND_Y = 0.121f, HAND_Z = -0.418f;
    private static final float LEN = 0.75f;

    private ShoulderArm() {}

    /** 手臂靜止時肩端指向掌心端的方向（單位向量，右手）。 */
    private static Vector3f rest(float f) {
        return new Vector3f(f * (HAND_X - GS_X), HAND_Y - GS_Y, HAND_Z - GS_Z).normalize();
    }

    /** 呼叫端的 (x,y,z)＝手臂放置點（沿用舊關鍵位置）；掌心的目標點＝放置點＋原版手掌偏移，只決定方向。 */
    private static Quaternionf rotation(boolean right, float x, float y, float z, float rotX, float roll) {
        float f = right ? 1f : -1f;
        Vector3f d = new Vector3f(x + f * HAND_X - f * SHOULDER_X, y + HAND_Y - SHOULDER_Y, z + HAND_Z - SHOULDER_Z);
        if (d.lengthSquared() < 1e-6f) d.set(rest(f)); else d.normalize();
        Quaternionf q = new Quaternionf().rotationTo(rest(f), d);
        return new Quaternionf().rotateZ((float) Math.toRadians(roll)).rotateX((float) Math.toRadians(rotX)).mul(q);
    }

    /** 掌心端實際到達的點：肩點＋固定臂長朝目標方向。 */
    public static Vector3f reach(boolean right, float x, float y, float z, float rotX, float roll) {
        float f = right ? 1f : -1f;
        Vector3f p = rotation(right, x, y, z, rotX, roll).transform(rest(f).mul(LEN));
        return p.add(f * SHOULDER_X, SHOULDER_Y, SHOULDER_Z);
    }

    /** 把「肩端固定在肩點、繞肩旋轉、照原版 renderPlayerArm 變換」疊到 ps 上；之後的座標就是手臂模型空間（單位＝方塊，y 朝手掌）。 */
    private static void applyArm(PoseStack ps, boolean right, float x, float y, float z, float rotX, float roll) {
        float f = right ? 1f : -1f;
        ps.translate(f * SHOULDER_X, SHOULDER_Y, SHOULDER_Z);
        ps.mulPose(rotation(right, x, y, z, rotX, roll));
        ps.translate(-f * GS_X, -GS_Y, -GS_Z); // 肩端（左手鏡射）移到原點
        ps.mulPose(Axis.YP.rotationDegrees(f * 45f));
        ps.translate(f * -1.0f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135f));
        ps.translate(f * 5.6f, 0f, 0f);
    }

    /** 手掌中心在手部空間的位置（手臂模型 y=10px 處，距手臂末端 2px；用同一串變換算，所以雷握在真正的手上）。 */
    public static Vector3f palm(boolean right, float x, float y, float z, float rotX, float roll) {
        PoseStack tmp = new PoseStack();
        applyArm(tmp, right, x, y, z, rotX, roll);
        float f = right ? 1f : -1f;
        return tmp.last().pose().transformPosition(new Vector3f(f * -6f / 16f, 10f / 16f, 0f), new Vector3f());
    }

    /** 畫一隻手臂：肩端固定在肩點、只旋轉、沿手臂接出整隻手。 */
    public static void draw(PoseStack ps, MultiBufferSource buf, int light, LocalPlayer p, boolean right,
                            float x, float y, float z, float rotX, float roll) {
        ps.pushPose();
        applyArm(ps, right, x, y, z, rotX, roll);
        PlayerRenderer r = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p);
        if (right) r.renderRightHand(ps, buf, light, p); else r.renderLeftHand(ps, buf, light, p);
        ps.popPose();
    }

    /** 反向套用原版 bobView 的變換（只影響之後畫的手，畫面晃動不動）。 */
    public static void cancelBob(PoseStack ps, LocalPlayer p, float pt) {
        float f = p.walkDist - p.walkDistO;
        float f1 = -(p.walkDist + f * pt), f2 = Mth.lerp(pt, p.oBob, p.bob);
        ps.mulPose(Axis.XP.rotationDegrees(-Math.abs(Mth.cos(f1 * (float) Math.PI - 0.2f) * f2) * 5f));
        ps.mulPose(Axis.ZP.rotationDegrees(-Mth.sin(f1 * (float) Math.PI) * f2 * 3f));
        ps.translate(-Mth.sin(f1 * (float) Math.PI) * f2 * 0.5f, Math.abs(Mth.cos(f1 * (float) Math.PI) * f2), 0f);
    }
}
