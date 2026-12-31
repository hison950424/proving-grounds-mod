package com.provinggrounds.admin.build;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: BuildingCanvas.java
 * 目的: 3D 方向旋轉建築畫布引擎：
 *   - 局部座標 (lx, ly, lz)：lx 左右（+右）、ly 上下（0 = 一樓地面）、lz 前後（0 = 正門、往建築內部遞增）。
 *   - 依玩家面向（NORTH / SOUTH / EAST / WEST）自動旋轉所有方塊座標與方向屬性（樓梯、門、梯子等）。
 *   - 自動往下補齊地基（最深 12 格），在斜坡或丘陵蓋房子也不會懸空。
 *   - 自動記錄每個被覆蓋的原始方塊狀態，支援一鍵完整復原；並收集所有物資箱生成點自動登記進大逃殺地圖。
 */
public final class BuildingCanvas {

    private final ServerLevel level;
    private final BlockPos origin;
    private final Direction facing; // 指向建築內部（玩家面對的方向）
    private final Direction right;
    private final Rotation rotation;
    private final Map<BlockPos, BlockState> previous = new LinkedHashMap<>();
    private final List<BlockPos> rawLootPoints = new ArrayList<>();
    private final LinkedHashSet<BlockPos> lootPoints = new LinkedHashSet<>();
    private final Set<BlockPos> protectedStairs = new HashSet<>();
    private final List<BlockPos> stairEntryAir = new ArrayList<>();
    private final List<Flight> flights = new ArrayList<>();
    private final List<Well> wells = new ArrayList<>();
    private final Set<BlockPos> narrowAllowed = new HashSet<>();
    private boolean interiorRules = true;
    private BlockState foundationBlock = Blocks.STONE_BRICKS.defaultBlockState();

    public BuildingCanvas(ServerLevel level, BlockPos origin, Direction facing) {
        this.level = level;
        this.origin = origin;
        this.facing = facing.getAxis().isHorizontal() ? facing : Direction.NORTH;
        this.right = this.facing.getClockWise();
        this.rotation = switch (this.facing) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    /** 一座樓層連接樓梯的實際位置（世界座標；entry／approach／exit 是腳的位置），給 StairFlightTest 檢查動線。 */
    static final class Flight {
        final int lower, upper;
        final List<BlockPos> entry = new ArrayList<>(), approach = new ArrayList<>(), exit = new ArrayList<>();
        final List<BlockPos> treads = new ArrayList<>(), platforms = new ArrayList<>();

        Flight(int lower, int upper) {
            this.lower = lower;
            this.upper = upper;
        }
    }

    /** 計算放置基準點（玩家前方 2 格；若正在空中飛行，自動往下對齊 24 格內的實心地面）。預覽框與實際生成共用。 */
    public static BlockPos anchorFor(Player p) {
        Direction dir = p.getDirection();
        BlockPos base = p.blockPosition().relative(dir, 2);
        Level lv = p.level();
        if (!p.onGround()) {
            for (int dy = 0; dy <= 24; dy++) {
                BlockPos check = base.below(dy);
                BlockState below = lv.getBlockState(check.below());
                if (isSolidGround(below)) {
                    return check;
                }
            }
        }
        return base;
    }

    private static boolean isSolidGround(BlockState s) {
        if (s.isAir() || s.liquid() || s.canBeReplaced()) return false;
        if (s.is(BlockTags.LEAVES) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS)) return false;
        return s.blocksMotion();
    }

