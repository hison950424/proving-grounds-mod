package com.provinggrounds.core;

import com.provinggrounds.core.SpatialFootstepMath.PoseKind;
import com.provinggrounds.core.SpatialFootstepMath.Relation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 3 [P3-02][P3-03] 五種移動姿態＋兩種落地三段式非線性距離衰減、衝刺首步、隔牆降調、材質柔化與自身／隊友降噪單元測試。
 */
final class SpatialFootstepMathTest {

    @Test
    void poseRadiiAndBaselinesMatchPhase3Spec() {
        assertEquals(28.0, PoseKind.SPRINT.maxRange, 1e-6);
        assertEquals(0.95, PoseKind.SPRINT.baseVolume, 1e-6);
        assertEquals(1.05, PoseKind.SPRINT.basePitch, 1e-6);

        assertEquals(18.0, PoseKind.WALK.maxRange, 1e-6);
        assertEquals(0.78, PoseKind.WALK.baseVolume, 1e-6);
        assertEquals(0.96, PoseKind.WALK.basePitch, 1e-6);

        assertEquals(9.0, PoseKind.SLOW_WALK.maxRange, 1e-6);
        assertEquals(0.195, PoseKind.SLOW_WALK.baseVolume, 1e-6);
        assertEquals(0.90, PoseKind.SLOW_WALK.basePitch, 1e-6);

        assertEquals(6.0, PoseKind.PRONE_CRAWL.maxRange, 1e-6);
        assertEquals(0.38, PoseKind.PRONE_CRAWL.baseVolume, 1e-6);
        assertEquals(0.80, PoseKind.PRONE_CRAWL.basePitch, 1e-6);

        assertEquals(4.0, PoseKind.SNEAK.maxRange, 1e-6);
        assertEquals(0.28, PoseKind.SNEAK.baseVolume, 1e-6);
        assertEquals(0.85, PoseKind.SNEAK.basePitch, 1e-6);

        assertEquals(22.0, PoseKind.LAND_NORMAL.maxRange, 1e-6);
        assertEquals(0.82, PoseKind.LAND_NORMAL.basePitch, 1e-6);

        assertEquals(32.0, PoseKind.LAND_DIVE.maxRange, 1e-6);
        assertEquals(0.75, PoseKind.LAND_DIVE.basePitch, 1e-6);
    }

    @Test
    void threeStageNonlinearAttenuationCurveHasGentleCloseAndSmoothTail() {
        double max = 20.0;
        assertEquals(1.00, SpatialFootstepMath.distanceAttenuation(0.0, max), 1e-6);
        // 0% ~ 35% 處於高音量清晰定位（>= 0.85）
        assertEquals(0.85, SpatialFootstepMath.distanceAttenuation(7.0, max), 1e-6);
        // 35% ~ 75% 線性過渡至 0.25（55% 應為 0.55）
        assertEquals(0.55, SpatialFootstepMath.distanceAttenuation(11.0, max), 1e-6);
        assertEquals(0.25, SpatialFootstepMath.distanceAttenuation(15.0, max), 1e-6);
        // 75% ~ 100% 平滑歸零
        assertTrue(SpatialFootstepMath.distanceAttenuation(19.0, max) > 0.0);
        assertEquals(0.0, SpatialFootstepMath.distanceAttenuation(20.0, max), 1e-6);
        assertEquals(0.0, SpatialFootstepMath.distanceAttenuation(25.0, max), 1e-6);
    }

    @Test
    void sprintFirstStepBoostOcclusionSofteningAndRelationDuckingComposeAccurately() {
        // 敵方近距 0m 衝刺首步（無牆無高頻材質）: 0.95 * 1.12 = 1.064
        var first = SpatialFootstepMath.computeOutput(PoseKind.SPRINT, Relation.ENEMY, 0.0, true, false, false);
        assertEquals((float) (0.95 * 1.12), first.volume(), 1e-5f);
        assertEquals(1.05f, first.pitch(), 1e-5f);

        // 隔牆遮蔽 + 高頻材質（鐵塊／草地／砂礫／玻璃）
        var muffled = SpatialFootstepMath.computeOutput(PoseKind.WALK, Relation.ENEMY, 0.0, false, true, true);
        assertEquals((float) (0.78 * 0.78 * 0.65), muffled.volume(), 1e-5f);
        assertEquals((float) (0.96 * 0.92 * 0.88), muffled.pitch(), 1e-5f);

        // 自身 (0.50x) 與 隊友 (0.45x) 相較敵方 (1.00x)
        var enemy = SpatialFootstepMath.computeOutput(PoseKind.WALK, Relation.ENEMY, 0.0, false, false, false);
        var self = SpatialFootstepMath.computeOutput(PoseKind.WALK, Relation.SELF, 0.0, false, false, false);
        var mate = SpatialFootstepMath.computeOutput(PoseKind.WALK, Relation.TEAMMATE, 0.0, false, false, false);
        assertEquals(enemy.volume() * 0.50f, self.volume(), 1e-5f);
        assertEquals(enemy.volume() * 0.45f, mate.volume(), 1e-5f);
    }
}
