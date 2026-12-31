package com.provinggrounds.data;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: MapRegistry.java
 * 目的: BR 地圖登記表（中心、半徑、名稱）與每張地圖的戰利品點位。
 *       存於 world/data/provinggrounds_maps.dat。首次建立時預載舊 Datapack 的 5 張地圖。
 *       點位只存座標，不綁箱子類型，也不使用 marker 實體。
 */
public class MapRegistry extends SavedData {

    public static final String FILE = "provinggrounds_maps";

    public record RegionLabel(String name, double x, double z) {}

    public static final class BRMap {
        public final int id;
        public String name;
        public double centerX, centerZ, radius;
        public final LinkedHashSet<BlockPos> lootPoints = new LinkedHashSet<>();
        public final List<RegionLabel> labels = new ArrayList<>();
        /** 開局等待區（計畫書 10）；null＝自動在地圖中心上空搭屏障平台。 */
        @Nullable public BlockPos waitingPos;

        /**
         * 熱點加密（第 34 批，完整重製過的生成地圖才有）：hotDoubled＝這張圖已經照新規則加密，熱點位置固定存在 hotSaved；
         * hotExtra＝為了加密而多放的物資點（也都在 lootPoints 裡）；hotSpares＝全圖備用點，局部重製後重新挑選用。
         * 沒重製過的舊地圖 hotDoubled 為 false，維持舊規則（熱點即時計算、出箱率乘倍率）。
         */
        public boolean hotDoubled;
        public final LinkedHashSet<BlockPos> hotExtra = new LinkedHashSet<>();
        private final List<HotLoot.Spare> hotSpares = new ArrayList<>();
        private List<HotZones.Zone> hotSaved = List.of();

        private int hotKey = Integer.MIN_VALUE;
        private List<HotZones.Zone> hotCache = List.of();
        /** 這一場抽出來的熱點（不存檔，開局抽、結束清掉）與上一場抽過的（讓下一場盡量換位置）。 */
        private List<HotZones.Zone> hotActiveZones = List.of();
        private List<HotZones.Zone> hotLast = List.of();

        /**
         * 候選大區域（第 43 批）：熱點只會出現在這些地方。加密過的地圖用生成時存下的（每個大城區一個）；
         * 其餘由區域標籤（大城區中心）與點位即時算出，沒有標籤才退回點位密度。總開關關閉、或手工匯入的地圖
         * （名稱不是生成主題且設定沒開）回傳空清單。
         */
        public List<HotZones.Zone> hotCandidates() {
            if (!hotActive()) return List.of();
            if (hotDoubled) return hotSaved;
            int key = (lootPoints.hashCode() * 31 + labels.hashCode()) * 31 + (int) Math.round(radius);
            if (key != hotKey) {
                int n = lootPoints.size(), i = 0;
                double[] xs = new double[n], zs = new double[n];
                for (BlockPos p : lootPoints) { xs[i] = p.getX() + 0.5; zs[i] = p.getZ() + 0.5; i++; }
                List<double[]> centers = new ArrayList<>();
                for (RegionLabel lb : labels) centers.add(new double[] { lb.x(), lb.z() });
                hotCache = List.copyOf(HotZones.candidates(centers, xs, zs, centerX, centerZ, radius));
                hotKey = key;
            }
            return hotCache;
        }

        /** 每場要抽幾處熱點：隨地圖大小變動，最少 1 處（沒有候選＝0）。 */
        public int hotPlannedCount() { return HotZones.zoneCount(radius, hotCandidates().size()); }

        /** 開局抽這一場的熱點（盡量避開上一場抽過的），回傳抽到的清單。 */
        public List<HotZones.Zone> rollHotZones(java.util.Random rnd) {
            List<HotZones.Zone> cands = hotCandidates();
            hotActiveZones = List.copyOf(HotZones.pick(cands, HotZones.zoneCount(radius, cands.size()), radius, hotLast, rnd));
            if (!hotActiveZones.isEmpty()) hotLast = hotActiveZones;
            return hotActiveZones;
        }

        /** 對局結束或強制停止：這場的熱點作廢（大地圖預覽不再顯示上一場的）。 */
        public void clearHotZones() { hotActiveZones = List.of(); }

