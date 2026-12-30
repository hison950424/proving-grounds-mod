package com.provinggrounds.core;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * 檔案: BulletShapes.java
 * 目的: 子彈「真正會撞到」的形狀（計畫書 01 A）。TACZ 預設把柵欄、柵欄門、鐵柵欄整格忽略；改成只擋實體的部分，
 *   橫桿之間的縫隙子彈穿得過。沒有定義的方塊回傳 null（維持 TACZ 原本行為）。
 *   座標單位：像素（0～16），純函式，不依賴世界，方便單元測試（BulletShapesTest）。
 *   與計劃書的差異：鐵柵欄只算中柱（貼圖是單根直桿）；有窗的門與活板門尚未建表（維持原本行為）。
 */
public final class BulletShapes {

    private BulletShapes() {}

    private static VoxelShape box(double x0, double y0, double z0, double x1, double y1, double z1) {
        return Shapes.box(x0 / 16, y0 / 16, z0 / 16, x1 / 16, y1 / 16, z1 / 16);
    }

    @Nullable
    public static VoxelShape shape(BlockState state) {
        if (state.getBlock() instanceof FenceBlock) return fence(
            state.getValue(FenceBlock.NORTH), state.getValue(FenceBlock.EAST), state.getValue(FenceBlock.SOUTH), state.getValue(FenceBlock.WEST));
        if (state.getBlock() instanceof FenceGateBlock) return fenceGate(
            state.getValue(FenceGateBlock.FACING), state.getValue(BlockStateProperties.OPEN));
        if (state.getBlock() instanceof IronBarsBlock && state.getBlock().getClass() == IronBarsBlock.class) return ironBars();
        // 墓碑沒有碰撞箱（人可穿過），但子彈與投擲物照舊會被它擋下（維持原本的掩體與反彈行為）
        if (state.getBlock() instanceof com.provinggrounds.block.TombstoneBlock) return com.provinggrounds.block.TombstoneBlock.hitShape();
        return DoorHoles.shape(state); // 有窗洞的門與活板門（計劃書 01）
    }

    /** 柵欄：中柱 6～10 像素＋朝連接方向的兩條橫桿（y 6～9、12～15，寬 2 像素）。 */
    public static VoxelShape fence(boolean north, boolean east, boolean south, boolean west) {
        VoxelShape s = box(6, 0, 6, 10, 16, 10);
        if (north) s = Shapes.or(s, box(7, 6, 0, 9, 9, 6), box(7, 12, 0, 9, 15, 6));
        if (south) s = Shapes.or(s, box(7, 6, 10, 9, 9, 16), box(7, 12, 10, 9, 15, 16));
        if (west) s = Shapes.or(s, box(0, 6, 7, 6, 9, 9), box(0, 12, 7, 6, 15, 9));
        if (east) s = Shapes.or(s, box(10, 6, 7, 16, 9, 9), box(10, 12, 7, 16, 15, 9));
        return s;
    }

    /** 柵欄門：兩側立柱（高 5～16）加兩條橫桿；開啟時只剩立柱。facing 為南北時門沿 X 軸展開。 */
    public static VoxelShape fenceGate(Direction facing, boolean open) {
        boolean alongX = facing.getAxis() == Direction.Axis.Z;
        VoxelShape s;
        if (alongX) {
            s = Shapes.or(box(0, 5, 7, 2, 16, 9), box(14, 5, 7, 16, 16, 9));
            if (!open) s = Shapes.or(s, box(2, 6, 7, 14, 9, 9), box(2, 12, 7, 14, 15, 9));
        } else {
            s = Shapes.or(box(7, 5, 0, 9, 16, 2), box(7, 5, 14, 9, 16, 16));
            if (!open) s = Shapes.or(s, box(7, 6, 2, 9, 9, 14), box(7, 12, 2, 9, 15, 14));
        }
        return s;
    }

    /** 鐵柵欄：貼圖是單根直桿，只算中柱。 */
    public static VoxelShape ironBars() {
        return box(7, 0, 7, 9, 16, 9);
    }
}
