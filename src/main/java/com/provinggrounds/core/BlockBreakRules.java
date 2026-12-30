package com.provinggrounds.core;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.modes.arena.ArenaMode;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 檔案: BlockBreakRules.java（方塊破壞設定表，第 41 批）
 * 目的: 「方塊類別 → 哪些模式子彈與近戰可以破壞」的統一表。子彈能破壞的，近戰也能（同一份累積耐久）。
 *   模式位元：大逃殺、團隊死鬥、佔點、槍王之王；迷你死鬥、訓練場、大廳一律不開放（模式位元 0）。
 *   類別預設值見 {@link Cat}，管理員可在伺服器設定 [block_break] categories 逐類改；單一方塊或標籤用 overrides 例外
 *   （「方塊 ID 或 #標籤=模式[:耐久]」，例 minecraft:stone=br:300、#minecraft:logs=none）。
 *   沒列在類別也沒寫在 overrides 的方塊（含其他模組）一律兩者都不可。電梯部件、空投箱等硬規則不看這張表。
 *   耐久數值在 BlockDurability.hardnessOf；打壞後的復原由方塊帳本（大逃殺）與各團隊模式的 onGlassBroken 佇列負責。
 */
public final class BlockBreakRules {

    public static final int BR = 1, TDM = 2, DOM = 4, GK = 8, ARENA = TDM | DOM | GK, ALL = BR | ARENA, NONE = 0;

    /** 類別與預設開放的模式。順序與名稱會存進設定檔，只能往後加。 */
    public enum Cat {
        REINFORCED_GLASS(ALL), IRON_BARS(BR), WOOD(BR), EARTH(BR), LEAVES(BR), SOFT(BR), LIGHT(BR), PLANT(BR), SNOW_ICE(BR);

        public final int defaultMask;
        Cat(int m) { defaultMask = m; }
        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    private BlockBreakRules() {}

    // ── 類別判定（純規則，不看設定）──

    /** 植物與火把：只算原版（其他模組的植物與火把預設不開放）。 */
    public static boolean isPlant(BlockState s) {
        Block b = s.getBlock();
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(b);
        if (!"minecraft".equals(id.getNamespace())) return false;
        return b instanceof BushBlock || b instanceof TorchBlock || b == Blocks.SUGAR_CANE || b == Blocks.VINE;
    }

    /** 雪塊、雪片與各種冰。 */
    public static float snowIceHp(BlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.SNOW) return 20f;
        if (b == Blocks.SNOW_BLOCK) return 60f;
        if (b == Blocks.FROSTED_ICE) return 40f;
        if (b == Blocks.ICE) return 100f;
        if (b == Blocks.PACKED_ICE) return 150f;
        if (b == Blocks.BLUE_ICE) return 200f;
        return 0f;
    }

