package com.provinggrounds.data;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 檔案: HotLoot.java
 * 目的: 第 34 批：把熱點裡的物資點加密到原本的 N 倍（預設 2 倍）。純規則，不碰世界：
 *       生成每棟建築時先算好「備用點」（{@code BuildingCanvas.spareLoot}，已確認走得到、不卡通道與門），
 *       整張圖蓋完、熱點位置定下來之後，再從熱點內的備用點挑出不足的數量。
 *       先讓每棟都加密到差不多的程度，不夠才繼續往同一棟塞。
 */
public final class HotLoot {

    private HotLoot() {}

    /** 備用點；rank＝它是這棟的第幾個備用點 ÷ 這棟原有點數 × 1000（1000 以內＝這棟加到 2 倍以內）。 */
    public record Spare(BlockPos pos, int rank) {}

    /** 一棟建築的備用點（依挑選順序）換成帶 rank 的紀錄。 */
    public static List<Spare> ranked(List<BlockPos> spots, int baseCount) {
        List<Spare> out = new ArrayList<>(spots.size());
        for (int i = 0; i < spots.size(); i++) out.add(new Spare(spots.get(i).immutable(), (i + 1) * 1000 / Math.max(1, baseCount)));
        return out;
    }

    public static boolean inside(HotZones.Zone z, BlockPos p) { return z.contains(p.getX() + 0.5, p.getZ() + 0.5); }

    /** 這個熱點要補幾個點。 */
    public static int extraWanted(int baseInside, double multiplier) {
        return Math.max(0, (int) Math.round(baseInside * (multiplier - 1.0)));
    }

    /**
     * 挑出要加的點。base＝原有物資點（不含先前加密的點）；ok＝現在世界裡這格還能不能放箱子（每個候選最多問一次）。
     * 結果只看內容，與傳入順序無關。
     */
    public static List<BlockPos> pick(Collection<BlockPos> base, Collection<Spare> spares, List<HotZones.Zone> zones,
                                      double multiplier, Predicate<BlockPos> ok) {
        Set<BlockPos> used = new HashSet<>(base);
        List<BlockPos> out = new ArrayList<>();
        for (HotZones.Zone z : zones) {
            int want = extraWanted((int) base.stream().filter(p -> inside(z, p)).count(), multiplier);
            List<Spare> here = new ArrayList<>();
            for (Spare s : spares) if (inside(z, s.pos())) here.add(s);
            here.sort(Comparator.comparingInt(Spare::rank).thenComparingLong(s -> s.pos().asLong()));
            for (Spare s : here) {
                if (want <= 0) break;
                if (used.contains(s.pos()) || !ok.test(s.pos())) continue;
                used.add(s.pos());
                out.add(s.pos());
                want--;
            }
        }
        return out;
    }
}
