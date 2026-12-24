package com.provinggrounds.special;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: SpecialBatchTwoTest.java  目的: 批 14（攻擊、控場類 16 種）：次數、投擲規格、炸彈包計次、水泥牆格子、絆線與陷阱的幾何、資源。 */
class SpecialBatchTwoTest {

    private static final List<SpecialType> NEW = List.of(SpecialType.BOMB_PACK, SpecialType.DRAGON_BOMB, SpecialType.CHICKEN_STRIKE,
        SpecialType.BLACK_HOLE, SpecialType.FREEZE_BOMB, SpecialType.FIRE_WALL, SpecialType.STATIC_COIL, SpecialType.SONIC_BOMB,
        SpecialType.SLOW_BALL, SpecialType.STINK_BOMB, SpecialType.ACID_RAIN, SpecialType.SNOW_STORM, SpecialType.QUICK_CEMENT,
        SpecialType.FLASH_TRIPWIRE, SpecialType.QUAKE_TRIPWIRE, SpecialType.ROOT_TRIPWIRE);

    @Test
    void appendedAfterBatchOne() {
        assertEquals(68, SpecialType.PHASE_TUNNEL.ordinal());
        for (int i = 0; i < NEW.size(); i++) assertEquals(69 + i, NEW.get(i).ordinal(), NEW.get(i).id);
    }

    @Test
    void useCounts() {
        for (SpecialType t : NEW) {
            int want = t == SpecialType.BOMB_PACK || t.isTripwire() ? 4
                : Set.of(SpecialType.STATIC_COIL, SpecialType.STINK_BOMB, SpecialType.DRAGON_BOMB, SpecialType.SLOW_BALL).contains(t) ? 2 : 1;
            assertEquals(want, t.maxUses(), t.id);
        }
    }

    @Test
    void bombPackCountsThrowAndDetonate() {
        SpecialType b = SpecialType.BOMB_PACK;
        assertEquals(3, SpecialUse.usesAfter(b, 4, false));
        assertEquals(2, SpecialUse.usesAfter(b, 3, true));
        assertEquals(1, SpecialUse.usesAfter(b, 2, false));
        assertEquals(0, SpecialUse.usesAfter(b, 1, true));
        assertEquals(3, SpecialUse.usesAfter(b, 3, false), "炸彈沒引爆就消失，重丟不扣次數");
        assertEquals(1, SpecialUse.usesAfter(b, 1, false));
        assertEquals(1, SpecialUse.usesAfter(SpecialType.DASH, 2, false));
    }

    @Test
    void thrownItemsHaveSpeedAndRange() {
        for (SpecialType t : NEW) {
            boolean area = t == SpecialType.ACID_RAIN || t == SpecialType.SNOW_STORM;
            boolean click = area || t == SpecialType.FIRE_WALL || t == SpecialType.CHICKEN_STRIKE;
            assertEquals(!click, SpecialPreviewSpec.isThrowable(t), t.id);
            assertEquals(!click, SpecialPreviewSpec.throwSpeed(t) > 0, t.id);
            assertEquals(area, SpecialPreviewSpec.profileOf(t) == null, t.id);
        }
    }

    @Test
    void cementWallIsFourWideWithoutGaps() {
        assertEquals(4, AssaultSpecials.cementCells(10, 20.5, 0, 1).size(), "正對方塊線");
        for (int deg = 0; deg < 360; deg += 7) {
            double a = Math.toRadians(deg);
            Set<Long> cells = AssaultSpecials.cementCells(0.5, 0.5, Math.cos(a), Math.sin(a));
            assertTrue(cells.contains(BlockPos.asLong(0, 0, 0)));
            assertTrue(cells.size() >= 4 && cells.size() <= 8, deg + " 度：" + cells.size());
            for (long c : cells) { // 每一格都跟另一格共用一面，中間沒有斜縫
                int x = BlockPos.getX(c), z = BlockPos.getZ(c);
                assertTrue(cells.contains(BlockPos.asLong(x + 1, 0, z)) || cells.contains(BlockPos.asLong(x - 1, 0, z))
                    || cells.contains(BlockPos.asLong(x, 0, z + 1)) || cells.contains(BlockPos.asLong(x, 0, z - 1)), deg + " 度");
            }
        }
    }

    @Test
    void trapGeometry() {
        assertEquals(0, TrapRules.segmentDistance(5, 0, 0, 0, 10, 0), 1e-9, "一 tick 內衝過去也算碰到");
        assertEquals(3, TrapRules.segmentDistance(13, 0, 0, 0, 10, 0), 1e-9);
        assertEquals(2, TrapRules.pointSegment(new Vec3(5, 2, 0), Vec3.ZERO, new Vec3(10, 0, 0)), 1e-9);
        assertEquals(1, TrapRules.pointSegment(new Vec3(1, 0, 0), Vec3.ZERO, Vec3.ZERO), 1e-9);
    }

    @Test
    void revealedList() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        String list = TrapRules.add("", a);
        assertTrue(TrapRules.revealedTo(list, a));
        assertFalse(TrapRules.revealedTo(list, b));
        assertEquals(list, TrapRules.add(list, a));
        assertTrue(TrapRules.revealedTo(TrapRules.add(list, b), b));
        assertTrue(TrapRules.revealedTo(TrapRules.EVERYONE, b));
    }

    @Test
    void backupFlashDependsOnFacing() {
        Vec3 look = new Vec3(0, 0, 1);
        assertEquals(80, Tripwires.blindTicks(new Vec3(0, 0, 3), look));
        assertEquals(45, Tripwires.blindTicks(new Vec3(3, 0, 0), look));
        assertEquals(0, Tripwires.blindTicks(new Vec3(0, 0, -3), look));
    }

    @Test
    void resources() throws IOException {
        JsonObject zh = json("assets/provinggrounds/lang/zh_tw.json"), en = json("assets/provinggrounds/lang/en_us.json");
        for (SpecialType t : NEW) {
            String key = "item.provinggrounds." + t.id;
            assertEquals(t.zh, zh.get(key).getAsString());
            assertEquals(t.desc, zh.get(key + ".desc").getAsString());
            assertEquals(t.en, en.get(key).getAsString());
            String tex = json("assets/provinggrounds/models/item/" + t.id + ".json").getAsJsonObject("textures").get("layer0").getAsString();
            assertNotNull(url("assets/provinggrounds/textures/" + tex.substring(tex.indexOf(':') + 1) + ".png"), "缺貼圖：" + t.id);
        }
        for (String key : List.of("effect.provinggrounds.blizzard", "entity.provinggrounds.boom_melon")) assertTrue(zh.has(key) && en.has(key), key);
        assertNotNull(url("assets/provinggrounds/textures/mob_effect/blizzard.png"));
    }

    private static java.net.URL url(String path) { return SpecialBatchTwoTest.class.getClassLoader().getResource(path); }

    private static JsonObject json(String path) throws IOException {
        try (InputStream in = SpecialBatchTwoTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
