package com.provinggrounds.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.client.anim.ProceduralBlendLayer;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 開鏡槍模後座依武器分級（RecoilClass）＋後座蓄力（recoilBuildup）兩階段水平偏移。
 */
class V092RecoilBuildupClassTest {

    private static final Path RES = Path.of("src/main/resources");

    private static WeaponDefinition load(String id) throws IOException {
        JsonObject obj = JsonParser.parseString(
            Files.readString(RES.resolve("data/provinggrounds/weapons/" + id + ".json"))).getAsJsonObject();
        return GunDefinitionRegistry.parseWeaponJson(id, obj);
    }

    @Test
    void buildupShotsAndRecoilClassComeFromJson() throws IOException {
        assertEquals(5, load("m416").ballisticsProfile().spray().buildupShots());
        assertEquals(3, load("glock_17").ballisticsProfile().spray().buildupShots());
        assertEquals(RecoilClass.STANDARD, load("m416").animationProfile().recoilClass());
        assertEquals(RecoilClass.STANDARD, load("glock_17").animationProfile().recoilClass());
        assertEquals(RecoilClass.HEAVY, RecoilClass.defaultFor(WeaponCategory.SR));
        assertEquals(RecoilClass.HEAVY, RecoilClass.defaultFor(WeaponCategory.DMR));
        assertEquals(RecoilClass.STANDARD, RecoilClass.defaultFor(WeaponCategory.SMG));
        assertEquals(RecoilClass.HEAVY, RecoilClass.parse("Heavy", RecoilClass.STANDARD));
        assertEquals(RecoilClass.STANDARD, RecoilClass.parse("???", RecoilClass.STANDARD));
    }

    @Test
    void profilesSurviveNetworkSync() throws IOException {
        for (String id : new String[] {"m416", "glock_17"}) {
            WeaponDefinition def = load(id);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            def.animationProfile().write(buf);
            def.ballisticsProfile().write(buf);
            assertEquals(def.animationProfile(), WeaponDefinition.AnimationProfile.read(buf));
            assertEquals(def.ballisticsProfile(), WeaponDefinition.BallisticsHeatProfile.read(buf));
            assertEquals(0, buf.readableBytes());
        }
    }

    @Test
    void m416ChargesAfterFiveShotsGlockAfterThree() throws IOException {
        for (Object[] c : new Object[][] {{"m416", 5}, {"glock_17", 3}}) {
            WeaponDefinition def = load((String) c[0]);
            int n = (Integer) c[1];
            SprayPattern.Profile p = def.ballisticsProfile().spray();
            SprayPattern.State s = null;
            for (int i = 1; i <= n; i++) {
                s = SprayPattern.fire(s, 1000L + i * 2L, p, def.fireIntervalMs()).next();
                if (i < n) assertFalse(s.charged(), c[0] + " 第 " + i + " 發還沒蓄滿");
            }
            assertEquals(1.0f, s.buildup(), 1e-6f);
            assertTrue(s.charged(), c[0] + " " + n + " 發蓄滿");
        }
    }

    @Test
    void preChargeYawIsTenPercentThenFull() throws IOException {
        WeaponDefinition def = load("m416");
        SprayPattern.Profile p = def.ballisticsProfile().spray();
        float max = p.maxHorizontalYaw();
        SprayPattern.State s = null;
        float maxBefore = 0f, maxAfter = 0f;
        for (int i = 0; i < 40; i++) {
            SprayPattern.Shot shot = SprayPattern.fire(s, 1000L + i * 2L, p, def.fireIntervalMs());
            if (i < 5) maxBefore = Math.max(maxBefore, Math.abs(shot.yaw()));
            else maxAfter = Math.max(maxAfter, Math.abs(shot.yaw()));
            s = shot.next();
        }
        assertTrue(maxBefore <= max * SprayPattern.PRE_CHARGE_YAW_SCALE + 1e-5f, "未蓄滿只有 10% 微幅：" + maxBefore);
        assertEquals(max, maxAfter, 1e-4f, "蓄滿後飄到 100% 定點");
    }

    @Test
    void coolingBelowThresholdReleasesCharge() throws IOException {
        WeaponDefinition def = load("m416");
        SprayPattern.Profile p = def.ballisticsProfile().spray();
        SprayPattern.State s = null;
        for (int i = 0; i < 6; i++) s = SprayPattern.fire(s, 1000L + i * 2L, p, def.fireIntervalMs()).next();
        assertTrue(s.charged());
        // 短暫停頓（蓄力仍在門檻以上）維持 100%
        SprayPattern.State shortPause = SprayPattern.cool(s, p.recoveryMs() * 0.3, p);
        assertTrue(shortPause.charged());
        // 冷卻到門檻以下解除
        SprayPattern.State longPause = SprayPattern.cool(s, p.recoveryMs() * 0.6, p);
        assertFalse(longPause.charged());
        assertEquals(1.0f, SprayPattern.yawScale(shortPause), 0f);
        assertEquals(SprayPattern.PRE_CHARGE_YAW_SCALE, SprayPattern.yawScale(longPause), 0f);
        // 完全回正後新一串從 0 開始
        SprayPattern.State reset = SprayPattern.settle(s, def.fireIntervalMs() + p.recoveryMs() + 1, p, def.fireIntervalMs());
        assertEquals(0f, reset.buildup(), 0f);
        assertFalse(reset.charged());
    }

