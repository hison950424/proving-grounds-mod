package com.provinggrounds.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2026-12 實機回饋：開鏡到位保留倍鏡完整外部造型（只削內部鏡筒），視差殘影限制在鏡框內並逐幀平滑。
 */
class V097ScopeRimExteriorTest {

    private static final Path RES = Path.of("src/main/resources");
    private static final Path MODELS = RES.resolve("assets/provinggrounds/models/item");
    private static final String[] HIGH = {"scope_2x", "scope_4x", "scope_6x", "scope_8x"};

    private static JsonObject json(Path p) throws Exception {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static int solidParts(String model) throws Exception {
        int n = 0;
        for (JsonElement e : json(MODELS.resolve(model + ".json")).getAsJsonArray("elements")) {
            if (!e.getAsJsonObject().has("light_emission")) n++;
        }
        return n;
    }

    @Test
    void adsVariantKeepsMostOfTheExterior() throws Exception {
        for (String aid : HIGH) {
            String full = AttachmentModelIndex.mountedModel("m416", aid);
            int fullParts = solidParts(full);
            int adsParts = solidParts(AdsOpticTier.rimModel(full)) - 16;   // 扣掉 16 段薄框
            assertTrue(adsParts >= fullParts * 0.6, aid + " 外部零件保留太少：" + adsParts + "/" + fullParts);
            assertTrue(adsParts < fullParts, aid + " 內部鏡筒要削掉／拿掉");
        }
    }

    @Test
    void rimReliefMatchesWeaponJson() throws Exception {
        JsonObject rim = json(RES.resolve("data/provinggrounds/weapons/m416.json")).getAsJsonObject("sockets").getAsJsonObject("optic_rim");
        for (String aid : HIGH) {
            JsonArray r = rim.getAsJsonArray(aid);
            assertEquals(7, r.size());
            assertEquals(r.get(2).getAsFloat(), AdsOpticTier.rimReliefM(aid), 1e-4f, aid);
            ScopeRimGeometry.Rim g = ScopeRimGeometry.rimFor("m416", aid);
            assertTrue(g != null, aid + " 客戶端要從 classpath 讀得到薄框中心");
            assertEquals(8.0f, g.x(), 1e-3f, "薄框中心在槍身中線");
            assertTrue(g.innerRadius() > 0.1f && g.innerRadius() < 1.0f);
        }
        assertTrue(ScopeRimGeometry.rimFor("m416", "holo") == null);
        assertTrue(Float.isNaN(AdsOpticTier.rimReliefM("holo")));
    }

    @Test
    void displayOffsetNeverLeavesTheRim() {
        ScopeShadow s = new ScopeShadow();
        for (int i = 0; i < 200; i++) s.update(1 / 144f, 3000f, -3000f, 20f, 20f);
        assertTrue(s.displayOffset(1.0f) <= ScopeShadow.MAX_DISPLAY_OFFSET + 1e-6f);
        assertTrue(s.displayOffset(5.0f) <= ScopeShadow.MAX_DISPLAY_OFFSET + 1e-6f);
        assertTrue(s.displayOffset(1.0f) > 0.5f, "最大位移仍要看得出月牙");
    }

    @Test
    void steppedTickInputStaysSmoothPerFrame() {
        // 20Hz 階梯輸入（每 7 幀才變一次）在 144 FPS 下：相鄰兩幀的月牙變化量要小（沒有一格一格跳）
        ScopeShadow s = new ScopeShadow();
        float prev = 0f, maxJump = 0f;
        for (int f = 0; f < 144; f++) {
            float strafe = ((f / 7) % 2 == 0) ? 2.6f : 0.6f;
            s.update(1 / 144f, 0f, 0f, strafe, 0f);
            float now = s.displayOffset(1.0f);
            if (f > 20) maxJump = Math.max(maxJump, Math.abs(now - prev));
            prev = now;
        }
        assertTrue(maxJump < 0.05f, "逐幀變化要連續：" + maxJump);
    }
}
