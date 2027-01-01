package com.provinggrounds.special;

import com.provinggrounds.special.DeployedStructures.Cell;
import com.provinggrounds.special.DeployedStructures.Spread;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: StructureSpecials.java
 * 目的: 「蓋東西」類新道具（計畫書 20～29）：摺疊防彈掩體、戰術空橋、結構修補泡沫、速成戰術鷹架、防爆沙包碉堡、
 *   違章建築、地拔衝天柱、前方道路施工、霍格華茲樓梯。生成一律走 {@link DeployedStructures}（耐久、到期、數量上限、
 *   不覆蓋實體與箱子都在那裡），這裡只負責「長什麼樣子」。
 */
public final class StructureSpecials {
    public static final long COVER_TICKS = 60 * 20L, FOAM_TICKS = 40 * 20L, BRIDGE_TICKS = 45 * 20L, TOWER_TICKS = 60 * 20L,
        MAZE_TICKS = 40 * 20L, BUNKER_TICKS = 75 * 20L, SHACK_TICKS = 30 * 20L, PILLAR_TICKS = 30 * 20L, ROAD_TICKS = 45 * 20L, STAIRS_TICKS = 45 * 20L;
    public static final double FOAM_RADIUS = 2.5;
    public static final int BRIDGE_LENGTH = 10;
    /** 鷹架：斷幾根支柱就整座坍塌。 */
    public static final int TOWER_COLLAPSE_PILLARS = 3;
    private static final int FOAM_MAX_CELLS = 65;

    private StructureSpecials() {}

    private static void msg(ServerPlayer p, String text) { Targets.msg(p, text, net.minecraft.ChatFormatting.YELLOW); }

