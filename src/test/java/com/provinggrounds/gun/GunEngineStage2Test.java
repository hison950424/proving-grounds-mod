package com.provinggrounds.gun;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 v0.47.0 Stage 2：驗證四部位命中區判定、距離衰減曲線、身法散布算式與圓錐彈道偏移。 */
final class GunEngineStage2Test {

    @Test
    void classifyHitZoneMatchesApexFourZoneThresholds() {
        double minY = 64.0;
        double maxY = 65.8; // 標準站立高度 1.8 格
        double h = maxY - minY;

        var head = PgBulletBallistics.classifyHitZone(minY + h * 0.85, minY, maxY);
        assertEquals(EquipmentSlot.HEAD, head.slot());
        assertTrue(head.headshot());

        var headBorder = PgBulletBallistics.classifyHitZone(minY + h * 0.82, minY, maxY);
        assertEquals(EquipmentSlot.HEAD, headBorder.slot());

        var chest = PgBulletBallistics.classifyHitZone(minY + h * 0.65, minY, maxY);
        assertEquals(EquipmentSlot.CHEST, chest.slot());
        assertFalse(chest.headshot());

        var legs = PgBulletBallistics.classifyHitZone(minY + h * 0.30, minY, maxY);
        assertEquals(EquipmentSlot.LEGS, legs.slot());
        assertFalse(legs.headshot());

        var feet = PgBulletBallistics.classifyHitZone(minY + h * 0.10, minY, maxY);
        assertEquals(EquipmentSlot.FEET, feet.slot());
        assertFalse(feet.headshot());
    }

    @Test
    void distanceFalloffAndPostureSpreadBehaveMonotonically() {
        assertEquals(1.0, PgBulletBallistics.distanceFalloff(WeaponCategory.SR, 200.0), 1e-6);
        assertEquals(1.0, PgBulletBallistics.distanceFalloff(WeaponCategory.AR, 25.0), 1e-6);
        assertTrue(PgBulletBallistics.distanceFalloff(WeaponCategory.AR, 70.0) < 1.0);
        assertTrue(PgBulletBallistics.distanceFalloff(WeaponCategory.SG, 28.0)
            < PgBulletBallistics.distanceFalloff(WeaponCategory.AR, 28.0));

        WeaponDefinition def = new WeaponDefinition(
            "test_ar", WeaponCategory.AR, AmmoType.LIGHT_AMMO, 5.5f, 1.75f, 1, 750,
            List.of(FireMode.AUTO), 30, 36, 52, 5, 8.5, 0.025, 3.4, 0.20, 1.15, 0.45, Map.of()
        );
        WeaponDefinition.EffectiveStats stats = def.computeEffectiveStats(List.of());

        double hipStanding = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, false, false);
        double hipProne = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, true, false, false, false);
        double hipAirborne = PgBulletBallistics.computeSpreadDeg(def, stats, false, false, false, false, true, false);
        double adsStanding = PgBulletBallistics.computeSpreadDeg(def, stats, true, false, false, false, false, false);

        assertTrue(adsStanding < hipProne && hipProne < hipStanding && hipStanding < hipAirborne);

        Random rng = new Random(42L);
        Vec3 fwd = new Vec3(0, 0, 1);
        for (int i = 0; i < 50; i++) {
            Vec3 dispersed = PgBulletBallistics.applyConeSpread(fwd, 3.0, rng);
            assertEquals(1.0, dispersed.length(), 1e-6);
            double cos = Math.max(-1.0, Math.min(1.0, dispersed.dot(fwd)));
            double deg = Math.toDegrees(Math.acos(cos));
            assertTrue(deg <= 3.001, "Exceeded cone angle: " + deg);
        }
    }
}
