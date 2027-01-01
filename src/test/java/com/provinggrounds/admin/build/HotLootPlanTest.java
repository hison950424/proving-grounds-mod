package com.provinggrounds.admin.build;

import com.provinggrounds.admin.build.WildStructuresWalkTest.FakeServer;
import com.provinggrounds.data.BRMapLayout;
import com.provinggrounds.data.BRMapPresets;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.HotLoot;
import com.provinggrounds.data.HotZones;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: HotLootPlanTest.java
 * 目的: 每個生成主題照生成器的順序把整張圖的建築蓋在假世界，確認熱點的物資點真的加密到約 2 倍（第 34 批），
 *   而且加密的點都在熱點內、不重複、熱點外的點一個都沒變。
 */
@org.junit.jupiter.api.Tag("map")
class HotLootPlanTest {
    @BeforeAll
    static void boot() { WildStructuresWalkTest.boot(); }

    @Test
    void everyThemeGetsTwiceThePointsInHotZones() {
        // 一次最多 4 張：BRHydrology 只快取 6 份水系，8 張同時算會互相擠掉一直重算
        List<Preset> all = BRMapPresets.all();
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < all.size(); i += 4)
            bad.addAll(all.subList(i, Math.min(all.size(), i + 4)).parallelStream().map(HotLootPlanTest::check).flatMap(List::stream).toList());
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    /** 只留點位，要用畫布時再照樣蓋一次：整張圖的畫布全留著會用光測試的記憶體。 */
    private record Built(Supplier<BuildingCanvas> canvas, List<BlockPos> points) {}

    private static List<String> check(Preset base) {
        List<String> bad = new ArrayList<>();
        BRMapLayout.Plan plan = BRMapLayout.rollPlan(base, 20261229L, 4992, -5008);
        double[] owed = { 0 };
        double ratio = plan.extraLootRatio();
        long seed = plan.preset.seed();
        List<Built> built = new ArrayList<>();
        for (var b : plan.buildings) built.add(build(new BlockPos(b.originX(), b.y(), b.originZ()), b.facing(), c -> b.bp().builder().build(c), b.bp().lootCount(), ratio, owed, seed));
        for (var b : plan.smallBuildings) built.add(build(new BlockPos(b.originX(), b.y(), b.originZ()), b.facing(), c -> WildStructures.buildSmall(b.kind(), c, b.biome()), b.kind().lootCount, ratio, owed, seed));
        for (var m : plan.microPois) built.add(build(new BlockPos(m.x(), m.y(), m.z()), m.facing(), c -> WildStructures.buildMicroPoi(m.kind(), c, m.biome()), 0, 0, owed, seed));

        List<BlockPos> points = new ArrayList<>();
        for (Built b : built) points.addAll(b.points());
        double[] xs = points.stream().mapToDouble(p -> p.getX() + 0.5).toArray(), zs = points.stream().mapToDouble(p -> p.getZ() + 0.5).toArray();
        // 第 43 批：加密對象是每個大城區（候選熱點），與生成器一致
        List<double[]> centers = new ArrayList<>();
        for (var d : plan.districts) centers.add(new double[] { d.centerX() + 0.5, d.centerZ() + 0.5 });
        List<HotZones.Zone> zones = HotZones.candidates(centers, xs, zs, plan.centerX, plan.centerZ, base.radius());
        if (zones.size() < 2) bad.add(base.key() + " 候選熱點只有 " + zones.size());
        if (HotZones.zoneCount(base.radius(), zones.size()) < 1) bad.add(base.key() + " 每場熱點數不到 1");
        List<HotLoot.Spare> spares = new ArrayList<>();
        for (Built b : built) { // 生成器每棟都算備用點；這裡只算碰得到熱點的，省時間
            if (b.points().stream().anyMatch(p -> zones.stream().anyMatch(z -> Math.hypot(p.getX() - z.x(), p.getZ() - z.z()) <= z.r() + 45)))
                spares.addAll(HotLoot.ranked(b.canvas().get().spareLoot(b.points().size() * 2, seed), b.points().size()));
        }
        List<BlockPos> extra = HotLoot.pick(points, spares, zones, 2.0, p -> true);
        StringBuilder sb = new StringBuilder(base.key() + " 全圖 " + points.size() + " 點，熱點");
        long sumBefore = 0, sumAdd = 0;
        for (HotZones.Zone z : zones) {
            long before = count(z, points), add = count(z, extra);
            sb.append(' ').append(before).append('+').append(add);
            sumBefore += before;
            sumAdd += add;
            // 每個大城區都要有加密，但個別城區（例如山吹城空位少的）允許少一些；整體仍要接近 2 倍
            if (add < before * 0.6) bad.add(base.key() + " 熱點加密不足 " + before + "+" + add);
        }
        if (sumAdd < sumBefore * 0.9) bad.add(base.key() + " 候選熱點整體加密不足 " + sumBefore + "+" + sumAdd);
        System.out.println(sb);
        if (new HashSet<>(extra).size() != extra.size() || extra.stream().anyMatch(points::contains)) bad.add(base.key() + " 點重複");
        if (extra.stream().anyMatch(p -> zones.stream().noneMatch(z -> HotLoot.inside(z, p)))) bad.add(base.key() + " 加到熱點外");
        return bad;
    }

    private static long count(HotZones.Zone z, Collection<BlockPos> ps) { return ps.stream().filter(p -> HotLoot.inside(z, p)).count(); }

    private static Built build(BlockPos origin, net.minecraft.core.Direction facing, Consumer<BuildingCanvas> builder, int loot, double ratio, double[] owed, long seed) {
        int extra = 0;
        if (loot > 0) {
            owed[0] += loot * ratio;
            extra = (int) Math.min(owed[0], loot * 1.2);
        }
        int want = extra;
        Supplier<BuildingCanvas> make = () -> {
            BuildingCanvas c = new BuildingCanvas(FakeServer.create(origin.getY()), origin, facing);
            builder.accept(c);
            c.finalizeShapes();
            return c;
        };
        BuildingCanvas first = make.get();
        if (loot > 0) owed[0] -= first.addExtraLoot(want, seed);
        return new Built(() -> {
            BuildingCanvas c = make.get();
            if (loot > 0) c.addExtraLoot(want, seed);
            return c;
        }, List.copyOf(first.lootPoints()));
    }
}
