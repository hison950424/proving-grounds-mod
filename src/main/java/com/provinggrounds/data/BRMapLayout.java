package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCatalog;
import com.provinggrounds.admin.build.WildCovers;
import com.provinggrounds.admin.build.WildCovers.CoverKind;
import com.provinggrounds.admin.build.WildStructures;
import com.provinggrounds.admin.build.WildStructures.MicroKind;
import com.provinggrounds.admin.build.WildStructures.SmallKind;
import com.provinggrounds.data.BRMapPresets.DistrictDef;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import com.provinggrounds.data.BRMapPresets.Theme;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 檔案: BRMapLayout.java
 * 目的: 計算大逃殺程序化地圖的三層密集佈局（大城區＋小房區聚落＋野外戰術微據點）、
 *       放射／環狀公路與支線小路、復活祭壇安全點位，以及高密度野外林地／岩群／掩體點位。
 */
public final class BRMapLayout {

    /** 佈局規則版本：改了地形、道路或擺放規則就要 +1，舊快照會失效並要求先完整重製。 */
    public static final int LAYOUT_VERSION = 7;

    /** 分區平均用：4 個方位 × 內外 2 圈。 */
    private static final int SECTORS = 8;
    private static final double INNER_RING = 0.62;

    private static final int MAJOR_GAP = 6;
    private static final int SMALL_GAP = 4;
    private static final int CIRCLE_MARGIN = 16;

    public record PlacedBuilding(
        BuildingBlueprint bp,
        String districtName,
        RegionBiome biome,
        int originX,
        int y,
        int originZ,
        Direction facing,
        int minX,
        int maxX,
        int minZ,
        int maxZ
    ) {
        public boolean intersectsWithGap(int oMinX, int oMaxX, int oMinZ, int oMaxZ, int gap) {
            return !(maxX + gap < oMinX || oMaxX + gap < minX || maxZ + gap < oMinZ || oMaxZ + gap < minZ);
        }
    }

    public record SmallBuilding(
        SmallKind kind,
        RegionBiome biome,
        int originX,
        int y,
        int originZ,
        Direction facing,
        int minX,
        int maxX,
        int minZ,
        int maxZ
    ) {
        public boolean intersectsWithGap(int oMinX, int oMaxX, int oMinZ, int oMaxZ, int gap) {
            return !(maxX + gap < oMinX || oMaxX + gap < minX || maxZ + gap < oMinZ || oMaxZ + gap < minZ);
        }
    }

    public record DistrictBox(
        String name,
        RegionBiome biome,
        int centerX,
        int centerZ,
        int y,
        int minX,
        int maxX,
        int minZ,
        int maxZ
    ) {}

    public record CompoundBox(
        RegionBiome biome,
        int centerX,
        int centerZ,
        int y,
        int minX,
        int maxX,
        int minZ,
        int maxZ
    ) {}

    public record MicroPoi(
        MicroKind kind,
        RegionBiome biome,
        int x,
        int y,
        int z,
        Direction facing
    ) {
        /** 佔地的半寬（東西向）；基地與地形整平都用這個範圍。 */
        public int halfX() { return (facing.getAxis() == Direction.Axis.Z ? kind.width : kind.depth) / 2; }
        public int halfZ() { return (facing.getAxis() == Direction.Axis.Z ? kind.depth : kind.width) / 2; }

        ClearArea clearArea() {
            return new ClearArea(x - halfX() - 8, x + halfX() + 8, z - halfZ() - 8, z + halfZ() + 8);
        }
    }

    /**
     * 道路線段。kind：0 主幹道、1 支路、2 田埂與林間步道、3 獸徑（見 {@link BRRoadNet}）。
     * 舊版只有「是不是支線」兩種，存檔的 0／1 剛好對應主幹道與支路。
     */
    public record RoadSeg(int x0, int z0, int x1, int z1, int halfWidth, int kind) {
        public RoadSeg(int x0, int z0, int x1, int z1, int halfWidth, boolean countryPath) {
            this(x0, z0, x1, z1, halfWidth, countryPath ? BRRoadNet.BRANCH : BRRoadNet.MAIN);
        }

        /** 不是主幹道（支路、田埂、獸徑）。 */
        public boolean countryPath() {
            return kind != BRRoadNet.MAIN;
        }
    }

    /** 野外掩體；kind 是 WildCovers.CoverKind 的順序編號。 */
    public record CoverSpot(int x, int z, RegionBiome biome, int kind) {}

    public static final class Plan {
        public final Preset preset;
        public final int centerX;
        public final int centerZ;
        public final List<PlacedBuilding> buildings;
        public final List<SmallBuilding> smallBuildings;
        public final List<DistrictBox> districts;
        public final List<CompoundBox> compounds;
        public final List<RoadSeg> roads;
        public final List<BlockPos> altars;
        public final List<MicroPoi> microPois;
        public final List<CoverSpot> covers;
        private final BRHydrology hydro;
        private final boolean gorge;

        Plan(Preset preset, int centerX, int centerZ, List<PlacedBuilding> buildings,
             List<SmallBuilding> smallBuildings, List<DistrictBox> districts, List<CompoundBox> compounds,
             List<RoadSeg> roads, List<BlockPos> altars, List<MicroPoi> microPois, List<CoverSpot> covers) {
            this.preset = preset;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.buildings = List.copyOf(buildings);
            this.smallBuildings = List.copyOf(smallBuildings);
            this.districts = List.copyOf(districts);
            this.compounds = List.copyOf(compounds);
            this.roads = List.copyOf(roads);
            this.altars = List.copyOf(altars);
            this.microPois = List.copyOf(microPois);
            this.covers = List.copyOf(covers);
            this.hydro = BRHydrology.of(preset);
            this.gorge = CastleGorge.is(preset);
        }

        /** 沒有水的值。 */
        public static final int NO_WATER = BRHydrology.NONE;

        /**
         * 計算指定世界座標的地面高度（最上面一格方塊的 y）：自然高程揉合大城區、小房區、微據點、祭壇廣場，
         * 再補上「擋水」：河湖塘的水不能旁邊有比水面低的陸地（不然水會漏出去），所以水邊低處墊到與水面齊平，
         * 水面落差處留一排淺灘擋住上游水。
         */
        public int surfaceY(int wx, int wz) {
            int raw = rawY(wx, wz);
            double rx = wx - (double) centerX, rz = wz - (double) centerZ;
            if (!hydro.nearWater(rx, rz)) return raw;
            int lift = raw;
            int[] dx = { 1, -1, 0, 0 };
            int[] dz = { 0, 0, 1, -1 };
            int level = preset.waterLevel();
            int top = Math.max(level, hydro.waterTop(rx, rz));
            for (int k = 0; k < 4; k++) {
                int nx = wx + dx[k], nz = wz + dz[k];
                double nrx = nx - (double) centerX, nrz = nz - (double) centerZ;
                int nt = Math.max(level, hydro.waterTop(nrx, nrz));
                if (nt <= level) continue;
                int ny = rawY(nx, nz);
                if (ny >= nt) continue; // 鄰格不是水
                boolean ok = raw < top && top >= nt || raw >= nt;
                if (!ok) lift = Math.max(lift, nt);
            }
            return Math.min(110, lift);
        }

        /** 這一欄的水面高度（水面最上層水方塊的 y），沒有水就是 {@link #NO_WATER}。 */
        public int waterTop(int wx, int wz) {
            int g = surfaceY(wx, wz);
            double rx = wx - (double) centerX, rz = wz - (double) centerZ;
            int top = Math.max(preset.waterLevel(), hydro.waterTop(rx, rz));
            return g < top ? top : NO_WATER;
        }

        /** 河、湖、塘（不含海）：這一欄有水且水面高於海平面，或水面剛好在海平面但屬河湖。 */
        public boolean inlandWater(int wx, int wz) {
            int t = waterTop(wx, wz);
            return t != NO_WATER && hydro.waterTop(wx - (double) centerX, wz - (double) centerZ) != BRHydrology.NONE;
        }

        /** 中心與四個方向 r 格外有任何一處是水邊。 */
        public boolean wetNear(int wx, int wz, int r) {
            return wetAt(wx, wz) || wetAt(wx + r, wz) || wetAt(wx - r, wz) || wetAt(wx, wz + r) || wetAt(wx, wz - r);
        }

        /** 不能蓋東西的水邊：有水，或地面不比海平面高。 */
        public boolean wetAt(int wx, int wz) {
            return surfaceY(wx, wz) <= preset.waterLevel() || waterTop(wx, wz) != NO_WATER;
        }

        /** 未擋水前的高程（平滑揉合大城區、小房區、微據點、祭壇廣場、河道與邊界）。 */
        int rawY(int wx, int wz) {
            double relX = wx - (double) centerX;
            double relZ = wz - (double) centerZ;
            double base = evalNaturalHeight(preset, relX, relZ);

            // 山吹城：岩壁、河谷、城牆旁邊不接坡，也不跨區接坡，屏障才不會被填成斜坡
            double keep = gorge ? CastleGorge.blendScale(preset, relX, relZ) : 1.0;
            int side = gorge ? CastleGorge.region(preset, relX, relZ) : 0;

            double distWeightSum = 0.0;
            double distWeightedY = 0.0;
            double maxDistrictBlend = 0.0;
            for (DistrictBox d : districts) {
                if (wx < d.minX() - 22 || wx > d.maxX() + 22 || wz < d.minZ() - 22 || wz > d.maxZ() + 22) continue;
                double dx = Math.max(0.0, Math.max(d.minX() - wx, wx - d.maxX()));
                double dz = Math.max(0.0, Math.max(d.minZ() - wz, wz - d.maxZ()));
                double dist = Math.hypot(dx, dz);
                if (dist <= 0.001) return d.y();
                if (dist < 22.0 && (!gorge || sameSide(side, d.centerX(), d.centerZ()))) {
                    double t = 1.0 - dist / 22.0;
                    double blend = t * t * (3.0 - 2.0 * t);
                    distWeightSum += blend;
                    distWeightedY += blend * d.y();
                    if (blend > maxDistrictBlend) maxDistrictBlend = blend;
                }
            }
            maxDistrictBlend *= keep;
            if (maxDistrictBlend > 0.0) {
                base = base * (1.0 - maxDistrictBlend) + (distWeightedY / distWeightSum) * maxDistrictBlend;
            }

            // 小房區院落平滑過渡（院內全平、向外 14 格自然接坡）
            double compWeightSum = 0.0;
            double compWeightedY = 0.0;
            double maxCompBlend = 0.0;
            for (CompoundBox c : compounds) {
                if (wx < c.minX() - 14 || wx > c.maxX() + 14 || wz < c.minZ() - 14 || wz > c.maxZ() + 14) continue;
                double dx = Math.max(0.0, Math.max(c.minX() - wx, wx - c.maxX()));
                double dz = Math.max(0.0, Math.max(c.minZ() - wz, wz - c.maxZ()));
                double dist = Math.hypot(dx, dz);
                if (dist <= 0.001) return c.y();
                if (dist < 14.0 && (!gorge || sameSide(side, c.centerX(), c.centerZ()))) {
                    double t = 1.0 - dist / 14.0;
                    double blend = t * t * (3.0 - 2.0 * t);
                    compWeightSum += blend;
                    compWeightedY += blend * c.y();
                    if (blend > maxCompBlend) maxCompBlend = blend;
                }
            }
            maxCompBlend *= keep;
            if (maxCompBlend > 0.0) {
                base = base * (1.0 - maxCompBlend) + (compWeightedY / compWeightSum) * maxCompBlend;
            }

            // 野區微據點平地
            for (MicroPoi m : microPois) {
                int hx = m.halfX(), hz = m.halfZ();
                if (Math.abs(wx - m.x()) > hx + 8 || Math.abs(wz - m.z()) > hz + 8) continue;
                double dx = Math.max(0.0, Math.abs(wx - m.x()) - hx - 0.5);
                double dz = Math.max(0.0, Math.abs(wz - m.z()) - hz - 0.5);
                double dist = Math.hypot(dx, dz);
                if (dist <= 0.001) return m.y();
                if (dist < 7.0 && (!gorge || sameSide(side, m.x(), m.z()))) {
                    double t = 1.0 - dist / 7.0;
                    double w = t * t * (3.0 - 2.0 * t) * keep;
                    base = base * (1.0 - w) + m.y() * w;
                }
            }

            // 祭壇廣場平地（半徑 4.5 格全平、向外 10 格柔順過渡）
            for (BlockPos a : altars) {
                if (Math.abs(wx - a.getX()) > 15 || Math.abs(wz - a.getZ()) > 15) continue;
                double d = Math.hypot(wx - (a.getX() + 0.5), wz - (a.getZ() + 0.5));
                if (d <= 4.5) return a.getY() - 1;
                if (d < 14.5 && (!gorge || sameSide(side, a.getX(), a.getZ()))) {
                    double t = 1.0 - (d - 4.5) / 10.0;
                    double w = t * t * (3.0 - 2.0 * t) * keep;
                    base = base * (1.0 - w) + (a.getY() - 1) * w;
                }
            }
            return Math.max(40, Math.min(110, (int) Math.round(base)));
        }

