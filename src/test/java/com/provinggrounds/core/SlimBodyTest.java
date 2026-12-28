package com.provinggrounds.core;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ui.ClientSlimBody;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: SlimBodyTest.java  目的: 身體縮細：判定框尺寸、模型與判定一致、槍不被壓扁、第一人稱不受影響、體型倍率照比例。 */
class SlimBodyTest {

    private static final float PX = 0.9375f / 16f;

    private static Hitbox.PoseInput pose(boolean crouch, float swim, boolean gun) {
        return new Hitbox.PoseInput(crouch, false, swim, 0, 0, 0, 0, 0, true, gun, 0, gun, false, UseAnim.NONE, UseAnim.NONE,
            false, 0, 0, false, 0);
    }

    /** 全部部位（kind 0～4）在世界座標的外框。 */
    private static AABB bounds(List<Hitbox.PartBox> parts, int... kinds) {
        AABB out = null;
        for (Hitbox.PartBox p : parts) {
            boolean want = false;
            for (int k : kinds) want |= k == p.kind();
            if (!want) continue;
            for (float x : new float[] { p.minX(), p.maxX() }) for (float y : new float[] { p.minY(), p.maxY() }) for (float z : new float[] { p.minZ(), p.maxZ() }) {
                double[] w = Hitbox.partToWorld(0, 0, 0, p, x, y, z);
                AABB at = new AABB(w[0], w[1], w[2], w[0], w[1], w[2]);
                out = out == null ? at : out.minmax(at);
            }
        }
        return out;
    }

    @Test
    void standingBodyIsThinnerButNotShorter() {
        List<Hitbox.PartBox> parts = Hitbox.computeParts(0, pose(false, 0, false));
        AABB torso = bounds(parts, 2), all = bounds(parts, 0, 1, 2, 3, 4), legs = bounds(parts, 0, 1);
        assertEquals(8 * PX * SlimBody.WIDTH, torso.getXsize(), 1e-4);
        assertEquals(4 * PX * SlimBody.WIDTH, torso.getZsize(), 1e-4);
        assertEquals(12 * PX, torso.getYsize(), 1e-4);
        assertEquals(16 * PX * SlimBody.WIDTH, all.getXsize(), 1e-3, "手臂貼著身體，全寬也是 WIDTH 倍");
        assertEquals(7.8 * PX * SlimBody.WIDTH, legs.getXsize(), 1e-3);
        assertEquals(24 * PX, all.getYsize(), 2e-3, "高度不變");
    }

    @Test
    void armsStayAttachedToTheTorso() {
        List<Hitbox.PartBox> parts = Hitbox.computeParts(0, pose(false, 0, false));
        AABB torso = bounds(parts, 2), a = bounds(parts, 3), b = bounds(parts, 4);
        AABB left = a.minX < b.minX ? a : b, right = left == a ? b : a;
        assertEquals(torso.minX, left.maxX, 1e-4, "手臂與身體之間沒有縫");
        assertEquals(torso.maxX, right.minX, 1e-4);
    }

    @Test
    void scaleFollowsProportion() {
        AABB one = bounds(Hitbox.computeParts(30, pose(true, 0, true), 1f), 0, 1, 2, 3, 4, 5);
        for (float f : new float[] { 30f, 1 / 30f }) {
            AABB s = bounds(Hitbox.computeParts(30, pose(true, 0, true), f), 0, 1, 2, 3, 4, 5);
            assertEquals(one.getXsize() * f, s.getXsize(), 1e-3 * Math.max(1, f));
            assertEquals(one.maxY * f, s.maxY, 1e-3 * Math.max(1, f));
            assertEquals(one.minY * f, s.minY, 1e-3 * Math.max(1, f));
        }
    }

    @Test
    void narrowKeepsHeightAndCenter() {
        AABB b = SlimBody.narrow(new AABB(1, 5, 1, 1.6, 6.8, 1.6));
        assertEquals(0.6 * SlimBody.WIDTH, b.getXsize(), 1e-6);
        assertEquals(0.6 * SlimBody.WIDTH, b.getZsize(), 1e-6);
        assertEquals(1.8, b.getYsize(), 1e-6);
        assertEquals(1.3, b.getCenter().x, 1e-6);
    }

    @Test
    void boxHitCoversMovementButNotTeleport() {
        AABB now = SlimBody.narrow(new AABB(0, 0, 0, 0.6, 0.6, 0.6)), before = now.move(0.8, 0, 0), far = now.move(50, 0, 0);
        assertTrue(Hitbox.boxHit(now, null, new Vec3(0.3, 0.3, -5), new Vec3(0.3, 0.3, 5), 0.06));
        assertFalse(Hitbox.boxHit(now, null, new Vec3(0.02, 0.3, -5), new Vec3(0.02, 0.3, 5), 0.0), "原本 0.6 寬打得到的邊緣，現在打不到");
        assertTrue(Hitbox.boxHit(now, before, new Vec3(0.7, 0.3, -5), new Vec3(0.7, 0.3, 5), 0.0));
        assertFalse(Hitbox.boxHit(now, far, new Vec3(20, 0.3, -5), new Vec3(20, 0.3, 5), 0.0));
    }

