package com.provinggrounds.core;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 方塊破壞設定表（第 41 批）：字串解析、類別預設與「有耐久就一定有類別」。標籤在單測載入不到，標籤類方塊要進遊戲確認。 */
class BlockBreakRulesTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void maskParsing() {
        assertEquals(BlockBreakRules.BR, BlockBreakRules.parseMask("br"));
        assertEquals(BlockBreakRules.ALL, BlockBreakRules.parseMask("all"));
        assertEquals(BlockBreakRules.NONE, BlockBreakRules.parseMask("none"));
        assertEquals(BlockBreakRules.TDM | BlockBreakRules.GK, BlockBreakRules.parseMask("TDM, gk"));
        assertEquals(BlockBreakRules.ARENA, BlockBreakRules.parseMask("arena"));
        assertEquals("br,gk", BlockBreakRules.maskText(BlockBreakRules.BR | BlockBreakRules.GK));
    }

    @Test
    void categoryDefaultsRoundTrip() {
        Map<BlockBreakRules.Cat, Integer> m = BlockBreakRules.parseCategories(BlockBreakRules.defaultCategoryLines());
        for (BlockBreakRules.Cat c : BlockBreakRules.Cat.values()) assertEquals(c.defaultMask, m.get(c), c.name());
        // 預設：只有強化玻璃開放給團隊模式，其餘只有大逃殺
        assertEquals(BlockBreakRules.ALL, m.get(BlockBreakRules.Cat.REINFORCED_GLASS));
        assertEquals(BlockBreakRules.BR, m.get(BlockBreakRules.Cat.PLANT));
        assertEquals(BlockBreakRules.BR, m.get(BlockBreakRules.Cat.SNOW_ICE));
    }

    @Test
    void categoryLinesOverrideDefaults() {
        Map<BlockBreakRules.Cat, Integer> m = BlockBreakRules.parseCategories(List.of("plant=none", "wood = br,dom", "亂寫", "unknown=all"));
        assertEquals(BlockBreakRules.NONE, m.get(BlockBreakRules.Cat.PLANT));
        assertEquals(BlockBreakRules.BR | BlockBreakRules.DOM, m.get(BlockBreakRules.Cat.WOOD));
        assertEquals(BlockBreakRules.BR, m.get(BlockBreakRules.Cat.EARTH));
    }

    @Test
    void overrideParsing() {
        var l = BlockBreakRules.parseOverrides(List.of("minecraft:stone=br:300", "#minecraft:logs=none", "壞掉", "minecraft:dirt=br,tdm:x"));
        assertEquals(2, l.size());
        assertFalse(l.get(0).tag());
        assertEquals(300f, l.get(0).hp());
        assertEquals(BlockBreakRules.BR, l.get(0).mask());
        assertTrue(l.get(1).tag());
        assertEquals(BlockBreakRules.NONE, l.get(1).mask());
    }

    @Test
    void sampleCategories() {
        assertEquals(BlockBreakRules.Cat.EARTH, BlockBreakRules.categoryOf(Blocks.GRAVEL.defaultBlockState()));
        assertEquals(BlockBreakRules.Cat.SNOW_ICE, BlockBreakRules.categoryOf(Blocks.SNOW_BLOCK.defaultBlockState()));
        assertEquals(BlockBreakRules.Cat.SNOW_ICE, BlockBreakRules.categoryOf(Blocks.BLUE_ICE.defaultBlockState()));
        assertEquals(BlockBreakRules.Cat.PLANT, BlockBreakRules.categoryOf(Blocks.TORCH.defaultBlockState()));
        assertEquals(BlockBreakRules.Cat.PLANT, BlockBreakRules.categoryOf(Blocks.DANDELION.defaultBlockState()));
        assertEquals(BlockBreakRules.Cat.LIGHT, BlockBreakRules.categoryOf(Blocks.GLOWSTONE.defaultBlockState()));
        assertNull(BlockBreakRules.categoryOf(Blocks.STONE.defaultBlockState()));
        assertNull(BlockBreakRules.categoryOf(Blocks.IRON_BLOCK.defaultBlockState()));
        assertNull(BlockBreakRules.categoryOf(Blocks.CHEST.defaultBlockState()));
    }

    @Test
    void hardnessValues() {
        assertEquals(BlockDurability.PLANT_HP, BlockDurability.hardnessOf(Blocks.TORCH.defaultBlockState()));
        assertEquals(60f, BlockDurability.hardnessOf(Blocks.SNOW_BLOCK.defaultBlockState()));
        assertEquals(100f, BlockDurability.hardnessOf(Blocks.ICE.defaultBlockState()));
        assertEquals(0f, BlockDurability.hardnessOf(Blocks.STONE.defaultBlockState()));
    }

    /** 有耐久的方塊一定要有類別（否則模式開關管不到它），沒有類別的方塊耐久一定是 0。 */
    @Test
    void everyDurableBlockHasCategory() {
        for (Block b : BuiltInRegistries.BLOCK) {
            BlockState s = b.defaultBlockState();
            float hp = BlockDurability.hardnessOf(s);
            BlockBreakRules.Cat c = BlockBreakRules.categoryOf(s);
            if (hp > 0) assertNotNull(c, "有耐久卻沒類別：" + BuiltInRegistries.BLOCK.getKey(b));
        }
    }
}
