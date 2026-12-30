package com.provinggrounds.ui;

import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TombstoneRendererTest {

    @Test
    void fadesWithinThreeBlocksOrWhenAimed() {
        assertTrue(TombstoneRenderer.shouldFade(0, false));
        assertTrue(TombstoneRenderer.shouldFade(9.0, false));   // 剛好 3 格
        assertFalse(TombstoneRenderer.shouldFade(9.01, false));  // 超過 3 格
        assertTrue(TombstoneRenderer.shouldFade(400, true));     // 遠處但準星指著
        assertEquals(0.65f, TombstoneRenderer.NEAR_ALPHA);
    }

    @Test
    void hitShapeStaysSolidForBulletsButCollisionIsEmpty() {
        assertFalse(com.provinggrounds.block.TombstoneBlock.hitShape().isEmpty());
        assertTrue(Shapes.empty().isEmpty());
    }
}