    /** 持槍時兩隻手要在同一把槍上：左手末端停在右手旁邊，不會越過去穿出槍的另一側。 */
    @Test
    void leftHandStaysOnTheGun() {
        for (float swim : new float[] { 0, 1 }) {
            Hitbox.LimbPose p = Hitbox.computeLimbPose(pose(false, swim, true));
            SlimBody.tuck(p);
            float gap = hand(p.leftArm).x - hand(p.rightArm).x;
            assertTrue(gap > -0.6f && gap < 3.5f + (SlimBody.WIDTH - 0.65f) * 10f, "swim=" + swim + " 兩手左右相距 " + gap + " 像素");
        }
    }

    private static Vector3f hand(Hitbox.PartTransform t) {
        return new org.joml.Matrix4f().translate(t.x, t.y, t.z).rotateZ(t.zRot).rotateY(t.yRot).rotateX(t.xRot).transformPosition(new Vector3f(0, 10, 0));
    }

    // ── 客戶端模型 ─────────────────────────────────────────────────────────

    private static PlayerModel<LivingEntity> model(boolean slimArms) {
        return new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slimArms), 64, 64).bakeRoot(), slimArms);
    }

    @Test
    void modelMatchesHitbox() {
        PlayerModel<LivingEntity> m = model(false);
        ClientSlimBody.begin(m);
        m.head.yRot = 0.3f;
        m.leftArm.yRot = 0.3f + 0.8f; // TaCZ 預設持槍
        ClientSlimBody.apply(m);
        assertEquals(0.3f + SlimBody.GUN_LEFT_YAW, m.leftArm.yRot, 1e-6);
        Hitbox.LimbPose p = new Hitbox.LimbPose();
        SlimBody.tuck(p);
        assertEquals(p.rightArm.x, m.rightArm.x, 1e-5);
        assertEquals(p.leftArm.x, m.leftArm.x, 1e-5);
        assertEquals(p.rightLeg.x, m.rightLeg.x, 1e-5);
        assertEquals(p.leftLeg.x, m.leftLeg.x, 1e-5);
        for (ModelPart part : new ModelPart[] { m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.jacket, m.rightSleeve, m.leftSleeve, m.rightPants, m.leftPants }) {
            assertEquals(SlimBody.WIDTH, part.xScale);
            assertEquals(1f, part.yScale);
            assertEquals(SlimBody.WIDTH, part.zScale);
        }
        ClientSlimBody.end(m);
    }

    /** 模型共用：畫完一定要還原，而且連畫很多次不能越縮越細；沒有在畫第三人稱時（第一人稱手臂）完全不動。 */
    @Test
    void restoresAndDoesNotAccumulate() {
        PlayerModel<LivingEntity> m = model(true);
        for (int i = 0; i < 5; i++) {
            ClientSlimBody.begin(m);
            ClientSlimBody.apply(m);
            assertEquals(-5f * SlimBody.WIDTH, m.rightArm.x, 1e-5);
            assertEquals(1.9f * SlimBody.WIDTH, m.leftLeg.x, 1e-5);
            ClientSlimBody.end(m);
        }
        ClientSlimBody.apply(m); // 第一人稱：沒有 begin
        assertEquals(-5f, m.rightArm.x);
        assertEquals(1.9f, m.leftLeg.x);
        assertEquals(1f, m.rightArm.xScale);
        assertEquals(1f, m.rightSleeve.zScale);
        assertEquals(1f, m.body.xScale);
    }

    /** 槍的矩陣：translateToHand 之後軸長都要是 1（沒有被手臂的縮放壓扁），而且落在變細後的手掌中心。 */
    @Test
    void heldItemIsNotSquashed() {
        PlayerModel<LivingEntity> m = model(false);
        ClientSlimBody.begin(m);
        m.rightArm.xRot = -1.4f;
        m.rightArm.yRot = -0.3f;
        ClientSlimBody.apply(m);
        PoseStack ps = new PoseStack();
        m.rightArm.translateAndRotate(ps); // 原版 translateToHand 的內容；測試環境沒有 Mixin，手動接後半段
        ClientSlimBody.unsquashHand(m, HumanoidArm.RIGHT, ps);
        Vector3f s = ps.last().pose().getScale(new Vector3f());
        assertEquals(1f, s.x, 1e-4);
        assertEquals(1f, s.y, 1e-4);
        assertEquals(1f, s.z, 1e-4);
        Vector3f item = ps.last().pose().transformPosition(new Vector3f(-1 / 16f, 0, 0)); // 原版再往手掌移 1 像素
        PoseStack arm = new PoseStack();
        m.rightArm.translateAndRotate(arm);
        Vector3f palm = arm.last().pose().transformPosition(new Vector3f(-1 / 16f, 0, 0)); // 手臂方盒 -3～1 的中心
        assertEquals(0, item.distance(palm), 1e-4);
        ClientSlimBody.end(m);
    }
}