    /** 這個方塊屬於哪個類別；沒有就是 null（預設兩者都不可）。 */
    public static Cat categoryOf(BlockState s) {
        if (PgGlassHelper.isReinforcedGlass(s)) return Cat.REINFORCED_GLASS;
        if (s.is(BlockTags.LEAVES)) return Cat.LEAVES;
        if (s.is(BlockTags.WOODEN_TRAPDOORS) || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.WOODEN_FENCES) || s.is(BlockTags.WOODEN_DOORS)
            || s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS)) return Cat.WOOD;
        Block b = s.getBlock();
        if (b instanceof IronBarsBlock && b.getClass() == IronBarsBlock.class) return Cat.IRON_BARS;
        if (BlockDurability.isEarth(s)) return Cat.EARTH;
        if (b == Blocks.SEA_LANTERN || b == Blocks.GLOWSTONE || b == Blocks.REDSTONE_LAMP || b == Blocks.SHROOMLIGHT
            || b == Blocks.OCHRE_FROGLIGHT || b == Blocks.VERDANT_FROGLIGHT || b == Blocks.PEARLESCENT_FROGLIGHT) return Cat.LIGHT;
        if (s.is(BlockTags.WOOL_CARPETS) || s.is(BlockTags.WOOL) || s.is(BlockTags.WART_BLOCKS) || b == Blocks.SPONGE || b == Blocks.WET_SPONGE
            || b == Blocks.HAY_BLOCK || b == Blocks.PUMPKIN || b == Blocks.CARVED_PUMPKIN || b == Blocks.JACK_O_LANTERN || b == Blocks.MELON
            || b == Blocks.BROWN_MUSHROOM_BLOCK || b == Blocks.RED_MUSHROOM_BLOCK || b == Blocks.MUSHROOM_STEM || b == Blocks.CACTUS) return Cat.SOFT;
        if (isPlant(s)) return Cat.PLANT;
        if (snowIceHp(s) > 0) return Cat.SNOW_ICE;
        return null;
    }

    // ── 設定字串（純函式，有單測）──

    /** 「br,tdm,dom,gk」「all」「none」「arena」→ 位元；認不得的字略過。 */
    public static int parseMask(String s) {
        int m = 0;
        for (String t : s.toLowerCase(Locale.ROOT).split("[,\\s]+")) {
            switch (t) {
                case "br" -> m |= BR;
                case "tdm" -> m |= TDM;
                case "dom" -> m |= DOM;
                case "gk" -> m |= GK;
                case "arena" -> m |= ARENA;
                case "all" -> m |= ALL;
                default -> { }
            }
        }
        return m;
    }

    public static String maskText(int m) {
        if (m == NONE) return "none";
        if (m == ALL) return "all";
        List<String> p = new ArrayList<>();
        if ((m & BR) != 0) p.add("br");
        if ((m & TDM) != 0) p.add("tdm");
        if ((m & DOM) != 0) p.add("dom");
        if ((m & GK) != 0) p.add("gk");
        return String.join(",", p);
    }

    /** 預設類別表的設定檔寫法。 */
    public static List<String> defaultCategoryLines() {
        List<String> l = new ArrayList<>();
        for (Cat c : Cat.values()) l.add(c.key() + "=" + maskText(c.defaultMask));
        return l;
    }

    /** 設定行 → 各類別的模式位元；沒寫的類別用預設值。 */
    public static Map<Cat, Integer> parseCategories(List<? extends String> lines) {
        Map<Cat, Integer> out = new EnumMap<>(Cat.class);
        for (Cat c : Cat.values()) out.put(c, c.defaultMask);
        if (lines == null) return out;
        for (String line : lines) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            for (Cat c : Cat.values()) if (c.key().equals(key)) out.put(c, parseMask(line.substring(eq + 1)));
        }
        return out;
    }

    /** 單一方塊（或標籤）的例外：hp ≤ 0 表示沿用原本耐久（沒有就 {@link #OVERRIDE_DEFAULT_HP}）。 */
    public record Override(boolean tag, ResourceLocation id, int mask, float hp) {}

    public static final float OVERRIDE_DEFAULT_HP = 100f;

    public static List<Override> parseOverrides(List<? extends String> lines) {
        List<Override> out = new ArrayList<>();
        if (lines == null) return out;
        for (String line : lines) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq).trim();
            String rest = line.substring(eq + 1).trim();
            float hp = -1f;
            int colon = rest.indexOf(':');
            if (colon >= 0) {
                try { hp = Float.parseFloat(rest.substring(colon + 1).trim()); } catch (NumberFormatException e) { continue; }
                rest = rest.substring(0, colon);
            }
            boolean tag = key.startsWith("#");
            ResourceLocation id = ResourceLocation.tryParse(tag ? key.substring(1) : key);
            if (id == null) continue;
            out.add(new Override(tag, id, parseMask(rest), hp));
        }
        return out;
    }

    // ── 讀設定（有快取；設定載入前用預設）──

    private static Object cachedCatSrc, cachedOvSrc;
    private static Map<Cat, Integer> catMasks = parseCategories(null);
    private static List<Override> overrides = List.of();

    private static void refresh() {
        List<? extends String> c, o;
        try {
            c = PGConfig.SERVER.blockBreakCategories.get();
            o = PGConfig.SERVER.blockBreakOverrides.get();
        } catch (IllegalStateException | NullPointerException e) {
            if (cachedCatSrc != null || cachedOvSrc != null) {
                cachedCatSrc = cachedOvSrc = null;
                catMasks = parseCategories(null);
                overrides = List.of();
            }
            return;
        }
        if (c != cachedCatSrc) { cachedCatSrc = c; catMasks = parseCategories(c); }
        if (o != cachedOvSrc) { cachedOvSrc = o; overrides = parseOverrides(o); }
    }

    /** 這個方塊命中的第一條例外；沒有就 null。 */
    public static Override overrideFor(BlockState s) {
        refresh();
        if (overrides.isEmpty()) return null;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(s.getBlock());
        for (Override ov : overrides) {
            if (ov.tag ? s.is(TagKey.create(Registries.BLOCK, ov.id)) : ov.id.equals(id)) return ov;
        }
        return null;
    }

    /** 這個方塊開放給哪些模式（例外優先、再看類別、沒有就 0）。 */
    public static int maskOf(BlockState s) {
        Override ov = overrideFor(s);
        if (ov != null) return ov.mask;
        Cat c = categoryOf(s);
        if (c == null) return NONE;
        return catMasks.getOrDefault(c, c.defaultMask);
    }

    /** 近戰打方塊的傷害倍率（相對打人的顯示傷害，預設 1/4）。 */
    public static float meleeRatio() {
        try { return (float) (double) PGConfig.SERVER.blockMeleeDamageRatio.get(); } catch (IllegalStateException | NullPointerException e) { return 0.25f; }
    }

    // ── 現在在哪個模式 ──

    /** 這個位置現在屬於哪個模式的可破壞範圍（0＝不開放：大廳、訓練場、迷你死鬥、比賽外、其他維度）。 */
    public static int currentModeBit(Level level, BlockPos pos) {
        if (level.isClientSide || level.dimension() != Level.OVERWORLD) return 0;
        if (BattleRoyaleMode.get().allowsBlockDamage(pos)) return BR;
        ArenaMode m = ArenaManager.current();
        if (m == null || m.isEnding() || !m.allowsGlassDamage(pos)) return 0;
        return switch (m.kind()) {
            case TDM -> TDM;
            case DOM -> DOM;
            case GK -> GK;
            default -> 0;
        };
    }

    /** 這一格現在能不能被子彈或近戰打壞。 */
    public static boolean allows(Level level, BlockPos pos, BlockState s) {
        int bit = currentModeBit(level, pos);
        return bit != 0 && (maskOf(s) & bit) != 0;
    }
}
