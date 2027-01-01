package com.provinggrounds.core;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: ThrowPhysics.java（雙端，純規則）
 * 目的: 投擲物共用的出手與飛行參數——自製手榴彈與所有「丟出類」特殊道具用同一套（使用者指示：初速、重力、反彈力度相同）。
 *   高拋：初速 2.0、出手點眼睛下 0.12 格、往上多 0.08；低拋：初速 1.54×0.65、出手點眼睛下 0.65 格、往上多 0.20。
 *   重力 0.07、空氣阻力 0.99、反彈：撞到的那一軸速度反向並剩 70%，其餘兩軸剩 85%。
 *   手榴彈（GrenadeItem／GrenadeEntity）、特殊道具（SpecialProjectile）、落點預覽（SpecialPreviewClient）、AI 彈道（AiGadgets）都讀這裡。
 */
public final class ThrowPhysics {
    /** 高拋出手初速（格／tick）。 */
    public static final float HIGH_SPEED = 2.0f;
    /** 低拋基準速度，實際低拋 = 基準 × {@link #LOW_FACTOR}。 */
    public static final float BASE_SPEED = 1.54f;
    /** 低拋速度比例。 */
    public static final float LOW_FACTOR = 0.65f;
    public static final double GRAVITY = 0.07, DRAG = 0.99;
    /** 撞到的那一軸反彈後保留的比例，其餘兩軸的保留比例。 */
    public static final double BOUNCE = 0.6, SIDE_KEEP = 0.75;

    private ThrowPhysics() {}

    public static float speed(boolean low) { return low ? BASE_SPEED * LOW_FACTOR : HIGH_SPEED; }

    /** 出手點（往上多少、往眼睛下多少依拋法而異）。 */
    public static Vec3 origin(double x, double eyeY, double z, boolean low) {
        return new Vec3(x, eyeY - (low ? 0.65 : 0.12), z);
    }

    /** 出手速度向量：視線方向 × 初速，再往上加一點。 */
    public static Vec3 velocity(Vec3 look, boolean low) {
        return look.scale(speed(low)).add(0.0, low ? 0.20 : 0.08, 0.0);
    }

    /** 撞到 face 這一面後的速度：垂直於該面的分量反向剩 BOUNCE，其餘分量剩 SIDE_KEEP。 */
    public static Vec3 bounce(Vec3 v, Direction face) {
        double x = v.x * SIDE_KEEP, y = v.y * SIDE_KEEP, z = v.z * SIDE_KEEP;
        switch (face.getAxis()) {
            case X -> x = -v.x * BOUNCE;
            case Y -> y = -v.y * BOUNCE;
            case Z -> z = -v.z * BOUNCE;
        }
        return new Vec3(x, y, z);
    }
}
