package com.provinggrounds.core;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 泥土、沙、礫石類方塊的耐久：子彈與近戰共用，比木頭（200）好打；石頭等仍打不壞。 */
class BlockDurabilityEarthTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 單元測試沒有載入標籤（dirt、sand 標籤是空的），所以只驗證不靠標籤的方塊；標籤類要進遊戲確認。 */
    @Test
    void earthBlocksWithoutTagsHaveHundredDurability() {
        assertEquals(100f, BlockDurability.hardnessOf(Blocks.GRAVEL.defaultBlockState()));
        assertEquals(100f, BlockDurability.hardnessOf(Blocks.FARMLAND.defaultBlockState()));
        assertEquals(100f, BlockDurability.hardnessOf(Blocks.DIRT_PATH.defaultBlockState()));
    }

    @Test
    void stoneClayAndSandstoneStayUnbreakable() {
        assertEquals(0f, BlockDurability.hardnessOf(Blocks.STONE.defaultBlockState()));
        assertEquals(0f, BlockDurability.hardnessOf(Blocks.CLAY.defaultBlockState()));
        assertEquals(0f, BlockDurability.hardnessOf(Blocks.SANDSTONE.defaultBlockState()));
    }
}
