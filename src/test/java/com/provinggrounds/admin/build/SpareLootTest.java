package com.provinggrounds.admin.build;

import com.provinggrounds.admin.build.WildStructures.SmallKind;
import com.provinggrounds.admin.build.WildStructuresWalkTest.FakeServer;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 檔案: SpareLootTest.java
 * 目的: 熱點加密用的備用點（第 34 批）：每一棟生成建築都蓋出來，把原有與備用的物資箱全部當實心方塊放進去，
 *   確認箱子都摸得到、原本走得到的地方沒有被切斷、走道沒有變窄、電梯門口與按鈕前沒有箱子、彼此至少隔 2 格。
 */
@org.junit.jupiter.api.Tag("map")
class SpareLootTest {
    @BeforeAll
    static void boot() { WildStructuresWalkTest.boot(); }

    @Test
    void sparesInBigBuildings() {
        List<String> bad = new ArrayList<>();
        int[] sum = new int[2];
        for (BuildingBlueprint b : BuildingCatalog.all())
            for (Direction facing : List.of(Direction.NORTH, Direction.EAST)) check(b.id() + " " + facing, facing, b.lootCount(), c -> b.builder().build(c), bad, sum);
        System.out.println("大型建築：原有 " + sum[0] + "，一倍以內的備用點 " + sum[1]);
        assertTrue(bad.isEmpty(), bad.size() + " 處\n" + String.join("\n", bad));
        assertTrue(sum[1] >= sum[0] * 0.95, "備用點不夠加密到 2 倍：" + sum[1] + "/" + sum[0]);
    }

    @Test
    void sparesInSmallBuildings() {
        List<String> bad = new ArrayList<>();
        int[] sum = new int[2];
        for (RegionBiome biome : RegionBiome.values())
            for (SmallKind k : SmallKind.values()) check(k + "/" + biome, Direction.NORTH, k.lootCount, c -> WildStructures.buildSmall(k, c, biome), bad, sum);
        System.out.println("小建築：原有 " + sum[0] + "，一倍以內的備用點 " + sum[1]);
        assertTrue(bad.isEmpty(), bad.size() + " 處\n" + String.join("\n", bad));
    }

    private static void check(String name, Direction facing, int loot, Consumer<BuildingCanvas> builder, List<String> bad, int[] sum) {
        FakeServer w = FakeServer.create();
        BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), facing);
        builder.accept(c);
        c.finalizeShapes();
        c.addExtraLoot(loot / 3, 7); // 一般的物資密度補足
        Set<BlockPos> base = new HashSet<>(c.lootPoints());
        List<BlockPos> spares = c.spareLoot(base.size() * 2, 7);
        sum[0] += base.size();
        sum[1] += Math.min(base.size(), spares.size());
        if (spares.size() < base.size()) System.out.println("  不足 " + name + "：" + spares.size() + "/" + base.size());

        BlockPos start = new BlockPos(0, 65, 0).relative(facing.getOpposite(), 25);
        for (BlockPos p : base) if (w.getBlockState(p).isAir()) c.set(c.toLocal(p)[0], c.toLocal(p)[1], c.toLocal(p)[2], Blocks.IRON_BLOCK.defaultBlockState());
        Set<BlockPos> before = WildStructuresWalkTest.walk(w, start);
        List<InteriorRules.Issue> narrow = narrow(c);

        List<BlockPos> all = new ArrayList<>(base);
        for (BlockPos p : spares) {
            for (BlockPos q : all) if (q.distSqr(p) < 4 && q.getY() == p.getY()) bad.add(name + " 太近 " + p + " " + q);
            all.add(p);
            if (!w.getBlockState(p).isAir()) bad.add(name + " 不是空格 " + p);
            int[] l = c.toLocal(p);
            for (BuildingCanvas.Well well : c.wells()) {
                if (well.inside(l[0], l[2])) bad.add(name + " 在井裡 " + p);
                for (int f : well.floorYs()) if (l[1] == f + 1 && well.front(l[0], l[2])) bad.add(name + " 擋電梯門 " + p);
                for (BlockPos button : well.buttons()) if (button.below().equals(p) || button.equals(p)) bad.add(name + " 擋按鈕 " + p);
            }
            c.set(l[0], l[1], l[2], Blocks.IRON_BLOCK.defaultBlockState());
        }
        Set<BlockPos> after = WildStructuresWalkTest.walk(w, start);
        Set<BlockPos> crates = new HashSet<>(spares);
        List<BlockPos> lost = new ArrayList<>();
        for (BlockPos p : before) if (!after.contains(p) && !crates.contains(p) && !crates.contains(p.below())) lost.add(p);
        if (lost.size() > 8) bad.add(name + " 走不到的地方變多 " + lost.size() + " " + lost.subList(0, 4));
        for (BlockPos p : all) if (touch(before, p) && !touch(after, p)) bad.add(name + " 摸不到箱子 " + p);
        for (BlockPos p : spares) if (!touch(after, p)) bad.add(name + " 摸不到備用點 " + p);
        List<InteriorRules.Issue> now = narrow(c);
        if (now.size() > narrow.size()) {
            now.removeIf(i -> narrow.stream().anyMatch(o -> o.x() == i.x() && o.y() == i.y() && o.z() == i.z()));
            bad.add(name + " 走道變窄 " + now);
        }
    }

    private static List<InteriorRules.Issue> narrow(BuildingCanvas c) {
        List<InteriorRules.Issue> out = new InteriorRules(c).issues();
        out.removeIf(i -> !i.kind().equals("窄"));
        return out;
    }

    private static boolean touch(Set<BlockPos> seen, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) if (seen.contains(p.relative(d)) || seen.contains(p.relative(d).below()) || seen.contains(p.relative(d).above())) return true;
        return false;
    }
}