    @Test
    void adsRecoilUsesSameBuildup() throws IOException {
        WeaponDefinition def = load("m416");
        SprayPattern.Profile hip = def.ballisticsProfile().spray();
        AdsRecoil r = new AdsRecoil(1234);
        long t = 0L;
        double iv = def.fireIntervalMs();
        float maxYaw = 0f;
        for (int i = 0; i < 5; i++) {
            r.onShot(t, 1.0f, hip, 1.0f, iv);
            for (int f = 0; f < 6; f++) {
                t += (long) (iv / 6.0);
                r.frame(t, (float) (iv / 6000.0));
                if (i < 4) maxYaw = Math.max(maxYaw, Math.abs(r.burstYaw())); // 第 5 發擊發後就蓄滿
            }
            if (i < 4) assertFalse(r.charged(), "開鏡第 " + (i + 1) + " 發未蓄滿");
        }
        assertTrue(r.charged(), "開鏡 5 發蓄滿");
        float adsMax = hip.maxHorizontalYaw() * AdsRecoil.YAW_SCALE;
        assertTrue(maxYaw <= adsMax * SprayPattern.PRE_CHARGE_YAW_SCALE + 1e-4f, "開鏡未蓄滿只有 10%：" + maxYaw);
        for (int i = 0; i < 30; i++) {
            r.onShot(t, 1.0f, hip, 1.0f, iv);
            for (int f = 0; f < 6; f++) {
                t += (long) (iv / 6.0);
                r.frame(t, (float) (iv / 6000.0));
                maxYaw = Math.max(maxYaw, Math.abs(r.burstYaw()));
            }
        }
        assertEquals(adsMax, maxYaw, 1e-3f, "開鏡蓄滿後恢復 100%（開鏡 60% 幅度）");
    }

    @Test
    void adsViewmodelPitchIsClassified() {
        assertTrue(RecoilClass.STANDARD.adsViewmodelPitchKeep <= 0.15f);
        assertEquals(1.0f, RecoilClass.HEAVY.adsViewmodelPitchKeep, 0f);
        assertEquals(1.0f, ProceduralBlendLayer.recoilAdsPitchScale(0.0f, 0.12f), 1e-6f, "腰射不變");
        assertEquals(0.12f, ProceduralBlendLayer.recoilAdsPitchScale(1.0f, 0.12f), 1e-6f);
        assertEquals(1.0f, ProceduralBlendLayer.recoilAdsPitchScale(1.0f, 1.0f), 1e-6f);
    }

    @Test
    void standardAdsKeepsZKickButNotPitch() throws Exception {
        var anim = com.provinggrounds.client.anim.BedrockKeyframeAnimator.loadFromResources(
            "assets/provinggrounds/animations/glock_17.animation.json");
        var idle = anim.evaluateClip("idle", 0.0f);
        var delta = ProceduralBlendLayer.fireDelta(anim, "fire", 0.03f);
        var std = ProceduralBlendLayer.Params.forGlock17(1.0f, 0.03f, 1.5f, false);
        var heavy = new ProceduralBlendLayer.Params(std.adsEase(), std.recoilSec(), std.recoilDamping(), std.shotRollDeg(),
            std.adsEyeOffsetX(), std.adsEyeOffsetY(), std.adsEyeOffsetZ(), std.reloading(), std.canted(),
            std.cantedSmooth(), std.cantedAngleDeg(), std.side(), RecoilClass.HEAVY.adsViewmodelPitchKeep);
        var still = ProceduralBlendLayer.apply(idle, std, java.util.Map.of()).get("weapon_anchor");
        var s = ProceduralBlendLayer.apply(idle, std, delta).get("weapon_anchor");
        var h = ProceduralBlendLayer.apply(idle, heavy, delta).get("weapon_anchor");
        float stdPitch = s.rotationDeg.x - still.rotationDeg.x;
        float heavyPitch = h.rotationDeg.x - still.rotationDeg.x;
        assertTrue(Math.abs(heavyPitch) > 0.1f, "高後座開鏡保留上揚：" + heavyPitch);
        assertEquals(heavyPitch * 0.12f, stdPitch, 1e-4f, "常規開鏡上揚 ≤ 15%");
        assertEquals(h.position.z - still.position.z, s.position.z - still.position.z, 1e-5f, "Z 軸抵肩後座完整保留");
    }
}
