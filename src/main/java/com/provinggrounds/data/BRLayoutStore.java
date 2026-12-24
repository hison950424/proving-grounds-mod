package com.provinggrounds.data;

import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCatalog;
import com.provinggrounds.admin.build.WildStructures.MicroKind;
import com.provinggrounds.admin.build.WildStructures.SmallKind;
import com.provinggrounds.data.BRMapLayout.CompoundBox;
import com.provinggrounds.data.BRMapLayout.CoverSpot;
import com.provinggrounds.data.BRMapLayout.DistrictBox;
import com.provinggrounds.data.BRMapLayout.MicroPoi;
import com.provinggrounds.data.BRMapLayout.PlacedBuilding;
import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapLayout.RoadSeg;
import com.provinggrounds.data.BRMapLayout.SmallBuilding;
import com.provinggrounds.data.BRMapPresets.Preset;
import com.provinggrounds.data.BRMapPresets.RegionBiome;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 檔案: BRLayoutStore.java
 * 目的: 記住每張程式生成地圖目前的實際佈局（種子與四層位置）。佈局每次重製都會換，
 *       局部重製要靠這份紀錄才知道舊建築在哪裡、哪些區域不能動。
 */
public final class BRLayoutStore extends SavedData {

    public static final String FILE = "provinggrounds_br_layouts";

    private final Map<Integer, CompoundTag> layouts = new TreeMap<>();

