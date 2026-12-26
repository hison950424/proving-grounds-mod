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
 *   靜止姿勢＝原版第一人稱手臂（placement 0.64, -0.6, -0.72），傳入該點且不加旋轉時畫面與原版一樣。
 */
public final class ShoulderArm {
    /** 肩點（右手；左手 x 取負）。起始估計，實測再調。 */
    public static final float SHOULDER_X = 0.6f, SHOULDER_Y = -0.5f, SHOULDER_Z = 0.0f;
    private static final float REST_X = 0.64f, REST_Y = -0.6f, REST_Z = -0.72f;

    private ShoulderArm() {}

    private static Quaternionf rotation(boolean right, float x, float y, float z, float rotX, float roll) {
        float f = right ? 1f : -1f;
        Vector3f v0 = new Vector3f(f * REST_X - f * SHOULDER_X, REST_Y - SHOULDER_Y, REST_Z - SHOULDER_Z).normalize();
        Vector3f d = new Vector3f(x - f * SHOULDER_X, y - SHOULDER_Y, z - SHOULDER_Z);
        if (d.lengthSquared() < 1e-6f) d.set(v0); else d.normalize();
        Quaternionf q = new Quaternionf().rotationTo(v0, d);
        return new Quaternionf().rotateZ((float) Math.toRadians(roll)).rotateX((float) Math.toRadians(rotX)).mul(q);
    }

    /** 手（掌心位置）實際到達的點：肩點＋固定臂長朝目標方向。 */
    public static Vector3f reach(boolean right, float x, float y, float z, float rotX, float roll) {
        float f = right ? 1f : -1f;
        Vector3f v0 = new Vector3f(f * REST_X - f * SHOULDER_X, REST_Y - SHOULDER_Y, REST_Z - SHOULDER_Z);
        Vector3f p = rotation(right, x, y, z, rotX, roll).transform(v0);
        return p.add(f * SHOULDER_X, SHOULDER_Y, SHOULDER_Z);
    }

    /** 畫一隻手臂：移到肩點 → 只旋轉 → 沿手臂接出整隻手，內部照原版 renderPlayerArm 的變換。 */
    public static void draw(PoseStack ps, MultiBufferSource buf, int light, LocalPlayer p, boolean right,
                            float x, float y, float z, float rotX, float roll) {
        float f = right ? 1f : -1f;
        ps.pushPose();
        ps.translate(f * SHOULDER_X, SHOULDER_Y, SHOULDER_Z);
        ps.mulPose(rotation(right, x, y, z, rotX, roll));
        ps.translate(f * (REST_X - SHOULDER_X), REST_Y - SHOULDER_Y, REST_Z - SHOULDER_Z);
        ps.mulPose(Axis.YP.rotationDegrees(f * 45f));
        ps.translate(f * -1.0f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135f));
        ps.translate(f * 5.6f, 0f, 0f);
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