        /** 這一場的熱點（開局時抽）；沒在對局中、或總開關關閉回傳空清單。 */
        public List<HotZones.Zone> hotZones() { return hotActive() ? hotActiveZones : List.of(); }

        /** 這張圖現在有沒有套用熱點（總開關、手工地圖設定）。 */
        private boolean hotActive() {
            com.provinggrounds.config.PGConfig c = com.provinggrounds.config.PGConfig.SERVER;
            return c.hotZonesEnabled.get() && (themed() || c.hotZonesHandmade.get());
        }

        /**
         * 這個物資點這局要不要用：為了加密多放的點，只有落在「這一場抽到的熱點」內才用
         * （關掉熱點、或還沒抽＝全部停用）；原有的點一律用。
         */
        public boolean pointActive(BlockPos p) {
            if (!hotExtra.contains(p)) return true;
            if (!hotActive()) return false;
            for (HotZones.Zone z : hotActiveZones) if (HotLoot.inside(z, p)) return true;
            return false;
        }

        /** 熱點內的出箱機率倍率：加密過的地圖靠點位變多，機率與一般區域相同；舊地圖沿用原本的倍率。 */
        public double hotSpawnMultiplier() {
            com.provinggrounds.config.PGConfig c = com.provinggrounds.config.PGConfig.SERVER;
            return hotDoubled ? c.hotSpawnMultiplierDense.get() : c.hotSpawnMultiplier.get();
        }

        /** 熱點內現在的物資點數是加密前的幾倍（沒加密過＝1；各候選大區域合計，與這場抽到哪裡無關）。 */
        public double hotPointRatio() {
            if (!hotDoubled) return 1.0;
            int all = 0, extra = 0;
            for (HotZones.Zone z : hotCandidates()) for (BlockPos p : lootPoints) if (HotLoot.inside(z, p)) {
                all++;
                if (hotExtra.contains(p)) extra++;
            }
            return all == extra ? 1.0 : all / (double) (all - extra);
        }

        /** 扣掉加密點之後的原有物資點。 */
        public List<BlockPos> basePoints() {
            List<BlockPos> out = new ArrayList<>(lootPoints);
            out.removeIf(hotExtra::contains);
            return out;
        }

        public List<HotLoot.Spare> hotSpares() { return Collections.unmodifiableList(hotSpares); }

        /** 山吹城新版地形的佈局種子；0＝還沒用新版生成（舊的外部匯入地形或空位）。機關位置靠它重算。 */
        public long castleSeed;

        /** 這張圖是新版山吹城（機關城）時回傳它的佈局預設，否則 null。 */
        @Nullable
        public BRMapPresets.Preset castlePreset() {
            BRMapPresets.Preset p = castleSeed == 0 ? null : BRMapPresets.byDisplayName(name);
            return p != null && CastleGorge.is(p) ? p.withSeed(castleSeed) : null;
        }

        /** 生成器使用的中心（對齊 16 格）。 */
        public int[] gridCenter() {
            return new int[] { ((int) Math.round(centerX) >> 4) << 4, ((int) Math.round(centerZ) >> 4) << 4 };
        }

        /** 名稱對得上生成主題，而且地形真的是程式生成的（舊存檔的山吹城還是外部匯入圖時不算）。 */
        public boolean themed() {
            BRMapPresets.Preset p = BRMapPresets.byDisplayName(name);
            return p != null && (!CastleGorge.is(p) || castleSeed != 0);
        }

        /** 這張圖是不是焦土廢城（物資稀少，整體生成機率再乘一個倍率）。 */
        public boolean isWasteland() {
            BRMapPresets.Preset p = BRMapPresets.byDisplayName(name);
            return p != null && p.theme() == BRMapPresets.Theme.WASTELAND;
        }

        /** 飛機高度（第 24 批）：小圖 220、中圖 230、大圖 260，山地圖（極光要塞、山吹城）再 +30，最高 310。 */
        public int planeHeight() {
            int fixed = com.provinggrounds.config.PGConfig.SERVER.brPlaneHeight.get();
            if (fixed > 0) return fixed;
            int h = radius <= 250 ? 220 : radius >= 400 ? 260 : 230;
            if ("極光要塞".equals(name) || "山吹城".equals(name)) h += 30;
            return Math.min(310, h);
        }

