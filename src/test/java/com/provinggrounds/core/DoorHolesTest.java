package com.provinggrounds.core;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 窗洞形狀：橡木門上半（3 像素厚、沿 X 展開）。 */
class DoorHolesTest {

    private static final String OAK_TOP = "0000000000001e781e781e78000000001e781e781e7800000000000000000000";

    @Test
    void holePassesAndSolidBlocks() {
        VoxelShape s = DoorHoles.build(OAK_TOP, new AABB(0, 0, 0, 1, 1, 3 / 16.0));
        // 左窗洞中心（欄 3～6、列 3～5）：由正面往後穿過
        Vec3 from = new Vec3(5 / 16.0, 1 - 4.5 / 16.0, -1), to = new Vec3(5 / 16.0, 1 - 4.5 / 16.0, 2);
        assertNull(s.clip(from, to, net.minecraft.core.BlockPos.ZERO));
        // 門板實心處（列 0）被擋
        Vec3 f2 = new Vec3(0.5, 1 - 0.5 / 16.0, -1), t2 = new Vec3(0.5, 1 - 0.5 / 16.0, 2);
        assertNotNull(s.clip(f2, t2, net.minecraft.core.BlockPos.ZERO));
    }
}
