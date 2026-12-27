package com.provinggrounds.core;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 身法對地板門與樓梯半格空間的幾何判定：用真的方塊狀態，玩家在牆的北側（-Z）面向南。 */
class WallSurfaceTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final class World implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();

        World put(int x, int y, int z, BlockState st) {
            blocks.put(new BlockPos(x, y, z), st);
            return this;
        }

        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    private static BlockState stone() { return Blocks.STONE.defaultBlockState(); }

    private static BlockState stair(Direction facing, Half half) {
        return Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, half);
    }

    /** 開啟的地板門，貼在南側牆面上（FACING 是遠離牆的方向）。 */
    private static BlockState openTrapdoor(Direction facing) {
        return Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, facing).setValue(TrapDoorBlock.OPEN, true);
    }

    @Test
    void openTrapdoorOnAWallCountsAsPartOfThatWall() {
        World w = new World().put(0, 1, 1, stone()).put(0, 1, 0, openTrapdoor(Direction.NORTH));
        BlockPos door = new BlockPos(0, 1, 0);
        assertEquals(Direction.SOUTH, WallSurface.attachmentSide(w, door));
        assertEquals(new BlockPos(0, 1, 1), WallSurface.backingWall(w, door, 0.5, 0.5), "改以後面的方塊當牆");
        assertFalse(WallSurface.isFrontFloor(w, door), "地板門不是牆前的地面");
        assertEquals(3.0 / 16.0, WallSurface.attachmentDepth(w, 1.0, 0, -1, 0.5, 0.5, 2.0), 1.0e-6, "掛點要往外讓 3/16 格");
        assertEquals(0.0, WallSurface.attachmentDepth(w, 1.0, 0, -1, 0.5, 2.1, 3.0), 1.0e-6, "不在身體高度內不用讓");
        assertEquals(0.0, WallSurface.attachmentDepth(w, 1.0, 0, -1, 1.5, 0.5, 2.0), 1.0e-6, "不在身體寬度內不用讓");
    }

    @Test
    void unbackedOrClosedTrapdoorsKeepTheOldRules() {
        BlockPos pos = new BlockPos(0, 1, 0);
        World alone = new World().put(0, 1, 0, openTrapdoor(Direction.NORTH));
        assertEquals(pos, WallSurface.backingWall(alone, pos, 0.5, 0.5));
        World slab = new World().put(0, 1, 0, openTrapdoor(Direction.NORTH)).put(0, 1, 1, Blocks.STONE_SLAB.defaultBlockState());
        assertEquals(pos, WallSurface.backingWall(slab, pos, 0.5, 0.5), "後面比較矮，地板門自己才是牆緣");
        World closed = new World().put(0, 1, 1, stone()).put(0, 1, 0, Blocks.OAK_TRAPDOOR.defaultBlockState());
        assertNull(WallSurface.attachmentSide(closed, pos), "關著的地板門是平台");
        assertTrue(WallSurface.isFrontFloor(new World().put(0, 1, 0, stone()), pos));
    }

    private static double gap(World w, double x, double top) {
        return WallSurface.stairGapHeight(w, x, top, 1.2, 0.15);
    }

    @Test
    void halfGapBetweenStairAndBlockIsFound() {
        // 正放樓梯低階朝玩家，正上方壓一格方塊
        World upright = new World().put(0, 1, 1, stair(Direction.SOUTH, Half.BOTTOM)).put(0, 2, 1, stone());
        assertEquals(0.5, gap(upright, 0.5, 1.5), 1.0e-6);
        assertTrue(WallSurface.isStairGap(gap(upright, 0.5, 1.5)));
        // 方塊上面放倒放樓梯，缺口朝玩家
        World inverted = new World().put(0, 1, 1, stone()).put(0, 2, 1, stair(Direction.SOUTH, Half.TOP));
        assertEquals(0.5, gap(inverted, 0.5, 2.0), 1.0e-6);
        // 兩個樓梯缺口相對
        World both = new World().put(0, 1, 1, stair(Direction.SOUTH, Half.BOTTOM)).put(0, 2, 1, stair(Direction.SOUTH, Half.TOP));
        assertEquals(1.0, gap(both, 0.5, 1.5), 1.0e-6);
        assertTrue(WallSurface.isStairGap(gap(both, 0.5, 1.5)));
        // 側放：只有低的那半邊有洞
        World side = new World().put(0, 1, 1, stair(Direction.EAST, Half.BOTTOM)).put(0, 2, 1, stone());
        assertEquals(0.5, gap(side, 0.2, 1.5), 1.0e-6);
        assertEquals(0.0, gap(side, 0.8, 1.5), 1.0e-6);
    }

    @Test
    void solidBacksOpenStairsAndSlabSlitsAreNotStairGaps() {
        World back = new World().put(0, 1, 1, stair(Direction.NORTH, Half.BOTTOM)).put(0, 2, 1, stone());
        assertEquals(0.0, gap(back, 0.5, 1.5), 1.0e-6, "樓梯背面是實心的");
        World open = new World().put(0, 1, 1, stair(Direction.SOUTH, Half.BOTTOM));
        assertEquals(0.0, gap(open, 0.5, 1.5), 1.0e-6, "上面沒有東西，走一般牆緣判定");
        World slab = new World().put(0, 1, 1, stone())
            .put(0, 2, 1, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        assertTrue(WallSurface.isStairGap(gap(slab, 0.5, 2.0)), "0.88.43：半磚夾縫現在可以窺探");
        World bottom = new World().put(0, 1, 1, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM))
            .put(0, 2, 1, stone());
        assertTrue(WallSurface.isStairGap(gap(bottom, 0.5, 1.5)), "下半磚上面放方塊的縫可以窺探");
        World leaves = new World().put(0, 1, 1, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM))
            .put(0, 1, 2, Blocks.OAK_LEAVES.defaultBlockState()).put(0, 2, 1, stone());
        assertTrue(WallSurface.isStairGap(gap(leaves, 0.5, 1.5)), "縫旁的樹葉不影響");
    }
}