        BRMap(int id, String name, double cx, double cz, double radius) {
            this.id = id; this.name = name; this.centerX = cx; this.centerZ = cz; this.radius = radius;
        }

        public boolean contains(double x, double z) {
            double dx = x - centerX, dz = z - centerZ;
            return dx * dx + dz * dz <= radius * radius;
        }
    }

    private final TreeMap<Integer, BRMap> maps = new TreeMap<>();

    public static MapRegistry get(MinecraftServer server) {
        MapRegistry r = server.overworld().getDataStorage()
            .computeIfAbsent(MapRegistry::load, MapRegistry::createWithDefaults, FILE);
        if (!r.retired.isEmpty()) r.cleanupRetired(server);
        return r;
    }

    /** 沒有作者授權而移除的舊地圖：舊名稱、舊編號、取代它的主題（key）。 */
    private record Retirement(int id, String oldName, String presetKey) {}

    private static final List<Retirement> RETIREMENTS = List.of(
        new Retirement(3, "櫻峰之城", "neon"),          // → 霓虹深城（緋櫻古城、極光要塞已在 #9、#8）
        new Retirement(5, "普羅米修斯禁區", "wasteland") // → 焦土廢城
    );

    /** 第 19 批新增的兩張主題地圖：偏好編號與中心（#3、#5 沿用被移除的舊位置）。 */
    private record NewSlot(String presetKey, int preferredId, double cx, double cz) {}

    private static final List<NewSlot> NEW_SLOTS = List.of(
        new NewSlot("neon", 3, -86, 5037),
        new NewSlot("wasteland", 5, -4, -5001)
    );
    private static final String SLOTS_FLAG = "theme_slots_v19";

    /** 這份存檔是否已經處理過新主題地圖的補位（只做一次，之後管理員刪掉就不會再冒出來）。 */
    private boolean slotsSeeded;

    /** 讀檔時被移除（或原地換成主題地圖）的舊地圖，等拿得到伺服器時清掉祭壇、佈局紀錄與俯視圖。 */
    public record RetiredMap(int id, String name, double cx, double cz, double radius) {}

    private final List<RetiredMap> retired = new ArrayList<>();

    private static MapRegistry createWithDefaults() {
        MapRegistry r = new MapRegistry();
        // 來源：舊 Datapack gamemode/br/map/map1~5.mcfunction（#3、#5 已因沒有作者授權改成主題地圖的空位，#4 自第 27 批起改成生成的機關城，
        // 位置沿用舊中心，半徑用主題的半徑；用 /pg map generate all 或 regen 蓋出來）
        r.maps.put(1, new BRMap(1, "經典", 0, 0, 400));
        r.maps.put(2, new BRMap(2, "腐蝕之地", -5306, 308, 300));
        r.maps.put(3, themeSlot(3, "neon", -86, 5037));
        r.maps.put(4, themeSlot(4, "yamabuki", 5002, 4));
        r.maps.put(5, themeSlot(5, "wasteland", -4, -5001));
        r.maps.put(8, themeSlot(8, "arctic", 4992, -5008));
        r.maps.put(9, themeSlot(9, "imperial", 4992, 4992));
        r.slotsSeeded = true;
        r.setDirty();
        return r;
    }

    private static BRMap themeSlot(int id, String presetKey, double cx, double cz) {
        BRMapPresets.Preset p = BRMapPresets.byKeyOrSize(presetKey);
        return new BRMap(id, p.displayName(), cx, cz, p.radius());
    }

    /**
     * 舊存檔的 #3「櫻峰之城」、#5「普羅米修斯禁區」是沒有作者授權的外部地圖，讀檔時一律移除：
     * 已經有同名主題地圖（緋櫻古城、極光要塞）的話只刪掉舊的；沒有的話原地換成該主題的空位
     * （保留舊中心、清空點位與地名，等管理員重建）。世界裡舊地形不會被動，重建時會被蓋掉。
     */
    private void retireUnauthorized() {
        for (Retirement rt : RETIREMENTS) {
            BRMap old = maps.get(rt.id());
            if (old == null || !rt.oldName().equals(old.name.trim())) continue;
            retired.add(new RetiredMap(old.id, old.name, old.centerX, old.centerZ, old.radius));
            BRMapPresets.Preset p = BRMapPresets.byKeyOrSize(rt.presetKey());
            if (p == null) continue;
            boolean exists = maps.values().stream().anyMatch(m -> m != old && m.name.trim().equals(p.displayName()));
            if (exists) maps.remove(old.id);
            else maps.put(old.id, new BRMap(old.id, p.displayName(), old.centerX, old.centerZ, p.radius()));
            setDirty();
        }
    }