    private static void sound(ServerLevel level, Vec3 at, net.minecraft.sounds.SoundEvent s, float pitch) {
        level.playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, 1.5f, pitch);
    }

    /** 直接使用／右鍵施放（SpecialUse 呼叫）；回傳 false＝沒用掉。 */
    static boolean use(ServerPlayer p, SpecialType type) {
        return switch (type) {
            case FOLD_COVER -> foldCover(p);
            case SKY_BRIDGE -> skyBridge(p);
            case QUICK_TOWER -> quickTower(p);
            default -> false;
        };
    }

    /**
     * 一個方塊道具「此刻施放會放哪些格子」。伺服器放置與客戶端預覽共用同一份計算（雙端都只讀方塊，不碰伺服器狀態），
     * 所以預覽輪廓與實際生成一致。fail＝放不出來的原因（null＝可以）；cells 在失敗時仍可能有內容（預覽用紅色顯示）。
     */
    public static final class Built {
        public final Map<BlockPos, Cell> cells = new LinkedHashMap<>();
        @Nullable public String fail;
        List<List<BlockPos>> pillars = List.of();
        List<BlockPos> extra = List.of();
        BlockPos pillarBase;
        int pillarHeight;
    }

    /**
     * 客戶端預覽入口：p＝施放者，at／flight＝投擲類的落點與「丟出點到落點」的向量（站著施放的道具不用）。
     * 不會放方塊、不會回報訊息；沒有對應計畫回傳 null。
     */
    @Nullable
    public static Built plan(Level level, Player p, SpecialType type, Vec3 at, Vec3 flight) {
        Built b = switch (type) {
            case FOLD_COVER -> planCover(level, p);
            case SKY_BRIDGE -> planBridge(level, p);
            case QUICK_TOWER -> planTower(level, p);
            case QUICK_CEMENT -> AssaultSpecials.planCement(level, at, flight, p.getYRot());
            case STRUCTURAL_FOAM -> planFoam(level, at);
            case BLAST_BUNKER -> planBunker(level, at, flightDir(flight, p.getYRot()));
            case ILLEGAL_SHACK -> planShack(level, at);
            case GROUND_PILLAR -> planPillar(level, at);
            case ROADWORKS -> planRoadworks(level, at, flightDir(flight, p.getYRot()));
            case HOGWARTS_STAIRS -> planStairs(level, at);
            default -> null;
        };
        if (b == null || b.fail != null) return b;
        boolean any = false;
        for (BlockPos k : b.cells.keySet()) if (DeployedStructures.fillableBlock(level, k)) { any = true; break; }
        if (!any) b.fail = "這裡放不下";
        return b;
    }

    /** 投擲結構的朝向：取飛行方向最近的水平方向；幾乎垂直落下時用施放者的面向。 */
    static Direction flightDir(Vec3 flight, @Nullable Float ownerYaw) {
        if (ownerYaw == null) return Direction.getNearest(flight.x, 0, flight.z).getAxis().isVertical() ? Direction.NORTH : Direction.getNearest(flight.x, 0, flight.z);
        if (flight.horizontalDistanceSqr() < 0.0001) return Direction.fromYRot(ownerYaw);
        Direction dir = Direction.getNearest(flight.x, 0, flight.z);
        return dir.getAxis().isVertical() ? Direction.fromYRot(ownerYaw) : dir;
    }

    /** 落地（SpecialProjectile 碰到方塊）。放不出任何一格就把次數還給玩家。 */
    static void landed(ServerLevel level, SpecialType k, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        if (owner != null) {
            String why = DeployedStructures.blocked(owner, at);
            if (why != null) { Tripwires.refund(owner, k, 1); msg(owner, why + "，已返還"); return; }
        }
        Direction dir = flightDir(flight, owner == null ? null : owner.getYRot());
        boolean ok = switch (k) {
            case STRUCTURAL_FOAM -> foam(level, at, owner);
            case BLAST_BUNKER -> bunker(level, at, owner, dir);
            case ILLEGAL_SHACK -> shack(level, at, owner);
            case GROUND_PILLAR -> pillar(level, at, owner);
            case ROADWORKS -> roadworks(level, at, owner, dir);
            case HOGWARTS_STAIRS -> hogwarts(level, at, owner);
            case HEDGE_MAZE -> maze(level, at, owner);
            default -> true;
        };
        if (!ok && owner != null) { Tripwires.refund(owner, k, 1); msg(owner, "這裡放不下，已返還"); }
    }

    // ── 共用 ──────────────────────────────────────────────────────────────────

    /** 在 (x,z) 從 startY+up 往下 down 格找「下面是實心、這格可放」的第一格 y；找不到回 Integer.MIN_VALUE。 */
    private static int groundY(Level level, int x, int z, int startY, int up, int down, @Nullable Entity ignore) {
        for (int y = startY + up; y >= startY - down; y--) {
            BlockPos at = new BlockPos(x, y, z);
            if (!level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) continue;
            if (DeployedStructures.canFill(level, at, ignore)) return y;
        }
        return Integer.MIN_VALUE;
    }

    /**
     * 鬼打牆專用地面：往下找「腳下是實心地面」的第一格；那格是空氣就從那格起算，是草、花等可取代的植物就從它上面一格起算
     * （植物原封不動留著）；找不到回 Integer.MIN_VALUE。
     */
    private static int mazeGround(Level level, int x, int z, int startY) {
        for (int y = startY + 4; y >= startY - 12; y--) {
            BlockPos at = new BlockPos(x, y, z);
            if (!level.isLoaded(at) || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) continue;
            BlockState st = level.getBlockState(at);
            if (st.isAir()) return y;
            if (st.canBeReplaced() && st.getFluidState().isEmpty() && level.getBlockState(at.above()).isAir()) return y + 1;
        }
        return Integer.MIN_VALUE;
    }

    private static void put(Map<BlockPos, Cell> cells, BlockPos p, BlockState s, float hp) { cells.put(p, new Cell(s, hp)); }

    private static BlockPos rel(BlockPos origin, Direction fwd, int along, int lateral, int dy) {
        Direction right = fwd.getClockWise();
        return origin.relative(fwd, along).relative(right, lateral).above(dy);
    }

    // ── 22 結構修補泡沫 ───────────────────────────────────────────────────────

    private static boolean foam(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        Built b = planFoam(level, at);
        if (b.fail != null) return false;
        int n = DeployedStructures.placeCells(level, owner, b.cells, level.getGameTime() + FOAM_TICKS, null);
        if (n == 0) return false;
        sound(level, at, SoundEvents.SLIME_BLOCK_PLACE, 0.6f);
        return true;
    }

    private static Built planFoam(Level level, Vec3 at) {
        BlockPos c = BlockPos.containing(at);
        Built out = new Built();
        Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
        int r = (int) Math.ceil(FOAM_RADIUS);
        BlockState foam = Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
        List<BlockPos> list = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
            if (Math.sqrt(dx * dx + dy * dy + dz * dz) <= FOAM_RADIUS) list.add(c.offset(dx, dy, dz));
        }
        list.sort(Comparator.comparingDouble(b -> b.distToCenterSqr(at.x, at.y, at.z)));
        for (BlockPos b : list) {
            if (cells.size() >= FOAM_MAX_CELLS) break;
            if (DeployedStructures.canFill(level, b)) cells.put(b, foam);
        }
        cells.forEach((k, st) -> out.cells.put(k, new Cell(st, DeployedStructures.defaultHp(st))));
        if (out.cells.isEmpty()) out.fail = "這裡放不下";
        return out;
    }

    // ── 20 摺疊防彈掩體 ───────────────────────────────────────────────────────

    /** 面向前方 2 格、寬 4 的淺弧（兩端往自己縮 1 格）：每欄深板岩磚＋深板岩磚下半磚。 */
    private static boolean foldCover(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 center = p.position().add(Vec3.directionFromRotation(0, p.getYRot()).scale(2));
        String why = DeployedStructures.blocked(p, center);
        if (why != null) { msg(p, why); return false; }
        Built b = planCover(level, p);
        if (b.fail != null || DeployedStructures.placeCells(level, p, b.cells, level.getGameTime() + COVER_TICKS, null) == 0) { msg(p, "前方放不下掩體"); return false; }
        sound(level, center, SoundEvents.DEEPSLATE_BRICKS_PLACE, 0.8f);
        return true;
    }

    private static Built planCover(Level level, Player p) {
        Built out = new Built();
        Vec3 f = Vec3.directionFromRotation(0, p.getYRot());
        Vec3 s = f.yRot((float) (Math.PI / 2));
        Vec3 center = p.position().add(f.scale(2));
        Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
        BlockState brick = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState slab = Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        int baseY = p.blockPosition().getY();
        for (double off : new double[]{-1.5, -0.5, 0.5, 1.5}) {
            Vec3 col = center.add(s.scale(off)).subtract(Math.abs(off) > 1 ? f : Vec3.ZERO);
            int x = (int) Math.floor(col.x), z = (int) Math.floor(col.z);
            int y = groundY(level, x, z, baseY, 1, 1, null);
            if (y == Integer.MIN_VALUE) continue;
            BlockPos at = new BlockPos(x, y, z);
            cells.put(at, brick);
            cells.put(at.above(), slab);
        }
        cells.forEach((k, st) -> out.cells.put(k, new Cell(st, DeployedStructures.defaultHp(st))));
        if (out.cells.isEmpty()) out.fail = "前方放不下掩體";
        return out;
    }

    // ── 21 戰術空橋 ───────────────────────────────────────────────────────────

    /** 腳下高度 y-1 往最近的四方向延伸 10 格、寬 2：上半格鐵活板門橋面、兩側每 2 格一根鐵柵欄；遇到擋路的方塊就停。 */
    private static boolean skyBridge(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos origin = p.blockPosition();
        String why = DeployedStructures.blocked(p, p.position());
        if (why != null) { msg(p, why); return false; }
        Built b = planBridge(level, p);
        if (b.fail != null || DeployedStructures.placeCells(level, p, b.cells, level.getGameTime() + BRIDGE_TICKS, p, Spread.from(Vec3.atCenterOf(origin))) == 0) { msg(p, "前方放不下空橋"); return false; }
        sound(level, p.position(), SoundEvents.IRON_TRAPDOOR_CLOSE, 0.8f);
        return true;
    }

    private static Built planBridge(Level level, Player p) {
        Built out = new Built();
        Direction dir = Direction.fromYRot(p.getYRot());
        BlockPos origin = p.blockPosition();
        Map<BlockPos, Cell> fixed = out.cells;
        BlockState deck = Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.HALF, Half.TOP).setValue(TrapDoorBlock.OPEN, false);
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        for (int i = 1; i <= BRIDGE_LENGTH; i++) {
            boolean blocked = false;
            for (int lat = 0; lat <= 1; lat++) {
                BlockPos top = rel(origin, dir, i, lat, 0);
                if (!level.getBlockState(top).getCollisionShape(level, top).isEmpty()
                    || !level.getBlockState(top.above()).getCollisionShape(level, top.above()).isEmpty()) blocked = true;
            }
            if (blocked) break; // 遇到擋路的方塊就停，不穿牆
            for (int lat = 0; lat <= 1; lat++) {
                BlockPos d = rel(origin, dir, i, lat, -1);
                if (level.getBlockState(d).isAir() || level.getBlockState(d).canBeReplaced()) put(fixed, d, deck, 80f);
            }
            if (i % 2 == 0) { // 兩側護欄：橋面外側各一根（橋面 lat 0..1，護欄在 -1 與 2）
                put(fixed, rel(origin, dir, i, -1, 0), bars, 80f);
                put(fixed, rel(origin, dir, i, 2, 0), bars, 80f);
            }
        }
        if (fixed.isEmpty()) out.fail = "前方放不下空橋";
        return out;
    }

    // ── 23 速成戰術鷹架 ───────────────────────────────────────────────────────

    /** 以自己為中心 3×3、高 5 的鷹架：四角木柵欄支柱，頂上木板平台（一格留給梯子），平台邊緣一圈下半磚；放好後把人傳到平台上。 */
    private static boolean quickTower(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos o = p.blockPosition();
        String why = DeployedStructures.blocked(p, p.position());
        if (why != null) { msg(p, why); return false; }
        Built b = planTower(level, p);
        if (b.fail != null) { msg(p, b.fail); return false; }
        Map<BlockPos, Cell> cells = b.cells;
        List<List<BlockPos>> pillars = b.pillars;
        List<BlockPos> extra = b.extra;
        // 鷹架自下而上長；長完才把人送上平台（平台還沒長好就傳上去會直接掉下來）；期間人跑開就不傳
        final BlockPos towerBase = o;
        int n = DeployedStructures.placeCells(level, p, cells, level.getGameTime() + TOWER_TICKS, p,
            Spread.bottomUp().then(() -> {
                if (p.isAlive() && !p.isSpectator() && p.level() == level
                    && p.distanceToSqr(towerBase.getX() + 0.5, towerBase.getY(), towerBase.getZ() + 0.5) <= 9.0) {
                    p.teleportTo(towerBase.getX() + 0.5, towerBase.getY() + 5.0, towerBase.getZ() + 0.5);
                }
            }));
        if (n < 10) { msg(p, "這裡搭不起來"); return false; }
        DeployedStructures.groupPillars(level, pillars, TOWER_COLLAPSE_PILLARS, extra);
        sound(level, p.position(), SoundEvents.WOOD_PLACE, 0.8f);
        return true;
    }

    private static Built planTower(Level level, Player p) {
        Built out = new Built();
        BlockPos o = p.blockPosition();
        // 頭上 6 格淨空（含梯子靠的那面）
        headroom:
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 2; dz++) for (int dy = 0; dy <= 5; dy++) {
            BlockPos c = o.offset(dx, dy, dz);
            if (!level.getBlockState(c).isAir() && !level.getBlockState(c).canBeReplaced()
                && !(dz == 0 && dx == 0 && dy <= 1)) { out.fail = "頭上空間不夠，無法搭鷹架"; break headroom; }
        }
        Map<BlockPos, Cell> cells = out.cells;
        List<List<BlockPos>> pillars = new ArrayList<>();
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        for (int dx : new int[]{-1, 1}) for (int dz : new int[]{-1, 1}) {
            List<BlockPos> col = new ArrayList<>();
            for (int dy = 0; dy <= 3; dy++) { BlockPos b = o.offset(dx, dy, dz); put(cells, b, fence, 100f); col.add(b); }
            pillars.add(col);
        }
        List<BlockPos> extra = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            boolean hole = dx == 0 && dz == 1; // 梯子出口
            BlockPos plat = o.offset(dx, 4, dz);
            if (!hole) { put(cells, plat, planks, 150f); extra.add(plat); }
            boolean edge = dx != 0 || dz != 0;
            if (edge && !hole) { BlockPos sl = plat.above(); put(cells, sl, slab, 100f); extra.add(sl); }
        }
        // 梯子靠在 (0, +2) 的木板柱上，從地面到平台出口
        for (int dy = 0; dy <= 3; dy++) { BlockPos b = o.offset(0, dy, 2); put(cells, b, planks, 150f); extra.add(b); }
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH);
        for (int dy = 0; dy <= 4; dy++) { BlockPos b = o.offset(0, dy, 1); put(cells, b, ladder, 60f); extra.add(b); }
        out.pillars = pillars;
        out.extra = extra;
        return out;
    }

    // ── 24 防爆沙包碉堡 ───────────────────────────────────────────────────────

    /** 開口朝向丟的人：寬 7（內部 3）、深 4（內部 2）、高 2、厚 2 的 U 字形；外層紅砂岩階梯，內層砂岩；背牆上方多蓋一排。 */
    private static boolean bunker(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner, Direction dir) {
        Built b = planBunker(level, at, dir);
        if (DeployedStructures.placeCells(level, owner, b.cells, level.getGameTime() + BUNKER_TICKS, null) == 0) return false;
        sound(level, at, SoundEvents.SAND_PLACE, 0.7f);
        return true;
    }

    private static Built planBunker(Level level, Vec3 at, Direction dir) {
        Built out = new Built();
        BlockPos land = BlockPos.containing(at);
        int gy = groundY(level, land.getX(), land.getZ(), land.getY(), 1, 3, null);
        BlockPos base = new BlockPos(land.getX(), gy == Integer.MIN_VALUE ? land.getY() : gy, land.getZ());
        Map<BlockPos, Cell> cells = out.cells; // 開口朝向丟的人（背牆在飛行方向那一端）
        // along: 0 = 開口那一排，往飛行方向增加；lateral -3..3；內部 along 0..1、lateral -1..1
        for (int along = 0; along <= 3; along++) {
            for (int lat = -3; lat <= 3; lat++) {
                boolean interior = along <= 1 && Math.abs(lat) <= 1;
                if (interior) continue;
                boolean back = along >= 2;
                boolean outer = back ? along == 3 : Math.abs(lat) == 3;
                BlockState st = outer
                    ? Blocks.RED_SANDSTONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, back ? dir : (lat < 0 ? dir.getCounterClockWise() : dir.getClockWise()))
                    : Blocks.SANDSTONE.defaultBlockState();
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos b = rel(base, dir, along, lat, dy);
                    cells.put(b, new Cell(st, outer ? 300f : 600f, outer ? 0.2f : 0f));
                }
                if (back) cells.put(rel(base, dir, along, lat, 2), new Cell(Blocks.SANDSTONE.defaultBlockState(), outer ? 300f : 600f, 0f));
            }
        }
        return out;
    }

    // ── 25 違章建築 ───────────────────────────────────────────────────────────

    /** 5×5×4：牆為木板與鵝卵石混搭，1～2 個門洞（至少 1 個），2～4 個蜘蛛網，屋頂缺一角；實體所在格自動略過，所以會罩住人。 */
    private static boolean shack(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        Built b = planShack(level, at);
        if (DeployedStructures.placeCells(level, owner, b.cells, level.getGameTime() + SHACK_TICKS, null) == 0) return false;
        sound(level, at, SoundEvents.WOOD_PLACE, 0.7f);
        return true;
    }

    /** 亂數只看落點（原本還混入遊戲時間）：預覽才能跟實際蓋出來的一模一樣；同一個位置蓋出來的門洞、窗、蜘蛛網會相同。 */
    private static Built planShack(Level level, Vec3 at) {
        Built out = new Built();
        BlockPos land = BlockPos.containing(at);
        int gy = groundY(level, land.getX(), land.getZ(), land.getY(), 1, 3, null);
        BlockPos o = new BlockPos(land.getX(), gy == Integer.MIN_VALUE ? land.getY() : gy, land.getZ());
        RandomSource rnd = RandomSource.create(o.asLong());
        Map<BlockPos, Cell> cells = out.cells;
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState(), cobble = Blocks.COBBLESTONE.defaultBlockState();
        List<BlockPos> doors = new ArrayList<>();
        int doorCount = 1 + rnd.nextInt(2);
        Direction[] sides = Direction.Plane.HORIZONTAL.stream().toArray(Direction[]::new);
        for (int i = 0; i < doorCount; i++) {
            Direction d = sides[rnd.nextInt(4)];
            doors.add(o.relative(d, 2));
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            boolean wall = Math.abs(dx) == 2 || Math.abs(dz) == 2;
            for (int dy = 0; dy <= 3; dy++) {
                BlockPos b = o.offset(dx, dy, dz);
                if (dy == 3) { // 屋頂（缺一角）
                    if (dx == 2 && dz == 2) continue;
                    put(cells, b, rnd.nextInt(3) == 0 ? cobble : planks, 100f);
                } else if (wall) {
                    boolean doorHole = dy <= 1 && doors.stream().anyMatch(d -> d.getX() == b.getX() && d.getZ() == b.getZ());
                    if (doorHole) continue;
                    if (dy == 1 && rnd.nextInt(8) == 0) { // 偶爾一格窗（開著的活板門）
                        Direction outward = Math.abs(dx) == 2 ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
                        put(cells, b, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true).setValue(TrapDoorBlock.FACING, outward), 80f);
                        continue;
                    }
                    put(cells, b, rnd.nextBoolean() ? planks : cobble, 100f);
                }
            }
        }
        int webs = 2 + rnd.nextInt(3);
        for (int i = 0; i < webs; i++) { // 蜘蛛網只放在內部、不放門口內側那一格
            BlockPos w = o.offset(rnd.nextInt(3) - 1, rnd.nextInt(2), rnd.nextInt(3) - 1);
            boolean nearDoor = doors.stream().anyMatch(d -> Math.abs(d.getX() - w.getX()) + Math.abs(d.getZ() - w.getZ()) <= 1);
            if (!nearDoor) put(cells, w, Blocks.COBWEB.defaultBlockState(), 20f);
        }
        return out;
    }

    // ── 26 給我上去！（地拔衝天柱）──────────────────────────────────────────

    private static boolean pillar(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        Built b = planPillar(level, at);
        if (b.fail != null) return false;
        final BlockPos o = b.pillarBase;
        final int h = b.pillarHeight;
        Vec3 mid = new Vec3(o.getX() + 1.0, o.getY(), o.getZ() + 1.0);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GRAVEL.defaultBlockState()), mid.x, mid.y + 0.2, mid.z, 40, 0.8, 0.1, 0.8, 0.05);
        sound(level, mid, SoundEvents.GRAVEL_BREAK, 0.5f);
        DeployedStructures.later(level, 10, () -> raisePillar(level, o, h, owner));
        return true;
    }

    private static Built planPillar(Level level, Vec3 at) {
        Built out = new Built();
        BlockPos land = BlockPos.containing(at);
        int gy = groundY(level, land.getX(), land.getZ(), land.getY(), 1, 4, null);
        if (gy == Integer.MIN_VALUE) { out.fail = "這裡放不下"; return out; }
        BlockPos o = new BlockPos(land.getX(), gy, land.getZ());
        // 頭上空間：四欄最低的天花板，柱頂要留 2 格
        int free = 6 + 2;
        for (int dx = 0; dx <= 1; dx++) for (int dz = 0; dz <= 1; dz++) {
            int h = 0;
            while (h < 8 && level.getBlockState(o.offset(dx, h, dz)).getCollisionShape(level, o.offset(dx, h, dz)).isEmpty()) h++;
            free = Math.min(free, h);
        }
        int height = Math.min(6, free - 2);
        if (height < 1) { out.fail = "頭上空間不夠"; return out; }
        out.pillarBase = o;
        out.pillarHeight = height;
        out.cells.putAll(pillarCells(o, height));
        return out;
    }

    private static Map<BlockPos, Cell> pillarCells(BlockPos o, int height) {
        Map<BlockPos, Cell> cells = new LinkedHashMap<>();
        for (int dx = 0; dx <= 1; dx++) for (int dz = 0; dz <= 1; dz++) for (int dy = 0; dy < height; dy++) {
            put(cells, o.offset(dx, dy, dz), dy < (height + 1) / 2 ? Blocks.DIRT.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState(), 200f);
        }
        return cells;
    }

    private static void raisePillar(ServerLevel level, BlockPos o, int height, @Nullable ServerPlayer owner) {
        AABB column = new AABB(o.getX(), o.getY(), o.getZ(), o.getX() + 2, o.getY() + height + 2, o.getZ() + 2);
        double top = o.getY() + height; // 柱頂表面
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, column, x -> x.isAlive() && !x.isSpectator())) {
            e.teleportTo(e.getX(), top + 0.05, e.getZ()); // 先移到柱頂上，再給向上的力道
            e.setDeltaMovement(e.getDeltaMovement().x, 1.4, e.getDeltaMovement().z);
            e.hurtMarked = true;
        }
        Map<BlockPos, Cell> cells = pillarCells(o, height);
        DeployedStructures.placeCells(level, owner, cells, level.getGameTime() + PILLAR_TICKS, null, Spread.bottomUp());
        sound(level, new Vec3(o.getX() + 1, o.getY(), o.getZ() + 1), SoundEvents.STONE_PLACE, 0.5f);
    }

    // ── 28 前方道路施工 ───────────────────────────────────────────────────────

    /** 寬 7、深 2：每一欄隨機放三角錐（橘＋白）、鐵柵欄拒馬（兩格高）、砂礫堆、鵝卵石墩，保證每一欄至少有一格擋路。 */
    private static boolean roadworks(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner, Direction dir) {
        Built b = planRoadworks(level, at, dir);
        if (b.fail != null || DeployedStructures.placeCells(level, owner, b.cells, level.getGameTime() + ROAD_TICKS, null) == 0) return false;
        sound(level, at, SoundEvents.STONE_PLACE, 0.9f);
        return true;
    }

    private static Built planRoadworks(Level level, Vec3 at, Direction dir) {
        Built out = new Built();
        BlockPos land = BlockPos.containing(at);
        RandomSource rnd = RandomSource.create(land.asLong()); // 亂數只看落點，預覽才與實際一致
        Map<BlockPos, Cell> cells = out.cells;
        boolean any = false;
        for (int lat = -3; lat <= 3; lat++) {
            int gy = groundY(level, rel(land, dir, 0, lat, 0).getX(), rel(land, dir, 0, lat, 0).getZ(), land.getY(), 1, 3, null);
            if (gy == Integer.MIN_VALUE) continue;
            BlockPos base = new BlockPos(rel(land, dir, 0, lat, 0).getX(), gy, rel(land, dir, 0, lat, 0).getZ());
            int kind = rnd.nextInt(4);
            for (int along = 0; along <= 1; along++) {
                BlockPos b = base.relative(dir, along);
                int k = along == 0 ? kind : (rnd.nextInt(3) == 0 ? rnd.nextInt(4) : -1);
                switch (k) {
                    case 0 -> { put(cells, b, Blocks.ORANGE_CONCRETE.defaultBlockState(), 150f); put(cells, b.above(), Blocks.WHITE_CONCRETE.defaultBlockState(), 150f); }
                    case 1 -> { put(cells, b, Blocks.IRON_BARS.defaultBlockState(), 200f); put(cells, b.above(), Blocks.IRON_BARS.defaultBlockState(), 200f); }
                    case 2 -> { put(cells, b, Blocks.GRAVEL.defaultBlockState(), 80f); }
                    case 3 -> { put(cells, b, Blocks.COBBLESTONE.defaultBlockState(), 200f); }
                    default -> { }
                }
            }
            any = true;
        }
        if (!any) out.fail = "這裡放不下";
        return out;
    }

    // ── 27 鬼打牆（樹葉迷宮）─────────────────────────────────────────────────

    /**
     * 39×39、高 7（0.88.46，原 9×9 高 3）：預設 19×19 格（設定 [special] maze_cells）的生成樹迷宮（每格 1 寬通道），外牆開 4 個出口，
     * 再隨機打通幾處；每格樹葉耐久 12。每一欄各自從當地地面起算 7 格高（跟著高低差）；高 7 爬不上去（樹葉不能攀爬、窺探、貼牆滑行）。
     * 方塊量上千，走全場每 tick 方塊額度（BlockBudget）從中心往外分批放。
     */
    private static boolean maze(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        BlockPos land = BlockPos.containing(at);
        RandomSource rnd = RandomSource.create(land.asLong() ^ level.getGameTime());
        final int cellsN = SpecialConfig.get().mazeCells.get(), size = 2 * cellsN + 1, half = size / 2, wallH = 7;
        boolean[][] open = new boolean[size][size]; // true = 通道
        boolean[][] seen = new boolean[cellsN][cellsN];
        java.util.ArrayDeque<int[]> stack = new java.util.ArrayDeque<>();
        int[] start = {rnd.nextInt(cellsN), rnd.nextInt(cellsN)};
        seen[start[0]][start[1]] = true;
        open[1 + 2 * start[0]][1 + 2 * start[1]] = true;
        stack.push(start);
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!stack.isEmpty()) {
            int[] c = stack.peek();
            List<int[]> next = new ArrayList<>();
            for (int[] d : dirs) {
                int nx = c[0] + d[0], nz = c[1] + d[1];
                if (nx >= 0 && nx < cellsN && nz >= 0 && nz < cellsN && !seen[nx][nz]) next.add(new int[]{nx, nz});
            }
            if (next.isEmpty()) { stack.pop(); continue; }
            int[] n = next.get(rnd.nextInt(next.size()));
            seen[n[0]][n[1]] = true;
            open[1 + 2 * n[0]][1 + 2 * n[1]] = true;
            open[1 + c[0] + n[0]][1 + c[1] + n[1]] = true; // 兩格之間的牆打通
            stack.push(n);
        }
        // 兩個外牆出口（通往最近的通道格），再隨機打通幾處內牆
        for (int i = 0; i < 4; i++) {
            int e = 1 + 2 * rnd.nextInt(cellsN);
            switch (rnd.nextInt(4)) {
                case 0 -> open[0][e] = true;
                case 1 -> open[size - 1][e] = true;
                case 2 -> open[e][0] = true;
                default -> open[e][size - 1] = true;
            }
        }
        for (int i = 0; i < cellsN; i++) {
            int x = 1 + rnd.nextInt(size - 2), z = 1 + rnd.nextInt(size - 2);
            if (x % 2 != z % 2) open[x][z] = true; // 只打通「牆段」（偶數與奇數座標相接處），不破壞柱子
        }
        Map<BlockPos, Cell> cells = new LinkedHashMap<>();
        BlockState leaves = com.provinggrounds.registry.PGBlocks.MAZE_LEAVES.get().defaultBlockState();
        for (int dx = 0; dx < size; dx++) for (int dz = 0; dz < size; dz++) {
            if (open[dx][dz]) continue;
            int x = land.getX() - half + dx, z = land.getZ() - half + dz;
            if (!level.isLoaded(new BlockPos(x, land.getY(), z))) continue;
            int gy = mazeGround(level, x, z, land.getY()); // 每欄各自找當地地面：有高低差就跟著高低差
            if (gy == Integer.MIN_VALUE) continue; // 落差太大或沒地面的欄略過
            for (int dy = 0; dy < wallH; dy++) {
                BlockPos bp = new BlockPos(x, gy + dy, z);
                if (level.getBlockState(bp).isAir()) put(cells, bp, leaves, 12f); // 只放在空氣格：原有方塊與花草一律不取代
            }
        }
        if (DeployedStructures.placeCells(level, owner, cells, level.getGameTime() + MAZE_TICKS, null) == 0) return false;
        sound(level, at, SoundEvents.AZALEA_LEAVES_PLACE, 0.8f);
        return true;
    }

    // ── 29 霍格華茲樓梯 ───────────────────────────────────────────────────────

    /** 4×4 底、高 8 的螺旋塔：先排一條保證可走的螺旋樓梯（沿外圈每格升 1），其餘空格隨機放階梯與半磚（不擋主路）。 */
    private static boolean hogwarts(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        Built b = planStairs(level, at);
        if (b.fail != null || DeployedStructures.placeCells(level, owner, b.cells, level.getGameTime() + STAIRS_TICKS, null, Spread.bottomUp()) == 0) return false;
        sound(level, at, SoundEvents.STONE_PLACE, 0.7f);
        return true;
    }

    private static Built planStairs(Level level, Vec3 at) {
        Built out = new Built();
        BlockPos land = BlockPos.containing(at);
        int gy = groundY(level, land.getX(), land.getZ(), land.getY(), 1, 3, null);
        BlockPos o = new BlockPos(land.getX() - 1, gy == Integer.MIN_VALUE ? land.getY() : gy, land.getZ() - 1);
        // 頭上空間決定能蓋幾階
        int free = 10;
        for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) {
            int h = 0;
            while (h < 10 && level.getBlockState(o.offset(dx, h, dz)).getCollisionShape(level, o.offset(dx, h, dz)).isEmpty()) h++;
            free = Math.min(free, h);
        }
        int steps = Math.min(8, free - 2);
        if (steps < 3) { out.fail = "頭上空間不夠"; return out; }
        int[][] ring = {{0, 0}, {1, 0}, {2, 0}, {3, 0}, {3, 1}, {3, 2}, {3, 3}, {2, 3}, {1, 3}, {0, 3}, {0, 2}, {0, 1}};
        Direction[] face = new Direction[12];
        for (int i = 0; i < 12; i++) {
            int[] a = ring[i], b = ring[(i + 1) % 12];
            face[i] = Direction.getNearest(b[0] - a[0], 0, b[1] - a[1]);
        }
        java.util.Set<BlockPos> reserved = new java.util.HashSet<>();
        Map<BlockPos, Cell> cells = out.cells;
        for (int i = 0; i < steps; i++) {
            BlockPos s = o.offset(ring[i][0], 1 + i, ring[i][1]);
            put(cells, s, Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, face[i]), 120f);
            reserved.add(s);
            for (int dy = 1; dy <= 2; dy++) { reserved.add(s.above(dy)); reserved.add(s.relative(face[i]).above(dy - 1)); }
            if (i == 0) for (int dy = 0; dy <= 2; dy++) for (Direction d : Direction.Plane.HORIZONTAL) reserved.add(s.relative(d).above(dy - 1));
        }
        RandomSource rnd = RandomSource.create(o.asLong()); // 亂數只看落點，預覽才與實際一致
        for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) for (int dy = 1; dy <= steps + 2; dy++) {
            BlockPos b = o.offset(dx, dy, dz);
            if (reserved.contains(b) || cells.containsKey(b) || rnd.nextInt(8) != 0) continue;
            BlockState st = switch (rnd.nextInt(3)) {
                case 0 -> Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.from2DDataValue(rnd.nextInt(4)));
                case 1 -> Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.from2DDataValue(rnd.nextInt(4))).setValue(StairBlock.HALF, Half.TOP);
                default -> Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, rnd.nextBoolean() ? SlabType.TOP : SlabType.BOTTOM);
            };
            put(cells, b, st, 120f);
        }
        return out;
    }
}
