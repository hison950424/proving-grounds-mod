package com.provinggrounds.admin.build;

import com.provinggrounds.admin.build.BuildingCanvas.Flight;
import com.provinggrounds.admin.build.WildStructures.MicroKind;
import com.provinggrounds.admin.build.WildStructures.SmallKind;
import com.provinggrounds.admin.build.WildStructuresWalkTest.FakeServer;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.StairBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 檔案: StairFlightTest.java
 * 目的: 蓋出每一棟生成建築（大型 52 棟、小區域、微據點），檢查每座樓梯：
 *   1. 起點前面至少留 2 格可以站的空地，而且不是從牆上硬挖的洞（不可貼死牆壁）。
 *   2. 不同座樓梯之間至少隔 1 格，不可上下黏在一起。
 *   3. 踏階完整、頭頂不撞、上樓出口沒被堵住，從外面走得到起點與出口。
 */
@org.junit.jupiter.api.Tag("map")
class StairFlightTest {

    @BeforeAll
    static void boot() { WildStructuresWalkTest.boot(); }

    static Map<String, Consumer<BuildingCanvas>> everything() {
        Map<String, Consumer<BuildingCanvas>> all = new LinkedHashMap<>();
        for (BuildingBlueprint b : BuildingCatalog.all()) all.put(b.id(), c -> b.builder().build(c));
        for (SmallKind k : SmallKind.values()) all.put(k.name(), c -> WildStructures.buildSmall(k, c, RegionBiome.values()[0]));
        for (MicroKind k : MicroKind.values()) all.put(k.name(), c -> WildStructures.buildMicroPoi(k, c, RegionBiome.values()[0]));
        return all;
    }

    @Test
    void everyFlightHasAClearStartAndStandsApart() {
        List<String> bad = new ArrayList<>();
        int[] flights = {0};
        everything().forEach((name, builder) -> {
            FakeServer w = FakeServer.create();
            BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), Direction.NORTH);
            builder.accept(c);
            c.finalizeShapes();
            flights[0] += c.flights().size();
            for (String s : problems(w, c, name.equals("des_pyramid_temple"))) bad.add(name + " " + s);
        });
        assertTrue(flights[0] > 180, "樓梯數量不對：" + flights[0]);
        assertTrue(bad.isEmpty(), bad.size() + " 處\n" + String.join("\n", bad));
    }

    /** slopedCeiling：金字塔內部天花板是斜的，起點上方本來就矮，不能當成牆洞。 */
    static List<String> problems(FakeServer w, BuildingCanvas c, boolean slopedCeiling) {
        List<String> out = new ArrayList<>();
        List<Flight> fs = c.flights();
        Set<BlockPos> seen = fs.isEmpty() ? Set.of() : WildStructuresWalkTest.walk(w, new BlockPos(0, 65, 45));
        for (int i = 0; i < fs.size(); i++) {
            Flight f = fs.get(i);
            int steps = f.upper - f.lower;
            Set<String> issues = new LinkedHashSet<>();
            for (List<BlockPos> row : List.of(f.entry, f.approach)) for (BlockPos p : row) {
                String at = "起點前第 " + (row == f.entry ? 1 : 2) + " 格";
                if (!w.stand(p)) issues.add(at + "被擋");
                if (steps > 4 && !slopedCeiling && !w.open(p.above(3))) issues.add(at + "是牆上挖的洞");
                if (!seen.contains(p)) issues.add(at + "走不到");
            }
            for (BlockPos p : f.exit) {
                if (!w.stand(p)) issues.add("出口被擋");
                else if (!seen.contains(p)) issues.add("出口走不到");
            }
            for (BlockPos p : f.treads) {
                if (!(w.getBlockState(p).getBlock() instanceof StairBlock)) issues.add("踏階被蓋掉");
                for (int h = 1; h <= 3; h++) if (!w.open(p.above(h))) issues.add("頭頂太低");
            }
            for (BlockPos p : f.platforms) if (!w.stand(p.above())) issues.add("轉角平台被擋");
            if (!exitOpen(w, f)) issues.add("出口沒有路離開");
            for (int j = 0; j < i; j++) if (gap(f, fs.get(j)) < 2) issues.add("和第 " + j + " 座黏在一起");
            if (!issues.isEmpty()) out.add("#" + i + " y" + f.lower + ">" + f.upper + " 起點 " + f.entry.get(0).toShortString() + "：" + String.join("、", issues));
        }
        return out;
    }

    /** 出口平台旁邊（樓梯以外）至少有一格同高度可以站。 */
    static boolean exitOpen(FakeServer w, Flight f) {
        for (BlockPos p : f.exit) for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = p.relative(d);
            if (!f.exit.contains(side) && !f.treads.contains(side.below()) && w.stand(side)) return true;
        }
        return false;
    }

    /** 兩座樓梯最近的兩塊相隔幾格（1＝貼著，2＝中間空一格）。 */
    static int gap(Flight a, Flight b) {
        int best = Integer.MAX_VALUE;
        for (BlockPos p : solid(a)) for (BlockPos q : solid(b)) {
            best = Math.min(best, Math.max(Math.abs(p.getX() - q.getX()), Math.max(Math.abs(p.getY() - q.getY()), Math.abs(p.getZ() - q.getZ()))));
        }
        return best;
    }

    private static List<BlockPos> solid(Flight f) {
        List<BlockPos> all = new ArrayList<>(f.treads);
        all.addAll(f.platforms);
        return all;
    }
}
