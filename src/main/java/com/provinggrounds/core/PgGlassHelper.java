package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.PgTacticalGlassBlock;
import com.provinggrounds.block.PgTacticalGlassPaneBlock;
import com.provinggrounds.block.TacticalGlassVariant;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;

/**
 * 檔案: PgGlassHelper.java
 * 目的: 計畫書 AZ 全域規則 3 —— 原生可擊碎戰術玻璃統一判斷與名稱映射介面（為未來跨版本升級做準備）：
 *   1. isBreakableTacticalGlass(BlockState)：統一判斷方塊是否為原生 PgTacticalGlassBlock 或 #provinggrounds:breakable_glass。
 *   2. mapBlockIdToVariant(ResourceLocation)：純字串比對將 connectedglass:* 與原版玻璃對應至 TacticalGlassVariant，
 *      零外部模組類別依賴。
 */
public final class PgGlassHelper {

    /** 延遲初始化方塊標籤，避免純字串映射單元測試觸發 Minecraft 註冊表啟動檢查。 */
    private static final class TagHolder {
        static final TagKey<Block> BREAKABLE_GLASS =
            BlockTags.create(new ResourceLocation(ProvingGroundsMod.MOD_ID, "breakable_glass"));
    }

    public static TagKey<Block> breakableGlassTag() {
        return TagHolder.BREAKABLE_GLASS;
    }

    /** 必須將含前綴的複合色系（light_gray / light_blue）排在單詞色系（gray / blue）之前，避免子字串誤判。 */
    private static final List<TacticalGlassVariant> COLOR_MATCH_ORDER = List.of(
        TacticalGlassVariant.LIGHT_GRAY,
        TacticalGlassVariant.LIGHT_BLUE,
        TacticalGlassVariant.WHITE,
        TacticalGlassVariant.GRAY,
        TacticalGlassVariant.BLACK,
        TacticalGlassVariant.BLUE,
        TacticalGlassVariant.CYAN,
        TacticalGlassVariant.RED,
        TacticalGlassVariant.ORANGE,
        TacticalGlassVariant.YELLOW,
        TacticalGlassVariant.LIME,
        TacticalGlassVariant.GREEN,
        TacticalGlassVariant.PURPLE,
        TacticalGlassVariant.MAGENTA,
        TacticalGlassVariant.PINK,
        TacticalGlassVariant.BROWN
    );

    private PgGlassHelper() {}

    /** 計畫書 30 的穿透戰術玻璃（子彈穿過、打不壞）；不算「可擊碎」的任何一類。 */
    public static boolean isPassGlass(BlockState state) {
        return state.getBlock() instanceof com.provinggrounds.block.PgPassGlassBlock || state.getBlock() instanceof com.provinggrounds.block.PgPassGlassPaneBlock;
    }

    /** 是不是強化戰術玻璃（整格或玻璃片）：子彈打不穿、累積傷害才破。 */
    public static boolean isReinforcedGlass(BlockState state) {
        return state.getBlock() instanceof com.provinggrounds.block.PgReinforcedGlassBlock || state.getBlock() instanceof com.provinggrounds.block.PgReinforcedGlassPaneBlock;
    }

    /** 是不是本模組的戰術玻璃（整格或玻璃片）。 */
    public static boolean isTacticalGlass(BlockState state) {
        if (isPassGlass(state)) return false;
        return state.getBlock() instanceof PgTacticalGlassBlock || state.getBlock() instanceof PgTacticalGlassPaneBlock;
    }

    /** 統一判斷方塊是否屬於可擊碎戰術玻璃（整格或玻璃片）。 */
    public static boolean isBreakableTacticalGlass(@Nullable BlockState state) {
        if (state == null || state.isAir()) return false;
        return isTacticalGlass(state) || state.is(breakableGlassTag());
    }

    /**
     * 計算視線起點到目標方塊 [bx, bx+1] x [by, by+1] x [bz, bz+1] 表面的最短歐氏距離平方是否 <= maxReach^2。
     * 與近戰 2.25 格規格一致，避免使用方塊中心點造成對角線誤差。
     */
    public static boolean isWithinBlockReach(double eyeX, double eyeY, double eyeZ,
                                             int bx, int by, int bz, double maxReach) {
        if (maxReach < 0) return false;
        double cx = Math.max(bx, Math.min(eyeX, bx + 1.0));
        double cy = Math.max(by, Math.min(eyeY, by + 1.0));
        double cz = Math.max(bz, Math.min(eyeZ, bz + 1.0));
        double dx = eyeX - cx;
        double dy = eyeY - cy;
        double dz = eyeZ - cz;
        return dx * dx + dy * dy + dz * dz <= maxReach * maxReach;
    }

    /** 判斷方塊是否可被 /pg migrate_glass 轉換為原生戰術玻璃。 */
    public static boolean isMigratableExternalGlass(@Nullable BlockState state) {
        if (state == null || state.isAir() || isTacticalGlass(state)) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return mapBlockIdToVariant(id) != null || mapPaneBlockIdToVariant(id) != null;
    }

    /** 判斷是否為需要向管理員回報未轉換的殘留 connectedglass 方塊（對不到顏色或形狀的變體）。 */
    public static boolean isExternalConnectedGlass(@Nullable BlockState state) {
        if (state == null || state.isAir()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id != null && "connectedglass".equals(id.getNamespace());
    }

    /**
     * 將 connectedglass:* 與原版 minecraft:* 整格玻璃名稱映射為對應的 {@link TacticalGlassVariant}；
     * 若為玻璃片（*_pane）或非玻璃方塊則回傳 null。
     */
    @Nullable
    public static TacticalGlassVariant mapBlockIdToVariant(@Nullable ResourceLocation id) {
        if (id == null) return null;
        String ns = id.getNamespace();
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (path.endsWith("_pane")) return null;

        if ("connectedglass".equals(ns)) {
            if (!path.contains("glass")) return null;
            for (TacticalGlassVariant color : COLOR_MATCH_ORDER) {
                if (hasColorToken(path, color.colorKey)) {
                    return color;
                }
            }
            if (path.contains("tinted")) {
                return TacticalGlassVariant.TINTED;
            }
            return TacticalGlassVariant.CLEAR;
        }

        if ("minecraft".equals(ns)) {
            if ("glass".equals(path)) return TacticalGlassVariant.CLEAR;
            if ("tinted_glass".equals(path)) return TacticalGlassVariant.TINTED;
            if (path.endsWith("_stained_glass")) {
                String prefix = path.substring(0, path.length() - "_stained_glass".length());
                for (TacticalGlassVariant color : COLOR_MATCH_ORDER) {
                    if (color.colorKey.equals(prefix)) return color;
                }
            }
        }
        return null;
    }

    /** 將 connectedglass:*_pane 與原版玻璃片名稱映射為對應變體；不是玻璃片則回傳 null。 */
    @Nullable
    public static TacticalGlassVariant mapPaneBlockIdToVariant(@Nullable ResourceLocation id) {
        if (id == null) return null;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (!path.endsWith("_pane")) return null;
        return mapBlockIdToVariant(new ResourceLocation(id.getNamespace(), path.substring(0, path.length() - "_pane".length())));
    }

    private static boolean hasColorToken(String path, String colorKey) {
        return path.equals(colorKey)
            || path.endsWith("_" + colorKey)
            || path.startsWith(colorKey + "_")
            || path.contains("_" + colorKey + "_");
    }
}
