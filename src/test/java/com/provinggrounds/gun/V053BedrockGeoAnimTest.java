package com.provinggrounds.gun;

import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import com.provinggrounds.ui.ClientGunAnim;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證仿 TACZ 之 Bedrock 基岩版第一人稱渲染架構：
 *   1. 標準骨骼階層 (.geo.json)：root -> right_arm / left_arm (虎口樞紐) ＋ weapon_anchor -> gun_body -> slide / magazine / muzzle_point
 *   2. Steve (4px) 與 Alex (3px) 動態 Skin UV 適配
 *   3. 關鍵幀動畫解析（linear / catmullrom）、狀態機與 0.12s Cross-Fade 過渡混成
 *   4. ProceduralBlendLayer（Cubic Ease-Out 開鏡、0.88x FOV、-0.032m/+4.5°/±1.5° 後座與滑套後退）
 *   5. glock_17 高握姿與空倉換彈 42° 傾轉／退匣／拍匣／拉滑套動作完整性
 */
public class V053BedrockGeoAnimTest {

    private static final Path RES = Path.of("src/main/resources/assets/provinggrounds");

    @Test
    void bedrockGeoModelsDefineStandardHierarchyAndAdaptSteveAlexUvs() throws Exception {
        for (String geoFile : List.of("fp_rig.geo.json", "glock_17.geo.json")) {
            Path p = RES.resolve("geo").resolve(geoFile);
            assertTrue(Files.isRegularFile(p), "Missing bedrock geo asset: " + geoFile);
            BedrockGeoModel geo = BedrockGeoModel.parse(Files.readString(p));
            assertEquals("1.12.0", geo.formatVersion());
            assertTrue(geo.hasStandardHierarchy(), geoFile + " must enforce unified Bedrock bone hierarchy");

            BedrockGeoModel.Bone rHand = geo.getBone("right_hand");
            BedrockGeoModel.Bone lHand = geo.getBone("left_hand");
            assertNotNull(rHand);
            assertNotNull(lHand);
            assertFalse(rHand.cubes().isEmpty());
            assertFalse(lHand.cubes().isEmpty());

            BedrockGeoModel.AdaptedArmCube steve = BedrockGeoModel.adaptArmCubeForSkin(rHand.cubes().get(0), false);
            BedrockGeoModel.AdaptedArmCube alex = BedrockGeoModel.adaptArmCubeForSkin(rHand.cubes().get(0), true);
            assertEquals(4, steve.boxW(), "Steve arm UV width must be 4px");
            assertEquals(3, alex.boxW(), "Alex slim arm UV width must be 3px");
            assertTrue(steve.size().x > alex.size().x, "Steve arm geometry must be wider than Alex slim");
            assertEquals(40, steve.texU());
            assertEquals(40, steve.sleeveU());

            BedrockGeoModel.AdaptedArmCube leftAlex = BedrockGeoModel.adaptArmCubeForSkin(lHand.cubes().get(0), true);
            assertEquals(32, leftAlex.texU());
            assertEquals(48, leftAlex.sleeveU());
        }

        BedrockGeoModel glock = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/glock_17.geo.json");
        assertNotNull(glock);
        assertEquals(512, glock.description().textureWidth());
        assertFalse(glock.getBone("gun_body").cubes().isEmpty(), "glock_17 gun_body must have geometry cubes");
        assertFalse(glock.getBone("slide").cubes().isEmpty(), "glock_17 slide must have chamfered slide cubes");
        assertFalse(glock.getBone("magazine").cubes().isEmpty(), "glock_17 magazine must have removable mag cubes");
        assertTrue(glock.getBone("muzzle_point").locators().containsKey("muzzle_flash"));
    }

