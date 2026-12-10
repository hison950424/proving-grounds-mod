package com.provinggrounds.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.client.anim.RecoilPivot;
import com.provinggrounds.client.anim.ViewmodelRecoilSpring;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.RecoilClass;
import com.provinggrounds.gun.WeaponDefinition;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 2026-12 後座樞軸改到後方身體支點：長槍槍托抵肩點、手槍握把掌心；支點不動、槍口擺最大；腰射左右擺、開鏡歸零。 */
class V095RecoilPivotTest {

    private static WeaponDefinition load(String id) throws Exception {
        JsonObject obj = JsonParser.parseString(Files.readString(
            Path.of("src/main/resources/data/provinggrounds/weapons/" + id + ".json"))).getAsJsonObject();
        return GunDefinitionRegistry.parseWeaponJson(id, obj);
    }

    private static BedrockGeoModel geo(String id) {
        return BedrockGeoModel.parse(JsonParser.parseString(readUnchecked(
            "src/main/resources/assets/provinggrounds/geo/" + id + ".geo.json")).getAsJsonObject());
    }

    private static String readUnchecked(String p) {
        try {
            return Files.readString(Path.of(p));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static Map<String, BedrockKeyframeAnimator.BonePose> rest() {
        Map<String, BedrockKeyframeAnimator.BonePose> m = new LinkedHashMap<>();
        BedrockKeyframeAnimator.BonePose w = new BedrockKeyframeAnimator.BonePose();
        w.position.set(1.5f, -3.0f, -8.0f);
        w.rotationDeg.set(2.0f, -4.0f, 1.0f);
        m.put("weapon_anchor", w);
        return m;
    }

    @Test
    void pivotsAreButtstockForRiflesAndGripPalmForPistols() throws Exception {
        WeaponDefinition m416 = load("m416"), glock = load("glock_17");
        Vector3f butt = RecoilPivot.pivotPx(geo("m416"), m416);
        float muzzleZ = m416.sockets().muzzlePos().z() * 16.0f;
        assertTrue(butt.z > 10.0f && butt.z > -muzzleZ * 0.8f, "M416 支點在槍托最後端：" + butt);
        assertTrue(Math.abs(butt.y) < 3.0f, "槍托墊高度在槍托中段：" + butt);
        Vector3f palm = RecoilPivot.pivotPx(geo("glock_17"), glock);
        var grip = glock.sockets().mainHandGrip().pos();
        assertEquals(grip.z() * 16.0f, palm.z, 1e-4f, "Glock 支點＝握把掌心錨點");
        assertEquals(grip.y() * 16.0f, palm.y, 1e-4f);
    }

    @Test
    void pivotStaysPutAndMuzzleMovesMost() throws Exception {
        WeaponDefinition m416 = load("m416");
        Vector3f pivot = RecoilPivot.pivotPx(geo("m416"), m416);
        Vector3f muzzle = new Vector3f(0f, m416.sockets().muzzlePos().y() * 16f, m416.sockets().muzzlePos().z() * 16f);
        var base = rest();
        var kicked = ProceduralBlendLayer.applyRecoilSpring(base, new ViewmodelRecoilSpring.Offset(2.0f, 0f, 1.0f), 0f,
            RecoilClass.STANDARD.adsViewmodelPitchKeep, pivot);
        var b = base.get("weapon_anchor");
        var k = kicked.get("weapon_anchor");
        float pivotMove = ProceduralBlendLayer.pivotInParent(b, pivot).distance(ProceduralBlendLayer.pivotInParent(k, pivot));
        float muzzleMove = ProceduralBlendLayer.pivotInParent(b, muzzle).distance(ProceduralBlendLayer.pivotInParent(k, muzzle));
        assertTrue(pivotMove < 1e-3f, "槍托抵肩點不動：" + pivotMove);
        assertTrue(muzzleMove > 0.5f, "槍口前端擺動：" + muzzleMove);
        // 純後衝時支點只跟著往後平移
        var pushed = ProceduralBlendLayer.applyRecoilSpring(base, new ViewmodelRecoilSpring.Offset(0f, 0.5f, 0f), 0f, 0.12f, pivot);
        assertEquals(0.5f, ProceduralBlendLayer.pivotInParent(pushed.get("weapon_anchor"), pivot).z
            - ProceduralBlendLayer.pivotInParent(b, pivot).z, 1e-4f);
    }

    @Test
    void hipSwaysSidewaysButAdsDoesNot() {
        var base = rest();
        Vector3f pivot = new Vector3f(0f, 0f, 11f);
        var off = new ViewmodelRecoilSpring.Offset(0f, 0f, 1.0f);
        var hip = ProceduralBlendLayer.applyRecoilSpring(base, off, 0f, 0.12f, pivot).get("weapon_anchor");
        var ads = ProceduralBlendLayer.applyRecoilSpring(base, off, 1f, 0.12f, pivot);
        assertTrue(hip.rotationDeg.distance(base.get("weapon_anchor").rotationDeg) > 0.5f, "腰射槍口左右擺");
        assertTrue(ads == base, "開鏡不左右擺（左右只由視角表現）");
    }

    @Test
    void yawSpringIsSignedAndSettles() {
        ViewmodelRecoilSpring s = new ViewmodelRecoilSpring();
        s.onShot(0.7f, 0.55f, -0.4f, 60000.0 / 700.0);
        float min = 0f;
        for (int i = 0; i < 86; i++) min = Math.min(min, s.update(0.001f).yawRightDeg());
        assertEquals(-0.4f, min, 0.02f, "往左擺到峰值");
        assertTrue(Math.abs(s.current().yawRightDeg()) < 0.4f * 0.08f, "射擊間隔內回正");
        String gun = readUnchecked("src/main/java/com/provinggrounds/ui/ClientGunAnim.java");
        assertTrue(gun.contains(".translate(pivotCam)"), "40% 彈道跟隨也繞後方支點");
    }
}