        private boolean sameSide(int side, int wx, int wz) {
            return CastleGorge.region(preset, wx - (double) centerX, wz - (double) centerZ) == side;
        }

        /** 回傳點距離最近道路外緣的距離（<= 0 代表在路上）。 */
        public double roadDistance(int wx, int wz) {
            RoadSeg hit = nearestRoad(wx, wz);
            if (hit == null) return Double.MAX_VALUE;
            return pointToSegmentDist(wx + 0.5, wz + 0.5, hit.x0() + 0.5, hit.z0() + 0.5, hit.x1() + 0.5, hit.z1() + 0.5)
                - hit.halfWidth();
        }

        private volatile RoadIndex roadIndex;

        @Nullable
        public RoadSeg nearestRoad(int wx, int wz) {
            RoadIndex ix = roadIndex;
            if (ix == null) roadIndex = ix = new RoadIndex(roads, 12);
            RoadSeg bestSeg = null;
            double best = Double.MAX_VALUE;
            for (int k : ix.at(wx, wz)) {
                RoadSeg seg = roads.get(k);
                double minX = Math.min(seg.x0(), seg.x1()) - 12;
                double maxX = Math.max(seg.x0(), seg.x1()) + 12;
                double minZ = Math.min(seg.z0(), seg.z1()) - 12;
                double maxZ = Math.max(seg.z0(), seg.z1()) + 12;
                if (wx < minX || wx > maxX || wz < minZ || wz > maxZ) continue;
                double d = pointToSegmentDist(wx + 0.5, wz + 0.5, seg.x0() + 0.5, seg.z0() + 0.5, seg.x1() + 0.5, seg.z1() + 0.5)
                    - seg.halfWidth();
                if (d < best) {
                    best = d;
                    bestSeg = seg;
                }
            }
            return bestSeg;
        }

        /**
         * 為了達到目標物資密度，每棟建築要在原有物資點之外再補的比例（0～0.9）。
         * 目標每千格 4.41 點，取第 1 張與第 5 張手工地圖的中間值。
         */
        public double extraLootRatio() {
            double target = LOOT_PER_BLOCK * (preset.theme() == Theme.WASTELAND ? 0.4 : 1.0) * Math.PI * preset.radius() * preset.radius();
            int inside = 0, micro = 0;
            for (PlacedBuilding b : buildings) inside += b.bp().lootCount();
            for (SmallBuilding b : smallBuildings) inside += b.kind().lootCount;
            for (MicroPoi m : microPois) micro += m.kind().lootCount;
            if (inside == 0) return 0.0;
            return Math.max(0.0, Math.min(0.9, (target - micro - inside) / inside));
        }

        public RegionBiome biomeAtWorld(int wx, int wz) {
            return BRMapPresets.biomeAt(preset, wx - centerX, wz - centerZ);
        }
    }

    /**
     * 道路的格狀索引：每格 32×32 記下「外框往外擴 pad 格後碰到這格」的線段編號（由小到大），
     * 查詢某一點只要看它那一格的清單；道路上千條時不用每一格都掃全部。
     */
    static final class RoadIndex {
        private static final int CELL = 32;
        private static final int[] NONE = new int[0];
        private final int minCx;
        private final int minCz;
        private final int w;
        private final int h;
        private final int[][] cells;

        RoadIndex(List<RoadSeg> segs, int pad) {
            if (segs.isEmpty()) {
                minCx = minCz = 0;
                w = h = 0;
                cells = new int[0][];
                return;
            }
            int mnx = Integer.MAX_VALUE, mxx = Integer.MIN_VALUE, mnz = Integer.MAX_VALUE, mxz = Integer.MIN_VALUE;
            for (RoadSeg s : segs) {
                mnx = Math.min(mnx, Math.min(s.x0(), s.x1()) - pad);
                mxx = Math.max(mxx, Math.max(s.x0(), s.x1()) + pad);
                mnz = Math.min(mnz, Math.min(s.z0(), s.z1()) - pad);
                mxz = Math.max(mxz, Math.max(s.z0(), s.z1()) + pad);
            }
            minCx = Math.floorDiv(mnx, CELL);
            minCz = Math.floorDiv(mnz, CELL);
            w = Math.floorDiv(mxx, CELL) - minCx + 1;
            h = Math.floorDiv(mxz, CELL) - minCz + 1;
            int[][] fill = null;
            int[] count = new int[w * h];
            for (int pass = 0; pass < 2; pass++) {
                for (int k = 0; k < segs.size(); k++) {
                    RoadSeg s = segs.get(k);
                    int c0 = Math.floorDiv(Math.min(s.x0(), s.x1()) - pad, CELL) - minCx, c1 = Math.floorDiv(Math.max(s.x0(), s.x1()) + pad, CELL) - minCx;
                    int r0 = Math.floorDiv(Math.min(s.z0(), s.z1()) - pad, CELL) - minCz, r1 = Math.floorDiv(Math.max(s.z0(), s.z1()) + pad, CELL) - minCz;
                    for (int r = r0; r <= r1; r++) {
                        for (int c = c0; c <= c1; c++) {
                            int cell = r * w + c;
                            if (pass == 0) count[cell]++;
                            else fill[cell][count[cell]++] = k;
                        }
                    }
                }
                if (pass == 0) {
                    fill = new int[w * h][];
                    for (int i = 0; i < count.length; i++) {
                        fill[i] = count[i] == 0 ? NONE : new int[count[i]];
                        count[i] = 0;
                    }
                }
            }
            cells = fill;
        }

        /** 這一點所在格的線段編號（由小到大）。 */
        int[] at(int x, int z) {
            int c = Math.floorDiv(x, CELL) - minCx, r = Math.floorDiv(z, CELL) - minCz;
            if (c < 0 || r < 0 || c >= w || r >= h) return NONE;
            return cells[r * w + c];
        }
    }

    static final double LOOT_PER_BLOCK = 0.00441;

    private BRMapLayout() {}

    /** 自然高程（含河谷、湖盆、小水塘雕刻）；其他程式一律問這個，不要直接用 {@link #baseHeight}。 */
    static double evalNaturalHeight(Preset preset, double relX, double relZ) {
        double base = baseHeight(preset, relX, relZ, true);
        return BRHydrology.of(preset).carve(relX, relZ, base);
    }

    /** 這個位置的河湖塘水面高度（水面最上層水方塊的 y）；沒有就是 {@link BRHydrology#NONE}。海平面不算在內。 */
    static int hydroWaterTop(Preset preset, double relX, double relZ) {
        return BRHydrology.of(preset).waterTop(relX, relZ);
    }

    /**
     * 規劃階段（還沒有城區平台）判斷「這裡是水或太靠近水」：海（高度不超過水面加 margin）或河湖塘（地面不超過水面加 margin）。
     */
    static boolean wetNatural(Preset preset, double relX, double relZ, double margin) {
        double h = evalNaturalHeight(preset, relX, relZ);
        if (h <= preset.waterLevel() + margin) return true;
        int top = hydroWaterTop(preset, relX, relZ);
        return top != BRHydrology.NONE && h <= top + margin;
    }

    private static double smoothstep01(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }

    private static double nearestDistrictDist(Preset preset, double relX, double relZ) {
        double best = Double.MAX_VALUE;
        for (DistrictDef d : preset.districts()) best = Math.min(best, Math.hypot(d.relX() - relX, d.relZ() - relZ));
        return best;
    }

    /** 不含水系雕刻的自然高程。rim＝是否含地圖邊緣的升降（水系計算時不含，河才能流出地圖）。 */
    static double baseHeight(Preset preset, double relX, double relZ, boolean rim) {
        if (CastleGorge.is(preset)) return CastleGorge.height(preset, relX, relZ);
        long s = preset.seed();
        double n1 = BRMapPresets.noise2D(relX * 0.0085, relZ * 0.0085, s) - 0.5;
        double n2 = BRMapPresets.noise2D(relX * 0.024 + 50.0, relZ * 0.024 - 30.0, s ^ 0x777L) - 0.5;
        double n3 = BRMapPresets.noise2D(relX * 0.065 - 15.0, relZ * 0.065 + 42.0, s ^ 0xABCDEFL) - 0.5;
        double hill = 70.0 + n1 * 12.0 + n2 * 5.0 + n3 * 1.8;

        double r = Math.hypot(relX, relZ);
        double edgeR = preset.radius() - 10.0;
        Theme th = preset.theme();
        // 霓虹深城：整張圖一個高度（天橋與道路才對得齊），沒有山丘、土丘與水
        if (th == Theme.NEON) return 70.0;

        double cx = preset.canonX(relX, relZ);
        double cz = preset.canonZ(relX, relZ);

        if (th == Theme.HARBOR) {
            // 彎曲的海岸線
            double coast = 78.0 + Math.sin(cx * 0.021) * 24.0;
            if (cz > coast) hill -= Math.min(1.0, (cz - coast) / 110.0) * 11.5;
        } else if (th == Theme.DESERT) {
            hill += Math.sin((relX + relZ) * 0.055) * 1.6 + 1.5;
            // 乾峽谷：谷底保持在水面以上
            double d = Math.abs(cz - Math.sin(cx * 0.011) * 60.0);
            if (d < 30.0) {
                double t = 1.0 - d / 30.0;
                hill = Math.max(preset.waterLevel() + 2.0, hill - t * t * (3.0 - 2.0 * t) * 9.0);
            } else if (d < 60.0) {
                hill += (1.0 - Math.abs(d - 45.0) / 15.0) * 3.0;
            }
        } else if (th == Theme.ARCTIC) {
            // 山脊把地圖分成兩側，中間有幾處埡口
            double d = Math.abs(cz - Math.sin(cx * 0.009) * 55.0);
            if (d < 60.0) {
                double t = 1.0 - d / 60.0;
                hill += t * t * (3.0 - 2.0 * t) * (8.0 + Math.sin(cx * 0.024) * 5.0);
            }
        } else if (th == Theme.IMPERIAL) {
            double d = Math.abs(cx - (0.05 * preset.radius() + Math.sin(cz * 0.012) * 70.0));
            if (d < 24.0) {
                double t = 1.0 - d / 24.0;
                hill -= t * t * 12.0;
            }
        } else if (th == Theme.CONTINENT) {
            double d = Math.abs(cx - (0.12 * preset.radius() + Math.sin(cz * 0.008) * 65.0));
            if (d < 26.0) {
                double t = 1.0 - d / 26.0;
                hill -= t * t * 12.5;
            }
            double coast = 0.52 * preset.radius() + Math.sin(cx * 0.011) * 35.0;
            if (cz > coast) hill -= Math.min(1.0, (cz - coast) / 170.0) * 10.0;
        }

        // 山脊與岩壁（第 16 批）：稜線雜訊分兩段陡升，遠離城區才長；各主題高度不同
        double dDist = nearestDistrictDist(preset, relX, relZ);
        double roadCalm = smoothstep01((mainRoadDist(preset, relX, relZ) - 3.0) / 18.0);
        double ridgeAmp = switch (th) {
            case ARCTIC -> 19.0;
            case IMPERIAL -> 17.0;
            case CONTINENT -> 15.0;
            case DESERT -> 11.0;
            case HARBOR -> 8.0;
            case NEON, WASTELAND, GORGE -> 0.0;
        };
        // 座標先用低頻雜訊扭曲，稜線才不會是方方正正的等高線
        double wpx = relX + (BRMapPresets.noise2D(relX * 0.007 + 11.0, relZ * 0.007 + 5.0, s ^ 0x5A5L) - 0.5) * 90.0;
        double wpz = relZ + (BRMapPresets.noise2D(relX * 0.007 - 23.0, relZ * 0.007 + 31.0, s ^ 0x5A6L) - 0.5) * 90.0;
        double mask = smoothstep01((BRMapPresets.noise2D(wpx * 0.0042 + 7.0, wpz * 0.0042 - 3.0, s ^ 0x3A11L) - 0.5) / 0.2);
        if (mask > 0.0) {
            double rn = BRMapPresets.noise2D(wpx * 0.012 + 90.0, wpz * 0.012 + 20.0, s ^ 0x44BL);
            double ridge = 1.0 - Math.abs(2.0 * rn - 1.0);
            double v = 0.55 * smoothstep01((ridge - 0.30) / 0.14) + 0.45 * smoothstep01((ridge - 0.62) / 0.14);
            double away = smoothstep01((dDist - 60.0) / 55.0);
            hill += ridgeAmp * mask * v * away * roadCalm;
        }
        // 零星的土丘與窪地（第 16 批）：只取低頻雜訊兩端的極值，其餘地方保持平緩留給對槍；離城區 40 格以上才出現
        double nn = BRMapPresets.noise2D(relX * 0.04 + 61.0, relZ * 0.04 - 17.0, s ^ 0x9D1L) - 0.5;
        double moundHollow = smoothstep01((Math.abs(nn) - 0.24) / 0.1) * Math.signum(nn);
        hill += moundHollow * 3.2 * smoothstep01((dDist - 40.0) / 40.0) * roadCalm;
        // 城區所在的緩丘：聚落蓋在近水平的高地上，水系自然繞開
        for (DistrictDef d : preset.districts()) {
            double dist = Math.hypot(d.relX() - relX, d.relZ() - relZ);
            if (dist < 110.0) hill += 5.0 * smoothstep01(1.0 - dist / 110.0);
        }

        // 湖泊（綠洲旁的水塘、冰湖）
        double lakeR = th == Theme.ARCTIC ? 66.0 : 42.0;
        double dl = Math.hypot(cx - preset.lakeX(), cz - preset.lakeZ());
        if (dl < lakeR) {
            double t = 1.0 - dl / lakeR;
            double w = Math.min(1.0, t * 2.2);
            hill += (preset.waterLevel() - 5.0 - hill) * w * w * (3.0 - 2.0 * w);
        }

        if (th == Theme.WASTELAND) {
            // 焦土廢城：地勢平緩（起伏砍半、整體墊高，不會出現海），再疊上彈坑、地裂縫與乾河床
            hill = 74.0 + (hill - 70.0) * 0.5;
            double calm = roadCalm * smoothstep01((dDist - 45.0) / 45.0);
            hill += BRWasteland.delta(preset, relX, relZ, calm, dDist);
            hill = Math.max(hill, 67.0);
        }
        if (rim && r > edgeR) {
            double k = Math.min(1.0, (r - edgeR) / 24.0);
            if (th == Theme.HARBOR || th == Theme.CONTINENT) hill -= k * 14.0;
            else hill += k * 14.0;
        }
        return hill;
    }

