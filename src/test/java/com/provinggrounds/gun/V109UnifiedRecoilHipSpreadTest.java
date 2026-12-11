package com.provinggrounds.gun;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 腰射與開鏡共用同一套視角後座與核心彈道；腰射只多隨機散射。 */
class V109UnifiedRecoilHipSpreadTest {

    @Test
    void hipBulletsStayOnTheViewCentreUnlessTheBarrelIsDeflectedOrBlocked() {
        assertFalse(ImpactCrosshair.barrelDiverts(1.5, Double.POSITIVE_INFINITY, 40, false), "一般腰射走視角中心");
        assertFalse(ImpactCrosshair.barrelDiverts(1.5, 80, Double.POSITIVE_INFINITY, true), "遠處地面不算受阻");
        assertTrue(ImpactCrosshair.barrelDiverts(1.5, 1.2, 40, true), "近距離掩體擋住槍口");
        assertTrue(ImpactCrosshair.barrelDiverts(20, Double.POSITIVE_INFINITY, 40, false), "貼牆舉槍／衝刺收槍");
        assertTrue(ImpactCrosshair.BARREL_DEFLECT_DEG < ImpactCrosshair.OBSTRUCT_RAISE * 52 + 0.5, "與舉槍受阻門檻相近");
        assertEquals(90.0, ImpactCrosshair.angleDeg(new Vec3(1, 0, 0), new Vec3(0, 0, 1)), 1e-6);
    }

    @Test
    void crosshairRadiusIsTheProjectedSpreadAngle() {
        assertEquals(0f, ImpactCrosshair.spreadRadiusPx(0, 70.5f, 360), 1e-6f);
        assertEquals(180f, ImpactCrosshair.spreadRadiusPx(35.25, 70.5f, 360), 1e-3f, "半視角＝半個畫面高");
        assertTrue(ImpactCrosshair.spreadRadiusPx(4, 70.5f, 360) > ImpactCrosshair.spreadRadiusPx(1, 70.5f, 360));
    }

    @Test
    void neitherServerNorClientKeepsASecondHipRecoilTrack() throws IOException {
        String service = Files.readString(Path.of("src/main/java/com/provinggrounds/gun/PgWeaponFireService.java"));
        assertFalse(service.contains("SprayPattern"), "伺服器不再另外偏轉腰射彈道");
        assertTrue(service.contains("barrelDiverts("));
        String hud = Files.readString(Path.of("src/main/java/com/provinggrounds/ui/ClientGunHudAndAds.java"));
        assertTrue(hud.contains("ImpactCrosshair.barrelDiverts(") && hud.contains("spreadRadiusPx("));
        assertTrue(RecoilAccumulation.HIP_SPREAD_MULTIPLIER > 1.0f);
    }
}
