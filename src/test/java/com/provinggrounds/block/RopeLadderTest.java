package com.provinggrounds.block;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: RopeLadderTest.java  目的: 戰術拋繩梯受擊規則，以及 1.20.1 的資源、標籤、戰利品路徑都接得上。 */
class RopeLadderTest {

    @Test
    void ladderHasFiftyHpSharedByAllSegments() {
        assertEquals(50, RopeLadderDamage.MAX_HP);
        assertEquals(1, RopeLadderDamage.remainingHp(50, 49), "49 點還剩 1 血，不會斷");
        assertEquals(0, RopeLadderDamage.remainingHp(50, 50), "50 點剛好斷");
        assertEquals(0, RopeLadderDamage.remainingHp(1, 400), "耐久不會變負數");
    }

    @Test
    void damageAccumulatesAcrossHitsAndSegments() {
        // 不同節被打都扣在同一條（鉤爪）血量上：輕擊 20 + 輕擊 20 + 重擊 55
        int hp = RopeLadderDamage.MAX_HP;
        hp = RopeLadderDamage.remainingHp(hp, RopeLadderDamage.toHpDamage(20f));
        assertEquals(30, hp);
        hp = RopeLadderDamage.remainingHp(hp, RopeLadderDamage.toHpDamage(20f));
        assertEquals(10, hp);
        assertEquals(0, RopeLadderDamage.remainingHp(hp, RopeLadderDamage.toHpDamage(55f)));
        // 很多發小傷害累計
        int h = RopeLadderDamage.MAX_HP, shots = 0;
        while (h > 0) { h = RopeLadderDamage.remainingHp(h, RopeLadderDamage.toHpDamage(9.4f)); shots++; }
        assertEquals(6, shots, "9 點一發，6 發（54）才歸零");
    }

    @Test
    void shownDamageRoundsAndNeverBelowOne() {
        assertEquals(1, RopeLadderDamage.toHpDamage(0f));
        assertEquals(1, RopeLadderDamage.toHpDamage(0.4f));
        assertEquals(1, RopeLadderDamage.toHpDamage(Float.NaN));
        assertEquals(12, RopeLadderDamage.toHpDamage(11.6f));
        assertEquals(55, RopeLadderDamage.toHpDamage(55f));
    }

    @Test
    void findsAnchorOnlyWithinTheSameLadder() {
        assertEquals(0, RopeLadderDamage.anchorOffset(n -> true, n -> n == 0, 15), "直接打中鉤爪");
        assertEquals(15, RopeLadderDamage.anchorOffset(n -> n <= 15, n -> n == 15, 15), "最底下那一節");
        assertEquals(-1, RopeLadderDamage.anchorOffset(n -> n < 3, n -> n == 5, 15), "中間斷開就不跨到上面那條");
        assertEquals(-1, RopeLadderDamage.anchorOffset(n -> false, n -> { throw new AssertionError("非繩梯不讀狀態"); }, 15));
    }

    @Test
    void resourcesUse1201Paths() throws IOException {
        JsonObject variants = json("assets/provinggrounds/blockstates/rope_ladder.json").getAsJsonObject("variants");
        assertEquals(8, variants.size(), "4 個方向 × 鉤爪／繩梯");
        for (String key : variants.keySet()) {
            String model = variants.getAsJsonObject(key).get("model").getAsString();
            assertModel("assets/provinggrounds/models/" + model.substring("provinggrounds:".length()) + ".json");
        }
        assertModel("assets/provinggrounds/models/item/rope_ladder.json");
        assertTrue(text("data/minecraft/tags/blocks/climbable.json").contains("provinggrounds:rope_ladder"));
        assertTrue(text("data/provinggrounds/tags/items/throwable.json").contains("provinggrounds:rope_ladder"));
        for (String table : new String[] { "pools/general", "pools/high", "pools/medical", "crates/airdrop" }) {
            assertTrue(json("data/br/loot_tables/" + table + ".json").toString().contains("provinggrounds:rope_ladder"), table);
        }
    }

    private static void assertModel(String path) throws IOException {
        JsonObject textures = json(path).getAsJsonObject("textures");
        for (String key : textures.keySet()) {
            String id = textures.get(key).getAsString().substring("provinggrounds:".length());
            assertNotNull(RopeLadderTest.class.getClassLoader().getResource("assets/provinggrounds/textures/" + id + ".png"), path + " 缺貼圖 " + id);
        }
    }

    private static JsonObject json(String path) throws IOException {
        return JsonParser.parseString(text(path)).getAsJsonObject();
    }

    private static String text(String path) throws IOException {
        try (InputStream in = RopeLadderTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "找不到 " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
