package com.provinggrounds.data;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 檔案: BRMapPresets.java
 * 目的: 定義 5 張不同半徑（300 / 400 / 500 / 600 / 700 格）的程序化大逃殺地圖預設：
 *   - 每張地圖有 3 套大區域骨架，依種子抽一套再旋轉／鏡射、微調並分出主城與小鎮。
 *   - 僅含純資料與數學雜湊函式，不依賴 Minecraft 方塊登錄表，可直接由單元測試快速驗證。
 */
public final class BRMapPresets {

    /** 新主題只能加在最後面（存檔不依賴順序，但測試與選單依序列出）。 */
    public enum Theme { HARBOR, DESERT, ARCTIC, IMPERIAL, CONTINENT, NEON, WASTELAND, GORGE }

    /** 順序會存進佈局紀錄（ordinal），新地區只能加在最後面。 */
    public enum RegionBiome {
        TEMPERATE,
        HARBOR_COAST,
        DESERT_SAND,
        RED_CANYON,
        ARCTIC_SNOW,
        SAKURA_HIGHLAND,
        MEDIEVAL_VALLEY,
        INDUSTRIAL_YARD,
        /** 霓虹深城：高樓街區（柏油、金屬板、霓虹線）。 */
        NEON_CITY,
        /** 霓虹深城：低矮的舊街區與巷弄（積水般的暗色地面、塑膠棚）。 */
        NEON_SLUM,
        /** 焦土廢城：焦黑荒原（灰燼、焦土、龜裂地）。 */
        ASH_WASTE,
        /** 焦土廢城：倒塌的廢墟城區（碎磚、鋼筋混凝土）。 */
        SCORCHED_RUINS,
        /** 山吹城：金秋山城（草地、銀杏、山吹花）。 */
        GOLDEN_HILLS
    }

    public record DistrictDef(
        String name,
        int relX,
        int relZ,
        int elevation,
        RegionBiome biome,
        List<String> buildingIds
    ) {}

    /**
     * 大區域骨架：每一區的位置（占半徑的比例，順序同 districts）與湖泊中心（9 = 沒有湖）。
     * 座標是「標準方位」：海在南、河與水道南北向、峽谷與山脊東西向；實際方位再由 turn 旋轉／鏡射。
     */
    public record Skeleton(double lakeX, double lakeZ, List<Double> spots) {
        static Skeleton of(double lakeX, double lakeZ, Double... spots) {
            return new Skeleton(lakeX, lakeZ, List.of(spots));
        }
    }

    public record Preset(
        String key,
        String displayName,
        int radius,
        Theme theme,
        long seed,
        int waterLevel,
        List<DistrictDef> districts,
        int altarCount,
        List<Skeleton> skeletons,
        int turn,
        double lakeX,
        double lakeZ
    ) {
        /** 祭壇彼此至少要隔幾格（300 格地圖 180，700 格地圖 280）。 */
        public int minAltarGap() {
            return radius <= 250 ? (int) (radius * 0.6) : 105 + radius / 4; // 小圖（霓虹深城 200 格）放寬
        }

        /** 同一主題換一個亂數種子：骨架、方位、大小分級、地形起伏全部重抽；同種子結果固定。 */
        public Preset withSeed(long newSeed) {
            for (Preset def : DEFS) {
                if (def.key.equals(key)) return arrange(def, newSeed);
            }
            return this;
        }

        /** 世界相對座標 → 標準方位座標（地形特徵都用標準方位寫）。 */
        double canonX(double x, double z) {
            return (turn & 4) != 0 ? ((turn & 2) != 0 ? -z : z) : ((turn & 1) != 0 ? -x : x);
        }

        double canonZ(double x, double z) {
            return (turn & 4) != 0 ? ((turn & 1) != 0 ? -x : x) : ((turn & 2) != 0 ? -z : z);
        }
    }

