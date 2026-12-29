package com.provinggrounds.data;

import com.provinggrounds.data.BRMapPresets.Preset;

/**
 * 檔案: BRQuicksand.java
 * 目的: 赤砂帝國的流沙地塊（純函式、不碰方塊）：沙漠野地上一塊塊不規則的圓形沙坑。
 *   - 位置只看座標與預設種子（座標先轉標準方位，換方位時整張圖一起轉）；
 *   - 地圖生成器（BRMapGenerator.columnSpec）在沙漠野地把這些位置的表面換成 {@link #block()}（棕色混凝土粉末，看起來像一塊深色的沙）；
 *   - 遊戲裡「流沙」＝站在 {@link #block()} 上，由 modes/br/MapHazards 判斷並減速，所以與座標函式脫鉤（方塊被換掉就不再是流沙）。
 */
public final class BRQuicksand {

    private BRQuicksand() {}

    /** 流沙的表面方塊。整個模組只有這裡用到棕色混凝土粉末，所以拿它當標記不會誤判。 */
    public static net.minecraft.world.level.block.Block block() {
        return net.minecraft.world.level.block.Blocks.BROWN_CONCRETE_POWDER; // 方法包起來，單元測試載入這個類別時不必啟動原版方塊註冊
    }

    /** 格子邊長：每 36 格一格，約 22% 的格子有一塊流沙。 */
    private static final double CELL = 36.0;

    /** 這個世界相對座標（相對地圖中心）是不是在流沙範圍內。 */
    public static boolean patch(Preset p, int relX, int relZ) {
        double cx = p.canonX(relX + 0.5, relZ + 0.5), cz = p.canonZ(relX + 0.5, relZ + 0.5);
        int gx = (int) Math.floor(cx / CELL), gz = (int) Math.floor(cz / CELL);
        long s = p.seed();
        // 圓心可能落在相鄰格子，所以查自己與周圍 8 格
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = gx + dx, z = gz + dz;
                if (BRMapPresets.hash01(x, z, s ^ 0x51A1L) >= 0.22) continue;
                double px = x * CELL + 6.0 + BRMapPresets.hash01(x, z, s ^ 0x51A2L) * (CELL - 12.0);
                double pz = z * CELL + 6.0 + BRMapPresets.hash01(x, z, s ^ 0x51A3L) * (CELL - 12.0);
                double rad = 3.0 + BRMapPresets.hash01(x, z, s ^ 0x51A4L) * 3.5;
                // 邊緣用雜訊扭成不規則的形狀
                double wobble = 0.82 + 0.36 * BRMapPresets.noise2D(cx * 0.19, cz * 0.19, s ^ 0x51A5L);
                if (Math.hypot(cx - px, cz - pz) <= rad * wobble) return true;
            }
        }
        return false;
    }
}