    /**
     * 第 19 批：補上霓虹深城（偏好 #3）與焦土廢城（偏好 #5）。已經有同名地圖就不動；偏好編號被占用就用最小的空編號；
     * 中心離任何現有地圖太近（會互相蓋到）就跳過並記警告，不會動到既有存檔。
     */
    private void ensureNewThemeSlots() {
        if (slotsSeeded) return;
        boolean all = true;
        for (NewSlot ns : NEW_SLOTS) {
            BRMapPresets.Preset p = BRMapPresets.byKeyOrSize(ns.presetKey());
            if (p == null) { all = false; continue; }
            if (maps.values().stream().anyMatch(m -> m.name.trim().equals(p.displayName()))) continue;
            double cx = ns.cx(), cz = ns.cz();
            boolean clash = false;
            for (BRMap m : maps.values()) {
                double d = Math.hypot(m.centerX - cx, m.centerZ - cz);
                if (d < m.radius + p.radius() + 100.0) clash = true;
            }
            if (clash) {
                com.provinggrounds.ProvingGroundsMod.LOGGER.warn("新主題地圖「{}」的預設位置 ({}, {}) 與現有地圖重疊，已跳過；請手動新增。",
                    p.displayName(), (int) cx, (int) cz);
                continue;
            }
            int id = ns.preferredId();
            if (maps.containsKey(id)) {
                id = 1;
                while (maps.containsKey(id)) id++;
            }
            maps.put(id, new BRMap(id, p.displayName(), cx, cz, p.radius()));
            com.provinggrounds.ProvingGroundsMod.LOGGER.info("已新增主題地圖空位 #{}「{}」，用 /pg map generate {} 蓋出來。", id, p.displayName(), p.key());
        }
        slotsSeeded = all;
        setDirty();
    }

    /** 伺服器已啟動後清掉被移除地圖留下的祭壇紀錄、佈局紀錄與俯視圖（只做一次）。 */
    private void cleanupRetired(MinecraftServer server) {
        List<RetiredMap> todo = new ArrayList<>(retired);
        retired.clear();
        AltarLedger ledger = AltarLedger.get(server);
        for (RetiredMap rm : todo) {
            for (BlockPos ap : new ArrayList<>(ledger.entries())) {
                double dx = ap.getX() + 0.5 - rm.cx(), dz = ap.getZ() + 0.5 - rm.cz();
                if (dx * dx + dz * dz <= rm.radius() * rm.radius()) ledger.remove(ap);
            }
            BRLayoutStore.get(server).remove(rm.id());
            MapImageStore.delete(server, rm.id());
            com.provinggrounds.ProvingGroundsMod.LOGGER.warn(
                "已移除沒有作者授權的舊地圖 #{}「{}」；原地形仍在世界裡，請用 /pg map generate 重建或自行清除。", rm.id(), rm.name());
        }
    }

    /** 測試用：這次讀檔移除了哪些舊地圖。 */
    List<RetiredMap> retiredForTest() { return retired; }

    // ── 查詢 ────────────────────────────────────────────────────────────────

    public Collection<BRMap> all() { return Collections.unmodifiableCollection(maps.values()); }

    @Nullable
    public BRMap getMap(int id) { return maps.get(id); }

    /** 回傳包含此座標的地圖（地圖彼此相距約 5000 格，不會重疊）。 */
    @Nullable
    public BRMap findAt(double x, double z) {
        for (BRMap m : maps.values()) if (m.contains(x, z)) return m;
        return null;
    }

    // ── 修改 ────────────────────────────────────────────────────────────────

