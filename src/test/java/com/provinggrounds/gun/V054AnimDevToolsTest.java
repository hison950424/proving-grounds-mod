package com.provinggrounds.gun;

import com.provinggrounds.client.anim.AnimPreview;
import com.provinggrounds.client.anim.BedrockGeoModel;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證動畫微調工具與格洛克17 完整動作組：
 *   1. 10 條動畫齊全，軌道骨骼名稱都存在於 glock_17.geo.json
 *   2. fire 軌道瞬爆上踢、阻尼回正，彈道仍用內建公式；fire_last 滑套停在後方
 *   3. 外部覆寫逐條蓋掉同名動畫、寫壞時退回模組版本、清快取後重讀
 *   4. 預覽播放狀態：慢動作、循環、定格、逐幀
 */
public class V054AnimDevToolsTest {

    private static final String GLOCK = "assets/provinggrounds/animations/glock_17.animation.json";

    @AfterEach
    void reset() {
        BedrockKeyframeAnimator.setOverrideDir(null);
        AnimPreview.stop();
    }

    @Test
    void glockHasTenClipsWhoseTracksMatchGeoBones() {
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        BedrockGeoModel geo = BedrockGeoModel.loadFromResources("assets/provinggrounds/geo/glock_17.geo.json");
        assertNotNull(anim);
        assertNotNull(geo);
        for (String name : List.of("idle", "walk", "sprint", "equip", "fire", "fire_last",
                "reload_tactical", "reload_empty", "inspect", "melee")) {
            BedrockKeyframeAnimator.AnimationClip clip = anim.getClip(name);
            assertNotNull(clip, "缺少動畫: " + name);
            for (String bone : clip.bones().keySet()) {
                assertNotNull(geo.getBone(bone), name + " 用到不存在的骨骼: " + bone);
            }
        }
    }

    @Test
    void fireClipKicksFastSettlesSlowlyAndLastShotKeepsSlideBack() {
        BedrockKeyframeAnimator anim = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        Map<String, BedrockKeyframeAnimator.BonePose> idle = anim.evaluateClip("idle", 0.0f);
        float attack = com.provinggrounds.client.anim.RecoilContinuity.ATTACK_SEC;
        assertTrue(attack >= 0.025f && attack <= 0.035f);
        float recover = com.provinggrounds.client.anim.RecoilContinuity.RECOVER_SEC;
        assertTrue(recover >= 0.15f && recover <= 0.20f);
        // 純後座曲線看 fire_last；fire 另疊滑套撞回閉鎖的前衝（V074 驗）
        float previous = -1.0f;
        for (int ms = 0; ms <= 240; ms += 2) {
            float sec = ms / 1000.0f;
            float pitch = ProceduralBlendLayer.fireDelta(anim, "fire_last", Math.min(sec, 0.2399f))
                .get("weapon_anchor").rotationDeg.x;
            if (sec <= attack) {
                assertTrue(pitch >= previous, "上踢段單調 " + ms);
            } else {
                assertTrue(pitch <= previous + 1e-4f, "回正段單調 " + ms);
                float expected = ProceduralBlendLayer.RECOIL_PITCH_DEG
                    * com.provinggrounds.client.anim.RecoilContinuity.settle(sec - attack);
                assertEquals(expected, pitch, 0.06f, "生成腳本與 Java 曲線一致 " + ms);
            }
            previous = pitch;
        }
        assertEquals(ProceduralBlendLayer.RECOIL_PITCH_DEG,
            ProceduralBlendLayer.fireDelta(anim, "fire", attack).get("weapon_anchor").rotationDeg.x, 1e-3f);
        assertEquals(ProceduralBlendLayer.SLIDE_BLOWBACK_PX, anim.evaluateClip("fire", 0.018f).get("slide").position.z, 1e-3f);
        assertEquals(0.0f, anim.evaluateClip("fire", 0.24f).get("slide").position.z, 1e-3f);
        assertEquals(ProceduralBlendLayer.SLIDE_BLOWBACK_PX, anim.evaluateClip("fire_last", 0.24f).get("slide").position.z, 1e-3f);
        assertTrue(ProceduralBlendLayer.fireDelta(anim, "fire", 1.0f).isEmpty(), "動畫結束後不得殘留後座");
    }

    @Test
    void externalOverrideReplacesSingleClipsAndFallsBackWhenBroken(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("glock_17.animation.json");
        // Blockbench 存檔格式：catmullrom 關鍵幀只有 post
        Files.writeString(file, """
            {"animations":{"idle":{"loop":true,"animation_length":1.0,"bones":{
              "weapon_anchor":{"position":{"0.0":{"post":[1,2,3],"lerp_mode":"catmullrom"}}}}}}}
            """);
        BedrockKeyframeAnimator.setOverrideDir(dir);
        BedrockKeyframeAnimator overridden = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        assertEquals(2.0f, overridden.evaluateClip("idle", 0.0f).get("weapon_anchor").position.y, 1e-5f);
        assertTrue(overridden.hasClip("reload_empty"), "沒覆寫到的動畫要保留");

        Files.writeString(file, "{ 壞掉");
        BedrockKeyframeAnimator.clearCache();
        BedrockKeyframeAnimator broken = BedrockKeyframeAnimator.loadFromResources(GLOCK);
        assertEquals(-4.4f, broken.evaluateClip("idle", 0.0f).get("weapon_anchor").position.y, 1e-4f);
        assertFalse(BedrockKeyframeAnimator.loadErrors().isEmpty());

        Files.delete(file);
        BedrockKeyframeAnimator.clearCache();
        assertNotNull(BedrockKeyframeAnimator.loadFromResources(GLOCK));
        assertTrue(BedrockKeyframeAnimator.loadErrors().isEmpty());
    }

    @Test
    void previewSupportsSlowMotionLoopFreezeAndFrameStepping() {
        AnimPreview.play("inspect", 2.0f, false, 0.5f);
        assertEquals(0.5f, AnimPreview.advance(1.0f, 2.0f), 1e-5f);
        AnimPreview.pause();
        assertEquals(0.5f, AnimPreview.advance(1.0f, 2.0f), 1e-5f);
        AnimPreview.step(6);
        assertEquals(0.6f, AnimPreview.timeSec(), 1e-5f);
        AnimPreview.seek(9.0f);
        assertEquals(2.0f, AnimPreview.timeSec(), 1e-5f);
        AnimPreview.resume();
        assertEquals(0.0f, AnimPreview.timeSec(), 1e-5f, "單次播放停在結尾後 resume 應從頭播");

        AnimPreview.play("walk", 0.72f, true, 1.0f);
        assertEquals(0.28f, AnimPreview.advance(1.0f, 0.72f), 1e-4f);
        AnimPreview.stop();
        assertFalse(AnimPreview.isActive());
    }
}