    public static BRLayoutStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(BRLayoutStore::load, BRLayoutStore::new, FILE);
    }

    /** 主題、中心與規則版本都相符才回傳，否則視為沒有紀錄。 */
    @Nullable
    public Plan find(int mapId, Preset preset, int centerX, int centerZ) {
        CompoundTag t = layouts.get(mapId);
        if (t == null || !preset.key().equals(t.getString("preset"))
            || t.getInt("cx") != centerX || t.getInt("cz") != centerZ) return null;
        return decode(t);
    }

    public void put(int mapId, Plan plan) {
        layouts.put(mapId, encode(plan));
        setDirty();
    }

    public void remove(int mapId) {
        if (layouts.remove(mapId) != null) setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        layouts.forEach((id, t) -> {
            CompoundTag e = t.copy();
            e.putInt("id", id);
            list.add(e);
        });
        tag.put("layouts", list);
        return tag;
    }

    static BRLayoutStore load(CompoundTag tag) {
        BRLayoutStore s = new BRLayoutStore();
        ListTag list = tag.getList("layouts", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) s.layouts.put(list.getCompound(i).getInt("id"), list.getCompound(i));
        return s;
    }

    // ── 佈局 ⇄ NBT ──────────────────────────────────────────────────────────

    private static CompoundTag entry(ListTag list, String name, int... numbers) {
        CompoundTag t = new CompoundTag();
        if (name != null) t.putString("n", name);
        t.putIntArray("v", numbers);
        list.add(t);
        return t;
    }

    static CompoundTag encode(Plan p) {
        CompoundTag t = new CompoundTag();
        t.putInt("version", BRMapLayout.LAYOUT_VERSION);
        t.putString("preset", p.preset.key());
        t.putLong("seed", p.preset.seed());
        t.putInt("cx", p.centerX);
        t.putInt("cz", p.centerZ);
        ListTag majors = new ListTag(), smalls = new ListTag(), districts = new ListTag(), compounds = new ListTag();
        ListTag roads = new ListTag(), altars = new ListTag(), micros = new ListTag(), covers = new ListTag();
        for (PlacedBuilding b : p.buildings) {
            CompoundTag e = entry(majors, b.bp().id(), b.biome().ordinal(), b.originX(), b.y(), b.originZ(),
                b.facing().get2DDataValue(), b.minX(), b.maxX(), b.minZ(), b.maxZ());
            e.putString("d", b.districtName());
        }
        for (SmallBuilding b : p.smallBuildings) {
            entry(smalls, b.kind().name(), b.biome().ordinal(), b.originX(), b.y(), b.originZ(),
                b.facing().get2DDataValue(), b.minX(), b.maxX(), b.minZ(), b.maxZ());
        }
        for (DistrictBox d : p.districts) {
            entry(districts, d.name(), d.biome().ordinal(), d.centerX(), d.centerZ(), d.y(), d.minX(), d.maxX(), d.minZ(), d.maxZ());
        }
        for (CompoundBox c : p.compounds) {
            entry(compounds, null, c.biome().ordinal(), c.centerX(), c.centerZ(), c.y(), c.minX(), c.maxX(), c.minZ(), c.maxZ());
        }
        for (RoadSeg r : p.roads) entry(roads, null, r.x0(), r.z0(), r.x1(), r.z1(), r.halfWidth(), r.countryPath() ? 1 : 0);
        for (BlockPos a : p.altars) entry(altars, null, a.getX(), a.getY(), a.getZ());
        for (MicroPoi m : p.microPois) entry(micros, m.kind().name(), m.biome().ordinal(), m.x(), m.y(), m.z(), m.facing().get2DDataValue());
        for (CoverSpot c : p.covers) entry(covers, null, c.x(), c.z(), c.biome().ordinal(), c.kind());
        t.put("majors", majors);
        t.put("smalls", smalls);
        t.put("districts", districts);
        t.put("compounds", compounds);
        t.put("roads", roads);
        t.put("altars", altars);
        t.put("micros", micros);
        t.put("covers", covers);
        return t;
    }

    @Nullable
    static Plan decode(CompoundTag t) {
        if (t.getInt("version") != BRMapLayout.LAYOUT_VERSION) return null;
        Preset base = BRMapPresets.byKeyOrSize(t.getString("preset"));
        if (base == null) return null;
        try {
            RegionBiome[] biomes = RegionBiome.values();
            List<PlacedBuilding> majors = new ArrayList<>();
            for (Tag x : t.getList("majors", Tag.TAG_COMPOUND)) {
                CompoundTag e = (CompoundTag) x;
                int[] v = e.getIntArray("v");
                BuildingBlueprint bp = BuildingCatalog.byId(e.getString("n"));
                if (bp == null) return null;
                majors.add(new PlacedBuilding(bp, e.getString("d"), biomes[v[0]], v[1], v[2], v[3],
                    Direction.from2DDataValue(v[4]), v[5], v[6], v[7], v[8]));
            }
            List<SmallBuilding> smalls = new ArrayList<>();
            for (Tag x : t.getList("smalls", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                smalls.add(new SmallBuilding(SmallKind.valueOf(((CompoundTag) x).getString("n")), biomes[v[0]], v[1], v[2], v[3],
                    Direction.from2DDataValue(v[4]), v[5], v[6], v[7], v[8]));
            }
            List<DistrictBox> districts = new ArrayList<>();
            for (Tag x : t.getList("districts", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                districts.add(new DistrictBox(((CompoundTag) x).getString("n"), biomes[v[0]], v[1], v[2], v[3], v[4], v[5], v[6], v[7]));
            }
            List<CompoundBox> compounds = new ArrayList<>();
            for (Tag x : t.getList("compounds", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                compounds.add(new CompoundBox(biomes[v[0]], v[1], v[2], v[3], v[4], v[5], v[6], v[7]));
            }
            List<RoadSeg> roads = new ArrayList<>();
            for (Tag x : t.getList("roads", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                roads.add(new RoadSeg(v[0], v[1], v[2], v[3], v[4], v[5] == 1));
            }
            List<BlockPos> altars = new ArrayList<>();
            for (Tag x : t.getList("altars", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                altars.add(new BlockPos(v[0], v[1], v[2]));
            }
            List<MicroPoi> micros = new ArrayList<>();
            for (Tag x : t.getList("micros", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                micros.add(new MicroPoi(MicroKind.valueOf(((CompoundTag) x).getString("n")), biomes[v[0]], v[1], v[2], v[3],
                    Direction.from2DDataValue(v[4])));
            }
            List<CoverSpot> covers = new ArrayList<>();
            for (Tag x : t.getList("covers", Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) x).getIntArray("v");
                covers.add(new CoverSpot(v[0], v[1], biomes[v[2]], v[3]));
            }
            return new Plan(base.withSeed(t.getLong("seed")), t.getInt("cx"), t.getInt("cz"), majors, smalls, districts,
                compounds, roads, altars, micros, covers);
        } catch (IllegalArgumentException | IndexOutOfBoundsException broken) {
            return null; // 種類改名或資料損壞：當作沒有紀錄
        }
    }
}