    /** 城區平台高度跟著當地地形，四周才不會變成斷崖；水邊至少高出水面 3 格。 */
    private static int districtElevation(Preset preset, DistrictDef d) {
        if (CastleGorge.is(preset)) return (int) Math.round(CastleGorge.height(preset, d.relX(), d.relZ()));
        double sum = 0.0;
        int n = 0;
        for (int dx = -48; dx <= 48; dx += 24) {
            for (int dz = -48; dz <= 48; dz += 24) {
                sum += evalNaturalHeight(preset, d.relX() + dx, d.relZ() + dz);
                n++;
            }
        }
        return Math.max(preset.waterLevel() + 3, Math.min(84, (int) Math.round(sum / n)));
    }

    /** 依預設計算完整三層密集建築、道路支線、祭壇、微據點與高密度野外掩體配置。 */
    public static Plan buildPlan(Preset preset, int centerX, int centerZ) {
        if (preset.theme() == Theme.NEON) return buildNeonPlan(preset, centerX, centerZ);
        List<PlacedBuilding> placed = new ArrayList<>();
        List<DistrictBox> districtBoxes = new ArrayList<>();

        // 第一層：大城區密集街廓
        for (DistrictDef def : preset.districts()) {
            DistrictDef d = new DistrictDef(def.name(), def.relX(), def.relZ(), districtElevation(preset, def), def.biome(), def.buildingIds());
            int dcx = centerX + d.relX();
            int dcz = centerZ + d.relZ();
            List<PlacedBuilding> distPlaced = new ArrayList<>();

            List<String> ordered = new ArrayList<>(d.buildingIds());
            ordered.sort(Comparator.comparingInt((String id) -> {
                BuildingBlueprint bp = BuildingCatalog.byId(id);
                return bp == null ? 0 : bp.width() * bp.depth();
            }).reversed());

            for (int idx = 0; idx < ordered.size(); idx++) {
                BuildingBlueprint bp = BuildingCatalog.byId(ordered.get(idx));
                if (bp == null) continue;
                PlacedBuilding chosen = findTightMajorSlot(preset, centerX, centerZ, dcx, dcz, d, bp, idx, placed);
                if (chosen != null) {
                    placed.add(chosen);
                    distPlaced.add(chosen);
                }
            }

            if (!distPlaced.isEmpty()) {
                int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
                int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
                for (PlacedBuilding b : distPlaced) {
                    minX = Math.min(minX, b.minX());
                    maxX = Math.max(maxX, b.maxX());
                    minZ = Math.min(minZ, b.minZ());
                    maxZ = Math.max(maxZ, b.maxZ());
                }
                districtBoxes.add(new DistrictBox(
                    d.name(), d.biome(), dcx, dcz, d.elevation(),
                    minX - 6, maxX + 6, minZ - 6, maxZ + 6
                ));
            }
        }

        // 建立主幹道與環狀公路
        List<RoadSeg> roads = buildMainRoads(preset, centerX, centerZ);

        // 第二層：空白地帶自動填充小型衛星房區（2～3 棟小建物圍合＋支線小路）
        List<SmallBuilding> smallBuildings = new ArrayList<>();
        List<CompoundBox> compounds = new ArrayList<>();
        packSmallCompounds(preset, preset.seed(), centerX, centerZ, placed, districtBoxes, List.of(), List.of(),
            roads, smallBuildings, compounds);

        // 復活祭壇：確保同時避開大城區建築與小房區建築
        Plan preAltar = new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, List.of(), List.of(), List.of());
        List<BlockPos> altars = placeAltars(preset, preset.seed(), centerX, centerZ, preAltar);