    /** 這個範圍允許只有 1 格寬（窄樓梯間）。 */
    public void allowNarrow(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) narrowAllowed.add(toWorld(x, y, z));
    }

    /** 不套用建築通則（野外掩體：貼著斜坡、本身就是掩體）。 */
    void skipInteriorRules() { interiorRules = false; }

    public BuildingCanvas foundation(Block block) {
        this.foundationBlock = block.defaultBlockState();
        return this;
    }

    /** 局部座標轉世界座標。 */
    public BlockPos toWorld(int lx, int ly, int lz) {
        return origin.offset(
            right.getStepX() * lx + facing.getStepX() * lz,
            ly,
            right.getStepZ() * lx + facing.getStepZ() * lz
        );
    }

    /** 世界座標轉局部座標 {lx, ly, lz}。 */
    int[] toLocal(BlockPos p) {
        int dx = p.getX() - origin.getX(), dz = p.getZ() - origin.getZ();
        return new int[] { dx * right.getStepX() + dz * right.getStepZ(), p.getY() - origin.getY(), dx * facing.getStepX() + dz * facing.getStepZ() };
    }

    /** 這個範圍要保持淨空（通則補掩體與物資點都避開），例如天橋接口。 */
    public void keepClear(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) protectedStairs.add(toWorld(x, y, z));
    }

    /** 放置單一方塊（自動依面向旋轉方向屬性，並保存原始方塊供復原）。 */
    public void set(int lx, int ly, int lz, BlockState state) {
        // 防呆：玻璃片與鐵柵欄（皆繼承 IronBarsBlock）不可放置於地底（ly <= 0）
        if (ly <= 0 && state.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock) return;
        BlockPos pos = toWorld(lx, ly, lz);
        if (!level.isInWorldBounds(pos)) return;
        previous.putIfAbsent(pos, level.getBlockState(pos));
        Block plain = InteriorRules.replacement(state.getBlock());
        BlockState rotated = plain != state.getBlock() ? plain.defaultBlockState() : state.rotate(rotation);
        level.setBlock(pos, rotated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    public void set(int lx, int ly, int lz, Block block) {
        set(lx, ly, lz, block.defaultBlockState());
    }

    public void air(int lx, int ly, int lz) {
        set(lx, ly, lz, Blocks.AIR.defaultBlockState());
    }

    /** 清除整個佔地空間內的雜草、樹葉與舊方塊。 */
    public void clear(int x0, int y0, int z0, int x1, int y1, int z1) {
        box(x0, y0, z0, x1, y1, z1, Blocks.AIR.defaultBlockState());
    }

    /** 實心方體。 */
    public void box(int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
        box(x0, y0, z0, x1, y1, z1, block.defaultBlockState());
    }

    public void box(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minY = Math.min(y0, y1), maxY = Math.max(y0, y1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int y = minY; y <= maxY; y++)
            for (int z = minZ; z <= maxZ; z++)
                for (int x = minX; x <= maxX; x++)
                    set(x, y, z, state);
    }

    /** 鋪設地板並自動在下方補齊山坡地基（只對 y <= 0 補地基）。 */
    public void floor(int x0, int y, int z0, int x1, int z1, Block block) {
        floor(x0, y, z0, x1, z1, block.defaultBlockState());
    }

    public void floor(int x0, int y, int z0, int x1, int z1, BlockState state) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                set(x, y, z, state);
                if (y <= 0) fillFoundationDown(x, y - 1, z);
            }
        }
    }

    /** 往下補地基直到碰到實心地面（最深 16 格）。 */
    public void fillFoundationDown(int lx, int startY, int lz) {
        for (int dy = 0; dy < 16; dy++) {
            BlockPos pos = toWorld(lx, startY - dy, lz);
            if (!level.isInWorldBounds(pos)) break;
            BlockState cur = level.getBlockState(pos);
            if (isSolidGround(cur)) break;
            previous.putIfAbsent(pos, cur);
            level.setBlock(pos, foundationBlock, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /** 四面外牆（不含地板與屋頂）。 */
    public void walls(int x0, int y0, int z0, int x1, int y1, int z1, Block wall) {
        walls(x0, y0, z0, x1, y1, z1, wall.defaultBlockState());
    }

    public void walls(int x0, int y0, int z0, int x1, int y1, int z1, BlockState wall) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minY = Math.min(y0, y1), maxY = Math.max(y0, y1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                set(x, y, minZ, wall);
                set(x, y, maxZ, wall);
            }
            for (int z = minZ; z <= maxZ; z++) {
                set(minX, y, z, wall);
                set(maxX, y, z, wall);
            }
        }
    }

    /** 四角立柱。 */
    public void cornerPillars(int x0, int y0, int z0, int x1, int y1, int z1, Block pillar) {
        pillar(x0, y0, y1, z0, pillar);
        pillar(x1, y0, y1, z0, pillar);
        pillar(x0, y0, y1, z1, pillar);
        pillar(x1, y0, y1, z1, pillar);
    }

    public void pillar(int lx, int y0, int y1, int lz, Block block) {
        for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) set(lx, y, lz, block);
    }

    /** 屋頂矮牆／女兒牆（每隔一格加高可當射擊掩體）。 */
    public void parapet(int x0, int y, int z0, int x1, int z1, Block block, boolean crenellated) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int x = minX; x <= maxX; x++) {
            set(x, y, minZ, block);
            set(x, y, maxZ, block);
            if (crenellated && (x - minX) % 2 == 0) {
                set(x, y + 1, minZ, block);
                set(x, y + 1, maxZ, block);
            }
        }
        for (int z = minZ; z <= maxZ; z++) {
            set(minX, y, z, block);
            set(maxX, y, z, block);
            if (crenellated && (z - minZ) % 2 == 0) {
                set(minX, y + 1, z, block);
                set(maxX, y + 1, z, block);
            }
        }
    }

    /** 門洞（高 3 格，進出流暢不卡頭）。 */
    public void doorway(int x0, int yBase, int z, int width) {
        for (int dx = 0; dx < width; dx++)
            for (int dy = 0; dy < 3; dy++)
                air(x0 + dx, yBase + dy, z);
    }

    /** 左右牆面上的門洞。 */
    public void doorwaySide(int x, int yBase, int z0, int width) {
        for (int dz = 0; dz < width; dz++)
            for (int dy = 0; dy < 3; dy++)
                air(x, yBase + dy, z0 + dz);
    }

    /** 雙開門（基準朝向 NORTH 往建築內）。 */
    public void doubleDoor(int lxLeft, int yBase, int lz, Block doorBlock) {
        BlockState lowerL = doorBlock.defaultBlockState()
            .setValue(DoorBlock.FACING, Direction.NORTH)
            .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
            .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        BlockState upperL = lowerL.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        BlockState lowerR = doorBlock.defaultBlockState()
            .setValue(DoorBlock.FACING, Direction.NORTH)
            .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
            .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        BlockState upperR = lowerR.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        set(lxLeft, yBase, lz, lowerL);
        set(lxLeft, yBase + 1, lz, upperL);
        set(lxLeft + 1, yBase, lz, lowerR);
        set(lxLeft + 1, yBase + 1, lz, upperR);
    }

    /** 玻璃窗（水平沿 X；自動夾住 y0 >= 1 防止誤設負數插進地底）。 */
    public void windowX(int x0, int y0, int z, int x1, int y1, Block glass) {
        int loX = Math.min(x0, x1), hiX = Math.max(x0, x1);
        int loY = Math.max(1, Math.min(y0, y1)), hiY = Math.max(loY, Math.max(y0, y1));
        for (int y = loY; y <= hiY; y++)
            for (int x = loX; x <= hiX; x++)
                set(x, y, z, glass);
    }

    /** 玻璃窗（水平沿 Z；自動夾住 y0 >= 1 防止誤設負數插進地底）。 */
    public void windowZ(int x, int y0, int z0, int z1, int y1, Block glass) {
        int loZ = Math.min(z0, z1), hiZ = Math.max(z0, z1);
        int loY = Math.max(1, Math.min(y0, y1)), hiY = Math.max(loY, Math.max(y0, y1));
        for (int y = loY; y <= hiY; y++)
            for (int z = loZ; z <= hiZ; z++)
                set(x, y, z, glass);
    }

    /** 樓梯（canonicalDir = 樓梯往上升的方向，NORTH = 往建築內、SOUTH = 往正門、EAST = 往右、WEST = 往左）。 */
    public void stair(int lx, int ly, int lz, Block stairBlock, Direction canonicalDir) {
        set(lx, ly, lz, stairBlock.defaultBlockState().setValue(StairBlock.FACING, canonicalDir));
    }

    public void topSlab(int lx, int ly, int lz, Block slabBlock) {
        set(lx, ly, lz, slabBlock.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
    }

    public void bottomSlab(int lx, int ly, int lz, Block slabBlock) {
        set(lx, ly, lz, slabBlock.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
    }

    /** 沿 Z 方向上升的室內樓梯（同時自動清出頭頂與底部上梯空間）。 */
    public void stairsAlongZ(int lx, int yStart, int zStart, int steps, int dzStep, Block stairBlock) {
        Direction dir = dzStep > 0 ? Direction.NORTH : Direction.SOUTH;
        protectStairAir(lx, yStart, zStart - dzStep);
        for (int i = 0; i < steps; i++) {
            int y = yStart + i;
            int z = zStart + i * dzStep;
            stair(lx, y, z, stairBlock, dir);
            protectedStairs.add(toWorld(lx, y, z));
            for (int dy = 1; dy <= 3; dy++) {
                air(lx, y + dy, z);
                protectedStairs.add(toWorld(lx, y + dy, z));
            }
        }
    }

    /** 沿 X 方向上升的室內樓梯（同時清出頭頂與底部上梯空間）。 */
    public void stairsAlongX(int xStart, int yStart, int lz, int steps, int dxStep, Block stairBlock) {
        Direction dir = dxStep > 0 ? Direction.EAST : Direction.WEST;
        protectStairAir(xStart - dxStep, yStart, lz);
        for (int i = 0; i < steps; i++) {
            int y = yStart + i;
            int x = xStart + i * dxStep;
            stair(x, y, lz, stairBlock, dir);
            protectedStairs.add(toWorld(x, y, lz));
            for (int dy = 1; dy <= 3; dy++) {
                air(x, y + dy, lz);
                protectedStairs.add(toWorld(x, y + dy, lz));
            }
        }
    }

    private void protectStairAir(int lx, int baseY, int lz) {
        for (int dy = 0; dy <= 2; dy++) {
            air(lx, baseY + dy, lz);
            BlockPos wp = toWorld(lx, baseY + dy, lz);
            protectedStairs.add(wp);
            stairEntryAir.add(wp);
        }
    }

    /** 只要原本該格在建築樓板範圍內（不是外牆後方的空氣），清出一格讓上樓動線不卡障礙物。 */
    private void clearApproachIfInteriorFloor(int lx, int floorY, int lz) {
        BlockPos floorPos = toWorld(lx, floorY, lz);
        if (!level.isInWorldBounds(floorPos)) return;
        if (!level.getBlockState(floorPos).blocksMotion()) return;
        BlockState atEye = level.getBlockState(floorPos.above(2));
        // 若正前方是室內裝飾（非實體牆或只有低矮家具）或室內無天花板封牆阻隔，維持暢通入口
        if (atEye.isAir()) {
            for (int cy = floorY + 1; cy <= floorY + 3; cy++) {
                BlockPos wp = toWorld(lx, cy, lz);
                air(lx, cy, lz);
                protectedStairs.add(wp);
                stairEntryAir.add(wp);
            }
        }
    }

    /**
     * 完整樓層連接樓梯（沿 Z 方向上升）：務必在鋪完上層樓板之後呼叫。
     * 最後一階精準落在 y = upperFloorY 與上層地板齊平，自動切開上層開口、預留底部 2 格上梯走道，
     * 並保護整座樓梯不受後續海晶燈／家具／物資點覆蓋。
     * 擺放規則（StairFlightTest 會檢查）：起點前要有 2 格室內空地，不可靠自動挖牆；上下兩座不可相貼，
     * 同一位置要往上接就用同方向、同起點疊上去，不要在原地折返。
     */
    public void staircaseZ(int x0, int x1, int lowerFloorY, int upperFloorY, int zStart, int dzStep,
                           Block stairBlock, @Nullable Block landingBlock, @Nullable Block underBlock) {
        straightStairs(x0, x1, lowerFloorY, upperFloorY, zStart, dzStep, true, stairBlock, landingBlock, underBlock);
    }

    /** 同 staircaseZ，但沿 X 方向上升（z0..z1 是樓梯寬度）；房間前後太淺時用這個。 */
    public void staircaseX(int z0, int z1, int lowerFloorY, int upperFloorY, int xStart, int dxStep,
                           Block stairBlock, @Nullable Block landingBlock, @Nullable Block underBlock) {
        straightStairs(z0, z1, lowerFloorY, upperFloorY, xStart, dxStep, false, stairBlock, landingBlock, underBlock);
    }

    private void straightStairs(int side0, int side1, int lowerFloorY, int upperFloorY, int start, int step, boolean alongZ,
                                Block stairBlock, @Nullable Block landingBlock, @Nullable Block underBlock) {
        int steps = upperFloorY - lowerFloorY;
        if (steps <= 0) return;
        Direction dir = alongZ ? (step > 0 ? Direction.NORTH : Direction.SOUTH) : (step > 0 ? Direction.EAST : Direction.WEST);
        Flight flight = new Flight(lowerFloorY, upperFloorY);
        for (int side = Math.min(side0, side1); side <= Math.max(side0, side1); side++) {
            stairEntry(flight, alongZ ? side : start - step, alongZ ? start - step : side,
                alongZ ? side : start - 2 * step, alongZ ? start - 2 * step : side, landingBlock);
        }
        for (int i = 0; i < steps; i++) {
            int y = lowerFloorY + 1 + i;
            int at = start + i * step;
            int topClear = (i == 0 && steps > 4) ? Math.min(y + 3, upperFloorY - 1) : Math.max(y + 3, upperFloorY + 2);
            for (int side = Math.min(side0, side1); side <= Math.max(side0, side1); side++) {
                tread(flight, alongZ ? side : at, y, alongZ ? at : side, dir, stairBlock, i > 0 ? underBlock : null, topClear);
            }
        }
        int landing = start + steps * step;
        for (int side = Math.min(side0, side1); side <= Math.max(side0, side1); side++) {
            stairExit(flight, alongZ ? side : landing, alongZ ? landing : side, landingBlock);
        }
        flights.add(flight);
    }

    /**
     * 小塔樓用的沿牆轉角樓梯：先沿 Z 走 leg1 階，轉角平台後往 dxTurn 方向走最多 leg2 階，再轉一次往回走完剩下的階數。
     * 每一層用同樣參數往上疊即可，出口與下一層起點自然分開。
     *
     * @param outerX 第一段最外側（貼牆）那一欄；寬度往 dxTurn 方向長
     */
    public void cornerStairs(int outerX, int width, int lowerFloorY, int upperFloorY, int zStart, int dzStep, int dxTurn,
                             int leg1, int leg2, Block stairBlock, Block landingBlock, Block underBlock) {
        int steps = upperFloorY - lowerFloorY;
        Flight flight = new Flight(lowerFloorY, upperFloorY);
        for (int w = 0; w < width; w++) {
            int x = outerX + w * dxTurn;
            stairEntry(flight, x, zStart - dzStep, x, zStart - 2 * dzStep, landingBlock);
        }
        int y = lowerFloorY;
        int zCorner = zStart + leg1 * dzStep;
        int xLeg2 = outerX + width * dxTurn;
        for (int i = 0; i < leg1; i++) {
            y++;
            for (int w = 0; w < width; w++) {
                tread(flight, outerX + w * dxTurn, y, zStart + i * dzStep, dzStep > 0 ? Direction.NORTH : Direction.SOUTH,
                    stairBlock, i > 0 ? underBlock : null, y + 3);
            }
        }
        cornerPlatform(flight, outerX, y, zCorner, width, dxTurn, dzStep, underBlock);
        int second = Math.min(leg2, steps - leg1);
        for (int i = 0; i < second; i++) {
            y++;
            for (int w = 0; w < width; w++) {
                tread(flight, xLeg2 + i * dxTurn, y, zCorner + w * dzStep, dxTurn > 0 ? Direction.EAST : Direction.WEST,
                    stairBlock, underBlock, y + 3);
            }
        }
        int xCorner2 = xLeg2 + second * dxTurn;
        int third = steps - leg1 - second;
        if (third <= 0) {
            for (int w = 0; w < width; w++) stairExit(flight, xCorner2, zCorner + w * dzStep, landingBlock);
        } else {
            cornerPlatform(flight, xCorner2, y, zCorner, width, dxTurn, dzStep, underBlock);
            for (int i = 0; i < third; i++) {
                y++;
                for (int w = 0; w < width; w++) {
                    tread(flight, xCorner2 + w * dxTurn, y, zCorner - (i + 1) * dzStep, dzStep > 0 ? Direction.SOUTH : Direction.NORTH,
                        stairBlock, underBlock, y + 3);
                }
            }
            for (int w = 0; w < width; w++) stairExit(flight, xCorner2 + w * dxTurn, zCorner - (third + 1) * dzStep, landingBlock);
        }
        flights.add(flight);
    }

    private void cornerPlatform(Flight flight, int x0, int y, int z0, int width, int dx, int dz, Block block) {
        for (int a = 0; a < width; a++) for (int b = 0; b < width; b++) {
            int x = x0 + a * dx, z = z0 + b * dz;
            set(x, y, z, block);
            BlockPos p = toWorld(x, y, z);
            protectedStairs.add(p);
            flight.platforms.add(p);
            for (int cy = y + 1; cy <= y + 3; cy++) {
                air(x, cy, z);
                protectedStairs.add(toWorld(x, cy, z));
            }
        }
    }

    /** 樓梯起點：第 1 格清出 3 格高，第 2 格只清室內家具，不挖牆。 */
    private void stairEntry(Flight flight, int x1, int z1, int x2, int z2, @Nullable Block landingBlock) {
        int floorY = flight.lower;
        if (!level.getBlockState(toWorld(x1, floorY, z1)).blocksMotion()) {
            set(x1, floorY, z1, landingBlock != null ? landingBlock : foundationBlock.getBlock());
        }
        openAbove(x1, floorY, z1);
        clearApproachIfInteriorFloor(x2, floorY, z2);
        flight.entry.add(toWorld(x1, floorY + 1, z1));
        flight.approach.add(toWorld(x2, floorY + 1, z2));
    }

    private void stairExit(Flight flight, int x, int z, @Nullable Block landingBlock) {
        if (landingBlock != null) {
            set(x, flight.upper, z, landingBlock);
            protectedStairs.add(toWorld(x, flight.upper, z));
        }
        openAbove(x, flight.upper, z);
        flight.exit.add(toWorld(x, flight.upper + 1, z));
    }

    /** 樓梯出入口上方 3 格淨空，最後定案時會再清一次。 */
    private void openAbove(int x, int floorY, int z) {
        for (int cy = floorY + 1; cy <= floorY + 3; cy++) {
            air(x, cy, z);
            BlockPos wp = toWorld(x, cy, z);
            protectedStairs.add(wp);
            stairEntryAir.add(wp);
        }
    }

    private void tread(Flight flight, int x, int y, int z, Direction dir, Block stairBlock, @Nullable Block underBlock, int topClear) {
        if (underBlock != null) {
            set(x, y - 1, z, underBlock);
            protectedStairs.add(toWorld(x, y - 1, z));
        }
        stair(x, y, z, stairBlock, dir);
        BlockPos p = toWorld(x, y, z);
        protectedStairs.add(p);
        flight.treads.add(p);
        for (int cy = y + 1; cy <= topClear; cy++) {
            air(x, cy, z);
            protectedStairs.add(toWorld(x, cy, z));
        }
    }

    /** 1 格高櫃檯／長桌掩體。 */
    public void counter(int x0, int z0, int x1, int z1, int yBase, Block body) {
        box(x0, yBase, z0, x1, yBase, z1, body);
    }

    /** 1.5 格蹲射掩體（下實心方塊＋上下半磚檯面）。 */
    public void tallCover(int x0, int z0, int x1, int z1, int yBase, Block base, Block topSlab) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                set(x, yBase, z, base);
                bottomSlab(x, yBase + 1, z, topSlab);
            }
        }
    }

    /** 工作桌＋座椅（chairFacing 為座椅面對書桌的方向，例如 NORTH = 面向 +Z）。 */
    public void deskUnit(int lx, int yBase, int lz, Block deskBlock, Block chairStair, Direction chairFacing) {
        set(lx, yBase, lz, deskBlock);
        int cx = lx - switch (chairFacing) {
            case EAST -> 1;
            case WEST -> -1;
            default -> 0;
        };
        int cz = lz - switch (chairFacing) {
            case NORTH -> 1;
            case SOUTH -> -1;
            default -> 0;
        };
        stair(cx, yBase, cz, chairStair, chairFacing);
    }

    /** 機櫃／配電柱掩體。 */
    public void serverRack(int lx, int yBase, int lz, int height, Block body, Block accent) {
        for (int dy = 0; dy < height; dy++) {
            set(lx, yBase + dy, lz, (dy == height - 1) ? accent : body);
        }
    }

    /** 室內花圃／綠植景觀掩體（外框＋泥土＋植物頂）。 */
    public void planter(int x0, int z0, int x1, int z1, int yBase, Block border, Block soil, Block foliage) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                boolean edge = (x == minX || x == maxX || z == minZ || z == maxZ) && (maxX - minX >= 2 && maxZ - minZ >= 2);
                if (edge) {
                    set(x, yBase, z, border);
                } else {
                    set(x, yBase, z, soil);
                    set(x, yBase + 1, z, foliage);
                }
            }
        }
    }

    /** 雙格病床／床鋪掩體（沿 X 或 Z 擺放，取長邊方向放枕頭）。 */
    public void bedUnit(int x0, int z0, int x1, int z1, int yBase, Block blanket, Block pillow) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        box(minX, yBase, minZ, maxX, yBase, maxZ, blanket);
        if (maxZ - minZ >= maxX - minX) {
            for (int x = minX; x <= maxX; x++) set(x, yBase, maxZ, pillow);
        } else {
            for (int z = minZ; z <= maxZ; z++) set(minX, yBase, z, pillow);
        }
    }

    /** 沿 X 軸排列的沙發長椅（finalizeShapes 後端點自動轉角）。 */
    public void sofaX(int x0, int x1, int yBase, int lz, Block stairBlock, Direction faceDir) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) stair(x, yBase, lz, stairBlock, faceDir);
    }

    /** 沿 Z 軸排列的沙發長椅。 */
    public void sofaZ(int lx, int yBase, int z0, int z1, Block stairBlock, Direction faceDir) {
        for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) stair(lx, yBase, z, stairBlock, faceDir);
    }

    /** 嵌入式天花板照明網格（自動避開樓梯井與樓梯踏階，絕不吃掉樓梯）。 */
    public void ceilingLights(int x0, int x1, int yCeiling, int z0, int z1, int stepX, int stepZ, Block lightBlock) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int x = minX; x <= maxX; x += Math.max(1, stepX)) {
            for (int z = minZ; z <= maxZ; z += Math.max(1, stepZ)) {
                BlockPos wp = toWorld(x, yCeiling, z);
                if (protectedStairs.contains(wp) || protectedStairs.contains(wp.below())) continue;
                BlockState cur = level.getBlockState(wp);
                BlockState below = level.getBlockState(wp.below());
                if (cur.getBlock() instanceof StairBlock || below.getBlock() instanceof StairBlock) continue;
                set(x, yCeiling, z, lightBlock);
            }
        }
    }

    /** 停放車輛掩體（3×5 或 5×3：黑石輪胎＋彩色車身＋青色玻璃窗＋半磚車頂）。 */
    public void parkedCar(int cx, int yBase, int cz, Block bodyColor, boolean alongZ) {
        if (alongZ) {
            set(cx - 1, yBase, cz - 1, Blocks.BLACK_CONCRETE);
            set(cx + 1, yBase, cz - 1, Blocks.BLACK_CONCRETE);
            set(cx - 1, yBase, cz + 1, Blocks.BLACK_CONCRETE);
            set(cx + 1, yBase, cz + 1, Blocks.BLACK_CONCRETE);
            box(cx - 1, yBase, cz - 2, cx + 1, yBase, cz + 2, bodyColor);
            set(cx - 1, yBase, cz - 1, Blocks.BLACK_CONCRETE);
            set(cx + 1, yBase, cz - 1, Blocks.BLACK_CONCRETE);
            set(cx - 1, yBase, cz + 1, Blocks.BLACK_CONCRETE);
            set(cx + 1, yBase, cz + 1, Blocks.BLACK_CONCRETE);
            box(cx - 1, yBase + 1, cz - 1, cx + 1, yBase + 1, cz + 1, Blocks.LIGHT_GRAY_STAINED_GLASS);
            for (int x = cx - 1; x <= cx + 1; x++) {
                for (int z = cz - 1; z <= cz + 1; z++) {
                    bottomSlab(x, yBase + 2, z, Blocks.SMOOTH_STONE_SLAB);
                }
            }
        } else {
            box(cx - 2, yBase, cz - 1, cx + 2, yBase, cz + 1, bodyColor);
            set(cx - 1, yBase, cz - 1, Blocks.BLACK_CONCRETE);
            set(cx - 1, yBase, cz + 1, Blocks.BLACK_CONCRETE);
            set(cx + 1, yBase, cz - 1, Blocks.BLACK_CONCRETE);
            set(cx + 1, yBase, cz + 1, Blocks.BLACK_CONCRETE);
            box(cx - 1, yBase + 1, cz - 1, cx + 1, yBase + 1, cz + 1, Blocks.LIGHT_GRAY_STAINED_GLASS);
            for (int x = cx - 1; x <= cx + 1; x++) {
                for (int z = cz - 1; z <= cz + 1; z++) {
                    bottomSlab(x, yBase + 2, z, Blocks.SMOOTH_STONE_SLAB);
                }
            }
        }
    }

    /** 規則結構柱陣掩體。 */
    public void columnGrid(int x0, int x1, int y0, int y1, int z0, int z1, int stepX, int stepZ, Block pillarBlock) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        for (int x = minX; x <= maxX; x += Math.max(1, stepX)) {
            for (int z = minZ; z <= maxZ; z += Math.max(1, stepZ)) {
                pillar(x, y0, y1, z, pillarBlock);
            }
        }
    }

    /** L 型 1.5 格蹲射戰術掩體。 */
    public void bunkerCoverL(int lx, int yBase, int lz, int dx, int dz, Block base, Block topSlab) {
        int xEnd = lx + dx;
        int zEnd = lz + dz;
        tallCover(Math.min(lx, xEnd), lz, Math.max(lx, xEnd), lz, yBase, base, topSlab);
        tallCover(lx, Math.min(lz, zEnd), lx, Math.max(lz, zEnd), yBase, base, topSlab);
    }

    /** 直梯（facingDir = 梯子朝外面向的方向，例如 SOUTH 代表貼在內側北牆面、面向前方玩家）。 */
    public void ladder(int lx, int y0, int y1, int lz, Direction facingDir) {
        BlockState st = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, facingDir);
        for (int y = y0; y <= y1; y++) set(lx, y, lz, st);
    }

    /**
     * 封閉式升降電梯（第 32 批）：井道內部 x0..x1 × z0..z1（底部鋪底座），外圍一圈牆（所以佔地各多 1 格），
     * door 那一側每層一道滑門（跟井道同寬、2 格高），門外側邊的牆上放呼叫按鈕；每層後牆高處嵌一格燈。
     * 局部方向：NORTH＝+lz、SOUTH＝-lz、EAST＝+lx、WEST＝-lx。floorYs 是各層地板 y，由低到高；門寬建議 2。
     * 這裡只登記，實際施工在 finalizeShapes 一開頭，之後放的傢俱才不會擋住井道或入口。
     */
    public void elevator(int x0, int z0, int x1, int z1, Direction door, Block wall, Block light, int... floorYs) {
        // 一部電梯最多停 15 層（車廂面板只有 15 顆樓層鈕）：太高的樓（例如 17 層）只停一部分，其餘樓層只有樓梯
        wells.add(new Well(x0, z0, x1, z1, door, wall, light, com.provinggrounds.lift.LiftMath.trimFloors(floorYs), new ArrayList<>()));
    }

    /** 一口電梯井；buttons 是每層按鈕的世界座標（由低到高），給單元測試檢查。 */
    record Well(int x0, int z0, int x1, int z1, Direction door, Block wall, Block light, int[] floorYs, List<BlockPos> buttons) {
        boolean inside(int x, int z) { return x >= x0 && x <= x1 && z >= z0 && z <= z1; }
        int dx() { return door.getStepX(); }
        int dz() { return -door.getStepZ(); }
        /** 門所在的牆格（不含牆角）。 */
        boolean doorway(int x, int z) { return !inside(x, z) && inside(x - dx(), z - dz()); }
        /** 門外第一格（深 1）。 */
        boolean front(int x, int z) { return doorway(x - dx(), z - dz()); }
    }

    private void buildWells() {
        for (Well w : wells) {
            int base = w.floorYs[0], top = w.floorYs[w.floorYs.length - 1];
            for (int x = w.x0 - 1; x <= w.x1 + 1; x++) for (int z = w.z0 - 1; z <= w.z1 + 1; z++) {
                boolean in = w.inside(x, z);
                for (int y = base + 1; y <= top + 3; y++) {
                    if (in) air(x, y, z);
                    else if (!w.doorway(x, z) || !isFloor(w, y) || !level.getBlockState(toWorld(x, y, z)).isCollisionShapeFullBlock(level, toWorld(x, y, z))) set(x, y, z, w.wall); // 門檻保留原本的地板
                    protectedStairs.add(toWorld(x, y, z));
                }
                set(x, top + 4, z, w.wall);
                if (in) set(x, base, z, PGBlocks.ELEVATOR.isPresent() ? PGBlocks.ELEVATOR.get() : Blocks.IRON_BLOCK);
            }
            int side = 0;
            for (int y : w.floorYs) {
                for (int x = w.x0 - 2; x <= w.x1 + 2; x++) for (int z = w.z0 - 2; z <= w.z1 + 2; z++) {
                    if (w.doorway(x, z)) for (int h = 1; h <= 2; h++) set(x, y + h, z, doorState(w, x, z));
                    else if (w.front(x, z)) openFront(x, y, z);
                }
                set(w.dx() != 0 ? (w.dx() > 0 ? w.x0 - 1 : w.x1 + 1) : (w.x0 + w.x1) / 2, y + 3, w.dz() != 0 ? (w.dz() > 0 ? w.z0 - 1 : w.z1 + 1) : (w.z0 + w.z1) / 2, w.light);
                side = callButton(w, y, side);
            }
        }
    }

    private static boolean isFloor(Well w, int y) {
        for (int f : w.floorYs) if (f == y) return true;
        return false;
    }

    private void openFront(int x, int y, int z) {
        for (int h = 1; h <= 2; h++) {
            air(x, y + h, z);
            protectedStairs.add(toWorld(x, y + h, z)); // 門口與按鈕前不放物資箱
        }
    }

    private BlockState doorState(Well w, int x, int z) {
        if (!PGBlocks.ELEVATOR_DOOR.isPresent()) return Blocks.IRON_BARS.defaultBlockState(); // 單元測試沒有註冊本模組的方塊
        Direction cw = w.door.getClockWise();
        boolean left = w.doorway(x + cw.getStepX(), z - cw.getStepZ()), right = w.doorway(x - cw.getStepX(), z + cw.getStepZ());
        return PGBlocks.ELEVATOR_DOOR.get().defaultBlockState().setValue(com.provinggrounds.block.ElevatorDoorBlock.FACING, w.door)
            .setValue(com.provinggrounds.block.ElevatorDoorBlock.LEAF, left == right ? com.provinggrounds.block.ElevatorDoorBlock.Leaf.BOTH
                : right ? com.provinggrounds.block.ElevatorDoorBlock.Leaf.LEFT : com.provinggrounds.block.ElevatorDoorBlock.Leaf.RIGHT);
    }

    /** 門外側邊、貼著井道牆角放按鈕；兩側挑本來就站得到的那側，跟下面那層同側優先。回傳選了哪一側（-1／1）。 */
    private int callButton(Well w, int y, int last) {
        int best = 0, bestScore = -1, bx = 0, bz = 0;
        for (int s : new int[] { 1, -1 }) {
            int x = w.dx() != 0 ? (w.dx() > 0 ? w.x1 + 2 : w.x0 - 2) : s > 0 ? w.x1 + 1 : w.x0 - 1;
            int z = w.dz() != 0 ? (w.dz() > 0 ? w.z1 + 2 : w.z0 - 2) : s > 0 ? w.z1 + 1 : w.z0 - 1;
            int score = (canStand(toWorld(x, y + 1, z)) && !protectedStairs.contains(toWorld(x, y + 1, z)) ? 2 : 0) + (s == last ? 1 : 0);
            if (score <= bestScore) continue;
            bestScore = score;
            best = s;
            bx = x;
            bz = z;
        }
        openFront(bx, y, bz);
        set(bx, y + 2, bz, PGBlocks.ELEVATOR_BUTTON.isPresent()
            ? PGBlocks.ELEVATOR_BUTTON.get().defaultBlockState().setValue(com.provinggrounds.block.ElevatorButtonBlock.FACING, w.door)
            : Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACING, w.door));
        w.buttons.add(toWorld(bx, y + 2, bz));
        return best;
    }

    /** 和風翹角瓦頂（層層內縮，外圈出簷 1 格）。 */
    public void pagodaRoof(int x0, int yBase, int z0, int x1, int z1, int layers, Block stairBlock, Block capBlock) {
        int minX = Math.min(x0, x1) - 1, maxX = Math.max(x0, x1) + 1;
        int minZ = Math.min(z0, z1) - 1, maxZ = Math.max(z0, z1) + 1;
        for (int layer = 0; layer < layers; layer++) {
            int y = yBase + layer;
            int lx0 = minX + layer, lx1 = maxX - layer;
            int lz0 = minZ + layer, lz1 = maxZ - layer;
            if (lx0 > lx1 || lz0 > lz1) break;
            if (layer == layers - 1 || lx1 - lx0 <= 1 || lz1 - lz0 <= 1) {
                box(lx0, y, lz0, lx1, y, lz1, capBlock);
                break;
            }
            for (int x = lx0; x <= lx1; x++) {
                stair(x, y, lz0, stairBlock, Direction.NORTH);
                stair(x, y, lz1, stairBlock, Direction.SOUTH);
            }
            for (int z = lz0 + 1; z < lz1; z++) {
                stair(lx0, y, z, stairBlock, Direction.EAST);
                stair(lx1, y, z, stairBlock, Direction.WEST);
            }
            set(lx0, y, lz0, capBlock);
            set(lx1, y, lz0, capBlock);
            set(lx0, y, lz1, capBlock);
            set(lx1, y, lz1, capBlock);
            if (lx0 + 1 <= lx1 - 1 && lz0 + 1 <= lz1 - 1) {
                box(lx0 + 1, y, lz0 + 1, lx1 - 1, y, lz1 - 1, capBlock);
            }
        }
    }

    /** 雙坡人字斜屋頂（沿 Z 方向延伸，左右兩側斜坡）。 */
    public void gableRoofZ(int x0, int yBase, int z0, int x1, int z1, Block stairBlock, Block fillBlock) {
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        int half = (maxX - minX) / 2;
        for (int step = 0; step <= half; step++) {
            int y = yBase + step;
            int lx = minX + step, rx = maxX - step;
            for (int z = minZ; z <= maxZ; z++) {
                if (lx == rx) {
                    set(lx, y, z, fillBlock);
                } else {
                    stair(lx, y, z, stairBlock, Direction.EAST);
                    stair(rx, y, z, stairBlock, Direction.WEST);
                }
            }
            if (lx + 1 <= rx - 1) {
                for (int x = lx + 1; x <= rx - 1; x++) {
                    set(x, y, minZ, fillBlock);
                    set(x, y, maxZ, fillBlock);
                }
            }
        }
    }

    /** 吊掛／落地燈籠。 */
    public void lantern(int lx, int ly, int lz, boolean hanging) {
        set(lx, ly, lz, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, hanging));
    }

    /** 登記一個物資箱生成點（finalizeShapes 時自動確認旁邊有掩體／方塊且不擋門道）。 */
    public void loot(int lx, int ly, int lz) {
        BlockPos pos = toWorld(lx, ly, lz);
        if (level.isInWorldBounds(pos) && !rawLootPoints.contains(pos)) {
            rawLootPoints.add(pos);
        }
    }

    private void finalizeLootNearCover() {
        lootPoints.clear();
        for (BlockPos req : rawLootPoints) {
            if (isValidOpenSlot(req) && countAdjacentCover(req) >= 1 && !isDoorwayPassage(req)) {
                lootPoints.add(req);
                continue;
            }
            BlockPos best = null;
            int bestScore = Integer.MIN_VALUE;
            for (int r = 1; r <= 6; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        BlockPos cand = req.offset(dx, 0, dz);
                        if (!isValidOpenSlot(cand)) continue;
                        int adj = countAdjacentCover(cand);
                        if (adj < 1) continue;
                        int score = 0;
                        if (!isDoorwayPassage(cand)) score += 100;
                        score += (adj == 2) ? 12 : (adj == 1 ? 6 : -4);
                        boolean tooClose = false;
                        for (BlockPos existing : lootPoints) {
                            if (existing.getY() == cand.getY() && existing.distSqr(cand) < 4.0) {
                                tooClose = true;
                                break;
                            }
                        }
                        score += tooClose ? -35 : 20;
                        score -= (dx * dx + dz * dz) * 2;
                        if (score > bestScore) {
                            bestScore = score;
                            best = cand;
                        }
                    }
                }
                if (bestScore >= 110) break;
            }
            if (best != null) {
                lootPoints.add(best);
            } else {
                clearWorldAir(req);
                clearWorldAir(req.above());
                lootPoints.add(req);
            }
        }
    }

    private void clearWorldAir(BlockPos pos) {
        if (!level.isInWorldBounds(pos)) return;
        BlockState cur = level.getBlockState(pos);
        if (!cur.isAir()) {
            previous.putIfAbsent(pos, cur);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private boolean isValidOpenSlot(BlockPos p) {
        return level.isInWorldBounds(p)
            && !protectedStairs.contains(p)
            && !protectedStairs.contains(p.above())
            && level.getBlockState(p).isAir()
            && level.getBlockState(p.above()).isAir()
            && isSolidFloor(p.below())
            && !lootPoints.contains(p);
    }

    private boolean isSolidFloor(BlockPos p) {
        BlockState st = level.getBlockState(p);
        if (st.isAir() || !st.blocksMotion()) return false;
        Block b = st.getBlock();
        if (b instanceof StairBlock || b instanceof DoorBlock || b instanceof TrapDoorBlock || isElevator(st)) {
            return false;
        }
        return !(b instanceof SlabBlock && st.getValue(SlabBlock.TYPE) == SlabType.BOTTOM);
    }

    private static boolean isElevator(BlockState st) {
        return PGBlocks.ELEVATOR.isPresent() && st.is(PGBlocks.ELEVATOR.get());
    }

    /**
     * 從建築外圍走路就到得了的地方再補幾個物資點（finalizeShapes 之後呼叫）：
     * 只挑貼著掩體、不擋門與樓梯、彼此至少隔 3 格的空位，並盡量離既有物資點遠，讓每一層都分得到。
     */
    public int addExtraLoot(int extra, long seed) {
        if (extra <= 0 || lootPoints.isEmpty()) return 0;
        List<BlockPos> added = spread(lootPool(), extra, seed, null, lootPoints, 9.0);
        lootPoints.addAll(added);
        return added.size();
    }

    /**
     * 熱點加密用的備用點（第 34 批，補完一般物資點之後呼叫）：挑選方式同 {@link #addExtraLoot}，但不登記成物資點，
     * 而且把箱子當實心方塊檢查建築通則：不讓走道變窄、不切斷通路、不貼著門、按鈕、樓梯與梯子。
     */
    public List<BlockPos> spareLoot(int max, long seed) {
        if (max <= 0 || lootPoints.isEmpty()) return List.of();
        InteriorRules rules = new InteriorRules(this);
        rules.crates(lootPoints);
        List<BlockPos> pool = lootPool();
        List<BlockPos> out = spread(pool, max, seed, rules, lootPoints, 9.0);
        if (out.size() < max) { // 小房子隔 3 格放不下，剩下的改成至少隔 2 格（走道寬度照樣要合格）
            List<BlockPos> taken = new ArrayList<>(lootPoints);
            taken.addAll(out);
            out.addAll(spread(pool, max - out.size(), seed, rules, taken, 4.0));
        }
        return out;
    }

    /** 貼著掩體、從外圍走得到、不擋門與樓梯的空位。 */
    private List<BlockPos> lootPool() {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : previous.keySet()) {
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ());
        }
        minX--;
        minZ--;
        maxX++;
        maxZ++;
        // 從外圍一圈的地面開始走（只算走路與跳一格，不算梯子電梯），才不會補到上不去的屋頂或密室
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (x != minX && x != maxX && z != minZ && z != maxZ) continue;
                BlockPos p = new BlockPos(x, origin.getY() + 1, z);
                if (canStand(p)) seen.add(p);
            }
        }
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>(seen);
        while (!queue.isEmpty() && seen.size() < 12000) {
            BlockPos at = queue.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos side = at.relative(d);
                if (side.getX() < minX || side.getX() > maxX || side.getZ() < minZ || side.getZ() > maxZ) continue;
                for (int dy = 1; dy >= -1; dy--) {
                    BlockPos to = side.above(dy);
                    if (!canStand(to)) continue;
                    if (dy == 1 && level.getBlockState(at.above(2)).blocksMotion()) continue;
                    if (dy == -1 && level.getBlockState(side.above()).blocksMotion()) continue;
                    if (seen.add(to)) queue.add(to);
                    break;
                }
            }
        }
        List<BlockPos> pool = new ArrayList<>();
        for (BlockPos p : seen) {
            if (previous.containsKey(p.below()) && isValidOpenSlot(p) && countAdjacentCover(p) >= 1 && !isDoorwayPassage(p)) pool.add(p);
        }
        return pool;
    }

    /** 從空位裡挑最多 extra 個，彼此與既有物資點的距離平方至少 minSq、盡量分散；rules 不是 null 時還要通過建築通則。 */
    private List<BlockPos> spread(List<BlockPos> pool, int extra, long seed, @Nullable InteriorRules rules, Collection<BlockPos> existing, double minSq) {
        List<BlockPos> added = new ArrayList<>();
        List<BlockPos> taken = new ArrayList<>(existing);
        while (added.size() < extra) {
            BlockPos best = null;
            double bestScore = 0.0;
            for (BlockPos p : pool) {
                double near = 144.0;
                for (BlockPos q : taken) {
                    double dy = (p.getY() - q.getY()) * 3.0; // 不同樓層視為離得遠
                    double dx = p.getX() - q.getX(), dz = p.getZ() - q.getZ();
                    near = Math.min(near, dx * dx + dz * dz + dy * dy);
                    if (near < minSq) break;
                }
                if (near < minSq) continue;
                long h = (p.asLong() ^ seed) * 0x9E3779B97F4A7C15L;
                double score = near * (0.6 + 0.4 * ((h >>> 40) / (double) (1 << 24)));
                if (score > bestScore) {
                    bestScore = score;
                    best = p;
                }
            }
            if (best == null) break;
            if (rules != null && !rules.addCrate(best)) {
                pool.remove(best);
                continue;
            }
            taken.add(best);
            added.add(best);
        }
        return added;
    }

    private boolean canStand(BlockPos p) {
        Block below = level.getBlockState(p.below()).getBlock();
        if (below instanceof net.minecraft.world.level.block.FenceBlock || below instanceof net.minecraft.world.level.block.WallBlock) return false;
        return !level.getBlockState(p).blocksMotion() && !level.getBlockState(p.above()).blocksMotion()
            && level.getBlockState(p.below()).blocksMotion() && level.getBlockState(p).getFluidState().isEmpty();
    }

    private boolean isCoverBlock(BlockState st) {
        if (st.isAir() || !st.blocksMotion()) return false;
        Block b = st.getBlock();
        return !(b instanceof DoorBlock || b instanceof StairBlock || b instanceof TrapDoorBlock
            || b instanceof LadderBlock || isElevator(st));
    }

    private int countAdjacentCover(BlockPos p) {
        int c = 0;
        if (isCoverBlock(level.getBlockState(p.north()))) c++;
        if (isCoverBlock(level.getBlockState(p.south()))) c++;
        if (isCoverBlock(level.getBlockState(p.east()))) c++;
        if (isCoverBlock(level.getBlockState(p.west()))) c++;
        return c;
    }

    private boolean isDoorwayPassage(BlockPos p) {
        boolean ewWall = isCoverBlock(level.getBlockState(p.east())) && isCoverBlock(level.getBlockState(p.west()));
        boolean nsOpen = level.getBlockState(p.north()).isAir() && level.getBlockState(p.south()).isAir();
        boolean nsWall = isCoverBlock(level.getBlockState(p.north())) && isCoverBlock(level.getBlockState(p.south()));
        boolean ewOpen = level.getBlockState(p.east()).isAir() && level.getBlockState(p.west()).isAir();
        return (ewWall && nsOpen) || (nsWall && ewOpen);
    }

    /** 更新周邊形狀連接（兩輪 updateFromNeighbourShapes 確保玻璃片、石牆、鐵欄杆、柵欄、樓梯轉角正確相連），並校正物資點緊貼掩體。 */
    public void finalizeShapes() {
        buildWells();
        if (interiorRules) new InteriorRules(this).apply();
        for (BlockPos pos : previous.keySet()) {
            BlockState cur = level.getBlockState(pos);
            if (!cur.isAir()) {
                BlockState updated = Block.updateFromNeighbourShapes(cur, level, pos);
                if (!updated.isAir() && updated != cur) {
                    level.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        List<BlockPos> descY = new ArrayList<>(previous.keySet());
        descY.sort((a, b) -> Integer.compare(b.getY(), a.getY()));
        for (BlockPos pos : descY) {
            BlockState cur = level.getBlockState(pos);
            if (!cur.isAir()) {
                BlockState updated = Block.updateFromNeighbourShapes(cur, level, pos);
                if (!updated.isAir() && updated != cur) {
                    level.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        // 確保樓梯出入口最後不會被任何後續放置的傢俱／燈飾封死
        for (BlockPos airPos : stairEntryAir) {
            BlockState st = level.getBlockState(airPos);
            if (!st.isAir() && !(st.getBlock() instanceof StairBlock)) {
                clearWorldAir(airPos);
            }
        }
        finalizeLootNearCover();
        for (BlockPos pos : previous.keySet()) {
            BlockState st = level.getBlockState(pos);
            level.sendBlockUpdated(pos, st, st, Block.UPDATE_ALL);
        }
    }

    public Map<BlockPos, BlockState> previousBlocks() { return previous; }
    Set<BlockPos> keepOpen() { return protectedStairs; }
    Set<BlockPos> narrowAllowed() { return narrowAllowed; }
    List<BlockPos> rawLoot() { return rawLootPoints; }
    List<Flight> flights() { return flights; }
    List<Well> wells() { return wells; }
    public Set<BlockPos> lootPoints() { return lootPoints; }
    public ServerLevel level() { return level; }
    public BlockPos origin() { return origin; }
    public Direction facing() { return facing; }
}
