package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.core.TacticalThirdPersonPose;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** M416 第 2 批：長槍第一人稱專用骨架與動畫、各瞄具開鏡置中、三段式插匣、槍機往復、前握把副手吸附、第三人稱長槍姿勢。 */
class V086LongGunFirstPersonAnimTest {

    private static final Path ASSETS = Path.of("src/main/resources/assets/provinggrounds");
    private static final Path WEAPON = Path.of("src/main/resources/data/provinggrounds/weapons/m416.json");
    private static final float FP_SCALE = 0.80f;

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static BedrockKeyframeAnimator anim() throws IOException {
        return BedrockKeyframeAnimator.parse(Files.readString(ASSETS.resolve("animations/m416.animation.json")));
    }

    /** ProceduralBlendLayer 開鏡到位時的槍身高度（公尺）。 */
    private static float adsWeaponY(WeaponDefinition.Vec3f eye) {
        return -0.224f + eye.y();
    }

    private static float local(float bb) {
        return (bb - 8.0f) / 16.0f * FP_SCALE;
    }

    @Test
    void geoHasStandardRigPlusLongGunBones() throws IOException {
        BedrockGeoModel geo = BedrockGeoModel.parse(Files.readString(ASSETS.resolve("geo/m416.geo.json")));
        assertTrue(geo.hasStandardHierarchy(), "長槍骨架沿用手槍的標準骨骼階層（同一條第一人稱管線）");
        for (String b : new String[]{"sights_up", "sights_folded", "charging_handle"}) {
            assertNotNull(geo.getBone(b), "缺少骨骼 " + b);
            assertEquals("gun_body", geo.getBone(b).parent());
        }
        assertFalse(geo.getBone("magazine").cubes().isEmpty(), "彈匣有自己的方塊（換彈時整個抽出）");
        assertFalse(geo.getBone("slide").cubes().isEmpty(), "拋殼窗內有亮面槍機");
    }

    @Test
    void everyAllowedOpticPutsItsReticleCenterOnScreenCenter() throws IOException {
        WeaponDefinition m = GunDefinitionRegistry.parseWeaponJson("m416", json(WEAPON));
        // 機瞄：準星頂端（照門線 y=11.30）在畫面中心正下方一點點（2026-12：子彈落在準星頂端上方，目標不被準星蓋住）
        float postTop = adsWeaponY(m.sockets().adsEyeOffset()) + local(11.30f);
        assertTrue(postTop < -0.001f && postTop > -0.006f, "機瞄準星頂端要貼在畫面中心下方，實際 " + postTop);
        for (String aid : m.allowedAttachments().get(AttachmentSlot.SCOPE)) {
            WeaponDefinition.Vec3f eye = m.sockets().adsEyeOffsetFor(aid);
            assertNotSame(m.sockets().adsEyeOffset(), eye, aid + " 要有自己的開鏡眼點");
            // 掛載模型上自發光準心的高度範圍，螢幕中心（0）必須落在裡面
            JsonObject model = json(ASSETS.resolve("models/item/pg_mounted_m416_" + aid + ".json"));
            float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (JsonElement e : model.getAsJsonArray("elements")) {
                JsonObject el = e.getAsJsonObject();
                if (!el.has("light_emission")) continue;
                JsonArray f = el.getAsJsonArray("from"), t = el.getAsJsonArray("to");
                lo = Math.min(lo, Math.min(f.get(1).getAsFloat(), t.get(1).getAsFloat()));
                hi = Math.max(hi, Math.max(f.get(1).getAsFloat(), t.get(1).getAsFloat()));
            }
            assertTrue(lo < hi, aid + " 沒有自發光準心");
            float y = adsWeaponY(eye);
            assertTrue(y + local(lo) <= 0.002f && y + local(hi) >= -0.002f, aid + " 準心沒有落在螢幕正中央");
            assertEquals(0.0f, eye.x(), 1e-4f, aid + " 左右置中");
            assertTrue(-0.9575f - 0.20f + eye.z() < -0.20f, aid + " 開鏡時槍身在鏡頭前方");
        }
    }

    @Test
    void reloadUsesThreeStageMagwellIndexingOnTheSharedTimeline() throws IOException {
        BedrockKeyframeAnimator a = anim();
        for (boolean empty : new boolean[]{false, true}) {
            String clip = empty ? "reload_empty" : "reload_tactical";
            float len = a.getClip(clip).animationLength();
            float contact = ReloadTimeline.magInsert(empty) * len;
            float seated = ReloadTimeline.MAG_SLAP * len;
            BedrockKeyframeAnimator.BonePose atContact = a.evaluateClip(clip, contact).get("magazine");
            BedrockKeyframeAnimator.BonePose afterHit = a.evaluateClip(clip, contact + 0.04f).get("magazine");
            BedrockKeyframeAnimator.BonePose mid = a.evaluateClip(clip, (contact + seated) * 0.5f).get("magazine");
            BedrockKeyframeAnimator.BonePose atSeat = a.evaluateClip(clip, seated).get("magazine");
            // 1. 碰到外緣：帶前傾與前／側偏移，還沒進去
            assertTrue(atContact.rotationDeg.x < -5.0f, clip + " 碰到外緣時彈匣前傾");
            assertTrue(atContact.position.z < -0.4f && atContact.position.x > 0.2f, clip + " 碰到外緣時前偏＋側偏");
            assertTrue(atContact.position.y < -0.5f, clip + " 碰到外緣時還沒插進去");
            // 2. 阻力頓點：被外緣頂回一點，不是直接往上
            assertTrue(afterHit.position.y <= atContact.position.y + 1e-3f, clip + " 碰到外緣後短暫頓住");
            // 3. 沿斜角滑回中心軸，再推到底鎖定
            assertTrue(Math.abs(mid.rotationDeg.x) < Math.abs(atContact.rotationDeg.x), clip + " 滑入時前傾收回");
            assertEquals(0.0f, atSeat.position.length(), 0.02f, clip + " 推到底");
            assertEquals(0.0f, atSeat.rotationDeg.length(), 0.05f, clip + " 推到底時對正中心軸");
        }
        // 空倉：拍槍機卡榫時槍機從後方撞回
        float len = a.getClip("reload_empty").animationLength();
        float slam = ReloadTimeline.SLIDE_SLAM * len;
        assertTrue(a.evaluateClip("reload_empty", slam - 0.05f).get("slide").position.z > 1.0f, "放槍機前鎖在後方");
        assertEquals(0.0f, a.evaluateClip("reload_empty", slam + 0.06f).get("slide").position.z, 0.02f, "拍下後槍機歸位");
    }