    public BRMap setMap(int id, String name, double cx, double cz, double radius) {
        BRMap m = maps.get(id);
        if (m == null) {
            m = new BRMap(id, name, cx, cz, radius);
            maps.put(id, m);
        } else {
            if (name != null && !name.isEmpty()) m.name = name;
            if (m.centerX != cx || m.centerZ != cz) forgetHot(m); // 搬了中心，存下來的熱點位置就不對了
            m.centerX = cx; m.centerZ = cz; m.radius = radius;
        }
        setDirty();
        return m;
    }

    public boolean removeMap(int id) {
        boolean removed = maps.remove(id) != null;
        if (removed) setDirty();
        return removed;
    }

    public boolean addPoint(BRMap map, BlockPos pos) {
        boolean added = map.lootPoints.add(pos.immutable());
        if (added) { setDirty(); com.provinggrounds.admin.SpawnPointView.changed(); }
        return added;
    }

    /** 移除距離 pos 最近、且在 maxDist 格內的點位。回傳被移除的點，沒有則 null。 */
    @Nullable
    public BlockPos removeNearestPoint(BRMap map, BlockPos pos, double maxDist) {
        BlockPos best = null;
        double bestSq = maxDist * maxDist;
        for (BlockPos p : map.lootPoints) {
            double d = p.distSqr(pos);
            if (d <= bestSq) { bestSq = d; best = p; }
        }
        if (best != null) { map.lootPoints.remove(best); map.hotExtra.remove(best); setDirty(); com.provinggrounds.admin.SpawnPointView.changed(); }
        return best;
    }

    public int clearPoints(BRMap map) {
        int n = map.lootPoints.size();
        map.lootPoints.clear();
        forgetHot(map);
        setDirty();
        if (n > 0) { setDirty(); com.provinggrounds.admin.SpawnPointView.changed(); }
        return n;
    }

    /** 丟掉熱點加密紀錄，回到即時計算熱點的舊規則。 */
    private static void forgetHot(BRMap map) {
        map.hotDoubled = false;
        map.hotExtra.clear();
        map.hotSpares.clear();
        map.hotSaved = List.of();
    }

    /** 刪除符合條件的物資點（供局部區域重製先清除舊區域點位用）。 */
    public int removePointsIn(BRMap map, java.util.function.Predicate<BlockPos> filter) {
        int before = map.lootPoints.size();
        if (map.hotSpares.removeIf(s -> filter.test(s.pos()))) setDirty();
        map.hotExtra.removeIf(filter);
        if (map.lootPoints.removeIf(filter)) {
            setDirty();
            com.provinggrounds.admin.SpawnPointView.changed();
        }
        return before - map.lootPoints.size();
    }

    /** 生成器登記一棟建築的備用點。 */
    public void addSpares(BRMap map, List<HotLoot.Spare> spares) {
        if (map.hotSpares.addAll(spares)) setDirty();
    }

    /** 寫入熱點加密結果：先拿掉上一次加密的點，再換成這次的。zones 由 {@link BRMap#basePoints} 算出。 */
    public void setHotLoot(BRMap map, List<HotZones.Zone> zones, List<BlockPos> extra) {
        map.lootPoints.removeAll(map.hotExtra);
        map.hotExtra.clear();
        for (BlockPos p : extra) if (map.lootPoints.add(p.immutable())) map.hotExtra.add(p.immutable());
        map.hotSaved = List.copyOf(zones);
        map.hotDoubled = true;
        setDirty();
        com.provinggrounds.admin.SpawnPointView.changed();
    }

    public void setCastleSeed(BRMap map, long seed) {
        map.castleSeed = seed;
        setDirty();
    }

    public void setWaiting(BRMap map, @Nullable BlockPos pos) {
        map.waitingPos = pos;
        setDirty();
    }

    public void setLabels(BRMap map, List<RegionLabel> labels) {
        map.labels.clear();
        map.labels.addAll(labels);
        setDirty();
    }

    public void setLabel(BRMap map, String name, double x, double z) {
        String clean = name.trim();
        if (clean.isEmpty()) return;
        map.labels.removeIf(l -> l.name().equalsIgnoreCase(clean)
            || Math.hypot(l.x() - x, l.z() - z) < 12.0);
        map.labels.add(new RegionLabel(clean, x, z));
        setDirty();
    }

