package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCatalog;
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
    public static final int LAYOUT_VERSION = 2;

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
    ) {}

    public record RoadSeg(int x0, int z0, int x1, int z1, int halfWidth, boolean countryPath) {}

    /**
     * 野外掩體種類：
     *   0 = 軍車／吉普車、1 = L 形沙包／石磚掩體、2 = 可穿行貨櫃／斷垣、
     *   3 = 多棵成簇樹林＋倒木、4 = 巨石岩脊群、5 = 長條戰術矮牆掩體。
     */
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
        }

        /** 計算指定世界座標的自然高程（平滑揉合大城區、小房區、微據點、祭壇廣場、河道與邊界）。 */
        public int surfaceY(int wx, int wz) {
            double relX = wx - (double) centerX;
            double relZ = wz - (double) centerZ;
            double base = evalNaturalHeight(preset, relX, relZ);

            double distWeightSum = 0.0;
            double distWeightedY = 0.0;
            double maxDistrictBlend = 0.0;
            for (DistrictBox d : districts) {
                if (wx < d.minX() - 22 || wx > d.maxX() + 22 || wz < d.minZ() - 22 || wz > d.maxZ() + 22) continue;
                double dx = Math.max(0.0, Math.max(d.minX() - wx, wx - d.maxX()));
                double dz = Math.max(0.0, Math.max(d.minZ() - wz, wz - d.maxZ()));
                double dist = Math.hypot(dx, dz);
                if (dist <= 0.001) return d.y();
                if (dist < 22.0) {
                    double t = 1.0 - dist / 22.0;
                    double blend = t * t * (3.0 - 2.0 * t);
                    distWeightSum += blend;
                    distWeightedY += blend * d.y();
                    if (blend > maxDistrictBlend) maxDistrictBlend = blend;
                }
            }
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
                if (dist < 14.0) {
                    double t = 1.0 - dist / 14.0;
                    double blend = t * t * (3.0 - 2.0 * t);
                    compWeightSum += blend;
                    compWeightedY += blend * c.y();
                    if (blend > maxCompBlend) maxCompBlend = blend;
                }
            }
            if (maxCompBlend > 0.0) {
                base = base * (1.0 - maxCompBlend) + (compWeightedY / compWeightSum) * maxCompBlend;
            }

            // 野區微據點平地
            for (MicroPoi m : microPois) {
                if (Math.abs(wx - m.x()) > 13 || Math.abs(wz - m.z()) > 13) continue;
                double dx = Math.max(0.0, Math.abs(wx - m.x()) - 5.5);
                double dz = Math.max(0.0, Math.abs(wz - m.z()) - 5.5);
                double dist = Math.hypot(dx, dz);
                if (dist <= 0.001) return m.y();
                if (dist < 7.0) {
                    double t = 1.0 - dist / 7.0;
                    double w = t * t * (3.0 - 2.0 * t);
                    base = base * (1.0 - w) + m.y() * w;
                }
            }

            // 祭壇廣場平地（半徑 4.5 格全平、向外 10 格柔順過渡）
            for (BlockPos a : altars) {
                if (Math.abs(wx - a.getX()) > 15 || Math.abs(wz - a.getZ()) > 15) continue;
                double d = Math.hypot(wx - (a.getX() + 0.5), wz - (a.getZ() + 0.5));
                if (d <= 4.5) return a.getY() - 1;
                if (d < 14.5) {
                    double t = 1.0 - (d - 4.5) / 10.0;
                    double w = t * t * (3.0 - 2.0 * t);
                    base = base * (1.0 - w) + (a.getY() - 1) * w;
                }
            }
            return Math.max(40, Math.min(110, (int) Math.round(base)));
        }

        /** 回傳點距離最近道路外緣的距離（<= 0 代表在路上）。 */
        public double roadDistance(int wx, int wz) {
            RoadSeg hit = nearestRoad(wx, wz);
            if (hit == null) return Double.MAX_VALUE;
            return pointToSegmentDist(wx + 0.5, wz + 0.5, hit.x0() + 0.5, hit.z0() + 0.5, hit.x1() + 0.5, hit.z1() + 0.5)
                - hit.halfWidth();
        }

        @Nullable
        public RoadSeg nearestRoad(int wx, int wz) {
            RoadSeg bestSeg = null;
            double best = Double.MAX_VALUE;
            for (RoadSeg seg : roads) {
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

        public RegionBiome biomeAtWorld(int wx, int wz) {
            return BRMapPresets.biomeAt(preset, wx - centerX, wz - centerZ);
        }
    }

    private BRMapLayout() {}

    static double evalNaturalHeight(Preset preset, double relX, double relZ) {
        long s = preset.seed();
        double n1 = BRMapPresets.noise2D(relX * 0.0085, relZ * 0.0085, s) - 0.5;
        double n2 = BRMapPresets.noise2D(relX * 0.024 + 50.0, relZ * 0.024 - 30.0, s ^ 0x777L) - 0.5;
        double n3 = BRMapPresets.noise2D(relX * 0.065 - 15.0, relZ * 0.065 + 42.0, s ^ 0xABCDEFL) - 0.5;
        double hill = 70.0 + n1 * 12.0 + n2 * 5.0 + n3 * 1.8;

        double r = Math.hypot(relX, relZ);
        double edgeR = preset.radius() - 10.0;
        Theme th = preset.theme();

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

        // 湖泊（綠洲旁的水塘、冰湖）
        double lakeR = th == Theme.ARCTIC ? 66.0 : 42.0;
        double dl = Math.hypot(cx - preset.lakeX(), cz - preset.lakeZ());
        if (dl < lakeR) {
            double t = 1.0 - dl / lakeR;
            double w = Math.min(1.0, t * 2.2);
            hill += (preset.waterLevel() - 5.0 - hill) * w * w * (3.0 - 2.0 * w);
        }

        if (r > edgeR) {
            double k = Math.min(1.0, (r - edgeR) / 24.0);
            if (th == Theme.HARBOR || th == Theme.CONTINENT) hill -= k * 14.0;
            else hill += k * 14.0;
        }
        return hill;
    }

    /** 城區平台高度跟著當地地形，四周才不會變成斷崖；水邊至少高出水面 3 格。 */
    private static int districtElevation(Preset preset, DistrictDef d) {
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
        List<BlockPos> altars = placeAltars(preset, centerX, centerZ, preAltar);

        // 第三層：路旁檢查哨與荒野戰術微據點
        Plan preMicro = new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, altars, List.of(), List.of());
        List<MicroPoi> microPois = placeMicroPois(preset, preset.seed(), centerX, centerZ, placed, smallBuildings, altars, preMicro);

        // 野外高密度成片樹林／岩丘／長條戰術掩體／車輛／貨櫃
        Plan preCover = new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, altars, microPois, List.of());
        List<CoverSpot> covers = placeOutdoorCovers(preset, preset.seed(), centerX, centerZ, placed, smallBuildings, microPois, altars, preCover);

        return new Plan(preset, centerX, centerZ, placed, smallBuildings, districtBoxes, compounds, roads, altars, microPois, covers);
    }

    /** 用新種子產生佈局；極少數種子會擠不下全部建築，就換下一個種子再試。 */
    public static Plan rollPlan(Preset base, long seed, int centerX, int centerZ) {
        for (int attempt = 0; attempt < 40; attempt++) {
            Plan plan = buildPlan(base.withSeed(seed + attempt * 0x9E3779B97F4A7C15L), centerX, centerZ);
            if (isComplete(plan)) return plan;
        }
        return buildPlan(base, centerX, centerZ);
    }

    static boolean isComplete(Plan plan) {
        int want = plan.preset.districts().stream().mapToInt(d -> d.buildingIds().size()).sum();
        if (plan.buildings.size() != want || plan.altars.size() != plan.preset.altarCount()) return false;
        // 兩個城區的平台高度不同，範圍不能碰在一起
        for (int i = 0; i < plan.districts.size(); i++) {
            DistrictBox a = plan.districts.get(i);
            for (int j = i + 1; j < plan.districts.size(); j++) {
                DistrictBox b = plan.districts.get(j);
                if (a.minX() - 12 <= b.maxX() && b.minX() - 12 <= a.maxX()
                    && a.minZ() - 12 <= b.maxZ() && b.minZ() - 12 <= a.maxZ()) return false;
            }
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
            addCompoundAreas(areas, old.compounds, old.roads);
            addCompoundAreas(areas, compounds, roads);
        }
        if (wild) {
            Plan terrain = new Plan(preset, cx, cz, old.buildings, smalls, old.districts, compounds, roads, old.altars, List.of(), List.of());
            micros = placeMicroPois(preset, newSeed, cx, cz, old.buildings, smalls, old.altars, terrain);
            for (MicroPoi m : old.microPois) areas.add(new ClearArea(m.x() - 13, m.x() + 13, m.z() - 13, m.z() + 13));
            for (MicroPoi m : micros) areas.add(new ClearArea(m.x() - 13, m.x() + 13, m.z() - 13, m.z() + 13));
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

    /** 院落外 14 格的接坡與支線小路都要一起還原。 */
    private static void addCompoundAreas(List<ClearArea> areas, List<CompoundBox> compounds, List<RoadSeg> roads) {
        for (CompoundBox c : compounds) areas.add(new ClearArea(c.minX() - 15, c.maxX() + 15, c.minZ() - 15, c.maxZ() + 15));
        for (RoadSeg r : roads) {
            if (!r.countryPath()) continue;
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(r.x1() - r.x0(), r.z1() - r.z0()) / 6.0));
            for (int i = 0; i <= steps; i++) {
                int x = (int) Math.round(r.x0() + (r.x1() - r.x0()) * i / (double) steps);
                int z = (int) Math.round(r.z0() + (r.z1() - r.z0()) * i / (double) steps);
                areas.add(new ClearArea(x - 5, x + 5, z - 5, z + 5));
            }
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
    static int maxCompounds(int radius) { return Math.max(9, Math.round(radius * radius / 11000f)); }

    /** 野區微據點數量上限（依面積）。 */
    static int maxMicroPois(int radius) { return Math.max(8, Math.round(radius * radius / 14000f)); }

    private static void packSmallCompounds(Preset preset, long seed, int mapCx, int mapCz,
                                           List<PlacedBuilding> majors, List<DistrictBox> districts,
                                           List<BlockPos> keepAltars, List<MicroPoi> keepMicros,
                                           List<RoadSeg> roads, List<SmallBuilding> outSmall, List<CompoundBox> outCompounds) {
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
                if (nh <= preset.waterLevel() + 1.5) continue;

                // 避開各大城區腹地
                boolean blocked = false;
                for (DistrictBox d : districts) {
                    if (cx >= d.minX() - 26 && cx <= d.maxX() + 26 && cz >= d.minZ() - 26 && cz <= d.maxZ() + 26) {
                        blocked = true;
                        break;
                    }
                }
                // 局部重製時，祭壇與沒勾選的微據點留在原地，新房區要讓開
                for (BlockPos a : keepAltars) blocked |= Math.hypot(a.getX() - cx, a.getZ() - cz) < 52.0;
                for (MicroPoi m : keepMicros) blocked |= Math.hypot(m.x() - cx, m.z() - cz) < 54.0;
                if (blocked) continue;

                double minCompDist = (cluster > 0.66) ? 56.0 : 88.0;
                boolean nearCompound = false;
                for (CompoundBox cb : outCompounds) {
                    if (Math.hypot(cb.centerX() - cx, cb.centerZ() - cz) < minCompDist) {
                        nearCompound = true;
                        break;
                    }
                }
                if (nearCompound) continue;

                double minRoadDist = Double.MAX_VALUE;
                int nearRoadX = cx, nearRoadZ = cz;
                for (RoadSeg r : roads) {
                    if (r.countryPath()) continue;
                    double[] proj = closestPointOnSegment(cx, cz, r.x0(), r.z0(), r.x1(), r.z1());
                    double d = Math.hypot(cx - proj[0], cz - proj[1]);
                    if (d < minRoadDist) {
                        minRoadDist = d;
                        nearRoadX = (int) Math.round(proj[0]);
                        nearRoadZ = (int) Math.round(proj[1]);
                    }
                }
                if (minRoadDist < 16.0) continue;

                int elev = Math.max(preset.waterLevel() + 2, (int) Math.round(nh));
                RegionBiome biome = BRMapPresets.biomeAt(preset, relX, relZ);
                SmallKind[] palette = WildStructures.smallKindsFor(biome);
                int wantCount = (cluster > 0.65 || BRMapPresets.hash01(cx, cz, seed ^ 0x666L) > 0.45) ? 3 : 2;

                List<SmallBuilding> group = new ArrayList<>();
                for (int k = 0; k < wantCount; k++) {
                    SmallKind kind = palette[(int) Math.floor(BRMapPresets.hash01(cx + k * 13L, cz - k * 7L, seed ^ 0x777L) * palette.length) % palette.length];
                    SmallBuilding slot = findSmallSlot(seed, mapCx, mapCz, cx, cz, elev, biome, kind, k, maxCornerR, dirs, majors, outSmall, group);
                    if (slot != null) {
                        group.add(slot);
                    }
                }

                if (group.size() >= 2) {
                    outSmall.addAll(group);
                    int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
                    int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
                    for (SmallBuilding sb : group) {
                        minX = Math.min(minX, sb.minX());
                        maxX = Math.max(maxX, sb.maxX());
                        minZ = Math.min(minZ, sb.minZ());
                        maxZ = Math.max(maxZ, sb.maxZ());
                    }
                    outCompounds.add(new CompoundBox(biome, cx, cz, elev, minX - 4, maxX + 4, minZ - 4, maxZ + 4));
                    filled[sectorOf(relX, relZ, lim, seed)]++;
                    boolean pathClear = true;
                    for (MicroPoi m : keepMicros) {
                        pathClear &= pointToSegmentDist(m.x(), m.z(), cx, cz, nearRoadX, nearRoadZ) >= 12.0;
                    }
                    if (minRoadDist <= 165.0 && pathClear) {
                        roads.add(new RoadSeg(cx, cz, nearRoadX, nearRoadZ, 1, true));
                    }
                }
            }
        }
    }

    @Nullable
    private static SmallBuilding findSmallSlot(long seed, int mapCx, int mapCz, int cx, int cz, int elev,
                                               RegionBiome biome, SmallKind kind, int idx, double maxCornerR,
                                               Direction[] dirs, List<PlacedBuilding> majors,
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

    /** 道路：先用最短的路把所有城區連起來，再補幾條短的替代路線；路面帶彎，不再是放射加環狀。 */
    private static List<RoadSeg> buildMainRoads(Preset preset, int cx, int cz) {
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
            int parts = 5, px = cx + a.relX(), pz = cz + a.relZ();
            for (int k = 1; k <= parts; k++) {
                double t = k / (double) parts, off = Math.sin(t * Math.PI) * bend;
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
    private static List<BlockPos> placeAltars(Preset preset, int mapCx, int mapCz, Plan terrain) {
        List<BlockPos> result = new ArrayList<>();
        double maxR = preset.radius() - 24.0;
        for (int i = 0; i < preset.altarCount(); i++) {
            int[] best = null;
            double bestScore = -1.0;
            for (int k = 0; k < 160; k++) {
                double angle = BRMapPresets.hash01(i, k, preset.seed() ^ 0xA17AL) * Math.PI * 2.0;
                double r = Math.sqrt(BRMapPresets.hash01(k, i, preset.seed() ^ 0xA17BL)) * maxR;
                int x = mapCx + (int) Math.round(Math.cos(angle) * r);
                int z = mapCz + (int) Math.round(Math.sin(angle) * r);
                if (terrain.surfaceY(x, z) <= preset.waterLevel() + 1 || terrain.roadDistance(x, z) < 8.0) continue;
                if (pointHitsAnyBuilding(x, z, 9, terrain.buildings, terrain.smallBuildings)) continue;
                boolean inside = false;
                for (DistrictBox d : terrain.districts) {
                    inside |= x >= d.minX() - 6 && x <= d.maxX() + 6 && z >= d.minZ() - 6 && z <= d.maxZ() + 6;
                }
                for (CompoundBox c : terrain.compounds) {
                    inside |= x >= c.minX() - 6 && x <= c.maxX() + 6 && z >= c.minZ() - 6 && z <= c.maxZ() + 6;
                }
                if (inside) continue;
                double score = (maxR - r) * 0.5 + 40.0;
                for (BlockPos a : result) score = Math.min(score, Math.hypot(a.getX() - x, a.getZ() - z));
                if (score > bestScore) {
                    bestScore = score;
                    best = new int[] { x, z };
                }
            }
            if (best == null) break; // 不足時由 rollPlan 換種子
            result.add(new BlockPos(best[0], terrain.surfaceY(best[0], best[1]) + 1, best[1]));
        }
        return result;
    }

    private static List<MicroPoi> placeMicroPois(Preset preset, long seed, int mapCx, int mapCz,
                                                 List<PlacedBuilding> majors, List<SmallBuilding> smalls,
                                                 List<BlockPos> altars, Plan terrain) {
        List<MicroPoi> list = new ArrayList<>();
        int lim = preset.radius() - 26;
        int maxMicro = maxMicroPois(preset.radius());
        int[] filled = new int[SECTORS];
        MicroKind[] roadsidePool = { MicroKind.CHECKPOINT, MicroKind.CONTAINER_YARD, MicroKind.CRASHED_CONVOY, MicroKind.WATER_TOWER };
        MicroKind[] wildPool = { MicroKind.FIELD_CAMP, MicroKind.RUIN_WALLS, MicroKind.TRENCH_POST, MicroKind.LUMBER_CAMP };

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
                if (sy <= preset.waterLevel() + 1) continue;
                if (rd < 4.5) continue;
                if (pointHitsAnyBuilding(wx, wz, 9, majors, smalls)) continue;

                boolean skip = false;
                for (DistrictBox d : terrain.districts) {
                    skip |= wx >= d.minX() - 10 && wx <= d.maxX() + 10 && wz >= d.minZ() - 10 && wz <= d.maxZ() + 10;
                }
                for (BlockPos a : altars) {
                    if (Math.hypot(a.getX() - wx, a.getZ() - wz) < 15.0) { skip = true; break; }
                }
                if (skip) continue;
                for (MicroPoi m : list) {
                    if (Math.hypot(m.x() - wx, m.z() - wz) < 62.0) { skip = true; break; }
                }
                if (skip) continue;

                RegionBiome biome = terrain.biomeAtWorld(wx, wz);
                double pick = BRMapPresets.hash01(wx, wz, seed ^ 0xAAAL);
                MicroKind[] kinds = roadside ? roadsidePool : wildPool;
                MicroKind kind = kinds[(int) Math.floor(pick * kinds.length) % kinds.length];
                Direction facing = Direction.from2DDataValue(Math.floorMod(wx * 13 + wz * 29, 4));
                filled[sectorOf(rx, rz, lim, seed)]++;
                list.add(new MicroPoi(kind, biome, wx, sy, wz, facing));
            }
        }
        return list;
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

                if (terrain.roadDistance(wx, wz) < 3.8) continue;
                int sy = terrain.surfaceY(wx, wz);
                if (sy <= preset.waterLevel()) continue;

                if (pointHitsAnyBuilding(wx, wz, 5, majors, smalls)) continue;
                boolean skip = false;
                for (MicroPoi m : microPois) {
                    if (Math.abs(m.x() - wx) <= 8 && Math.abs(m.z() - wz) <= 8) { skip = true; break; }
                }
                if (skip) continue;
                for (BlockPos a : altars) {
                    if (Math.hypot(a.getX() - wx, a.getZ() - wz) < 9.0) { skip = true; break; }
                }
                if (skip) continue;

                RegionBiome biome = terrain.biomeAtWorld(wx, wz);
                double cluster = BRMapPresets.noise2D(rx * 0.024, rz * 0.024, seed ^ 0xBBBL);
                double pick = BRMapPresets.hash01(wx, wz, seed ^ 0x303L);
                int kind;
                if (biome != RegionBiome.DESERT_SAND && biome != RegionBiome.RED_CANYON && cluster > 0.54 && pick < 0.68) {
                    kind = 3; // 成片森林樹叢帶
                } else if (cluster < 0.28 || pick < 0.20) {
                    kind = 4; // 多格巨石／山岩柱／冰丘
                } else if (pick < 0.36) {
                    kind = 5; // 長條戰術矮牆
                } else if (pick < 0.52) {
                    kind = 1; // L 型戰術沙包／石磚掩體
                } else if (pick < 0.66) {
                    kind = 0; // 軍車／吉普車
                } else if (pick < 0.80) {
                    kind = 2; // 貨櫃／斷垣
                } else if (pick < 0.90) {
                    kind = 6; // 乾草堆＋木柵掩體
                } else {
                    kind = 7; // 工業管線／鐵網掩體
                }
                list.add(new CoverSpot(wx, wz, biome, kind));
            }
        }
        return list;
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
