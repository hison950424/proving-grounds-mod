package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * 檔案: DoorHoles.java
 * 目的: 計劃書 01：有窗的門與活板門，子彈只有打在窗洞上才穿過（其餘是實心板）。
 *   洞的位置由原版貼圖的透明像素逐格比對而來（16×16 位元圖，tools/png_dump.py 產生），
 *   依門板形狀（取方塊本身的碰撞外框）把貼圖鋪上去，洞以外的實心像素合併成方塊。
 *   表裡沒有的門（雲杉、樺木等沒有透明窗洞的、或模組門）回傳 null＝維持原行為。
 *   貼圖左右鏡像（門軸位置）沒有處理，只有地獄疣木活板門左右不對稱，差一兩個像素。
 */
public final class DoorHoles {

    /** key＝木種_top／bottom／trap；值＝16 列各 4 位 16 進位，位元為 1 代表該像素是洞（最高位＝最左欄）。 */
    private static final Map<String, String> HOLES = new HashMap<>();
    private static final Map<String, VoxelShape> CACHE = new HashMap<>();

    private static void put(String k, String v) { HOLES.put(k, v); }

    static {
        put("oak_top", "0000000000001e781e781e78000000001e781e781e7800000000000000000000");
        put("oak_trap", "0000000000001c381c381c3800000000000000001c381c381c38000000000000");
        put("jungle_top", "000000000000018005a00db00db00db00000000003c001800000000000000000");
        put("jungle_trap", "00000000000005a00db01db81db8000000000db00db005a00000000000000000");
        put("acacia_top", "0000000000001998199819981998199819981998199819981998199819980000");
        put("acacia_bottom", "0000199819981998199819981998199819981998199819981998000000000000");
        put("acacia_trap", "000000000000318c318c318c318c318c318c318c318c318c318c000000000000");
        put("mangrove_trap", "0000000000000000000003c007e007e007e007e003c000000000000000000000");
        put("cherry_top", "000000000000000004200e7004200180018004200e7004200180018004200e70");
        put("cherry_bottom", "0420000000000000000000000000000000000000000000000000000000000000");
        put("cherry_trap", "00000000000000000db00db000000db00db000000db00db00000000000000000");
        put("bamboo_top", "00000000000000000bd000000bd003c00bd003c00bd003c00bd000000bd00000");
        put("bamboo_trap", "00000000000015a8000015a8018017e817e8018015a8000015a8000000000000");
        put("crimson_trap", "0000000000001ff80000000000001ff81ff80000000000001ff8000000000000");
        put("warped_trap", "000000000000131811b819900d900dd019d011d01398139811a8000000000000");
        put("iron_top", "0000000000001e781e781e78000000001e781e781e7800000000000000000000");
        put("iron_trap", "0000000000001c381c381c3800000000000000001c381c381c38000000000000");
    }

    private DoorHoles() {}

    @Nullable
    public static VoxelShape shape(BlockState state) {
        String kind;
        String suffix;
        if (state.getBlock() instanceof DoorBlock) {
            suffix = "_door";
            kind = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? "top" : "bottom";
        } else if (state.getBlock() instanceof TrapDoorBlock) {
            suffix = "_trapdoor";
            kind = "trap";
        } else {
            return null;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        if (!"minecraft".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace()) || !path.endsWith(suffix)) return null;
        String name = path.substring(0, path.length() - suffix.length());
        String bits = HOLES.get(name + "_" + kind);
        if (bits == null) return null;
        VoxelShape plate = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (plate.isEmpty()) return null;
        AABB b = plate.bounds();
        String key = name + "_" + kind + "|" + b;
        VoxelShape cached = CACHE.get(key);
        if (cached == null) {
            cached = build(bits, b);
            CACHE.put(key, cached);
        }
        return cached;
    }

    /** 純函式：位元圖 + 門板外框 → 洞以外的實心形狀。薄的那一軸就是子彈穿過的方向。 */
    public static VoxelShape build(String bits, AABB b) {
        double dx = b.maxX - b.minX, dy = b.maxY - b.minY, dz = b.maxZ - b.minZ;
        int thin = dx <= dy && dx <= dz ? 0 : (dy <= dz ? 1 : 2);
        VoxelShape out = Shapes.empty();
        for (int r = 0; r < 16; r++) {
            int row = Integer.parseInt(bits.substring(r * 4, r * 4 + 4), 16);
            int c = 0;
            while (c < 16) {
                if ((row >> (15 - c) & 1) != 0) { c++; continue; }
                int c0 = c;
                while (c < 16 && (row >> (15 - c) & 1) == 0) c++;
                double u0 = c0 / 16.0, u1 = c / 16.0;
                double y0 = 1 - (r + 1) / 16.0, y1 = 1 - r / 16.0;
                VoxelShape box;
                if (thin == 2) box = Shapes.box(u0, y0, b.minZ, u1, y1, b.maxZ);
                else if (thin == 0) box = Shapes.box(b.minX, y0, u0, b.maxX, y1, u1);
                else box = Shapes.box(u0, b.minY, r / 16.0, u1, b.maxY, (r + 1) / 16.0);
                out = Shapes.or(out, box);
            }
        }
        return out.optimize();
    }
}
