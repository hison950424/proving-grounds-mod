package com.provinggrounds.gun;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V076AdsKeyModeTest.java
 * 目的: 「按住開鏡」與「點一下開鏡」按鍵互斥（最多一個有綁定，可兩者皆未綁定）與兩種開鏡模式的邏輯。
 */
class V076AdsKeyModeTest {

    private static final String RIGHT = "key.mouse.right|NONE";
    private static final String UNBOUND = "key.keyboard.unknown|NONE";
    private static final String KEY_Q = "key.keyboard.q|NONE";

    // ---------- 互斥 ----------

    @Test
    void resolveOnlyClearsWhenBothBound() {
        assertEquals(AdsKeyExclusivity.Clear.NONE, AdsKeyExclusivity.resolve(true, false, true, false));
        assertEquals(AdsKeyExclusivity.Clear.NONE, AdsKeyExclusivity.resolve(false, true, false, true));
        assertEquals(AdsKeyExclusivity.Clear.NONE, AdsKeyExclusivity.resolve(false, false, true, true), "兩者皆未綁定是允許的");
    }

    @Test
    void resolveKeepsTheOneJustChanged() {
        assertEquals(AdsKeyExclusivity.Clear.HOLD, AdsKeyExclusivity.resolve(true, true, false, true), "剛改點一下開鏡 → 清掉按住開鏡");
        assertEquals(AdsKeyExclusivity.Clear.TOGGLE, AdsKeyExclusivity.resolve(true, true, true, false), "剛改按住開鏡 → 清掉點一下開鏡");
        assertEquals(AdsKeyExclusivity.Clear.TOGGLE, AdsKeyExclusivity.resolve(true, true, false, false), "沒改（設定檔兩個都有）→ 保留預設的按住開鏡");
        assertEquals(AdsKeyExclusivity.Clear.TOGGLE, AdsKeyExclusivity.resolve(true, true, true, true));
    }

    @Test
    void trackerDetectsWhichBindingThePlayerChanged() {
        AdsKeyExclusivity.Tracker t = new AdsKeyExclusivity.Tracker();
        // 預設：按住開鏡＝右鍵、點一下開鏡未綁定
        assertEquals(AdsKeyExclusivity.Clear.NONE, t.update(RIGHT, true, UNBOUND, false));
        // 玩家把點一下開鏡綁到 Q → 按住開鏡被清空
        assertEquals(AdsKeyExclusivity.Clear.HOLD, t.update(RIGHT, true, KEY_Q, true));
        t.accept(UNBOUND, KEY_Q);
        assertEquals(AdsKeyExclusivity.Clear.NONE, t.update(UNBOUND, false, KEY_Q, true), "清空後狀態穩定，不會一直清");
        // 玩家再把按住開鏡綁回右鍵 → 點一下開鏡被清空
        assertEquals(AdsKeyExclusivity.Clear.TOGGLE, t.update(RIGHT, true, KEY_Q, true));
        t.accept(RIGHT, UNBOUND);
        assertEquals(AdsKeyExclusivity.Clear.NONE, t.update(RIGHT, true, UNBOUND, false));
        // 兩個都清成未綁定也允許
        assertEquals(AdsKeyExclusivity.Clear.NONE, t.update(UNBOUND, false, UNBOUND, false));
    }

    @Test
    void trackerFirstSeenBothBoundKeepsHold() {
        AdsKeyExclusivity.Tracker t = new AdsKeyExclusivity.Tracker();
        assertEquals(AdsKeyExclusivity.Clear.TOGGLE, t.update(RIGHT, true, KEY_Q, true), "開遊戲時設定檔兩個都有 → 保留按住開鏡");
    }

    @Test
    void neverBothBoundAfterEnforcement() {
        AdsKeyExclusivity.Tracker t = new AdsKeyExclusivity.Tracker();
        String[] keys = {RIGHT, KEY_Q, "key.keyboard.e|NONE", UNBOUND};
        String hold = RIGHT, toggle = UNBOUND;
        t.update(hold, true, toggle, false);
        for (int i = 0; i < 64; i++) {
            if (i % 2 == 0) hold = keys[(i * 7) % keys.length]; else toggle = keys[(i * 5 + 1) % keys.length];
            AdsKeyExclusivity.Clear c = t.update(hold, !hold.equals(UNBOUND), toggle, !toggle.equals(UNBOUND));
            if (c == AdsKeyExclusivity.Clear.HOLD) hold = UNBOUND;
            if (c == AdsKeyExclusivity.Clear.TOGGLE) toggle = UNBOUND;
            if (c != AdsKeyExclusivity.Clear.NONE) t.accept(hold, toggle);
            assertFalse(!hold.equals(UNBOUND) && !toggle.equals(UNBOUND), "第 " + i + " 步兩個都有綁定");
        }
    }

    // ---------- 兩種開鏡模式 ----------

    @Test
    void holdModeFollowsKey() {
        AdsInputState s = new AdsInputState();
        assertTrue(s.update(true, 0, false), "按住就開鏡");
        assertTrue(s.update(true, 0, false));
        assertFalse(s.update(false, 0, false), "放開立即收鏡");
    }

    @Test
    void toggleModeLatchesUntilPressedAgain() {
        AdsInputState s = new AdsInputState();
        assertTrue(s.update(false, 1, false), "按一下進入開鏡");
        for (int i = 0; i < 20; i++) assertTrue(s.update(false, 0, false), "放開後持續開鏡");
        assertFalse(s.update(false, 1, false), "再按一下收鏡");
        assertFalse(s.update(false, 0, false));
        assertFalse(s.update(false, 2, false), "同一 tick 連按兩下＝開了又關");
    }

    @Test
    void toggleCancelledBySprintReloadOrSwitch() {
        AdsInputState s = new AdsInputState();
        s.update(false, 1, false);
        assertTrue(s.toggled());
        assertFalse(s.update(false, 0, true), "衝刺／換彈／切槍解除開鏡");
        assertFalse(s.update(false, 0, false), "解除後不會自己回來");
        s.update(false, 1, false);
        assertFalse(s.update(false, 1, true), "解除那一 tick 的點擊一併丟掉");
        assertFalse(s.toggled());
    }

    @Test
    void cancelDoesNotOverrideHeldKey() {
        AdsInputState s = new AdsInputState();
        assertTrue(s.update(true, 0, true), "按住開鏡由呼叫端的換彈／抬槍條件擋下，這裡只回報按鍵狀態");
    }

    // ---------- 資源 ----------

    @Test
    void keyNamesTranslated() throws IOException {
        for (String lang : new String[] {"en_us", "zh_tw"}) {
            String json = read("assets/provinggrounds/lang/" + lang + ".json");
            assertTrue(json.contains("\"key.provinggrounds.ads_hold\""), lang + " 缺按住開鏡");
            assertTrue(json.contains("\"key.provinggrounds.ads_toggle\""), lang + " 缺點一下開鏡");
        }
    }

    static String read(String path) throws IOException {
        try (InputStream in = V076AdsKeyModeTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