    @Test
    void fireCyclesTheBoltWithinOneShotAt700Rpm() throws IOException {
        BedrockKeyframeAnimator a = anim();
        float peak = 0.0f;
        for (float t = 0.0f; t < 0.03f; t += 0.002f) {
            peak = Math.max(peak, a.evaluateClip("fire", t).get("slide").position.z);
        }
        assertTrue(peak > 1.0f, "開火槍機往後");
        assertEquals(0.0f, a.evaluateClip("fire", 0.07f).get("slide").position.z, 0.02f, "一發 86ms 內槍機歸位");
        assertTrue(a.evaluateClip("fire_last", 0.24f).get("slide").position.z > 1.0f, "最後一發槍機停在後方");
        // 步態同拍：與 Glock 同一組軌道長度（GaitPhase 依 walkDist 取時間）
        assertEquals(0.72f, a.getClip("walk").animationLength(), 1e-4f);
        assertEquals(0.56f, a.getClip("sprint").animationLength(), 1e-4f);
    }

    @Test
    void supportHandMovesOntoForegripOnlyWhenAtTheHandguard() throws IOException {
        BedrockKeyframeAnimator a = anim();
        Map<String, BedrockKeyframeAnimator.BonePose> idle = a.evaluateClip("idle", 0.0f);
        for (String grip : new String[]{"vertical_grip", "angled_grip"}) {
            Map<String, BedrockKeyframeAnimator.BonePose> support = a.evaluateClip("support_" + grip, 0.0f);
            Map<String, BedrockKeyframeAnimator.BonePose> out = ProceduralBlendLayer.retargetSupportHand(idle, idle, support);
            assertEquals(0.0f, out.get("left_arm").position.distance(support.get("left_arm").position), 1e-3f,
                grip + "：護木握位時左手完全吸附到握把");
            assertTrue(support.get("left_arm").position.z < idle.get("left_arm").position.z, grip + " 在護木前方");
        }
        // 換彈中左手抓著彈匣（遠離護木）就不吸附
        float len = a.getClip("reload_tactical").animationLength();
        Map<String, BedrockKeyframeAnimator.BonePose> reload = a.evaluateClip("reload_tactical", 0.5f * len);
        Map<String, BedrockKeyframeAnimator.BonePose> kept = ProceduralBlendLayer.retargetSupportHand(reload, idle,
            a.evaluateClip("support_vertical_grip", 0.0f));
        assertSame(reload, kept);
    }

    @Test
    void longGunSocketsUseRifleMagazinesAnd556Brass() throws IOException {
        WeaponDefinition m = GunDefinitionRegistry.parseWeaponJson("m416", json(WEAPON));
        assertEquals("shell_556", m.sockets().shellItemId());
        for (String id : new String[]{m.sockets().shellItemId(), m.sockets().magItemId(), m.sockets().emptyMagItemId()}) {
            assertTrue(Files.isRegularFile(ASSETS.resolve("items/" + id + ".json")), "缺少物品模型 " + id);
            assertTrue(Files.isRegularFile(ASSETS.resolve("models/item/" + id + ".json")), "缺少模型 " + id);
        }
    }

    @Test
    void thirdPersonLongGunReachesFurtherAndWeldsTheCheek() {
        var pistol = TacticalThirdPersonPose.offShoulderReach(true, 0.0f, false);
        var rifle = TacticalThirdPersonPose.offShoulderReach(true, 0.0f, true);
        assertTrue(rifle.z < pistol.z, "副手前探到護木");
        var pistolAds = TacticalThirdPersonPose.solveGunHold(TacticalThirdPersonPose.PoseKind.ADS, true,
            0f, 0f, 0f, 0f, 1f, false, 0f, 0f, false);
        var rifleAds = TacticalThirdPersonPose.solveGunHold(TacticalThirdPersonPose.PoseKind.ADS, true,
            0f, 0f, 0f, 0f, 1f, false, 0f, 0f, true);
        assertTrue(Math.abs(rifleAds.headZRot()) > Math.abs(pistolAds.headZRot()), "長槍開鏡臉頰貼槍托");
        assertNotEquals(pistolAds.mainArmXRot(), rifleAds.mainArmXRot(), "長槍握姿不同於手槍");
    }
}