    /** 抽骨架、方位、微調，再把同風格的建築從小鎮搬到主城，讓大區域有大有小。 */
    private static Preset arrange(Preset def, long seed) {
        if (def.theme == Theme.GORGE) return arrangeGorge(def, seed);
        if (def.theme == Theme.NEON) return arrangeNeon(def, seed);
        Skeleton sk = def.skeletons.get((int) (hash01(1, 0, seed ^ 0x5CE1L) * def.skeletons.size()));
        int turn = (int) (hash01(2, 0, seed ^ 0x7012L) * 8);
        int n = def.districts.size();

        List<List<String>> ids = new ArrayList<>();
        for (DistrictDef d : def.districts) ids.add(new ArrayList<>(d.buildingIds()));
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        order.sort(Comparator.comparingDouble(i -> hash01(i, 3, seed ^ 0x51CEL)));
        int cities = Math.max(1, n / 3);
        for (int c = 0; c < n; c++) {
            // 風格配不上、沒搬成時，換下一區當主城，直到大小差距夠明顯
            int min = ids.stream().mapToInt(List::size).min().orElse(0), max = ids.stream().mapToInt(List::size).max().orElse(0);
            if (c >= cities && max - min >= 2) break;
            List<String> city = ids.get(order.get(c));
            for (int t = n - 1; t >= (c < cities ? Math.max(cities, n - cities - 1) : 0); t--) {
                if (t == c) continue;
                List<String> town = ids.get(order.get(t));
                for (int k = town.size() - 1; k >= 0 && town.size() > 2 && city.size() < 9; k--) {
                    String id = town.get(k);
                    String style = id.substring(0, id.indexOf('_') + 1);
                    if (!city.contains(id) && city.stream().anyMatch(o -> o.startsWith(style))) {
                        town.remove(k);
                        city.add(id);
                    }
                }
            }
        }

        List<DistrictDef> placed = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            DistrictDef d = def.districts.get(i);
            double x = sk.spots.get(i * 2) + (hash01(i, 5, seed ^ 0x11L) - 0.5) * 0.09;
            double z = sk.spots.get(i * 2 + 1) + (hash01(i, 6, seed ^ 0x12L) - 0.5) * 0.09;
            placed.add(new DistrictDef(d.name(), (int) Math.round(worldX(turn, x, z) * def.radius),
                (int) Math.round(worldZ(turn, x, z) * def.radius), 0, d.biome(), List.copyOf(ids.get(i))));
        }
        return new Preset(def.key, def.displayName, def.radius, def.theme, seed, def.waterLevel, List.copyOf(placed),
            def.altarCount, def.skeletons, turn, sk.lakeX * def.radius, sk.lakeZ * def.radius);
    }

    /**
     * 霓虹深城：9 個城區放進 3×3 的大街區（每區 2×2 格，見 NeonGrid）。只有 3 棟樓的城區放四個角落（各留一格做祭壇廣場），
     * 4 棟的五個城區放中央與四邊；城區內的樓、朝向都由 NeonGrid 再決定。座標 −85／0／85 只是大街區的大概位置（決定地面風格與地區）。
     */
    private static Preset arrangeNeon(Preset def, long seed) {
        List<Integer> corner = new ArrayList<>(), rest = new ArrayList<>();
        for (int i = 0; i < def.districts.size(); i++) (def.districts.get(i).buildingIds().size() < 4 ? corner : rest).add(i);
        corner.sort(Comparator.comparingDouble(i -> hash01(i, 7, seed ^ 0x6E01L)));
        rest.sort(Comparator.comparingDouble(i -> hash01(i, 8, seed ^ 0x6E02L)));
        // 3×3 大街區，由左到右、由上到下：四個角落、中央、四邊
        int[][] corners = { { 0, 0 }, { 2, 0 }, { 0, 2 }, { 2, 2 } };
        int[][] others = { { 1, 1 }, { 1, 0 }, { 0, 1 }, { 2, 1 }, { 1, 2 } };
        int[][] at = new int[def.districts.size()][];
        for (int k = 0; k < corner.size(); k++) at[corner.get(k)] = corners[k];
        for (int k = 0; k < rest.size(); k++) at[rest.get(k)] = others[k];
        List<DistrictDef> placed = new ArrayList<>();
        for (int i = 0; i < def.districts.size(); i++) {
            DistrictDef d = def.districts.get(i);
            placed.add(new DistrictDef(d.name(), (at[i][0] - 1) * 85, (at[i][1] - 1) * 85, 0, d.biome(), d.buildingIds()));
        }
        return new Preset(def.key, def.displayName, def.radius, def.theme, seed, def.waterLevel, List.copyOf(placed),
            def.altarCount, def.skeletons, 0, 9999, 9999);
    }

    /** 山吹城：城區綁在河谷、山道與城牆上，不搬建築也不套骨架，只跟著種子微調位置與方位。 */
    private static Preset arrangeGorge(Preset def, long seed) {
        int turn = (int) (hash01(2, 0, seed ^ 0x7012L) * 8);
        int[][] spots = CastleGorge.districtSpots(seed, def.radius);
        List<DistrictDef> placed = new ArrayList<>();
        for (int i = 0; i < def.districts.size(); i++) {
            DistrictDef d = def.districts.get(i);
            placed.add(new DistrictDef(d.name(), (int) worldX(turn, spots[i][0], spots[i][1]), (int) worldZ(turn, spots[i][0], spots[i][1]),
                0, d.biome(), d.buildingIds()));
        }
        return new Preset(def.key, def.displayName, def.radius, def.theme, seed, def.waterLevel, List.copyOf(placed),
            def.altarCount, def.skeletons, turn, 9999, 9999);
    }

    private static double worldX(int turn, double x, double z) {
        return ((turn & 1) != 0 ? -1 : 1) * ((turn & 4) != 0 ? z : x);
    }

    private static double worldZ(int turn, double x, double z) {
        return ((turn & 2) != 0 ? -1 : 1) * ((turn & 4) != 0 ? x : z);
    }

    private static final List<Preset> DEFS = List.of(
        // 1. 300 格：緊湊海灣港城（4 大密集城區・17 棟建築・4 座祭壇）
        new Preset(
            "harbor", "鐵灣港城", 300, Theme.HARBOR, 600300L, 62,
            List.of(
                new DistrictDef("商務城區", 0, 0, 0, RegionBiome.TEMPERATE, List.of(
                    "mod_shopping_mall", "mod_hospital", "civ_bank_vault", "mod_news_studio", "mod_police_hq"
                )),
                new DistrictDef("貨櫃港區", 0, 0, 0, RegionBiome.HARBOR_COAST, List.of(
                    "mar_cargo_freighter", "mar_lighthouse_pier", "ind_logistics_mega", "mar_destroyer_ship"
                )),
                new DistrictDef("重工車廠", 0, 0, 0, RegionBiome.INDUSTRIAL_YARD, List.of(
                    "ind_auto_factory", "ind_train_depot", "ind_steel_foundry", "ind_power_plant"
                )),
                new DistrictDef("都會校園", 0, 0, 0, RegionBiome.TEMPERATE, List.of(
                    "civ_high_school", "civ_parking_garage", "mod_fire_station", "mod_tactical_hq"
                ))
            ),
            4,
            List.of(
                Skeleton.of(9, 9, -0.45, -0.25, 0.15, 0.5, 0.6, -0.05, 0.1, -0.55),
                Skeleton.of(9, 9, 0.3, -0.4, -0.35, 0.45, 0.5, 0.25, -0.5, -0.3),
                Skeleton.of(9, 9, -0.12, -0.15, 0.5, 0.4, 0.35, -0.6, -0.65, 0.15)
            ), 0, 9, 9
        ),

        // 2. 400 格：荒漠峽谷綠洲（5 大密集城區・22 棟建築・5 座祭壇）
        new Preset(
            "desert", "赤砂帝國", 400, Theme.DESERT, 600400L, 62,
            List.of(
                new DistrictDef("黃金綠洲", 0, 0, 0, RegionBiome.DESERT_SAND, List.of(
                    "des_oasis_palace", "des_bazaar_citadel", "des_caravanserai", "des_sunken_ruins"
                )),
                new DistrictDef("金字塔聖域", 0, 0, 0, RegionBiome.RED_CANYON, List.of(
                    "des_pyramid_temple", "des_sunken_ruins", "des_caravanserai", "med_fortified_abbey"
                )),
                new DistrictDef("荒漠油田", 0, 0, 0, RegionBiome.INDUSTRIAL_YARD, List.of(
                    "ind_oil_refinery", "ind_power_plant", "ind_logistics_mega", "ind_water_treatment", "des_canyon_outpost"
                )),
                new DistrictDef("峽谷要塞", 0, 0, 0, RegionBiome.RED_CANYON, List.of(
                    "mod_prison_fortress", "des_canyon_outpost", "mod_tactical_hq", "med_crusader_castle"
                )),
                new DistrictDef("商旅城塞", 0, 0, 0, RegionBiome.DESERT_SAND, List.of(
                    "des_bazaar_citadel", "med_market_hall", "des_caravanserai", "civ_metro_station", "mod_fire_station"
                ))
            ),
            5,
            List.of(
                Skeleton.of(-0.08, 0.3, -0.35, 0.35, -0.45, -0.35, 0.6, 0.35, 0.2, -0.5, 0.1, 0.62),
                Skeleton.of(0.0, 0.33, 0.3, 0.45, -0.55, -0.42, -0.35, 0.5, 0.6, -0.3, 0.05, -0.55),
                Skeleton.of(0.22, 0.2, -0.15, 0.28, -0.6, -0.3, 0.62, 0.35, 0.2, -0.45, -0.64, 0.42)
            ), 0, 9, 9
        ),

        // 3. 500 格：極地冰川科研要塞（6 大密集城區・30 棟建築・7 座祭壇）
        new Preset(
            "arctic", "極光要塞", 500, Theme.ARCTIC, 600500L, 62,
            List.of(
                new DistrictDef("軌道研究城", 0, 0, 0, RegionBiome.ARCTIC_SNOW, List.of(
                    "sci_orbital_pad", "sci_mech_bay", "sci_research_complex", "sci_reactor_citadel", "mar_ice_observatory"
                )),
                new DistrictDef("極地裝甲總部", 0, 0, 0, RegionBiome.ARCTIC_SNOW, List.of(
                    "mar_arctic_base", "mod_tactical_hq", "sci_radar_array", "sci_cryo_vault", "mod_police_hq"
                )),
                new DistrictDef("星港機庫群", 0, 0, 0, RegionBiome.INDUSTRIAL_YARD, List.of(
                    "sci_starport_hangar", "civ_airport_terminal", "sci_mech_bay", "ind_logistics_mega", "civ_parking_garage"
                )),
                new DistrictDef("能源重工區", 0, 0, 0, RegionBiome.INDUSTRIAL_YARD, List.of(
                    "ind_oil_refinery", "ind_power_plant", "ind_steel_foundry", "ind_water_treatment", "sci_reactor_citadel"
                )),
                new DistrictDef("冷凍科研穹頂", 0, 0, 0, RegionBiome.ARCTIC_SNOW, List.of(
                    "mar_biodome_jungle", "mar_ice_observatory", "sci_cryo_vault", "sci_research_complex", "mod_hospital"
                )),
                new DistrictDef("鐵路監獄要塞", 0, 0, 0, RegionBiome.INDUSTRIAL_YARD, List.of(
                    "mod_prison_fortress", "ind_train_depot", "civ_metro_station", "mod_fire_station", "sci_radar_array"
                ))
            ),
            7,
            List.of(
                Skeleton.of(0.1, -0.05, -0.35, -0.3, 0.3, -0.6, 0.65, 0.1, 0.15, 0.4, -0.65, 0.15, -0.3, 0.62),
                Skeleton.of(0, 0.15, 0.35, 0.25, -0.1, -0.65, 0.6, -0.35, -0.15, 0.6, -0.4, -0.2, -0.6, 0.35),
                Skeleton.of(-0.2, -0.05, 0.2, -0.3, -0.35, -0.55, 0.7, -0.1, 0.45, 0.5, -0.65, 0.0, -0.2, 0.4)
            ), 0, 9, 9
        ),

        // 4. 600 格：東西方古都山谷（7 大密集城區・38 棟建築・8 座祭壇）
        new Preset(
            "imperial", "緋櫻古城", 600, Theme.IMPERIAL, 600600L, 62,
            List.of(
                new DistrictDef("王都大教堂", 0, 0, 0, RegionBiome.MEDIEVAL_VALLEY, List.of(
                    "med_crusader_castle", "med_gothic_cathedral", "med_grand_theater", "med_market_hall", "civ_grand_library", "med_fortified_abbey"
                )),
                new DistrictDef("江戶天守城下町", 0, 0, 0, RegionBiome.SAKURA_HIGHLAND, List.of(
                    "jp_tenshukaku", "jp_edo_street", "jp_castle_barracks", "jp_dojo_compound", "jp_onsen_ryokan", "jp_shrine_complex"
                )),
                new DistrictDef("千本神域山寺", 0, 0, 0, RegionBiome.SAKURA_HIGHLAND, List.of(
                    "jp_grand_temple", "jp_shrine_complex", "jp_onsen_ryokan", "jp_dojo_compound", "jp_tenshukaku"
                )),
                new DistrictDef("武家港灣要塞", 0, 0, 0, RegionBiome.HARBOR_COAST, List.of(
                    "med_harbor_keep", "mar_lighthouse_pier", "jp_edo_street", "jp_castle_barracks", "med_market_hall"
                )),
                new DistrictDef("修道院王國市鎮", 0, 0, 0, RegionBiome.MEDIEVAL_VALLEY, List.of(
                    "med_fortified_abbey", "med_market_hall", "med_grand_theater", "med_crusader_castle", "civ_bank_vault", "civ_high_school"
                )),
                new DistrictDef("高地海防堡壘", 0, 0, 0, RegionBiome.MEDIEVAL_VALLEY, List.of(
                    "med_harbor_keep", "med_gothic_cathedral", "mod_prison_fortress", "ind_train_depot", "med_fortified_abbey"
                )),
                new DistrictDef("生態學園古鎮", 0, 0, 0, RegionBiome.TEMPERATE, List.of(
                    "mar_biodome_jungle", "civ_grand_library", "civ_metro_station", "med_market_hall", "jp_onsen_ryokan"
                ))
            ),
            8,
            List.of(
                Skeleton.of(9, 9, -0.3, -0.15, 0.45, 0.15, 0.5, -0.45, 0.2, 0.65, -0.7, 0.1, -0.25, -0.68, -0.3, 0.45),
                Skeleton.of(9, 9, -0.45, 0.25, 0.35, -0.3, 0.7, 0.1, 0.32, 0.4, -0.35, -0.25, -0.5, -0.6, -0.3, 0.72),
                Skeleton.of(9, 9, -0.25, 0.35, 0.6, -0.1, 0.45, -0.6, 0.45, 0.5, -0.55, -0.1, -0.2, -0.45, -0.65, 0.4)
            ), 0, 9, 9
        ),

        // 5. 700 格：八大風格全境群島（9 大密集城區・55 棟建築・9 座祭壇）
        new Preset(
            "continent", "萬象大陸", 700, Theme.CONTINENT, 600700L, 62,
            List.of(
                new DistrictDef("都會核心", 0, 0, 0, RegionBiome.TEMPERATE, List.of(
                    "mod_shopping_mall", "civ_grand_library", "civ_bank_vault", "mod_hospital", "mod_news_studio", "civ_metro_station"
                )),
                new DistrictDef("極地科幻禁區", 0, 0, 0, RegionBiome.ARCTIC_SNOW, List.of(
                    "sci_orbital_pad", "sci_mech_bay", "sci_research_complex", "sci_reactor_citadel", "sci_cryo_vault", "mar_ice_observatory"
                )),
                new DistrictDef("極地軍事星港", 0, 0, 0, RegionBiome.ARCTIC_SNOW, List.of(
                    "mar_arctic_base", "sci_starport_hangar", "sci_radar_array", "mod_tactical_hq", "civ_airport_terminal", "civ_parking_garage"
                )),
                new DistrictDef("緋櫻和風古都", 0, 0, 0, RegionBiome.SAKURA_HIGHLAND, List.of(
                    "jp_tenshukaku", "jp_edo_street", "jp_grand_temple", "jp_shrine_complex", "jp_onsen_ryokan", "jp_dojo_compound", "jp_castle_barracks"
                )),
                new DistrictDef("中世紀王城", 0, 0, 0, RegionBiome.MEDIEVAL_VALLEY, List.of(
                    "med_crusader_castle", "med_gothic_cathedral", "med_grand_theater", "med_harbor_keep", "med_fortified_abbey", "med_market_hall"
                )),
                new DistrictDef("遠洋深水軍港", 0, 0, 0, RegionBiome.HARBOR_COAST, List.of(
                    "mar_destroyer_ship", "mar_cargo_freighter", "mar_lighthouse_pier", "mar_biodome_jungle", "ind_logistics_mega", "mod_fire_station"
                )),
                new DistrictDef("重工業製造城", 0, 0, 0, RegionBiome.INDUSTRIAL_YARD, List.of(
                    "ind_oil_refinery", "ind_auto_factory", "ind_steel_foundry", "ind_power_plant", "ind_train_depot", "ind_water_treatment"
                )),
                new DistrictDef("赤砂荒漠王國", 0, 0, 0, RegionBiome.DESERT_SAND, List.of(
                    "des_pyramid_temple", "des_oasis_palace", "des_bazaar_citadel", "des_caravanserai", "des_canyon_outpost", "des_sunken_ruins"
                )),
                new DistrictDef("特警監獄學園", 0, 0, 0, RegionBiome.TEMPERATE, List.of(
                    "mod_prison_fortress", "mod_police_hq", "civ_high_school", "mod_tactical_hq", "civ_parking_garage", "mod_hospital"
                ))
            ),
            9,
            List.of(
                Skeleton.of(9, 9, -0.3, 0.2, -0.2, -0.7, 0.34, -0.6, 0.65, -0.2, 0.6, 0.25, 0.15, 0.68, -0.3, 0.55, -0.72, 0.1, -0.5, -0.3),
                Skeleton.of(9, 9, 0.35, -0.15, -0.1, -0.7, 0.5, -0.55, -0.6, -0.35, -0.25, -0.3, -0.3, 0.7, 0.42, 0.4, -0.65, 0.2, 0.72, 0.1),
                Skeleton.of(9, 9, -0.35, -0.15, -0.6, -0.5, -0.2, -0.6, 0.35, -0.55, 0.65, -0.2, 0.4, 0.6, 0.42, 0.22, -0.35, 0.6, -0.72, 0.15)
            ), 0, 9, 9
        ),

        // 6. 200 格（第 26 批由 300 縮小）：霓虹深城（現代城市棋盤街廓：9 個城區・32 棟可進入的高樓・4 座祭壇；沒有水、沒有林地）
        //    佈局由 NeonGrid 決定：6×6 街廓，四個角落的城區各 3 棟樓、外側留一格做祭壇廣場，其餘城區 4 棟樓
        new Preset(
            "neon", "霓虹深城", 200, Theme.NEON, 600301L, 62,
            List.of(
                new DistrictDef("中樞金融區", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_nexus_m", "cy_spire_c", "cy_vault_a", "cy_clinic_g"
                )),
                new DistrictDef("夜市娛樂街", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_market_m", "cy_arcade_c", "cy_capsule_a", "cy_block_g"
                )),
                new DistrictDef("資料港區", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_vault_g", "cy_spire_a", "cy_nexus_c", "cy_clinic_m"
                )),
                new DistrictDef("再生醫療園區", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_clinic_c", "cy_capsule_m", "cy_market_g", "cy_arcade_a"
                )),
                new DistrictDef("高架商圈", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_vault_m", "cy_nexus_a", "cy_clinic_a", "cy_arcade_m"
                )),
                new DistrictDef("膠囊旅館街", 0, 0, 0, RegionBiome.NEON_SLUM, List.of(
                    "cy_capsule_c", "cy_block_m", "cy_market_a"
                )),
                new DistrictDef("巨構住宅群", 0, 0, 0, RegionBiome.NEON_SLUM, List.of(
                    "cy_block_c", "cy_arcade_g", "cy_spire_g"
                )),
                new DistrictDef("企業尖塔群", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_spire_m", "cy_nexus_g", "cy_vault_c"
                )),
                new DistrictDef("黑市高架區", 0, 0, 0, RegionBiome.NEON_CITY, List.of(
                    "cy_market_c", "cy_block_a", "cy_capsule_g"
                ))
            ),
            4,
            List.of(
                Skeleton.of(9, 9, 0.55, -0.45, 0.0, 0.0, -0.55, -0.45, 0.66, 0.12, -0.65, 0.1, -0.4, 0.58, 0.4, 0.58, 0.0, -0.62),
                Skeleton.of(9, 9, 0.6, 0.4, 0.05, 0.05, -0.6, 0.4, 0.62, -0.25, -0.62, -0.3, 0.1, -0.64, -0.12, 0.66, 0.3, -0.2),
                Skeleton.of(9, 9, 0.5, 0.5, -0.05, 0.0, 0.0, 0.62, -0.5, 0.5, -0.66, -0.1, 0.65, -0.1, -0.35, -0.55, 0.35, -0.55)
            ), 0, 9, 9
        ),

        // 7. 400 格：焦土廢城（7 片廢墟街區・20 棟廢墟・5 座祭壇；核戰後的荒漠，物資稀少，兩處高價值據點）
        new Preset(
            "wasteland", "焦土廢城", 400, Theme.WASTELAND, 600401L, 62,
            List.of(
                new DistrictDef("崩塌商業區", 0, 0, 0, RegionBiome.SCORCHED_RUINS, List.of(
                    "ws_mall_a", "ws_hospital_a", "ws_flats_b"
                )),
                new DistrictDef("斷頂高樓群", 0, 0, 0, RegionBiome.SCORCHED_RUINS, List.of(
                    "ws_tower_a", "ws_tower_b", "ws_school_a"
                )),
                new DistrictDef("地堡禁區", 0, 0, 0, RegionBiome.ASH_WASTE, List.of(
                    "ws_vault_a", "ws_radar_a", "ws_factory_b"
                )),
                new DistrictDef("焦黑住宅區", 0, 0, 0, RegionBiome.SCORCHED_RUINS, List.of(
                    "ws_flats_a", "ws_school_b", "ws_motel_a"
                )),
                new DistrictDef("廢棄工業帶", 0, 0, 0, RegionBiome.ASH_WASTE, List.of(
                    "ws_factory_a", "ws_mall_b", "ws_motel_b"
                )),
                new DistrictDef("斷橋公路", 0, 0, 0, RegionBiome.ASH_WASTE, List.of(
                    "ws_overpass_a", "ws_overpass_b", "ws_hospital_b"
                )),
                new DistrictDef("輻射觀測站", 0, 0, 0, RegionBiome.ASH_WASTE, List.of(
                    "ws_radar_b", "ws_vault_b"
                ))
            ),
            5,
            List.of(
                Skeleton.of(9, 9, 0.5, -0.2, -0.45, 0.35, 0.05, 0.05, -0.2, -0.55, 0.3, 0.55, -0.6, -0.15, 0.62, 0.3),
                Skeleton.of(9, 9, -0.5, -0.4, 0.45, 0.4, 0.1, -0.1, -0.4, 0.25, 0.55, -0.35, 0.05, 0.62, -0.2, -0.65),
                Skeleton.of(9, 9, 0.35, 0.5, -0.55, 0.0, 0.0, -0.45, 0.6, 0.0, -0.3, 0.55, 0.15, 0.05, -0.1, -0.15)
            ), 0, 9, 9
        ),

        // 8. 300 格：山吹城（機關城；7 區・19 棟建築・4 座祭壇；河谷、橋、山道、城門的位置在 CastleGorge，區的順序同 districtSpots）
        new Preset(
            "yamabuki", "山吹城", 300, Theme.GORGE, 600302L, 45,
            List.of(
                new DistrictDef("山頂主城", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "jp_tenshukaku", "jp_castle_barracks", "jp_dojo_compound"
                )),
                new DistrictDef("武家屋敷", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "cs_buke_yashiki", "cs_buke_yashiki"
                )),
                new DistrictDef("城下町", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "jp_edo_street", "cs_machiya"
                )),
                new DistrictDef("河岸町", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "cs_machiya", "cs_watermill", "cs_wharf_store", "cs_machiya"
                )),
                new DistrictDef("山吹村", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "jp_grand_temple", "cs_machiya", "cs_buke_yashiki"
                )),
                new DistrictDef("東見臺", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "jp_shrine_complex", "cs_machiya", "cs_wharf_store"
                )),
                new DistrictDef("高地湯宿", 0, 0, 0, RegionBiome.GOLDEN_HILLS, List.of(
                    "jp_onsen_ryokan", "cs_machiya"
                ))
            ),
            4, List.of(), 0, 9, 9
        )
    );

    private static final List<Preset> ALL = DEFS.stream().map(d -> arrange(d, d.seed)).toList();

    private BRMapPresets() {}

    public static List<Preset> all() {
        return ALL;
    }

    @Nullable
    public static Preset byKeyOrSize(@Nullable String token) {
        if (token == null || token.isBlank()) return null;
        String clean = token.trim().toLowerCase(Locale.ROOT);
        for (Preset p : ALL) {
            if (p.key().equals(clean) || String.valueOf(p.radius()).equals(clean) || p.displayName().equals(token.trim())) {
                return p;
            }
        }
        return null;
    }

    /** 只用名稱比對：不可再用半徑猜，否則半徑相同的手工舊地圖會被當成主題地圖重製而蓋掉。 */
    @Nullable
    public static Preset byDisplayName(@Nullable String name) {
        if (name == null) return null;
        for (Preset p : ALL) {
            if (p.displayName().equals(name.trim())) return p;
        }
        return null;
    }

    /** 依距離最近的區域決定地表生態風格，帶微幅邊界擾動讓交界自然過渡。 */
    public static RegionBiome biomeAt(Preset preset, double relX, double relZ) {
        double bestDist = Double.MAX_VALUE;
        RegionBiome best = RegionBiome.TEMPERATE;
        double jitterX = (noise2D(relX * 0.015, relZ * 0.015, preset.seed() ^ 0x41B2L) - 0.5) * 42.0;
        double jitterZ = (noise2D(relX * 0.015 + 31.7, relZ * 0.015 - 19.3, preset.seed() ^ 0x9E37L) - 0.5) * 42.0;
        for (DistrictDef d : preset.districts()) {
            double dx = (relX + jitterX) - d.relX();
            double dz = (relZ + jitterZ) - d.relZ();
            double distSq = dx * dx + dz * dz;
            if (distSq < bestDist) {
                bestDist = distSq;
                best = d.biome();
            }
        }
        return best;
    }

    /** 確定性 2D 雜湊亂數（0.0 ~ 1.0）。 */
    public static double hash01(long x, long z, long seed) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xBF58476D1CE4E5B9L);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return (h >>> 11) * (1.0 / (1L << 53));
    }

    /** 雙線性平滑 2D Value Noise（0.0 ~ 1.0）。 */
    public static double noise2D(double x, double z, long seed) {
        long ix = (long) Math.floor(x);
        long iz = (long) Math.floor(z);
        double fx = x - ix;
        double fz = z - iz;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uz = fz * fz * (3.0 - 2.0 * fz);
        double a = hash01(ix, iz, seed);
        double b = hash01(ix + 1, iz, seed);
        double c = hash01(ix, iz + 1, seed);
        double d = hash01(ix + 1, iz + 1, seed);
        double ab = a + (b - a) * ux;
        double cd = c + (d - c) * ux;
        return ab + (cd - ab) * uz;
    }
}