    @Test
    void keyframeAnimatorParsesCatmullRomAndLinearAndCrossFadesSmoothly() throws Exception {
        String customJson = """
            {
              "format_version": "1.8.0",
              "animations": {
                "cat_test": {
                  "animation_length": 1.0,
                  "loop": false,
                  "bones": {
                    "weapon_anchor": {
                      "position": {
                        "0.0": {"vector": [0.0, 0.0, 0.0], "lerp_mode": "catmullrom"},
                        "0.5": {"vector": [4.0, 2.0, -2.0], "lerp_mode": "catmullrom"},
                        "1.0": {"vector": [8.0, 0.0, -4.0], "lerp_mode": "catmullrom"}
                      }
                    }
                  }
                }
              }
            }
            """;
        BedrockKeyframeAnimator custom = BedrockKeyframeAnimator.parse(customJson);
        Vector3f p0 = BedrockKeyframeAnimator.catmullRom(
            new Vector3f(0, 0, 0), new Vector3f(0, 0, 0), new Vector3f(4, 2, -2), new Vector3f(8, 0, -4), 0.5f);
        assertTrue(p0.y > 0.9f && p0.x > 1.5f && p0.x < 2.5f, "Catmull-Rom midpoint must arch smoothly: " + p0);

        BedrockKeyframeAnimator glockAnim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        assertNotNull(glockAnim);
        for (String req : List.of("idle", "walk", "sprint", "equip", "reload_tactical", "reload_empty")) {
            assertTrue(glockAnim.hasClip(req), "glock_17.animation.json missing state clip: " + req);
        }

        // 0.12s Cross-Fade 狀態混成：idle -> sprint
        glockAnim.transitionTo(BedrockKeyframeAnimator.State.IDLE);
        Map<String, BedrockKeyframeAnimator.BonePose> idlePose = glockAnim.advance(0.05f);
        float idleY = idlePose.get("weapon_anchor").position.y;

        glockAnim.transitionTo(BedrockKeyframeAnimator.State.SPRINT);
        assertTrue(glockAnim.isTransitioning());
        Map<String, BedrockKeyframeAnimator.BonePose> midBlend = glockAnim.advance(0.06f);
        assertEquals(0.5f, glockAnim.currentBlendAlpha(), 0.02f);
        float midY = midBlend.get("weapon_anchor").position.y;
        float sprintY = glockAnim.evaluateClip("sprint", glockAnim.currentTimeSec()).get("weapon_anchor").position.y;
        assertTrue(midY < Math.max(idleY, sprintY) && midY > Math.min(idleY, sprintY),
            "Mid cross-fade from idle to sprint must interpolate smoothly, y=" + midY);

        glockAnim.advance(0.08f);
        assertFalse(glockAnim.isTransitioning(), "Cross-fade must complete after 0.12s");

        // 近戰動畫庫完整含 equip + combo_1~3 + heavy
        BedrockKeyframeAnimator meleeAnim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/melee_base.animation.json");
        assertNotNull(meleeAnim);
        for (String req : List.of("equip", "melee_combo_1", "melee_combo_2", "melee_combo_3", "melee_heavy")) {
            assertTrue(meleeAnim.hasClip(req), "melee_base.animation.json missing state clip: " + req);
        }
    }

    @Test
    void adsForearmsRiseWithGunWithoutShowingRearEndOrCoveringSights() {
        BedrockKeyframeAnimator glockAnim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        assertNotNull(glockAnim);
        Map<String, BedrockKeyframeAnimator.BonePose> ads = ProceduralBlendLayer.apply(
            glockAnim.evaluateAt(BedrockKeyframeAnimator.State.IDLE, 0.0f),
            ProceduralBlendLayer.Params.forGlock17(1.0f, 1.0f, 0.0f, false));
        Vector3f weapon = ads.get("weapon_anchor").position;
        float slideBottomScreen = (weapon.y + 0.0317f * 16.0f) / -weapon.z;
        float screenBottom = -(float) Math.tan(Math.toRadians(35.0)); // 手部固定 70° 視角

        for (String bone : List.of("right_arm", "left_arm")) {
            BedrockKeyframeAnimator.BonePose arm = ads.get(bone);
            assertTrue(arm.rotationDeg.x > 10.0f && arm.rotationDeg.x <= 20.0f,
                bone + " 前臂要接近槍身軸線，pitch=" + arm.rotationDeg.x);
            org.joml.Matrix4f m = new org.joml.Matrix4f()
                .translate(arm.position)
                .rotateZ((float) Math.toRadians(arm.rotationDeg.z))
                .rotateY((float) Math.toRadians(arm.rotationDeg.y))
                .rotateX((float) Math.toRadians(arm.rotationDeg.x));
            for (float x : new float[]{-1.44f, 1.44f}) {
                for (float y : new float[]{-1.08f, 1.08f}) {
                    Vector3f rear = m.transformPosition(new Vector3f(x, y, 9.44f));
                    assertTrue(rear.y / -rear.z < screenBottom, bone + " 前臂後端必須在畫面下緣之外: " + rear);
                    for (float z : new float[]{1.44f, 9.44f}) {
                        Vector3f c = m.transformPosition(new Vector3f(x, y, z));
                        assertTrue(c.y / -c.z < slideBottomScreen, bone + " 前臂在畫面上必須低於滑套: " + c);
                    }
                }
            }
        }
    }

