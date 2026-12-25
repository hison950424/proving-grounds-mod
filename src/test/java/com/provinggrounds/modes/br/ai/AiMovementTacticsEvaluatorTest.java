package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.ai.AiDifficultyResolver.Tier;
import com.provinggrounds.modes.br.ai.AiMovementTacticsEvaluator.Skill;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static com.provinggrounds.modes.br.ai.AiMovementTacticsEvaluator.*;
import static org.junit.jupiter.api.Assertions.*;

/** AI 各強度的身法權限、冷卻、連段、拉出權重與落點檢查。 */
class AiMovementTacticsEvaluatorTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final class World implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();

        World put(int x, int y, int z, Block block) {
            blocks.put(new BlockPos(x, y, z), block.defaultBlockState());
            return this;
        }

        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    @Test
    void skillsCooldownsAndCombosFollowTier() {
        int[] cooldown = { 120, 80, 50, 30 }, combo = { 1, 1, 2, 3 }, dive = { 0, 35, 65, 90 }, jump = { 0, 0, 40, 75 };
        Tier[] tiers = { Tier.WEAK, Tier.MEDIUM, Tier.STRONG, Tier.NIGHTMARE };
        for (int i = 0; i < tiers.length; i++) {
            assertEquals(cooldown[i], cooldownTicks(tiers[i]));
            assertEquals(combo[i], maxCombo(tiers[i]));
            assertEquals(dive[i], retreatDiveChance(tiers[i]));
            assertEquals(jump[i], peekWallJumpChance(tiers[i]));
        }
        for (Skill s : Skill.values()) {
            assertEquals(s == Skill.CLIMB, unlocked(Tier.WEAK, s));
            assertEquals(s == Skill.CLIMB || s == Skill.PEEK || s == Skill.DIVE, unlocked(Tier.MEDIUM, s));
            assertTrue(unlocked(Tier.STRONG, s));
            assertTrue(unlocked(Tier.NIGHTMARE, s));
        }
        assertFalse(canUse(Tier.MEDIUM, Skill.PEEK, 79, false));
        assertTrue(canUse(Tier.MEDIUM, Skill.PEEK, 80, false));
        assertTrue(canUse(Tier.STRONG, Skill.WALL_JUMP, 0, true), "連段的後續動作不看冷卻");
        assertFalse(canUse(Tier.MEDIUM, Skill.WALL_JUMP, 999, true), "連段也不能用沒學會的招");
    }

    @Test
    void climbLimits() {
        assertEquals(WEAK_CLIMB, climbLimit(Tier.WEAK, 120, false, false));
        assertEquals(0, climbLimit(Tier.WEAK, 119, false, false));
        assertEquals(0, climbLimit(Tier.WEAK, 999, true, false), "弱級交戰中不翻牆");
        assertEquals(FULL_CLIMB, climbLimit(Tier.WEAK, 0, true, true), "被困住時一定翻得出來");
        assertEquals(FULL_CLIMB, climbLimit(Tier.MEDIUM, 0, false, false), "平常趕路不受冷卻限制");
        assertEquals(0, climbLimit(Tier.MEDIUM, 79, true, false));
        assertEquals(FULL_CLIMB, climbLimit(Tier.NIGHTMARE, 30, true, false));
    }

    @Test
    void divePurposes() {
        assertFalse(diveAllowed(Tier.WEAK, true, false));
        assertTrue(diveAllowed(Tier.MEDIUM, true, false));
        assertFalse(diveAllowed(Tier.MEDIUM, false, false), "中級只能拿飛撲撤退");
        assertTrue(diveAllowed(Tier.STRONG, false, false));
        assertFalse(diveAllowed(Tier.STRONG, false, true));
        assertTrue(diveAllowed(Tier.NIGHTMARE, false, true));
    }

    @Test
    void cornerPeekWeights() {
        for (Tier t : Tier.values()) {
            for (boolean near : new boolean[] { true, false }) {
                int[] w = AiCornerPeek.weights(t, near);
                assertEquals(AiCornerPeek.Variant.values().length, w.length);
                assertEquals(100, Arrays.stream(w).sum());
            }
        }
        assertEquals(100, AiCornerPeek.weights(Tier.WEAK, true)[0]);
        assertEquals(0, AiCornerPeek.weights(Tier.MEDIUM, true)[AiCornerPeek.Variant.JUMP_DIVE.ordinal()]);
    }

    @Test
    void sideYawTurnsBetween45And65() {
        assertEquals(45f, sideYaw(0, 1, 0), 1e-4f);
        assertEquals(65f, sideYaw(0, 1, 1), 1e-4f);
        assertEquals(-55f, sideYaw(0, -1, 0.5), 1e-4f);
    }

    @Test
    void landingNeedsSafeGround() {
        Vec3 at = new Vec3(0.5, 10, 0.5);
        assertTrue(safeGround(new World().put(0, 9, 0, Blocks.STONE), at, 0));
        assertTrue(safeGround(new World().put(0, 6, 0, Blocks.STONE), at, 3));
        assertFalse(safeGround(new World().put(0, 5, 0, Blocks.STONE), at, 3), "太深");
        assertFalse(safeGround(new World().put(0, 9, 0, Blocks.LAVA).put(0, 8, 0, Blocks.STONE), at, 3));
        assertFalse(safeGround(new World().put(0, 9, 0, Blocks.MAGMA_BLOCK), at, 3));
        assertFalse(safeGround(new World(), at, 3));
    }

    @Test
    void doorwayNeedsWallsOnBothSides() {
        World w = new World();
        for (int y = 0; y < 2; y++) w.put(-1, y, 0, Blocks.STONE).put(1, y, 0, Blocks.STONE);
        BlockPos p = new BlockPos(0, 0, 0);
        assertTrue(doorway(w, p));
        assertFalse(doorway(w.put(0, 0, 0, Blocks.STONE), p), "堵住的不是門口");
        assertFalse(doorway(new World().put(-1, 0, 0, Blocks.STONE).put(-1, 1, 0, Blocks.STONE), p));
        assertTrue(doorway(new World().put(0, 0, 0, Blocks.OAK_DOOR), p));
    }
}
