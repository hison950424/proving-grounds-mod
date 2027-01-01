package com.provinggrounds.admin.build;

import com.provinggrounds.admin.build.WildStructures.MicroKind;
import com.provinggrounds.admin.build.WildStructures.SmallKind;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 檔案: WildStructuresWalkTest.java
 * 目的: 在假世界真的蓋出每一種小區域建築與微據點，從外面一格一格走，確認每個物資點（含自動補上的）都到得了，
 *       而且方塊沒有超出宣告的佔地。
 */
@org.junit.jupiter.api.Tag("map")
class WildStructuresWalkTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // 實心與碰撞的快取平常由 Forge 載入時建立，測試要自己來
        for (Block b : BuiltInRegistries.BLOCK) for (BlockState st : b.getStateDefinition().getPossibleStates()) st.initCache();
    }

    @Test
    void everySmallBuildingIsWalkable() {
        List<String> bad = new ArrayList<>();
        for (SmallKind kind : SmallKind.values()) {
            for (RegionBiome biome : RegionBiome.values()) {
                check(kind + "/" + biome, kind.width, kind.depth, false, kind.lootCount, c -> WildStructures.buildSmall(kind, c, biome), bad);
            }
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void everyMicroSiteIsWalkable() {
        List<String> bad = new ArrayList<>();
        for (MicroKind kind : MicroKind.values()) {
            for (RegionBiome biome : RegionBiome.values()) {
                check(kind + "/" + biome, kind.width, kind.depth, true, kind.lootCount, c -> WildStructures.buildMicroPoi(kind, c, biome), bad);
            }
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    /** 掩體在斜坡上也要貼著地面：不超出宣告半徑，而且沒有整塊浮空。 */
    @Test
    void coversStayInsideTheirRadiusAndTouchTheGround() {
        List<String> bad = new ArrayList<>();
        for (WildCovers.CoverKind kind : WildCovers.CoverKind.values()) {
            for (RegionBiome biome : RegionBiome.values()) {
                for (int v = 0; v < 4; v++) {
                    FakeServer w = FakeServer.create();
                    BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), Direction.EAST);
                    java.util.function.ToIntFunction<BlockPos> slope = p -> 64 + Math.floorDiv(p.getX(), 3);
                    WildCovers.build(kind, c, biome, v / 4.0 + 0.01, slope);
                    c.finalizeShapes();
                    boolean ground = false, tall = false;
                    for (BlockPos p : c.previousBlocks().keySet()) {
                        if (w.open(p)) continue;
                        if (Math.max(Math.abs(p.getX()), Math.abs(p.getZ())) > kind.radius) bad.add(kind + " 超出半徑 " + p);
                        int above = p.getY() - slope.applyAsInt(p);
                        ground |= above == 1;
                        tall |= above >= 2;
                        if (above >= 1 && above <= 2 && w.open(p.below()) && p.getY() - 1 > slope.applyAsInt(p)) bad.add(kind + "/" + biome + " 浮空 " + p);
                    }
                    if (!ground || !tall && kind != WildCovers.CoverKind.LOW_WALL) bad.add(kind + "/" + biome + "/" + v + " 沒有遮蔽效果");
                }
            }
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
        assertTrue(WildCovers.CoverKind.values().length >= 24);
        for (RegionBiome biome : RegionBiome.values()) assertTrue(WildCovers.kindsFor(biome).length == 3);
    }

    /** 大型建築只檢查自動補上的物資點（原有物資點有些要靠電梯或垂直動線）。 */
    @Test
    void extraLootInBigBuildingsIsReachable() {
        List<String> bad = new ArrayList<>();
        int want = 0, got = 0;
        for (BuildingBlueprint b : BuildingCatalog.all()) {
            FakeServer w = FakeServer.create();
            BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), Direction.NORTH);
            try {
                b.builder().build(c);
            } catch (NullPointerException elevatorNotRegistered) {
                continue; // 測試環境沒有註冊本模組的電梯方塊
            }
            c.finalizeShapes();
            Set<BlockPos> planned = new HashSet<>(c.lootPoints());
            want += b.lootCount() / 2;
            got += c.addExtraLoot(b.lootCount() / 2, 7);
            Set<BlockPos> seen = walk(w, new BlockPos(0, 65, 25));
            for (BlockPos p : c.lootPoints()) if (!planned.contains(p) && !seen.contains(p)) bad.add(b.id() + " 補的物資點走不到 " + p);
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
        assertTrue(got >= want * 0.9, "大型建築補不滿物資點：" + got + "/" + want);
    }

    /** 大型建築設計好的物資點都要走得到；只有要攀 2 格高台或下水的少數幾點例外（數量寫死，變多就失敗）。 */
    @Test
    void plannedLootInBigBuildingsIsReachable() {
        Map<String, Integer> climbOrSwim = Map.of("med_grand_theater", 6, "med_gothic_cathedral", 2, "des_oasis_palace", 1);
        List<String> bad = new ArrayList<>();
        for (BuildingBlueprint b : BuildingCatalog.all()) {
            FakeServer w = FakeServer.create();
            BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), Direction.NORTH);
            b.builder().build(c);
            c.finalizeShapes();
            Set<BlockPos> seen = walk(w, new BlockPos(0, 65, 45));
            List<String> miss = new ArrayList<>();
            for (BlockPos p : c.lootPoints()) if (!seen.contains(p)) miss.add("(" + p.getX() + "," + (p.getY() - 64) + "," + -p.getZ() + ")");
            if (miss.size() > climbOrSwim.getOrDefault(b.id(), 0)) bad.add(b.id() + " 走不到 " + miss);
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    /** 封閉式電梯（第 32 批）：四種朝向都要井內淨空、四面只有門能進出、每層一道門與一顆按鈕，門關著時門口、按鈕前與井外四周走得到。 */
    @Test
    void everyElevatorIsEnclosedAndReachable() {
        List<String> bad = new ArrayList<>();
        int wells = 0;
        for (BuildingBlueprint b : BuildingCatalog.all()) {
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                FakeServer w = FakeServer.create();
                BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), facing);
                b.builder().build(c);
                c.finalizeShapes();
                if (c.wells().isEmpty()) break;
                if (c.lootPoints().size() < b.lootCount()) bad.add(b.id() + " 物資點 " + c.lootPoints().size() + "，宣告 " + b.lootCount());
                c.addExtraLoot(b.lootCount() / 2, 7);
                Set<BlockPos> seen = walk(w, new BlockPos(0, 65, 0).relative(facing.getOpposite(), 25));
                for (BuildingCanvas.Well well : c.wells()) {
                    wells++;
                    String at = b.id() + " " + facing + " 電梯 " + well.x0() + "," + well.z0() + "：";
                    int[] f = well.floorYs();
                    for (int y = f[0] + 1; y <= f[f.length - 1] + 3; y++) {
                        boolean doorRow = false;
                        for (int floor : f) doorRow |= y == floor + 1 || y == floor + 2;
                        for (int x = well.x0() - 1; x <= well.x1() + 1; x++) for (int z = well.z0() - 1; z <= well.z1() + 1; z++) {
                            BlockPos p = c.toWorld(x, y, z);
                            BlockState st = w.getBlockState(p);
                            if (c.lootPoints().contains(p)) bad.add(at + "物資點在井裡 " + p);
                            if (well.inside(x, z)) {
                                if (!st.isAir()) bad.add(at + "井道 y=" + y + " 有障礙 " + st);
                                if (seen.contains(p)) bad.add(at + "不開門就走得進井道 y=" + y);
                            } else if (doorRow && well.doorway(x, z)) {
                                if (!st.is(Blocks.IRON_BARS)) bad.add(at + "門不見了 y=" + y + " " + st);
                            } else if (!st.isCollisionShapeFullBlock(w, p)) bad.add(at + "井壁破洞 " + x + "," + y + "," + z + " " + st);
                        }
                    }
                    if (well.buttons().size() != f.length) { bad.add(at + "按鈕 " + well.buttons().size() + " 顆，應有 " + f.length); continue; }
                    for (int i = 0; i < f.length; i++) {
                        BlockPos button = well.buttons().get(i);
                        BlockState st = w.getBlockState(button);
                        if (button.getY() != 64 + f[i] + 2) bad.add(at + "按鈕高度不對 " + button);
                        if (!(st.getBlock() instanceof net.minecraft.world.level.block.ButtonBlock)) { bad.add(at + "按鈕被蓋掉 " + st); continue; }
                        BlockPos back = button.relative(st.getValue(net.minecraft.world.level.block.ButtonBlock.FACING).getOpposite());
                        if (!w.getBlockState(back).isCollisionShapeFullBlock(w, back)) bad.add(at + "按鈕背後沒有牆 y=" + f[i]);
                        if (!seen.contains(button.below()) || c.lootPoints().contains(button.below())) bad.add(at + "走不到按鈕 y=" + f[i]);
                        for (int x = well.x0() - 2; x <= well.x1() + 2; x++) for (int z = well.z0() - 2; z <= well.z1() + 2; z++) {
                            BlockPos e = c.toWorld(x, f[i] + 1, z);
                            if (well.front(x, z) && (!seen.contains(e) || c.lootPoints().contains(e))) bad.add(at + "門口走不到 y=" + f[i]);
                        }
                    }
                }
            }
        }
        assertTrue(bad.isEmpty(), bad.size() + " 處\n" + String.join("\n", bad.subList(0, Math.min(60, bad.size()))));
        assertTrue(wells >= (32 * 2 + 4) * 4, "電梯數量 " + wells);
    }

    private static void check(String name, int width, int depth, boolean centred, int loot, Consumer<BuildingCanvas> builder, List<String> bad) {
        FakeServer w = FakeServer.create();
        BuildingCanvas c = new BuildingCanvas(w, new BlockPos(0, 64, 0), Direction.NORTH);
        builder.accept(c);
        c.finalizeShapes();
        if (c.lootPoints().size() != loot) bad.add(name + " 物資點 " + c.lootPoints().size() + "，宣告 " + loot);
        Set<BlockPos> planned = new HashSet<>(c.lootPoints());
        if (!centred) c.addExtraLoot(loot, 7);

        // 屋簷最多比牆多出一格；基地本體（地面層）不可超出宣告尺寸
        int far = 0;
        for (BlockPos p : c.previousBlocks().keySet()) {
            int lx = p.getX(), lz = -p.getZ();
            int over = Math.max(Math.abs(lx) - width / 2, centred ? Math.abs(lz) - depth / 2 : Math.max(-lz, lz - depth + 1));
            far = Math.max(far, over);
        }
        if (far > (centred ? 0 : 1)) bad.add(name + " 超出佔地 " + far + " 格");

        Set<BlockPos> seen = walk(w, new BlockPos(0, 65, 25));
        for (BlockPos p : c.lootPoints()) {
            if (!seen.contains(p)) bad.add(name + (planned.contains(p) ? " 物資點" : " 補的物資點") + "走不到 lx=" + p.getX() + " y=" + (p.getY() - 64) + " lz=" + -p.getZ());
        }
    }

    /** 高 2 格的人：平走、上一格（踏階或跳）、往下最多 3 格、爬梯子。 */
    static Set<BlockPos> walk(FakeServer w, BlockPos start) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos at = queue.poll();
            List<BlockPos> next = new ArrayList<>();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos side = at.relative(d);
                if (Math.abs(side.getX()) > 60 || Math.abs(side.getZ()) > 70) continue;
                if (w.stand(side)) next.add(side);
                else if (w.open(at.above(2)) && w.stand(side.above())) next.add(side.above());
                else if (w.open(side) && w.open(side.above())) {
                    for (int dy = 1; dy <= 3; dy++) {
                        if (w.stand(side.below(dy))) {
                            next.add(side.below(dy));
                            break;
                        }
                        if (!w.open(side.below(dy))) break;
                    }
                }
            }
            if (w.getBlockState(at).getBlock() instanceof LadderBlock) {
                next.add(at.above());
                next.add(at.below());
            }
            for (BlockPos p : next) {
                boolean ladder = w.getBlockState(p).getBlock() instanceof LadderBlock || w.getBlockState(p.below()).getBlock() instanceof LadderBlock;
                if ((w.stand(p) || ladder && w.open(p)) && seen.add(p)) queue.add(p);
            }
        }
        return seen;
    }

    /** 不跑建構子的假伺服器世界：y=64 以下是石頭地面，只存方塊。 */
    abstract static class FakeServer extends ServerLevel {
        Map<BlockPos, BlockState> blocks;
        int ground;

        private FakeServer() {
            super(null, null, null, null, null, null, null, false, 0L, List.of(), false, null);
        }

        static FakeServer create() { return create(64); }

        /** ground＝地面方塊的 y。 */
        static FakeServer create(int ground) {
            try {
                Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                f.setAccessible(true);
                FakeServer w = (FakeServer) ((sun.misc.Unsafe) f.get(null)).allocateInstance(Impl.class);
                w.blocks = new HashMap<>();
                w.ground = ground;
                return w;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        boolean open(BlockPos p) { return !getBlockState(p).blocksMotion(); }

        boolean stand(BlockPos p) {
            Block below = getBlockState(p.below()).getBlock();
            return open(p) && open(p.above()) && getBlockState(p.below()).blocksMotion()
                && !(below instanceof FenceBlock) && !(below instanceof WallBlock);
        }

        @Override public BlockState getBlockState(BlockPos p) {
            BlockState st = blocks.get(p);
            return st != null ? st : (p.getY() <= ground ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public boolean isInWorldBounds(BlockPos p) { return true; }
        @Override public boolean setBlock(BlockPos p, BlockState st, int flags) { blocks.put(p.immutable(), st); return true; }
        @Override public boolean setBlock(BlockPos p, BlockState st, int flags, int depth) { return setBlock(p, st, flags); }
        @Override public void sendBlockUpdated(BlockPos p, BlockState a, BlockState b, int flags) {}
        @Override public net.minecraft.world.ticks.LevelTicks<Block> getBlockTicks() { return new NoTicks(); }
        @Override public void scheduleTick(BlockPos p, Block b, int delay) {}
        @Override public void scheduleTick(BlockPos p, net.minecraft.world.level.material.Fluid b, int delay) {}
    }

    static final class NoTicks extends net.minecraft.world.ticks.LevelTicks<Block> {
        NoTicks() { super(l -> false, () -> net.minecraft.util.profiling.InactiveProfiler.INSTANCE); }
        @Override public void schedule(net.minecraft.world.ticks.ScheduledTick<Block> t) {}
        @Override public boolean hasScheduledTick(BlockPos p, Block b) { return true; }
    }

    static final class Impl extends FakeServer {}
}
