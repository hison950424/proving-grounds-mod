package com.provinggrounds.ui;

import com.provinggrounds.core.SlimBody;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;

/**
 * 檔案: ClientSlimBody.java
 * 目的: 第三人稱人物模型縮細（只在客戶端）。模型是所有人共用的，而且第一人稱手臂也用同一個模型，
 *   所以只在「正在畫第三人稱人物」的期間生效：畫之前 begin、setupAnim 結尾 apply、畫完 end 全部還原。
 */
public final class ClientSlimBody {

    /** 正在畫第三人稱人物的模型（null＝沒有；第一人稱手臂不會走到這裡）。 */
    private static PlayerModel<?> active;

    private ClientSlimBody() {}

    public static void begin(PlayerModel<?> m) { active = m; }

    /** PlayerModel.setupAnim 結尾：姿勢都算好了，把粗細與肩膀、腿根套上去，再讓外層皮膚跟著。 */
    public static void apply(PlayerModel<?> m) {
        if (m != active) return;
        m.leftArm.yRot = SlimBody.gunLeftYaw(m.leftArm.yRot, m.head.yRot);
        m.rightArm.x *= SlimBody.WIDTH;
        m.rightArm.z *= SlimBody.WIDTH;
        m.leftArm.x *= SlimBody.WIDTH;
        m.leftArm.z *= SlimBody.WIDTH;
        m.rightLeg.x = -SlimBody.LEG_X * SlimBody.WIDTH;
        m.leftLeg.x = SlimBody.LEG_X * SlimBody.WIDTH;
        widths(m, SlimBody.WIDTH);
        copyOuter(m);
    }

    /** 畫完：粗細與腿根還原（手臂位置原版每次 setupAnim 都會重設）。 */
    public static void end(PlayerModel<?> m) {
        active = null;
        m.rightLeg.x = -SlimBody.LEG_X;
        m.leftLeg.x = SlimBody.LEG_X;
        m.rightArm.x = -5f;
        m.leftArm.x = 5f;
        widths(m, 1f);
        copyOuter(m);
    }

    /** 披風：跟著變窄並貼回變薄的背（這時披風已經轉了 180 度，+z 是往身體）。 */
    public static void cloak(PlayerModel<?> m, com.mojang.blaze3d.vertex.PoseStack ps) {
        if (m != active) return;
        ps.translate(0f, 0f, 2f * (1f - SlimBody.WIDTH) / 16f);
        ps.scale(SlimBody.WIDTH, 1f, 1f);
    }

    /**
     * 手上的東西不跟著手臂壓扁：translateToHand 會把手臂的縮放一起套進去，這裡乘回來。
     * 原版接著會往手掌中心移 1 像素，手臂變細後手掌中心只剩 0.65 像素，先補上差距。
     */
    public static void unsquashHand(PlayerModel<?> m, net.minecraft.world.entity.HumanoidArm side, com.mojang.blaze3d.vertex.PoseStack ps) {
        boolean right = side == net.minecraft.world.entity.HumanoidArm.RIGHT;
        ModelPart arm = right ? m.rightArm : m.leftArm;
        if (m != active || arm.xScale == 1f) return;
        ps.scale(1f / arm.xScale, 1f / arm.yScale, 1f / arm.zScale);
        ps.translate((right ? 1f : -1f) * (1f - SlimBody.WIDTH) / 16f, 0f, 0f);
    }

    private static void widths(PlayerModel<?> m, float w) {
        for (ModelPart p : new ModelPart[] { m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg }) {
            p.xScale = w;
            p.zScale = w;
        }
    }

    private static void copyOuter(PlayerModel<?> m) {
        m.jacket.copyFrom(m.body);
        m.rightSleeve.copyFrom(m.rightArm);
        m.leftSleeve.copyFrom(m.leftArm);
        m.rightPants.copyFrom(m.rightLeg);
        m.leftPants.copyFrom(m.leftLeg);
    }
}