    @Test
    void proceduralBlendLayerDrivesEaseOutAdsRecoilAndHighTangGripSafety() {
        BedrockKeyframeAnimator glockAnim = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/glock_17.animation.json");
        assertNotNull(glockAnim);
        Map<String, BedrockKeyframeAnimator.BonePose> idle = glockAnim.evaluateAt(BedrockKeyframeAnimator.State.IDLE, 0.0f);

        // 1. 高握姿驗證：idle 平行滿握：右手在槍身原點下方約 -0.107m (Y -6.12 px)， 右手 Y 距滑套底緣保持安全距離)
        float weaponY_m = idle.get("weapon_anchor").position.y / 16.0f;
        float rightArmY_m = idle.get("right_arm").position.y / 16.0f;
        float leftArmY_m = idle.get("left_arm").position.y / 16.0f;
        assertTrue(rightArmY_m - weaponY_m >= -0.115f && rightArmY_m - weaponY_m <= -0.100f,
            "Idle right hand must wrap the grip high (about -0.107m below gun origin), diff=" + (rightArmY_m - weaponY_m));
        assertTrue(leftArmY_m < rightArmY_m, "Support hand must nest slightly lower than main grip");

        // 2. Cubic Ease-Out ADS 對齊準星正中 + 0.88x FOV + 手臂防遮擋
        float adsEase = ProceduralBlendLayer.easeOutAds(0.50f);
        assertEquals(0.875f, adsEase, 1e-4f);
        assertEquals(0.88f, ProceduralBlendLayer.computeAdsFovMultiplier(1.0f, ProceduralBlendLayer.PISTOL_ADS_FOV_MULTIPLIER), 1e-5f);

        Map<String, BedrockKeyframeAnimator.BonePose> adsPoses = ProceduralBlendLayer.apply(
            idle, ProceduralBlendLayer.Params.forGlock17(1.0f, 1.0f, 0.0f, false));
        Vector3f adsWeaponPos = adsPoses.get("weapon_anchor").position;
        Vector3f adsWeaponRot = adsPoses.get("weapon_anchor").rotationDeg;
        assertEquals(0.0f, adsWeaponPos.x, 1e-3f);
        assertEquals(-0.130f, adsWeaponPos.y / 16.0f, 1e-3f, "ADS gun anchor Y must center +0.130m sights at Y=0");
        assertEquals(0.0f, adsWeaponRot.y, 1e-3f);
        assertEquals(0.0f, adsWeaponRot.z, 1e-3f);

        float adsArmCamY = adsPoses.get("right_arm").position.y / 16.0f;
        float adsSlideBottomY = adsWeaponPos.y / 16.0f + 0.0317f;
        assertTrue(ClientGunAnim.isArmSegmentClearOfSlideAndSights(
            ClientGunAnim.computeCameraSpaceShoulder(1.0f, 1.0f, true),
            new Vector3f(0.0f, adsArmCamY, -1.0f),
            ClientGunAnim.SLIM_ARM_HALF_THICKNESS_M,
            adsSlideBottomY,
            0.0f
        ), "ADS arm segment must stay strictly below slide bottom & horizon");

        // 3. COD / 三角洲行動開火後座與滑套後退同步驗證
        Map<String, BedrockKeyframeAnimator.BonePose> shotPoses = ProceduralBlendLayer.apply(
            idle, ProceduralBlendLayer.Params.forGlock17(0.0f, 0.012f, 1.5f, false));
        float kickZ_m = (shotPoses.get("weapon_anchor").position.z - idle.get("weapon_anchor").position.z) / 16.0f;
        float kickPitch = shotPoses.get("weapon_anchor").rotationDeg.x - idle.get("weapon_anchor").rotationDeg.x;
        float hip = ProceduralBlendLayer.HIP_KICK_SCALE;
        assertEquals(0.032f * hip, kickZ_m, 0.002f, "腰射只留小幅槍身後推");
        assertTrue(kickPitch >= 4.0f * hip && kickPitch <= 5.0f * hip, "腰射槍口上仰只剩小幅，actual=" + kickPitch);
        assertTrue(shotPoses.get("slide").position.z > 1.2f, "Slide bone must blow back during firing peak");

        // 4. reload_empty：抬槍至胸前右側傾 42° + 左手脫離換彈 + 彈匣落下與拍入 + 滑套鎖定後釋放
        Map<String, BedrockKeyframeAnimator.BonePose> relStart = glockAnim.evaluateAt(BedrockKeyframeAnimator.State.RELOAD_EMPTY, 0.40f);
        Map<String, BedrockKeyframeAnimator.BonePose> relDrop = glockAnim.evaluateAt(BedrockKeyframeAnimator.State.RELOAD_EMPTY, 0.56f);
        Map<String, BedrockKeyframeAnimator.BonePose> relEnd = glockAnim.evaluateAt(BedrockKeyframeAnimator.State.RELOAD_EMPTY, 1.70f);
        assertEquals(-42.0f, relStart.get("weapon_anchor").rotationDeg.z, 2.5f,
            "Empty reload must roll gun rightward 42 deg");
        assertTrue(relDrop.get("magazine").position.y < -4.0f,
            "Old magazine must drop out of magwell during empty reload");
        assertTrue(relStart.get("slide").position.z > 1.5f && relEnd.get("slide").position.z < 0.1f,
            "Slide must lock rearward and snap forward after release");
        assertTrue(relDrop.get("left_arm").position.y < -11.0f,
            "Support left_arm must detach downward from grip to fetch fresh magazine");
    }
}
