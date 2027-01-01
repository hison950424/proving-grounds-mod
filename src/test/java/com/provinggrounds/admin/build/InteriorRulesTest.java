package com.provinggrounds.admin.build;

import com.provinggrounds.admin.build.WildStructures.MicroKind;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import com.provinggrounds.admin.build.WildStructures.SmallKind;
import com.provinggrounds.admin.build.WildStructuresWalkTest.FakeServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 檔案: InteriorRulesTest.java
 * 目的: 蓋出每一棟生成建築，檢查建築通則（InteriorRules）：走道至少 2 格、寬敞處 3 格內有掩體、
 *   碰得到的地方沒有純裝飾與會開介面的方塊。失敗時平面圖寫在 build/interior-audit.txt。
 */
@org.junit.jupiter.api.Tag("map")
class InteriorRulesTest {
    @BeforeAll
    static void boot() { WildStructuresWalkTest.boot(); }

    @Test
    void bigBuildingsFollowTheRules() throws Exception {
        List<String> bad = new ArrayList<>();
        StringBuilder plans = new StringBuilder();
        for (BuildingBlueprint b : BuildingCatalog.all()) {
            for (Direction facing : List.of(Direction.NORTH, Direction.EAST)) check(b.id(), facing, c -> b.builder().build(c), bad, plans);
        }
        finish(bad, plans);
    }

    @Test
    void wildBuildingsFollowTheRulesInEveryRegion() throws Exception {
        List<String> bad = new ArrayList<>();
        StringBuilder plans = new StringBuilder();
        for (RegionBiome biome : RegionBiome.values()) {
            for (SmallKind k : SmallKind.values()) check(k + "/" + biome, Direction.NORTH, c -> WildStructures.buildSmall(k, c, biome), bad, plans);
            for (MicroKind k : MicroKind.values()) check(k + "/" + biome, Direction.NORTH, c -> WildStructures.buildMicroPoi(k, c, biome), bad, plans);
        }
        finish(bad, plans);
    }

    private static void check(String name, Direction facing, Consumer<BuildingCanvas> builder, List<String> bad, StringBuilder plans) {
        BuildingCanvas c = new BuildingCanvas(FakeServer.create(), new BlockPos(0, 64, 0), facing);
        builder.accept(c);
        c.finalizeShapes();
        InteriorRules rules = new InteriorRules(c);
        List<InteriorRules.Issue> issues = rules.issues();
        if (issues.isEmpty()) return;
        for (InteriorRules.Issue i : issues) bad.add(name + " " + facing + " " + i);
        plans.append("== ").append(name).append(' ').append(facing).append('\n').append(rules.plan());
    }

    private static void finish(List<String> bad, StringBuilder plans) throws Exception {
        if (!bad.isEmpty()) Files.writeString(Path.of("build/interior-audit.txt"), plans);
        assertTrue(bad.isEmpty(), bad.size() + " 處\n" + String.join("\n", bad));
    }
}