    public boolean removeLabel(BRMap map, String name) {
        boolean removed = map.labels.removeIf(l -> l.name().equalsIgnoreCase(name.trim()));
        if (removed) setDirty();
        return removed;
    }

    // ── NBT ─────────────────────────────────────────────────────────────────

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (BRMap m : maps.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", m.id);
            t.putString("name", m.name);
            t.putDouble("cx", m.centerX);
            t.putDouble("cz", m.centerZ);
            t.putDouble("radius", m.radius);
            long[] pts = new long[m.lootPoints.size()];
            int i = 0;
            for (BlockPos p : m.lootPoints) pts[i++] = p.asLong();
            t.put("points", new LongArrayTag(pts));
            ListTag lbls = new ListTag();
            for (RegionLabel lb : m.labels) {
                CompoundTag lt = new CompoundTag();
                lt.putString("n", lb.name());
                lt.putDouble("x", lb.x());
                lt.putDouble("z", lb.z());
                lbls.add(lt);
            }
            t.put("labels", lbls);
            if (m.castleSeed != 0) t.putLong("castle_seed", m.castleSeed);
            if (m.hotDoubled) {
                CompoundTag h = new CompoundTag();
                h.putLongArray("extra", m.hotExtra.stream().mapToLong(BlockPos::asLong).toArray());
                h.putLongArray("spare", m.hotSpares.stream().mapToLong(s -> s.pos().asLong()).toArray());
                h.putIntArray("rank", m.hotSpares.stream().mapToInt(HotLoot.Spare::rank).toArray());
                ListTag zs = new ListTag();
                for (HotZones.Zone z : m.hotSaved) {
                    CompoundTag zt = new CompoundTag();
                    zt.putDouble("x", z.x());
                    zt.putDouble("z", z.z());
                    zt.putDouble("r", z.r());
                    zs.add(zt);
                }
                h.put("zones", zs);
                t.put("hot_v34", h);
            }
            if (m.waitingPos != null) t.putLong("waiting", m.waitingPos.asLong());
            list.add(t);
        }
        tag.put("maps", list);
        tag.putBoolean(SLOTS_FLAG, slotsSeeded);
        return tag;
    }

    static MapRegistry load(CompoundTag tag) {
        MapRegistry r = new MapRegistry();
        r.slotsSeeded = tag.getBoolean(SLOTS_FLAG);
        ListTag list = tag.getList("maps", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BRMap m = new BRMap(t.getInt("id"), t.getString("name"),
                t.getDouble("cx"), t.getDouble("cz"), t.getDouble("radius"));
            for (long l : t.getLongArray("points")) m.lootPoints.add(BlockPos.of(l));
            ListTag lbls = t.getList("labels", Tag.TAG_COMPOUND);
            for (int j = 0; j < lbls.size(); j++) {
                CompoundTag lt = lbls.getCompound(j);
                m.labels.add(new RegionLabel(lt.getString("n"), lt.getDouble("x"), lt.getDouble("z")));
            }
            m.castleSeed = t.getLong("castle_seed");
            if (t.contains("hot_v34", Tag.TAG_COMPOUND)) { // 舊存檔沒有這段：維持舊規則
                CompoundTag h = t.getCompound("hot_v34");
                m.hotDoubled = true;
                for (long l : h.getLongArray("extra")) if (m.lootPoints.contains(BlockPos.of(l))) m.hotExtra.add(BlockPos.of(l));
                long[] sp = h.getLongArray("spare");
                int[] rank = h.getIntArray("rank");
                for (int j = 0; j < Math.min(sp.length, rank.length); j++) m.hotSpares.add(new HotLoot.Spare(BlockPos.of(sp[j]), rank[j]));
                List<HotZones.Zone> zones = new ArrayList<>();
                for (Tag z : h.getList("zones", Tag.TAG_COMPOUND)) {
                    CompoundTag zt = (CompoundTag) z;
                    zones.add(new HotZones.Zone(zt.getDouble("x"), zt.getDouble("z"), zt.getDouble("r")));
                }
                m.hotSaved = List.copyOf(zones);
            }
            if (t.contains("waiting")) m.waitingPos = BlockPos.of(t.getLong("waiting"));
            r.maps.put(m.id, m);
        }
        r.retireUnauthorized();
        r.ensureNewThemeSlots();
        return r;
    }
}
