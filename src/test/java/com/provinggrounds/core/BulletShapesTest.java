package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class BulletShapesTest {

    private static boolean hit(VoxelShape s, Vec3 from, Vec3 to) {
        return s.clip(from, to, BlockPos.ZERO) != null;
    }

    @Test
    void fenceGapBetweenRailsIsOpenAndPostAndRailsAreSolid() {
        VoxelShape f = BulletShapes.fence(false, true, false, true); // 東西相連
        // 沿 Z 軸穿過橫桿間的縫（y=10.5/16、x=2/16）：穿過
        assertNull(f.clip(new Vec3(0.125, 10.5 / 16, -1), new Vec3(0.125, 10.5 / 16, 2), BlockPos.ZERO));
        // 打在橫桿上（y=7/16）
        assertNotNull(f.clip(new Vec3(0.125, 7.5 / 16, -1), new Vec3(0.125, 7.5 / 16, 2), BlockPos.ZERO));
        // 打在中柱
        assertNotNull(f.clip(new Vec3(0.5, 0.5, -1), new Vec3(0.5, 0.5, 2), BlockPos.ZERO));
        // 橫桿下方（y=0.2）穿過
        assertNull(f.clip(new Vec3(0.2, 0.2, -1), new Vec3(0.2, 0.2, 2), BlockPos.ZERO));
    }

    @Test
    void closedGateHasRailsOpenGateOnlyPosts() {
        VoxelShape closed = BulletShapes.fenceGate(Direction.NORTH, false);
        VoxelShape open = BulletShapes.fenceGate(Direction.NORTH, true);
        Vec3 a = new Vec3(0.5, 7.5 / 16, -1), b = new Vec3(0.5, 7.5 / 16, 2); // 穿過門中央橫桿
        assertNotNull(closed.clip(a, b, BlockPos.ZERO));
        assertNull(open.clip(a, b, BlockPos.ZERO));
        assertNotNull(open.clip(new Vec3(1 / 16.0, 0.8, -1), new Vec3(1 / 16.0, 0.8, 2), BlockPos.ZERO)); // 立柱
        // 轉 90 度（朝東）：沿 X 軸展開 → 改成 X 方向的射線才打得到中央橫桿
        VoxelShape east = BulletShapes.fenceGate(Direction.EAST, false);
        assertNotNull(east.clip(new Vec3(-1, 7.5 / 16, 0.5), new Vec3(2, 7.5 / 16, 0.5), BlockPos.ZERO));
    }

    @Test
    void ironBarsOnlyCenterRod() {
        VoxelShape bars = BulletShapes.ironBars();
        assertNotNull(bars.clip(new Vec3(0.5, 0.5, -1), new Vec3(0.5, 0.5, 2), BlockPos.ZERO));
        assertNull(bars.clip(new Vec3(0.2, 0.5, -1), new Vec3(0.2, 0.5, 2), BlockPos.ZERO));
    }
}
