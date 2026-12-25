package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.ai.AiCover.CoverTier;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** AI 掩體分級與假掩體排除：AI 站在原點，掩體在南側（+Z）一格，敵人在南方 15 格。 */
class AiCoverTest {

    private static final Vec3 FEET = new Vec3(0.5, 0, 0.5);
    private static final Vec3 EYE = new Vec3(0.5, 1.6, 15.5);
    private static Entity self;

    @BeforeAll
    static void boot() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // 射線只需要一個實體物件來問碰撞形狀，不跑建構子
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        self = (Entity) ((sun.misc.Unsafe) f.get(null)).allocateInstance(Body.class);
        Field position = Entity.class.getDeclaredField("position");
        position.setAccessible(true);
        position.set(self, FEET);
    }

    /** 沒有同步資料的假實體。 */
    private static final class Body extends Marker {
        private Body() { super(null, null); }
        @Override public boolean isDescending() { return false; }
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

    private static CoverTier tier(World w) { return AiCover.tierAt(w, FEET, EYE, 2.0, 1.27); }

    @Test
    void solidWallIsFullCover() {
        World w = new World().put(0, 0, 1, Blocks.STONE).put(0, 1, 1, Blocks.STONE);
        assertEquals(CoverTier.TIER_2_FULL, tier(w));
        assertTrue(AiCover.full(w, new BlockPos(0, 0, 1)));
    }

    @Test
    void lowWallNeedsAboutOneAndHalfBlocks() {
        assertEquals(CoverTier.NONE, tier(new World().put(0, 0, 1, Blocks.STONE)), "只有一格高：蹲著也會露頭");
        assertEquals(CoverTier.TIER_1_CROUCH,
            tier(new World().put(0, 0, 1, Blocks.STONE).put(0, 1, 1, Blocks.STONE_SLAB)));
    }

    @Test
    void fakeCoverIsRejected() {
        for (Block b : new Block[] { Blocks.STONE_SLAB, Blocks.STONE_STAIRS, Blocks.OAK_FENCE, Blocks.COBBLESTONE_WALL,
            Blocks.OAK_TRAPDOOR, Blocks.OAK_DOOR, Blocks.GLASS, Blocks.GRAY_STAINED_GLASS, Blocks.GLASS_PANE, Blocks.IRON_BARS }) {
            World w = new World().put(0, 0, 1, b).put(0, 1, 1, b);
            assertEquals(CoverTier.NONE, tier(w), b.toString());
            assertFalse(AiCover.full(w, new BlockPos(0, 0, 1)), b.toString());
        }
    }

    @Test
    void leavesOnlyBlockSight() {
        World w = new World().put(0, 0, 1, Blocks.OAK_LEAVES).put(0, 1, 1, Blocks.OAK_LEAVES);
        assertEquals(CoverTier.TIER_0_LOS_ONLY, tier(w));
        assertFalse(AiCover.has(w, FEET, EYE, 2.0, CoverTier.TIER_1_CROUCH));
    }

    @Test
    void coverOnTheWrongSideDoesNotCount() {
        World w = new World().put(0, 0, -1, Blocks.STONE).put(0, 1, -1, Blocks.STONE);
        assertEquals(CoverTier.NONE, tier(w));
    }

    @Test
    void fanCheckCatchesEnemySidestep() {
        // 站在一柱寬掩體的邊緣：正面擋得住，敵人橫移一步就看得到；貼在正中間則兩種都擋得住
        Vec3 near = new Vec3(0.85, 1.6, 2.6), edge = new Vec3(0.85, 0, 0.5);
        World pillar = new World().put(0, 0, 1, Blocks.STONE).put(0, 1, 1, Blocks.STONE);
        assertTrue(AiCover.blocked(pillar, self, near, edge.add(0, 1.27, 0)));
        assertFalse(AiCover.fanBlocked(pillar, self, edge, near, 1.27));
        assertTrue(AiCover.fanBlocked(pillar, self, FEET, new Vec3(0.5, 1.6, 2.6), 1.27));
        World wall = new World();
        for (int x = -2; x <= 2; x++) wall.put(x, 0, 1, Blocks.STONE).put(x, 1, 1, Blocks.STONE);
        assertTrue(AiCover.fanBlocked(wall, self, edge, near, 1.27));
    }

    @Test
    void shieldedNeedsEveryThreatBlocked() {
        World w = new World();
        for (int x = -2; x <= 2; x++) w.put(x, 0, 1, Blocks.STONE).put(x, 1, 1, Blocks.STONE);
        assertTrue(AiCover.shielded(w, self, FEET, List.of()));
        assertTrue(AiCover.shielded(w, self, FEET, List.of(EYE)));
        assertFalse(AiCover.shielded(w, self, FEET, List.of(EYE, new Vec3(0.5, 1.6, -14.5))), "背後還有一個看得到的敵人");
    }

    @Test
    void rayBudgetResetsEveryTick() {
        AiRayBudget rays = new AiRayBudget();
        assertTrue(rays.available(100));
        rays.spend(100, AiConfig.rayBudget() - 1);
        assertTrue(rays.available(100));
        rays.spend(100, 3);
        assertFalse(rays.available(100));
        assertTrue(rays.available(101));
    }

    @Test
    void oneBlockWallHidesDownedBodyButNotCrouching() {
        World w = new World().put(0, 0, 1, Blocks.STONE);
        assertTrue(AiCover.hidesDowned(w, FEET, EYE, 2.0), "倒地爬行一格高就夠");
        assertFalse(AiCover.has(w, FEET, EYE, 2.0, CoverTier.TIER_1_CROUCH), "蹲著會露頭");
        assertFalse(AiCover.hidesDowned(new World().put(0, 0, 1, Blocks.OAK_FENCE), FEET, EYE, 2.0), "柵欄不算");
    }

    @Test
    void downedBodyNeedsEveryThreatBlocked() {
        World w = new World().put(0, 0, 1, Blocks.STONE).put(0, 1, 1, Blocks.STONE);
        assertTrue(AiCover.shieldedDowned(w, self, FEET, List.of(EYE)));
        assertFalse(AiCover.shieldedDowned(w, self, FEET, List.of(EYE, new Vec3(15.5, 1.6, 0.5))), "側面還有人看得到");
        assertTrue(AiCover.shieldedDowned(w, self, FEET, List.of()), "沒有已知威脅");
    }
}