        // 第三層：路旁檢查哨與荒野戰術微據點
        Plan preMicro = new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, altars, List.of(), List.of());
        List<MicroPoi> microPois = placeMicroPois(preset, preset.seed(), centerX, centerZ, placed, smallBuildings, altars, preMicro);

        // 獸徑：通往野外據點、野地裡的死路岔路（第 18 批）
        roads.addAll(BRRoadNet.buildTrails(preset, preset.seed(), centerX, centerZ, districtBoxes, compounds, altars, microPois, roads));

        // 野外高密度成片樹林／岩丘／長條戰術掩體／車輛／貨櫃
        Plan preCover = new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, altars, microPois, List.of());
        List<CoverSpot> covers = placeOutdoorCovers(preset, preset.seed(), centerX, centerZ, placed, smallBuildings, microPois, altars, preCover);

        return new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, altars, microPois, covers);
    }

    /**
     * 霓虹深城（現代城市）：大樓、街道、祭壇廣場都由 {@link NeonGrid} 的棋盤街廓決定，沒有小房區與獸徑；
     * 城外的空地照常放微據點與野外掩體。
     */
    private static Plan buildNeonPlan(Preset preset, int cx, int cz) {
        int y = districtElevation(preset, preset.districts().get(0));
        List<PlacedBuilding> placed = NeonGrid.buildings(preset, cx, cz, y);
        List<DistrictBox> boxes = NeonGrid.districts(preset, cx, cz, y);
        List<RoadSeg> roads = buildMainRoads(preset, cx, cz);
        List<SmallBuilding> smalls = new ArrayList<>();
        List<CompoundBox> compounds = new ArrayList<>();
        Plan preAltar = new Plan(preset, cx, cz, placed, smalls, boxes, compounds, roads, List.of(), List.of(), List.of());
        List<BlockPos> altars = placeAltars(preset, preset.seed(), cx, cz, preAltar);
        Plan preMicro = new Plan(preset, cx, cz, placed, smalls, boxes, compounds, roads, altars, List.of(), List.of());
        List<MicroPoi> micros = placeMicroPois(preset, preset.seed(), cx, cz, placed, smalls, altars, preMicro);
        Plan preCover = new Plan(preset, cx, cz, placed, smalls, boxes, compounds, roads, altars, micros, List.of());
        List<CoverSpot> covers = placeOutdoorCovers(preset, preset.seed(), cx, cz, placed, smalls, micros, altars, preCover);
        return new Plan(preset, cx, cz, placed, smalls, boxes, compounds, roads, altars, micros, covers);
    }

    /** 用新種子產生佈局；極少數種子會擠不下全部建築，就換下一個種子再試。 */
    public static Plan rollPlan(Preset base, long seed, int centerX, int centerZ) {
        for (int attempt = 0; attempt < 40; attempt++) {
            Plan plan = buildPlan(base.withSeed(seed + attempt * 0x9E3779B97F4A7C15L), centerX, centerZ);
            if (isComplete(plan) && altarsSpaced(plan)
                && (plan.preset.theme() != Theme.HARBOR || !HarborPort.sites(plan).isEmpty())) return plan; // 鐵灣港城要有貨輪能靠的碼頭
        }
        return buildPlan(base, centerX, centerZ);
    }

    static boolean isComplete(Plan plan) {
        int want = plan.preset.districts().stream().mapToInt(d -> d.buildingIds().size()).sum();
        if (plan.buildings.size() != want || plan.altars.size() != plan.preset.altarCount()) return false;
        // 兩個城區的平台高度不同，範圍不能碰在一起
        // （霓虹深城整張圖同一高度、街區本來就相連，不檢查）
        for (int i = 0; i < plan.districts.size() && plan.preset.theme() != Theme.NEON; i++) {
            DistrictBox a = plan.districts.get(i);
            for (int j = i + 1; j < plan.districts.size(); j++) {
                DistrictBox b = plan.districts.get(j);
                if (a.minX() - 12 <= b.maxX() && b.minX() - 12 <= a.maxX()
                    && a.minZ() - 12 <= b.maxZ() && b.minZ() - 12 <= a.maxZ()) return false;
            }
        }
        if (CastleGorge.is(plan.preset)) {
            // 主城位置固定、範圍含到城牆，不必檢查
            for (DistrictBox d : plan.districts) if (CastleGorge.region(plan.preset, d.centerX() - plan.centerX, d.centerZ() - plan.centerZ) != CastleGorge.CASTLE
                && !gorgeFits(plan.preset, plan.centerX, plan.centerZ, d.minX(), d.maxX(), d.minZ(), d.maxZ(), 3.0, d.y(), 9.0)) return false;
        }
        for (BlockPos a : plan.altars) {
            if (pointHitsAnyBuilding(a.getX(), a.getZ(), 4, plan.buildings, plan.smallBuildings)) return false;
        }
        return true;
    }

    /** 局部重製要清空並還原地表的範圍。 */
    public record ClearArea(int minX, int maxX, int minZ, int maxZ) {
        boolean near(int x, int z, int margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }
    }

    public record Rebuild(Plan plan, List<ClearArea> areas) {}

    /**
     * 局部重製：沒勾選的層原封沿用舊佈局，勾選的小區域／野區／小掩體用新種子重抽。
     * 大區域牽動地形與道路，局部重製時只在原位重蓋；要換佈局請完整重製。
     * 清除範圍同時包含舊位置與新位置；落在範圍內又沒勾選的小掩體一併移除，快照才會跟世界一致。
     */
    public static Rebuild rebuildLayers(Plan old, boolean major, boolean small, boolean wild, boolean cover, long newSeed) {
        Preset preset = old.preset;
        int cx = old.centerX, cz = old.centerZ;
        List<SmallBuilding> smalls = new ArrayList<>(old.smallBuildings);
        List<CompoundBox> compounds = new ArrayList<>(old.compounds);
        List<RoadSeg> roads = new ArrayList<>(old.roads);
        List<MicroPoi> micros = new ArrayList<>(old.microPois);
        List<CoverSpot> covers = new ArrayList<>(old.covers);
        List<ClearArea> areas = new ArrayList<>();

        if (major) {
            for (DistrictBox d : old.districts) areas.add(new ClearArea(d.minX() - 8, d.maxX() + 8, d.minZ() - 8, d.maxZ() + 8));
        }
        if (small) {
            smalls.clear();
            compounds.clear();
            roads.removeIf(RoadSeg::countryPath);
            packSmallCompounds(preset, newSeed, cx, cz, old.buildings, old.districts, old.altars,
                wild ? List.of() : old.microPois, roads, smalls, compounds);
            addCompoundAreas(areas, old.compounds);
            addCompoundAreas(areas, compounds);
        }
        if (wild) {
            roads.removeIf(r -> r.kind() == BRRoadNet.TRAIL);
            Plan terrain = new Plan(preset, cx, cz, old.buildings, smalls, old.districts, compounds, roads, old.altars, List.of(), List.of());
            micros = placeMicroPois(preset, newSeed, cx, cz, old.buildings, smalls, old.altars, terrain);
            for (MicroPoi m : old.microPois) areas.add(m.clearArea());
            for (MicroPoi m : micros) areas.add(m.clearArea());
        }
        if (small || wild) {
            // 獸徑跟著據點與小房區走：小房區或野區重抽就整組重新規劃
            roads.removeIf(r -> r.kind() == BRRoadNet.TRAIL);
            roads.addAll(BRRoadNet.buildTrails(preset, newSeed, cx, cz, old.districts, compounds, old.altars, micros, roads));
            // 被換掉的道路與新的道路都要還原地表
            for (RoadSeg r : old.roads) if (r.countryPath() && (small || r.kind() == BRRoadNet.TRAIL)) addRoadArea(areas, r);
            for (RoadSeg r : roads) if (r.countryPath() && (small || r.kind() == BRRoadNet.TRAIL)) addRoadArea(areas, r);
        }
        if (cover) {
            Plan terrain = new Plan(preset, cx, cz, old.buildings, smalls, old.districts, compounds, roads, old.altars, micros, List.of());
            covers = placeOutdoorCovers(preset, newSeed, cx, cz, old.buildings, smalls, micros, old.altars, terrain);
            for (CoverSpot c : old.covers) areas.add(coverArea(c));
            for (CoverSpot c : covers) areas.add(coverArea(c));
        } else {
            List<ClearArea> hit = new ArrayList<>();
            covers.removeIf(c -> {
                for (ClearArea a : areas) {
                    if (a.near(c.x(), c.z(), 7)) {
                        hit.add(coverArea(c));
                        return true;
                    }
                }
                return false;
            });
            areas.addAll(hit);
        }
        return new Rebuild(new Plan(preset, cx, cz, old.buildings, smalls, old.districts, compounds, roads, old.altars, micros, covers), areas);
    }

    private static ClearArea coverArea(CoverSpot c) {
        return new ClearArea(c.x() - 7, c.x() + 7, c.z() - 7, c.z() + 7);
    }

    /** 院落外 14 格的接坡要一起還原。 */
    private static void addCompoundAreas(List<ClearArea> areas, List<CompoundBox> compounds) {
        for (CompoundBox c : compounds) areas.add(new ClearArea(c.minX() - 15, c.maxX() + 15, c.minZ() - 15, c.maxZ() + 15));
    }

    /** 一段支路、田埂或獸徑沿線都要還原地表（路寬最寬約 4 格，邊上再留一些）。 */
    private static void addRoadArea(List<ClearArea> areas, RoadSeg r) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(r.x1() - r.x0(), r.z1() - r.z0()) / 6.0));
        for (int i = 0; i <= steps; i++) {
            int x = (int) Math.round(r.x0() + (r.x1() - r.x0()) * i / (double) steps);
            int z = (int) Math.round(r.z0() + (r.z1() - r.z0()) * i / (double) steps);
            areas.add(new ClearArea(x - 5, x + 5, z - 5, z + 5));
        }
    }

    @Nullable
    private static PlacedBuilding findTightMajorSlot(Preset preset, int mapCx, int mapCz, int dcx, int dcz,
                                                     DistrictDef d, BuildingBlueprint bp, int idx, List<PlacedBuilding> allPlaced) {
        double maxCornerR = preset.radius() - CIRCLE_MARGIN;
        Direction[] dirs = Direction.Plane.HORIZONTAL.stream().toArray(Direction[]::new);
        int dirBase = Math.floorMod(Long.hashCode(preset.seed() ^ (idx * 0x9E3779B9L + dcx * 31L + dcz * 17L)), 4);
        int scanSignX = (dirBase % 2 == 0) ? 1 : -1;
        int scanSignZ = (dirBase < 2) ? 1 : -1;
        // 城區外形：方正、東西向長街、南北向長街、留大廣場、鬆散
        int shape = (int) (BRMapPresets.hash01(d.relX(), d.relZ(), preset.seed() ^ 0x54A9L) * 5);
        // 山吹城：建築不能跑到崖壁、河或城牆另一邊
        boolean gorge = CastleGorge.is(preset);
        int home = gorge ? CastleGorge.region(preset, dcx - mapCx, dcz - mapCz) : 0;
        if (home == CastleGorge.CASTLE && gorge) return castleSlot(preset, dcx, dcz, d, bp);
        if (gorge && shape > 2) shape = 0;
        double stretchX = shape == 1 ? 0.7 : (shape == 2 ? 1.35 : 1.0);
        double stretchZ = shape == 1 ? 1.35 : (shape == 2 ? 0.7 : 1.0);
        double plaza = shape == 3 ? 34.0 : 12.0;
        int gap = shape == 4 ? MAJOR_GAP + 6 : MAJOR_GAP;
        PlacedBuilding best = null;
        double bestScore = Double.MAX_VALUE;
        for (int shell = 6; shell <= 148; shell += 4) {
            for (int rawX = -shell; rawX <= shell; rawX += 4) {
                int offX = rawX * scanSignX;
                for (int rawZ = -shell; rawZ <= shell; rawZ += 4) {
                    if (Math.max(Math.abs(rawX), Math.abs(rawZ)) != shell) continue;
                    int offZ = rawZ * scanSignZ;
                    int ox = dcx + offX;
                    int oz = dcz + offZ;
                    Direction inward = inwardFacing(dcx - ox, dcz - oz, dirs[(idx + dirBase) % 4]);
                    // 交錯變化朝向（面向廣場、面向街角切線、或朝外側街道）讓建築不再全朝同邊
                    Direction primary = switch ((idx + dirBase) & 3) {
                        case 0 -> inward;
                        case 1 -> inward.getClockWise();
                        case 2 -> inward.getCounterClockWise();
                        default -> dirs[dirBase];
                    };
                    Direction[] tryDirs = { primary, primary.getClockWise(), primary.getCounterClockWise(), primary.getOpposite() };
                    for (Direction f : tryDirs) {
                        int[] box = footprint(bp.width(), bp.depth(), ox, oz, f);
                        if (!allCornersWithin(box, mapCx, mapCz, maxCornerR)) continue;
                        if (overlapsAnyMajor(box, allPlaced, gap)) continue;
                        if (gorge && CastleGorge.region(preset, 0.5 * (box[0] + box[1]) - mapCx, 0.5 * (box[2] + box[3]) - mapCz) != home) continue;
                        if (!gorgeFits(preset, mapCx, mapCz, box[0], box[1], box[2], box[3], 9.0, d.elevation(), 9.0)) continue;
                        double cx = 0.5 * (box[0] + box[1]);
                        double cz = 0.5 * (box[2] + box[3]);
                        if (Math.hypot(cx - dcx, cz - dcz) < plaza) continue;
                        double distFromCenter = Math.hypot((cx - dcx) * stretchX, (cz - dcz) * stretchZ);
                        double score = distFromCenter + (f == primary ? 0.0 : 3.5);
                        if (score < bestScore) {
                            bestScore = score;
                            best = new PlacedBuilding(bp, d.name(), d.biome(), ox, d.elevation(), oz, f, box[0], box[1], box[2], box[3]);
                        }
                        break;
                    }
                }
            }
            if (best != null && shell * Math.min(stretchX, stretchZ) >= bestScore * 0.75) break;
        }
        return best;
    }

    /**
     * 山吹城主城：城牆圍起來的空間剛好放三棟，位置固定（天守在內側正中，另外兩棟分站大城門中軸兩邊、左右隨種子對調），
     * 正門都朝大城門；中軸、小城門通道與牆邊石階都留空。
     */
    private static PlacedBuilding castleSlot(Preset preset, int dcx, int dcz, DistrictDef d, BuildingBlueprint bp) {
        int k = d.buildingIds().indexOf(bp.id()), side = (preset.seed() & 32) == 0 ? 1 : -1;
        int ax = k == 0 ? 0 : (k == 1 ? side : -side) * (11 + bp.width() / 2), az = k == 0 ? -26 : 20;
        Direction f = Direction.getNearest(CastleGorge.worldX(preset, 0, 1), 0, CastleGorge.worldZ(preset, 0, 1));
        int cx = dcx + CastleGorge.worldX(preset, ax, az), cz = dcz + CastleGorge.worldZ(preset, ax, az);
        int[] at0 = footprint(bp.width(), bp.depth(), 0, 0, f);
        int ox = cx - Math.floorDiv(at0[0] + at0[1], 2), oz = cz - Math.floorDiv(at0[2] + at0[3], 2);
        int[] box = footprint(bp.width(), bp.depth(), ox, oz, f);
        return new PlacedBuilding(bp, d.name(), d.biome(), ox, d.elevation(), oz, f, box[0], box[1], box[2], box[3]);
    }

    /** 候選點所屬分區（方位隨種子旋轉，避免分界永遠落在正東西南北）。 */
    static int sectorOf(double relX, double relZ, double lim, long seed) {
        double turn = BRMapPresets.hash01(3, 7, seed ^ 0x5EC7L);
        double a = Math.atan2(relZ, relX) / (Math.PI * 2.0) + 1.0 + turn;
        int quarter = (int) Math.floor((a - Math.floor(a)) * 4.0) & 3;
        return quarter + (Math.hypot(relX, relZ) > lim * INNER_RING ? 4 : 0);
    }

    /**
     * 從剩下的候選點挑下一個：目前最空的分區優先，再加隨機量讓疏密有變化。
     * （以前照座標由西往東掃、滿額就停，地圖東半邊會整片空白。）
     */
    private static int[] takeBalanced(List<int[]> pool, int[] filled, int mapCx, int mapCz, double lim, long seed) {
        int best = 0;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < pool.size(); i++) {
            int[] c = pool.get(i);
            int sector = sectorOf(c[0] - mapCx, c[1] - mapCz, lim, seed);
            double share = sector < 4 ? INNER_RING * INNER_RING : 1.0 - INNER_RING * INNER_RING;
            double score = filled[sector] / (share * 2.0) + BRMapPresets.hash01(c[0], c[1], seed ^ 0xBA1AL) * 2.0;
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return pool.remove(best);
    }

    /** 帶隨機起點與抖動的候選點，涵蓋整張地圖。 */
    private static List<int[]> scatterCandidates(int mapCx, int mapCz, int lim, int step, double jitter, long seed) {
        List<int[]> out = new ArrayList<>();
        int px = (int) (BRMapPresets.hash01(11, 5, seed ^ 0xF1L) * step);
        int pz = (int) (BRMapPresets.hash01(5, 11, seed ^ 0xF2L) * step);
        for (int gx = -lim - px; gx <= lim; gx += step) {
            for (int gz = -lim - pz; gz <= lim; gz += step) {
                int x = gx + (int) Math.round((BRMapPresets.hash01(gx, gz, seed ^ 0x444L) - 0.5) * jitter);
                int z = gz + (int) Math.round((BRMapPresets.hash01(gx, gz, seed ^ 0x555L) - 0.5) * jitter);
                if (Math.hypot(x, z) <= lim) out.add(new int[] { mapCx + x, mapCz + z });
            }
        }
        return out;
    }

    /** 小區域數量上限（依面積，不是依半徑，大地圖才不會特別空）。 */
    static int maxCompounds(int radius) { return Math.max(9, Math.round(radius * radius / 7000f)); }

    /** 野區微據點數量上限（依面積）。 */
    static int maxMicroPois(int radius) { return Math.max(9, Math.round(radius * radius / 8000f)); }

    private static void packSmallCompounds(Preset preset, long seed, int mapCx, int mapCz,
                                           List<PlacedBuilding> majors, List<DistrictBox> districts,
                                           List<BlockPos> keepAltars, List<MicroPoi> keepMicros,
                                           List<RoadSeg> roads, List<SmallBuilding> outSmall, List<CompoundBox> outCompounds) {
        if (preset.theme() == Theme.NEON) return; // 霓虹深城是整片街廓，沒有小房區
        int lim = preset.radius() - 36;
        int maxCompounds = maxCompounds(preset.radius());
        double maxCornerR = preset.radius() - CIRCLE_MARGIN;
        Direction[] dirs = Direction.Plane.HORIZONTAL.stream().toArray(Direction[]::new);
        int[] filled = new int[SECTORS];

        // 第 1 輪照群聚噪聲挑（有疏有密），數量不足再放寬補滿
        for (int pass = 0; pass < 2 && outCompounds.size() < maxCompounds; pass++) {
            List<int[]> pool = scatterCandidates(mapCx, mapCz, lim, 60, 44.0, seed ^ (pass * 0x71L));
            while (!pool.isEmpty() && outCompounds.size() < maxCompounds) {
                int[] at = takeBalanced(pool, filled, mapCx, mapCz, lim, seed);
                int cx = at[0];
                int cz = at[1];
                double relX = cx - mapCx;
                double relZ = cz - mapCz;

                double cluster = BRMapPresets.noise2D(relX * 0.011 + 17.0, relZ * 0.011 - 29.0, seed ^ 0x411L);
                double sparseGate = BRMapPresets.hash01(cx, cz, seed ^ 0x412L);
                if (pass == 0 && cluster < 0.44 && sparseGate > 0.22) continue;
                if (pass == 0 && cluster < 0.56 && sparseGate > 0.62) continue;

                // 避開水域（例如港口與護城河），只把房區蓋在陸地上
                double nh = evalNaturalHeight(preset, relX, relZ);
                if (wetNatural(preset, relX, relZ, 1.5)) continue;

                // 避開各大城區腹地
                boolean blocked = false;
                for (DistrictBox d : districts) {
                    if (cx >= d.minX() - 26 && cx <= d.maxX() + 26 && cz >= d.minZ() - 26 && cz <= d.maxZ() + 26) {
                        blocked = true;
                        break;
                    }
                }
                for (BlockPos p : keepAltars) blocked |= Math.hypot(p.getX() - cx, p.getZ() - cz) < 22.0;
                if (blocked) continue;

                double minCompDist = (cluster > 0.66) ? 46.0 : 66.0;
                boolean nearCompound = false;
                for (CompoundBox cb : outCompounds) {
                    if (Math.hypot(cb.centerX() - cx, cb.centerZ() - cz) < minCompDist) {
                        nearCompound = true;
                        break;
                    }
                }
                if (nearCompound) continue;

                double minRoadDist = Double.MAX_VALUE;
                for (RoadSeg r : roads) {
                    if (r.countryPath()) continue;
                    double[] proj = closestPointOnSegment(cx, cz, r.x0(), r.z0(), r.x1(), r.z1());
                    minRoadDist = Math.min(minRoadDist, Math.hypot(cx - proj[0], cz - proj[1]));
                }
                if (minRoadDist < 16.0) continue;

                int elev = Math.max(preset.waterLevel() + 2, (int) Math.round(nh));
                RegionBiome biome = BRMapPresets.biomeAt(preset, relX, relZ);
                List<SmallBuilding> group = layoutHamlet(preset, seed, mapCx, mapCz, cx, cz, elev, biome, cluster, maxCornerR, dirs, majors, roads, outSmall);
                // 整群範圍要離城區、其他房區、祭壇與保留的微據點夠遠，太擠就從最後一棟開始拿掉
                CompoundBox box = null;
                while (!group.isEmpty()) {
                    box = compoundBox(biome, cx, cz, elev, group);
                    if (compoundFits(preset, box, mapCx, mapCz, districts, outCompounds, keepAltars, keepMicros)) break;
                    group.remove(group.size() - 1);
                }
                if (group.isEmpty()) continue;

                outSmall.addAll(group);
                outCompounds.add(box);
                filled[sectorOf(relX, relZ, lim, seed)]++;
            }
        }
        // 支路、田埂與林間步道：小房區都排好之後，一起順地勢找路（第 18 批）
        BRRoadNet.buildSmallNet(preset, seed, mapCx, mapCz, districts, outCompounds, keepAltars, keepMicros, roads);
    }

    private static CompoundBox compoundBox(RegionBiome biome, int cx, int cz, int elev, List<SmallBuilding> group) {
        int minX = cx - 2, maxX = cx + 2, minZ = cz - 2, maxZ = cz + 2;
        for (SmallBuilding sb : group) {
            minX = Math.min(minX, sb.minX());
            maxX = Math.max(maxX, sb.maxX());
            minZ = Math.min(minZ, sb.minZ());
            maxZ = Math.max(maxZ, sb.maxZ());
        }
        return new CompoundBox(biome, cx, cz, elev, minX - 4, maxX + 4, minZ - 4, maxZ + 4);
    }

    private static boolean compoundFits(Preset preset, CompoundBox c, int mapCx, int mapCz, List<DistrictBox> districts,
                                        List<CompoundBox> others, List<BlockPos> altars, List<MicroPoi> micros) {
        if (!gorgeFits(preset, mapCx, mapCz, c.minX(), c.maxX(), c.minZ(), c.maxZ(), 6.0, c.y(), 6.0)) return false;
        for (DistrictBox d : districts) {
            if (c.minX() - 12 <= d.maxX() && d.minX() - 12 <= c.maxX() && c.minZ() - 12 <= d.maxZ() && d.minZ() - 12 <= c.maxZ()) return false;
        }
        for (CompoundBox o : others) {
            if (c.minX() - 14 <= o.maxX() && o.minX() - 14 <= c.maxX() && c.minZ() - 14 <= o.maxZ() && o.minZ() - 14 <= c.maxZ()) return false;
        }
        for (BlockPos a : altars) if (boxDist(c, a.getX(), a.getZ()) < 18.0) return false;
        for (MicroPoi m : micros) if (boxDist(c, m.x(), m.z()) < Math.max(m.halfX(), m.halfZ()) + 15.0) return false;
        // 四角與四邊中點都要是陸地，而且跟院落的高低差不能太大（否則接坡會變成斷崖）
        for (int x = c.minX() - 4; x <= c.maxX() + 4; x += 3) { // 河很窄，只看 9 個點會漏掉：整塊每 3 格看一次
            for (int z = c.minZ() - 4; z <= c.maxZ() + 4; z += 3) {
                if (wetNatural(preset, x - mapCx, z - mapCz, 1.5)) return false;
            }
        }
        int[] xs = { c.minX(), (c.minX() + c.maxX()) / 2, c.maxX() }, zs = { c.minZ(), (c.minZ() + c.maxZ()) / 2, c.maxZ() };
        for (int x : xs) {
            for (int z : zs) {
                double h = evalNaturalHeight(preset, x - mapCx, z - mapCz);
                if (wetNatural(preset, x - mapCx, z - mapCz, 0.5) || Math.abs(h - c.y()) > 6.0) return false;
            }
        }
        return true;
    }

    private static double boxDist(CompoundBox c, int x, int z) {
        return Math.hypot(Math.max(0, Math.max(c.minX() - x, x - c.maxX())), Math.max(0, Math.max(c.minZ() - z, z - c.maxZ())));
    }

    /**
     * 一個小區域的房子：1～6 棟，排法有散落、沿街、圍院三種。
     * 獨棟偏向大型建築；多棟時最多兩棟大型，其餘中小型混搭，同一群盡量不重複。
     */
    private static List<SmallBuilding> layoutHamlet(Preset preset, long seed, int mapCx, int mapCz, int cx, int cz, int elev,
                                                    RegionBiome biome, double cluster, double maxCornerR, Direction[] dirs,
                                                    List<PlacedBuilding> majors, List<RoadSeg> roads, List<SmallBuilding> existing) {
        WildStructures.SmallPalette palette = WildStructures.smallKindsFor(biome);
        double roll = BRMapPresets.hash01(cx, cz, seed ^ 0x666L) + (cluster > 0.62 ? 0.18 : 0.0);
        int want = roll < 0.17 ? 1 : roll < 0.36 ? 2 : roll < 0.58 ? 3 : roll < 0.78 ? 4 : roll < 0.95 ? 5 : 6;
        List<SmallKind> kinds = new ArrayList<>();
        int large = 0;
        for (int k = 0; k < want; k++) {
            SmallKind kind = null;
            for (int t = 0; t < 6; t++) {
                double tier = BRMapPresets.hash01(cx + k * 13L, cz + t * 31L, seed ^ 0x777L);
                boolean big = large < 2 && tier < (want == 1 ? 0.62 : k == 0 ? 0.45 : 0.14);
                SmallKind[] from = big ? palette.large() : tier < 0.62 ? palette.medium() : palette.small();
                if (want == 1 && !big) from = palette.medium();
                SmallKind pick = from[(int) (BRMapPresets.hash01(cz - k * 7L, cx + t * 17L, seed ^ 0x778L) * from.length) % from.length];
                if (kind == null || !kinds.contains(pick)) {
                    if (kind != null && isLarge(palette, kind)) large--;
                    kind = pick;
                    if (big) large++;
                }
                if (!kinds.contains(kind)) break;
            }
            kinds.add(kind);
        }

        double style = BRMapPresets.hash01(cz, cx, seed ^ 0x779L);
        boolean street = want >= 3 && style < 0.36;
        boolean yard = want >= 3 && !street && style < 0.68;
        boolean alongX = BRMapPresets.hash01(cx, cz, seed ^ 0x77AL) < 0.5;
        List<SmallBuilding> group = new ArrayList<>();
        int[][] reach = { { 0, 0 }, { 0, 0 } }; // 沿街：兩側各自往前／往後排到哪裡
        for (int k = 0; k < want; k++) {
            SmallKind kind = kinds.get(k);
            double j1 = BRMapPresets.hash01(cx + k, cz, seed ^ 0x77BL), j2 = BRMapPresets.hash01(cx, cz + k, seed ^ 0x77CL);
            int x = cx, z = cz;
            Direction face;
            if (want == 1) {
                face = dirs[(int) (j1 * 4) % 4];
                x -= face.getStepX() * (kind.depth / 2);
                z -= face.getStepZ() * (kind.depth / 2);
            } else if (street) {
                int side = k % 2;
                int half = kind.width / 2 + 2, gap = 3 + (int) (j1 * 4);
                boolean fwd = (k / 2) % 2 == 0;
                int along;
                if (k < 2) {
                    along = (int) Math.round((j2 - 0.5) * 8);
                    reach[side][0] = along - half;
                    reach[side][1] = along + half;
                } else if (fwd) {
                    along = reach[side][0] - gap - half;
                    reach[side][0] = along - half;
                } else {
                    along = reach[side][1] + gap + half;
                    reach[side][1] = along + half;
                }
                int off = (side == 0 ? 1 : -1) * (5 + (int) (j2 * 3));
                x += alongX ? along : off;
                z += alongX ? off : along;
                face = alongX ? (side == 0 ? Direction.SOUTH : Direction.NORTH) : (side == 0 ? Direction.EAST : Direction.WEST);
            } else if (yard && k < 4) {
                int out = 11 + (int) (j1 * 5);
                face = Direction.from2DDataValue((k + (alongX ? 0 : 1)) % 4);
                x += face.getStepX() * out + face.getClockWise().getStepX() * (int) Math.round((j2 - 0.5) * 6);
                z += face.getStepZ() * out + face.getClockWise().getStepZ() * (int) Math.round((j2 - 0.5) * 6);
            } else {
                double angle = (k * 0.381966 + j1 * 0.3) * Math.PI * 2.0, dist = 8.0 + k * 5.0 + j2 * 9.0;
                x += (int) Math.round(Math.cos(angle) * dist);
                z += (int) Math.round(Math.sin(angle) * dist);
                face = dirs[(int) (j2 * 4) % 4];
            }
            int[] box = footprint(kind.width, kind.depth, x, z, face);
            if (allCornersWithin(box, mapCx, mapCz, maxCornerR) && !overlapsAnyMajor(box, majors, MAJOR_GAP)
                && !overlapsAnySmall(box, existing, SMALL_GAP) && !overlapsAnySmall(box, group, SMALL_GAP) && !hitsMainRoad(box, roads)) {
                group.add(new SmallBuilding(kind, biome, x, elev, z, face, box[0], box[1], box[2], box[3]));
            } else {
                SmallBuilding slot = findSmallSlot(seed, mapCx, mapCz, cx, cz, elev, biome, kind, k, maxCornerR, dirs, majors, roads, existing, group);
                if (slot != null) group.add(slot);
            }
        }
        return group;
    }

    private static boolean isLarge(WildStructures.SmallPalette palette, SmallKind kind) {
        for (SmallKind l : palette.large()) if (l == kind) return true;
        return false;
    }

    private static boolean hitsMainRoad(int[] box, List<RoadSeg> roads) {
        for (RoadSeg r : roads) {
            if (r.countryPath()) continue;
            int pad = r.halfWidth() + 1;
            if (Math.max(r.x0(), r.x1()) < box[0] - pad || Math.min(r.x0(), r.x1()) > box[1] + pad
                || Math.max(r.z0(), r.z1()) < box[2] - pad || Math.min(r.z0(), r.z1()) > box[3] + pad) continue;
            int steps = Math.max(1, (int) Math.hypot(r.x1() - r.x0(), r.z1() - r.z0()) / 2);
            for (int i = 0; i <= steps; i++) {
                double x = r.x0() + (r.x1() - r.x0()) * i / (double) steps, z = r.z0() + (r.z1() - r.z0()) * i / (double) steps;
                if (x >= box[0] - pad && x <= box[1] + pad && z >= box[2] - pad && z <= box[3] + pad) return true;
            }
        }
        return false;
    }

    @Nullable
    private static SmallBuilding findSmallSlot(long seed, int mapCx, int mapCz, int cx, int cz, int elev,
                                               RegionBiome biome, SmallKind kind, int idx, double maxCornerR,
                                               Direction[] dirs, List<PlacedBuilding> majors, List<RoadSeg> roads,
                                               List<SmallBuilding> existingSmall, List<SmallBuilding> group) {
        int dirSeed = Math.floorMod(Long.hashCode(seed ^ (cx * 73856093L) ^ (cz * 19349663L) ^ idx), 4);
        int signX = (dirSeed % 2 == 0) ? 1 : -1;
        int signZ = (dirSeed < 2) ? 1 : -1;
        SmallBuilding best = null;
        double bestDist = Double.MAX_VALUE;
        for (int shell = 4; shell <= 36; shell += 4) {
            for (int rawX = -shell; rawX <= shell; rawX += 4) {
                int ox = rawX * signX;
                for (int rawZ = -shell; rawZ <= shell; rawZ += 4) {
                    if (Math.max(Math.abs(rawX), Math.abs(rawZ)) != shell) continue;
                    int oz = rawZ * signZ;
                    int wx = cx + ox;
                    int wz = cz + oz;
                    Direction inward = inwardFacing(cx - wx, cz - wz, dirs[(idx + dirSeed) % 4]);
                    Direction primary = switch ((idx + dirSeed) & 3) {
                        case 0 -> inward;
                        case 1 -> inward.getClockWise();
                        case 2 -> inward.getCounterClockWise();
                        default -> dirs[dirSeed];
                    };
                    int[] box = footprint(kind.width, kind.depth, wx, wz, primary);
                    if (!allCornersWithin(box, mapCx, mapCz, maxCornerR)) continue;
                    if (overlapsAnyMajor(box, majors, MAJOR_GAP)) continue;
                    if (overlapsAnySmall(box, existingSmall, SMALL_GAP)) continue;
                    if (overlapsAnySmall(box, group, SMALL_GAP)) continue;
                    if (hitsMainRoad(box, roads)) continue;
                    double bCx = 0.5 * (box[0] + box[1]);
                    double bCz = 0.5 * (box[2] + box[3]);
                    double d = Math.hypot(bCx - cx, bCz - cz);
                    if (d < 5.0 || d >= bestDist) continue;
                    bestDist = d;
                    best = new SmallBuilding(kind, biome, wx, elev, wz, primary, box[0], box[1], box[2], box[3]);
                }
            }
            if (best != null) break;
        }
        return best;
    }

    private static Direction inwardFacing(int dx, int dz, Direction fallback) {
        if (Math.abs(dx) < 2 && Math.abs(dz) < 2) return fallback;
        if (Math.abs(dx) >= Math.abs(dz)) return dx > 0 ? Direction.EAST : Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /** 精確對應 BuildingCanvas.toWorld 的佔地邊界 {minX, maxX, minZ, maxZ}。 */
    public static int[] footprint(int width, int depth, int originX, int originZ, Direction facing) {
        Direction right = facing.getClockWise();
        int halfW = (width + 1) / 2 + 1;
        int[] xs = { -halfW, halfW };
        int[] zs = { -1, depth };
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int lx : xs) {
            for (int lz : zs) {
                int wx = originX + right.getStepX() * lx + facing.getStepX() * lz;
                int wz = originZ + right.getStepZ() * lx + facing.getStepZ() * lz;
                if (wx < minX) minX = wx;
                if (wx > maxX) maxX = wx;
                if (wz < minZ) minZ = wz;
                if (wz > maxZ) maxZ = wz;
            }
        }
        return new int[] { minX, maxX, minZ, maxZ };
    }

    private static boolean allCornersWithin(int[] box, int cx, int cz, double maxR) {
        double maxSq = maxR * maxR;
        int[] bx = { box[0], box[1] };
        int[] bz = { box[2], box[3] };
        for (int x : bx) {
            for (int z : bz) {
                double dx = x - cx, dz = z - cz;
                if (dx * dx + dz * dz > maxSq) return false;
            }
        }
        return true;
    }

    private static boolean overlapsAnyMajor(int[] box, List<PlacedBuilding> list, int gap) {
        for (PlacedBuilding b : list) {
            if (b.intersectsWithGap(box[0], box[1], box[2], box[3], gap)) return true;
        }
        return false;
    }

    private static boolean overlapsAnySmall(int[] box, List<SmallBuilding> list, int gap) {
        for (SmallBuilding b : list) {
            if (b.intersectsWithGap(box[0], box[1], box[2], box[3], gap)) return true;
        }
        return false;
    }

    private record MainRoads(List<RoadSeg> segs, RoadIndex index) {}

    private static final java.util.Map<String, MainRoads> ROAD_CACHE = new java.util.LinkedHashMap<String, MainRoads>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, MainRoads> eldest) {
            return size() > 6;
        }
    };

    /** 道路距離只在這個範圍內有影響（山脊與土丘的收斂最遠到 21 格），再遠一律回 99。 */
    private static final int MAIN_DIST_CAP = 24;

    /** 主幹道（相對座標）與它的格狀索引的快取：山脊與土丘要在路邊收斂，baseHeight 每格都問，不能每次重算。 */
    private static synchronized MainRoads mainRoadsCached(Preset preset) {
        String key = preset.key() + ":" + preset.seed() + ":" + preset.turn();
        MainRoads m = ROAD_CACHE.get(key);
        if (m == null) {
            List<RoadSeg> r = buildMainRoads(preset, 0, 0);
            m = new MainRoads(r, new RoadIndex(r, MAIN_DIST_CAP + 4));
            ROAD_CACHE.put(key, m);
        }
        return m;
    }

    /** 到最近主幹道外緣的距離（路上為 0，超過約 24 格一律回 99）；用來讓山脊、土丘在道路兩旁收斂，路面才不會被崖壁切斷。 */
    static double mainRoadDist(Preset preset, double rx, double rz) {
        MainRoads m = mainRoadsCached(preset);
        double best = 99.0;
        for (int k : m.index().at((int) Math.floor(rx), (int) Math.floor(rz))) {
            RoadSeg r = m.segs().get(k);
            double d = pointToSegmentDist(rx + 0.5, rz + 0.5, r.x0() + 0.5, r.z0() + 0.5, r.x1() + 0.5, r.z1() + 0.5) - r.halfWidth();
            if (d < best) best = d;
        }
        return Math.max(0.0, best);
    }

    /** 主幹道（只看預設，不看地形）；水系規劃時用來避開與道路平行的河段。 */
    static List<RoadSeg> mainRoads(Preset preset, int cx, int cz) {
        return buildMainRoads(preset, cx, cz);
    }

    /** 道路：先用最短的路把所有城區連起來，再補幾條短的替代路線；路面帶彎，不再是放射加環狀。 */
    private static List<RoadSeg> buildMainRoads(Preset preset, int cx, int cz) {
        if (CastleGorge.is(preset)) return new ArrayList<>(CastleGorge.mainRoads(preset, cx, cz));
        if (preset.theme() == Theme.NEON) return NeonGrid.roads(preset, cx, cz); // 棋盤式街道
        List<RoadSeg> segs = new ArrayList<>();
        List<DistrictDef> ds = preset.districts();
        int n = ds.size();
        List<int[]> edges = new ArrayList<>();
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) edges.add(new int[] { i, j });
        edges.sort(Comparator.comparingDouble(e -> Math.hypot(ds.get(e[0]).relX() - ds.get(e[1]).relX(), ds.get(e[0]).relZ() - ds.get(e[1]).relZ())));
        int[] group = new int[n];
        for (int i = 0; i < n; i++) group[i] = i;
        List<int[]> chosen = new ArrayList<>();
        List<int[]> spare = new ArrayList<>();
        for (int[] e : edges) {
            int ga = group[e[0]], gb = group[e[1]];
            if (ga == gb) {
                spare.add(e);
                continue;
            }
            for (int i = 0; i < n; i++) if (group[i] == gb) group[i] = ga;
            chosen.add(e);
        }
        int main = chosen.size();
        for (int[] e : spare) {
            if (chosen.size() >= main + Math.max(1, n / 3)) break;
            boolean crosses = false;
            for (int[] c : chosen) crosses |= crosses(ds.get(e[0]), ds.get(e[1]), ds.get(c[0]), ds.get(c[1]));
            if (!crosses) chosen.add(e);
        }
        for (int i = 0; i < chosen.size(); i++) {
            DistrictDef a = ds.get(chosen.get(i)[0]), b = ds.get(chosen.get(i)[1]);
            int half = a.buildingIds().size() + b.buildingIds().size() >= 10 && i < main ? 3 : 2;
            double dx = b.relX() - a.relX(), dz = b.relZ() - a.relZ();
            double bend = (BRMapPresets.hash01(a.relX() + b.relX(), a.relZ() + b.relZ(), preset.seed() ^ 0x80ADL) - 0.5) * 0.36;
            double bend2 = (BRMapPresets.hash01(a.relX() - b.relX(), a.relZ() - b.relZ(), preset.seed() ^ 0x80AEL) - 0.5) * 0.16;
            // 每 13 格左右一段（至少 5 段），路徑除了一個大彎，再疊一個反向小彎與隨距離變化的雜訊，不再是圓弧
            int parts = Math.max(5, Math.min(26, (int) Math.round(Math.hypot(dx, dz) / 13.0))), px = cx + a.relX(), pz = cz + a.relZ();
            for (int k = 1; k <= parts; k++) {
                double t = k / (double) parts;
                double env = Math.sin(t * Math.PI);
                double wob = (BRMapPresets.noise2D((a.relX() + dx * t) * 0.022 + 5.0, (a.relZ() + dz * t) * 0.022 - 9.0, preset.seed() ^ 0x80AFL) - 0.5) * 0.12;
                double off = env * bend + Math.sin(t * Math.PI * 2.0) * bend2 + env * wob;
                int x = cx + (int) Math.round(a.relX() + dx * t - dz * off);
                int z = cz + (int) Math.round(a.relZ() + dz * t + dx * off);
                segs.add(new RoadSeg(px, pz, x, z, half, false));
                px = x;
                pz = z;
            }
        }
        return segs;
    }

    private static boolean crosses(DistrictDef a, DistrictDef b, DistrictDef c, DistrictDef d) {
        if (a == c || a == d || b == c || b == d) return false;
        return side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0;
    }

    private static double side(DistrictDef a, DistrictDef b, DistrictDef p) {
        return Math.signum((double) (b.relX() - a.relX()) * (p.relZ() - a.relZ()) - (double) (b.relZ() - a.relZ()) * (p.relX() - a.relX()));
    }

    /** 祭壇：每次從隨機候選點挑離其他祭壇最遠的陸地，避開城區、房區與道路。 */
    /**
     * 復活祭壇：把陸地分成數量相同、大小相近的區，每區在最靠近中心的空地放一座，
     * 並盡量讓「離最近祭壇最遠的地方」最近。彼此至少隔 minAltarGap；真的擠不下時取間距最大的一組。
     */
    private static List<BlockPos> placeAltars(Preset preset, long seed, int mapCx, int mapCz, Plan terrain) {
        if (preset.theme() == Theme.NEON) { // 霓虹深城：祭壇固定放在四個角落街區的廣場中央
            List<BlockPos> fixed = new ArrayList<>();
            for (int[] a : NeonGrid.altarSpots(preset, mapCx, mapCz)) fixed.add(new BlockPos(a[0], terrain.surfaceY(a[0], a[1]) + 1, a[1]));
            return fixed;
        }
        int n = preset.altarCount();
        double lim = preset.radius() * 0.88;
        List<int[]> spots = new ArrayList<>();
        for (int gx = -(int) lim; gx <= lim; gx += 12) {
            for (int gz = -(int) lim; gz <= lim; gz += 12) {
                int x = mapCx + gx + (int) Math.round((BRMapPresets.hash01(gx, gz, seed ^ 0xA17AL) - 0.5) * 10.0);
                int z = mapCz + gz + (int) Math.round((BRMapPresets.hash01(gx, gz, seed ^ 0xA17BL) - 0.5) * 10.0);
                if (Math.hypot(x - mapCx, z - mapCz) <= lim && altarFits(preset, x, z, terrain)) spots.add(new int[] { x, z });
            }
        }
        if (spots.size() < n) return List.of(); // 不足時由 rollPlan 換種子

        List<int[]> land = new ArrayList<>();
        int step = Math.max(12, preset.radius() / 16);
        double landR = preset.radius() * 0.95;
        for (int gx = -(int) landR; gx <= landR; gx += step) {
            for (int gz = -(int) landR; gz <= landR; gz += step) {
                if (Math.hypot(gx, gz) <= landR && !terrain.wetAt(mapCx + gx, mapCz + gz)) {
                    land.add(new int[] { mapCx + gx, mapCz + gz });
                }
            }
        }

        int[][] best = null;
        double bestGap = -1.0, bestFar = Double.MAX_VALUE;
        for (int start = 0; start < 16; start++) {
            int[][] at = new int[n][];
            for (int i = 0; i < n; i++) at[i] = spots.get((int) (BRMapPresets.hash01(start, i, seed ^ 0xA17CL) * spots.size()) % spots.size());
            for (int round = 0; round < 12; round++) {
                double[] sx = new double[n], sz = new double[n];
                int[] count = new int[n];
                for (int[] p : land) {
                    int k = nearestOf(at, p);
                    sx[k] += p[0];
                    sz[k] += p[1];
                    count[k]++;
                }
                for (int i = 0; i < n; i++) {
                    if (count[i] == 0) continue;
                    double tx = sx[i] / count[i], tz = sz[i] / count[i], d = Double.MAX_VALUE;
                    for (int[] s : spots) {
                        double e = Math.hypot(s[0] - tx, s[1] - tz);
                        if (e < d) {
                            d = e;
                            at[i] = s;
                        }
                    }
                }
            }
            double gap = preset.minAltarGap(), far = 0.0;
            for (int i = 0; i < n; i++) for (int k = 0; k < i; k++) gap = Math.min(gap, Math.hypot(at[i][0] - at[k][0], at[i][1] - at[k][1]));
            for (int[] p : land) {
                int[] a = at[nearestOf(at, p)];
                far = Math.max(far, Math.hypot(a[0] - p[0], a[1] - p[1]));
            }
            if (gap > bestGap || gap == bestGap && far < bestFar) {
                best = at;
                bestGap = gap;
                bestFar = far;
            }
        }
        if (bestGap <= 0.0) return List.of();
        List<BlockPos> result = new ArrayList<>();
        for (int[] a : best) result.add(new BlockPos(a[0], terrain.surfaceY(a[0], a[1]) + 1, a[1]));
        return result;
    }

    private static int nearestOf(int[][] at, int[] p) {
        int best = 0;
        double d = Double.MAX_VALUE;
        for (int i = 0; i < at.length; i++) {
            double e = Math.hypot(at[i][0] - p[0], at[i][1] - p[1]);
            if (e < d) {
                d = e;
                best = i;
            }
        }
        return best;
    }

    /** 祭壇廣場要離開水面、道路、建築與聚落；已經有微據點時（只搬祭壇）也不能動到它的地面。 */
    private static boolean altarFits(Preset preset, int x, int z, Plan terrain) {
        if (!gorgeFits(preset, terrain.centerX, terrain.centerZ, x - 5, x + 5, z - 5, z + 5, 9.0, terrain.surfaceY(x, z), 5.0)) return false;
        if (terrain.surfaceY(x, z) <= preset.waterLevel() + 1 || terrain.wetNear(x, z, 14) || terrain.roadDistance(x, z) < 8.0) return false;
        for (int dx = -8; dx <= 8; dx += 4) { // 細河可能從 4 個方向取樣點之間穿過去，廣場範圍內再逐點確認
            for (int dz = -8; dz <= 8; dz += 4) {
                if (terrain.wetAt(x + dx, z + dz)) return false;
            }
        }
        if (pointHitsAnyBuilding(x, z, 9, terrain.buildings, terrain.smallBuildings)) return false;
        // 霓虹深城的街區連成一片高樓，祭壇放在樓與樓之間的街上（只避開建築本體）；其他地圖祭壇不進城區
        for (DistrictBox d : terrain.districts) {
            if (preset.theme() == Theme.NEON) break;
            if (x >= d.minX() - 6 && x <= d.maxX() + 6 && z >= d.minZ() - 6 && z <= d.maxZ() + 6) return false;
        }
        for (CompoundBox c : terrain.compounds) {
            if (x >= c.minX() - 6 && x <= c.maxX() + 6 && z >= c.minZ() - 6 && z <= c.maxZ() + 6) return false;
        }
        for (MicroPoi m : terrain.microPois) {
            if (Math.abs(x - m.x()) <= m.halfX() + ALTAR_REACH && Math.abs(z - m.z()) <= m.halfZ() + ALTAR_REACH) return false;
        }
        return true;
    }

    static boolean altarsSpaced(Plan plan) {
        for (BlockPos a : plan.altars) {
            for (BlockPos b : plan.altars) {
                if (a != b && Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()) < plan.preset.minAltarGap()) return false;
            }
        }
        return true;
    }

    /** 祭壇廣場影響地形的範圍（surfaceY 的平地加緩坡），搬祭壇時清這麼大。 */
    private static final int ALTAR_REACH = 16;

    /**
     * 只搬祭壇：建築、道路、聚落、微據點全部不動，祭壇依現在的數量規則重新分佈。
     * 被舊廣場或新廣場範圍碰到的小掩體先移除，再在這些範圍裡補上新的。
     */
    @Nullable
    public static Rebuild relocateAltars(Plan old, long newSeed) {
        Preset preset = old.preset;
        int cx = old.centerX, cz = old.centerZ;
        Plan bare = new Plan(preset, cx, cz, old.buildings, old.smallBuildings, old.districts, old.compounds, old.roads,
            List.of(), old.microPois, List.of());
        List<BlockPos> altars = placeAltars(preset, newSeed, cx, cz, bare);
        if (altars.size() != preset.altarCount()) return null;

        List<ClearArea> plazas = new ArrayList<>();
        for (List<BlockPos> group : List.of(old.altars, altars)) {
            for (BlockPos a : group) {
                plazas.add(new ClearArea(a.getX() - ALTAR_REACH, a.getX() + ALTAR_REACH, a.getZ() - ALTAR_REACH, a.getZ() + ALTAR_REACH));
            }
        }
        List<ClearArea> areas = new ArrayList<>(plazas);
        List<CoverSpot> covers = new ArrayList<>(old.covers);
        covers.removeIf(c -> {
            int r = WildCovers.byId(c.kind()).radius + 1;
            if (plazas.stream().noneMatch(p -> p.near(c.x(), c.z(), r))) return false;
            areas.add(new ClearArea(c.x() - r, c.x() + r, c.z() - r, c.z() + r));
            return true;
        });
        Plan terrain = new Plan(preset, cx, cz, old.buildings, old.smallBuildings, old.districts, old.compounds, old.roads,
            altars, old.microPois, List.of());
        fillOpenGround(preset, newSeed, covers, old.buildings, old.smallBuildings, old.microPois, altars, terrain, plazas);
        return new Rebuild(new Plan(preset, cx, cz, old.buildings, old.smallBuildings, old.districts, old.compounds, old.roads,
            altars, old.microPois, covers), areas);
    }

    private static List<MicroPoi> placeMicroPois(Preset preset, long seed, int mapCx, int mapCz,
                                                 List<PlacedBuilding> majors, List<SmallBuilding> smalls,
                                                 List<BlockPos> altars, Plan terrain) {
        List<MicroPoi> list = new ArrayList<>();
        int lim = preset.radius() - 26;
        int maxMicro = maxMicroPois(preset.radius());
        int[] filled = new int[SECTORS];
        java.util.EnumMap<MicroKind, Integer> used = new java.util.EnumMap<>(MicroKind.class);

        // 第 1 輪偏重路旁與群落帶，數量不足再放寬補滿
        for (int pass = 0; pass < 2 && list.size() < maxMicro; pass++) {
            List<int[]> pool = scatterCandidates(mapCx, mapCz, lim, 46, 30.0, seed ^ 0x888L ^ (pass * 0x73L));
            while (!pool.isEmpty() && list.size() < maxMicro) {
                int[] at = takeBalanced(pool, filled, mapCx, mapCz, lim, seed);
                int wx = at[0];
                int wz = at[1];
                double rx = wx - mapCx, rz = wz - mapCz;

                double rd = terrain.roadDistance(wx, wz);
                boolean roadside = rd <= 28.0;
                double cluster = BRMapPresets.noise2D(rx * 0.014 - 9.0, rz * 0.014 + 21.0, seed ^ 0x812L);
                double chance = BRMapPresets.hash01(wx, wz, seed ^ 0x813L);
                // 路旁哨站偏重於某些群落段，荒野點非均勻出現且數量減半
                if (pass == 0 && !roadside && cluster < 0.48) continue;
                if (pass == 0 && !roadside && chance > 0.55) continue;
                if (pass == 0 && roadside && chance > 0.65) continue;

                int sy = terrain.surfaceY(wx, wz);
                if (sy <= preset.waterLevel() + 1 || terrain.wetNear(wx, wz, 8)) continue;
                if (rd < 4.5) continue;
                if (pointHitsAnyBuilding(wx, wz, 7, majors, smalls)) continue;

                boolean skip = false;
                for (DistrictBox d : terrain.districts) {
                    skip |= wx >= d.minX() - 10 && wx <= d.maxX() + 10 && wz >= d.minZ() - 10 && wz <= d.maxZ() + 10;
                }
                for (BlockPos a : altars) {
                    if (Math.hypot(a.getX() - wx, a.getZ() - wz) < 15.0) { skip = true; break; }
                }
                if (skip) continue;
                for (MicroPoi m : list) {
                    if (Math.hypot(m.x() - wx, m.z() - wz) < 54.0) { skip = true; break; }
                }
                if (skip) continue;

                RegionBiome biome = terrain.biomeAtWorld(wx, wz);
                MicroKind[] kinds = WildStructures.microKindsFor(biome, roadside);
                Direction facing = Direction.from2DDataValue((int) (BRMapPresets.hash01(wz, wx, seed ^ 0xAABL) * 4) % 4);
                // 抽幾種看哪些放得下，再挑這張圖目前用最少的那種
                MicroPoi best = null;
                for (int t = 0; t < 7; t++) {
                    MicroKind kind = kinds[(int) (BRMapPresets.hash01(wx + t * 19L, wz, seed ^ 0xAAAL) * kinds.length) % kinds.length];
                    if (best != null && used.getOrDefault(kind, 0) >= used.getOrDefault(best.kind(), 0)) continue;
                    MicroPoi m = new MicroPoi(kind, biome, wx, sy, wz, facing);
                    if (microFits(preset, m, rd, majors, smalls, altars, terrain)) best = m;
                }
                if (best == null) {
                    best = new MicroPoi(roadside ? MicroKind.SUPPLY_DROP : MicroKind.SNIPER_NEST, biome, wx, sy, wz, facing);
                    if (!microFits(preset, best, rd, majors, smalls, altars, terrain)) continue;
                }
                used.merge(best.kind(), 1, Integer::sum);
                filled[sectorOf(rx, rz, lim, seed)]++;
                list.add(best);
            }
        }
        return list;
    }

    /** 大小不一的微據點：整塊基地要離開道路、建築、祭壇與水面，而且原本就夠平。 */
    private static boolean microFits(Preset preset, MicroPoi m, double roadDist, List<PlacedBuilding> majors, List<SmallBuilding> smalls,
                                     List<BlockPos> altars, Plan terrain) {
        int hx = m.halfX(), hz = m.halfZ();
        if (!gorgeFits(preset, terrain.centerX, terrain.centerZ, m.x() - hx, m.x() + hx, m.z() - hz, m.z() + hz, 6.0, m.y(), 4.0)) return false;
        if (roadDist < Math.max(4.5, Math.min(hx, hz) - 1.0)) return false;
        int[] box = { m.x() - hx, m.x() + hx, m.z() - hz, m.z() + hz };
        if (!allCornersWithin(box, terrain.centerX, terrain.centerZ, preset.radius() - 14.0)) return false;
        if (overlapsAnyMajor(box, majors, 4) || overlapsAnySmall(box, smalls, 4)) return false;
        for (DistrictBox d : terrain.districts) {
            if (box[0] - 4 <= d.maxX() && d.minX() - 4 <= box[1] && box[2] - 4 <= d.maxZ() && d.minZ() - 4 <= box[3]) return false;
        }
        for (CompoundBox c : terrain.compounds) {
            if (box[0] <= c.maxX() && c.minX() <= box[1] && box[2] <= c.maxZ() && c.minZ() <= box[3]) return false;
        }
        for (BlockPos a : altars) {
            double dx = Math.max(0, Math.abs(a.getX() - m.x()) - hx), dz = Math.max(0, Math.abs(a.getZ() - m.z()) - hz);
            if (Math.hypot(dx, dz) < 9.0) return false;
        }
        for (int dx = -hx; dx <= hx; dx += Math.max(1, hx)) {
            for (int dz = -hz; dz <= hz; dz += Math.max(1, hz)) {
                int y = terrain.surfaceY(m.x() + dx, m.z() + dz);
                if (y <= preset.waterLevel() || terrain.wetAt(m.x() + dx, m.z() + dz) || Math.abs(y - m.y()) > 4) return false;
                if (terrain.roadDistance(m.x() + dx, m.z() + dz) < 0.5) return false;
            }
        }
        return true;
    }

    private static List<CoverSpot> placeOutdoorCovers(Preset preset, long seed, int mapCx, int mapCz,
                                                      List<PlacedBuilding> majors, List<SmallBuilding> smalls,
                                                      List<MicroPoi> microPois, List<BlockPos> altars, Plan terrain) {
        List<CoverSpot> list = new ArrayList<>();
        int lim = preset.radius() - 18;
        double maxSq = lim * (double) lim;
        int step = 20;
        for (int gx = -lim; gx <= lim; gx += step) {
            for (int gz = -lim; gz <= lim; gz += step) {
                int jx = (int) Math.round((BRMapPresets.hash01(gx, gz, seed ^ 0x101L) - 0.5) * 14.0);
                int jz = (int) Math.round((BRMapPresets.hash01(gx, gz, seed ^ 0x202L) - 0.5) * 14.0);
                int wx = mapCx + gx + jx;
                int wz = mapCz + gz + jz;
                double rx = wx - mapCx, rz = wz - mapCz;
                if (rx * rx + rz * rz > maxSq) continue;

                // 非均勻密度噪聲：密林/亂石群密集(80%)、中度(35%)、開闊平原極少(12%)，避免全圖整齊平均塞滿
                double density = BRMapPresets.noise2D(rx * 0.016 + 33.0, rz * 0.016 - 19.0, seed ^ 0xC13L);
                double gate = BRMapPresets.hash01(wx, wz, seed ^ 0xC14L);
                double keepProb = density > 0.58 ? 0.80 : (density > 0.36 ? 0.36 : 0.12);
                if (gate > keepProb) continue;

                int sy = terrain.surfaceY(wx, wz);
                if (sy <= preset.waterLevel() || terrain.wetNear(wx, wz, 3)) continue;

                RegionBiome biome = terrain.biomeAtWorld(wx, wz);
                // 林地帶以大型樹叢為主，空曠帶以中小型為主；放不下就換小一級
                double wood = BRMapPresets.noise2D(rx * 0.024, rz * 0.024, seed ^ 0xBBBL);
                double pick = BRMapPresets.hash01(wx, wz, seed ^ 0x303L);
                int tier = wood > 0.58 ? (pick < 0.50 ? 2 : pick < 0.85 ? 1 : 0) : (pick < 0.12 ? 2 : pick < 0.55 ? 1 : 0);
                for (; tier >= 0; tier--) {
                    CoverSpot spot = coverOf(biome, tier, wx, wz, seed);
                    if (!coverFits(spot, list, majors, smalls, microPois, altars, terrain)) continue;
                    list.add(spot);
                    break;
                }
            }
        }

        fillOpenGround(preset, seed, list, majors, smalls, microPois, altars, terrain, null);
        return list;
    }

    /** 太空曠的地方補一個中型掩體，決賽圈縮到哪裡都有東西可以躲；within 不是 null 時只補這些範圍內。 */
    private static void fillOpenGround(Preset preset, long seed, List<CoverSpot> list, List<PlacedBuilding> majors,
                                       List<SmallBuilding> smalls, List<MicroPoi> microPois, List<BlockPos> altars, Plan terrain,
                                       @Nullable List<ClearArea> within) {
        int mapCx = terrain.centerX, mapCz = terrain.centerZ;
        int lim = preset.radius() - 18;
        for (int gx = -lim; gx <= lim; gx += 24) {
            for (int gz = -lim; gz <= lim; gz += 24) {
                for (int t = 0; t < 4; t++) {
                    int wx = mapCx + gx + (int) Math.round((BRMapPresets.hash01(gx + t, gz, seed ^ 0x505L) - 0.5) * 18.0);
                    int wz = mapCz + gz + (int) Math.round((BRMapPresets.hash01(gx, gz + t, seed ^ 0x506L) - 0.5) * 18.0);
                    if (Math.hypot(wx - mapCx, wz - mapCz) > lim || terrain.wetNear(wx, wz, 3)) continue;
                    if (within != null && within.stream().noneMatch(a -> a.near(wx, wz, 0))) continue;
                    if (hasShelterNear(wx, wz, 21.0, list, majors, smalls, microPois)) break;
                    CoverSpot spot = coverOf(terrain.biomeAtWorld(wx, wz), 1, wx, wz, seed);
                    if (!coverFits(spot, list, majors, smalls, microPois, altars, terrain)) continue;
                    list.add(spot);
                    break;
                }
            }
        }
    }

    private static CoverSpot coverOf(RegionBiome biome, int tier, int x, int z, long seed) {
        CoverKind[] kinds = WildCovers.kindsFor(biome)[tier];
        CoverKind kind = kinds[(int) (BRMapPresets.hash01(x, z, seed ^ 0x304L + tier) * kinds.length) % kinds.length];
        return new CoverSpot(x, z, biome, kind.ordinal());
    }

    /** 依掩體實際大小避開道路、建築、微據點、祭壇與其他掩體。 */
    private static boolean coverFits(CoverSpot c, List<CoverSpot> list, List<PlacedBuilding> majors, List<SmallBuilding> smalls,
                                     List<MicroPoi> microPois, List<BlockPos> altars, Plan terrain) {
        int r = WildCovers.byId(c.kind()).radius;
        if (!gorgeFits(terrain.preset, terrain.centerX, terrain.centerZ, c.x() - r, c.x() + r, c.z() - r, c.z() + r, 5.0, terrain.surfaceY(c.x(), c.z()), 4.0)) return false;
        if (terrain.roadDistance(c.x(), c.z()) < Math.max(3.5, r)) return false;
        if (pointHitsAnyBuilding(c.x(), c.z(), r + 2, majors, smalls)) return false;
        for (MicroPoi m : microPois) {
            if (Math.abs(m.x() - c.x()) <= m.halfX() + r + 1 && Math.abs(m.z() - c.z()) <= m.halfZ() + r + 1) return false;
        }
        for (BlockPos a : altars) if (Math.hypot(a.getX() - c.x(), a.getZ() - c.z()) < r + 7.0) return false;
        for (CoverSpot o : list) {
            if (Math.hypot(o.x() - c.x(), o.z() - c.z()) < r + WildCovers.byId(o.kind()).radius + 2.0) return false;
        }
        return true;
    }

    /** 山吹城專用：整塊範圍在同一區、離屏障夠遠、夠平才能放東西；其他主題一律可以。 */
    private static boolean gorgeFits(Preset preset, int mapCx, int mapCz, int minX, int maxX, int minZ, int maxZ, double margin, double y, double rise) {
        return !CastleGorge.is(preset) || CastleGorge.fits(preset, minX - mapCx, maxX - mapCx, minZ - mapCz, maxZ - mapCz, margin, y, rise);
    }

    static boolean hasShelterNear(int x, int z, double range, List<CoverSpot> covers, List<PlacedBuilding> majors,
                                  List<SmallBuilding> smalls, List<MicroPoi> microPois) {
        for (CoverSpot c : covers) if (Math.hypot(c.x() - x, c.z() - z) <= range) return true;
        for (MicroPoi m : microPois) if (Math.hypot(m.x() - x, m.z() - z) <= range) return true;
        return pointHitsAnyBuilding(x, z, (int) range - 4, majors, smalls);
    }

    private static boolean pointHitsAnyBuilding(int x, int z, int gap, List<PlacedBuilding> majors, List<SmallBuilding> smalls) {
        for (PlacedBuilding b : majors) {
            if (x >= b.minX() - gap && x <= b.maxX() + gap && z >= b.minZ() - gap && z <= b.maxZ() + gap) return true;
        }
        for (SmallBuilding b : smalls) {
            if (x >= b.minX() - gap && x <= b.maxX() + gap && z >= b.minZ() - gap && z <= b.maxZ() + gap) return true;
        }
        return false;
    }

    private static double pointToSegmentDist(double px, double pz, double x0, double z0, double x1, double z1) {
        double vx = x1 - x0;
        double vz = z1 - z0;
        double wx = px - x0;
        double wz = pz - z0;
        double lenSq = vx * vx + vz * vz;
        if (lenSq <= 1e-6) return Math.hypot(px - x0, pz - z0);
        double t = Math.max(0.0, Math.min(1.0, (wx * vx + wz * vz) / lenSq));
        return Math.hypot(px - (x0 + t * vx), pz - (z0 + t * vz));
    }

    private static double[] closestPointOnSegment(double px, double pz, double x0, double z0, double x1, double z1) {
        double vx = x1 - x0;
        double vz = z1 - z0;
        double lenSq = vx * vx + vz * vz;
        if (lenSq <= 1e-6) return new double[] { x0, z0 };
        double t = Math.max(0.0, Math.min(1.0, ((px - x0) * vx + (pz - z0) * vz) / lenSq));
        return new double[] { x0 + t * vx, z0 + t * vz };
    }
}
