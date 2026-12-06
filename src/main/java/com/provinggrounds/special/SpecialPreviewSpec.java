package com.provinggrounds.special;

import javax.annotation.Nullable;

/**
 * 檔案: SpecialPreviewSpec.java
 * 目的: 計畫書 AX-03（雙端共用純規格，零客戶端依賴，方便單元測試）：
 *   1. 定義所有「準心指定／部署預瞄類特殊道具」的射程、半徑、尺寸與 3D 預覽幾何形態；
 *   2. 規定單向欄位安全鎖規則：一般狀態只能用 0..8 快捷鍵／滾輪切換一般武器，禁止誤入特殊欄位；
 *      僅按特殊道具鍵（Q）可進入特殊欄位預瞄，預瞄中可用滾輪或 1～9 自由切回取消（0 延遲反打）。
 */
public final class SpecialPreviewSpec {

    /** 施放目標處 3D 預覽特效形狀。 */
    public enum PreviewShape {
        /** 圓形／圓柱影響範圍（雷神錘、阿拉花瓜、毒氣／冷凍／風暴／定身／磁人／龍息／臭臭／緩速／聲波／黑洞／靜電／煙幕／炸彈包等）。 */
        ZONE_RING,
        /** 生成牆體長方體（快乾水泥 4×2、臨時雪牆、火牆 15×4 延伸走廊、穿牆術 2×2）。 */
        WALL_BOX,
        /** 垂直升空風柱（升空風場 17 格高）。 */
        COLUMN_PRISM,
        /** 跳板／地雷／假箱／假聲部署方盒。 */
        DEPLOY_BOX,
        /** 直線射線光束（傳送珠 35 格、鉤索 15 格、火焰鑽頭 7 格、絆線 10 格）。 */
        BEAM_RAY
    }

    /** 單一特殊道具的 3D 預覽參數規格。 */
    public record Profile(PreviewShape shape, double maxRange, double radius,
                          double width, double height, boolean ballisticArc) {}

    private SpecialPreviewSpec() {}

    /**
     * [AX-03] / [AY-09] 判斷特殊道具按 Q 鍵時是否進入「專屬特殊道具欄位手持」狀態（再由滑鼠右鍵施放、再按 Q 收起）：
     *   - 已飛行中的傳送珠、已舉起的擊退盾衝撞、遙控無人機引爆：按 Q 直接執行跟進動作；
     *   - 其餘所有持有的特殊道具：按 Q 一律切換至特殊欄位手持（有 3D 預瞄規格者同步顯示 3D 範圍預覽）。
     */
    public static boolean canHoldWithUseKey(@Nullable SpecialType type, boolean pearlFlying,
                                              boolean shieldActive, boolean droneActive) {
        if (type == null || shieldActive || droneActive) return false;
        if (type == SpecialType.WARP_PEARL && pearlFlying) return false;
        return true;
    }

    /** [AY-09] 是否屬於支援「長按右鍵拔銷預備、鬆開右鍵丟出」的投擲型特殊道具。 */
    public static boolean isThrowableSpecial(@Nullable SpecialType type, int usesLeft, boolean pearlFlying) {
        if (type == null || pearlFlying) return false;
        if (type == SpecialType.BOMB_PACK) return usesLeft % 2 == 0;
        if (type == SpecialType.WARP_PEARL || type == SpecialType.FIRE_DRILL
            || type == SpecialType.BLACK_HOLE || type == SpecialType.MAGNET_GRENADE) {
            return true;
        }
        Profile p = profileOf(type);
        return p != null && p.ballisticArc();
    }

    /**
     * 判斷此特殊道具是否具備準心 3D 範圍預覽模型（非即時自身增益／掃描類）：
     *   - 已飛行中的傳送珠、已黏貼待引爆的炸彈包、已舉起的擊退盾衝撞、遙控無人機引爆：不顯示 3D 預瞄框；
     *   - 純自身增益／掃描／無指定點類：不顯示 3D 預瞄框；
     *   - 其餘準心指定／部署／牆體／投擲類：手持時同步渲染 3D 範圍預覽框。
     */
    public static boolean requiresAimPreview(@Nullable SpecialType type, int usesLeft,
                                             boolean pearlFlying, boolean shieldActive, boolean droneActive) {
        if (type == null || shieldActive || droneActive) return false;
        if (type == SpecialType.WARP_PEARL && pearlFlying) return false;
        if (type == SpecialType.BOMB_PACK && (usesLeft % 2 == 1)) return false;
        return profileOf(type) != null;
    }

    /** 回傳需要準心預覽道具的 3D 範圍規格；null 代表非預瞄類（單鍵即刻施放）。 */
    @Nullable
    public static Profile profileOf(@Nullable SpecialType type) {
        if (type == null) return null;
        return switch (type) {
            case CHICKEN_STRIKE -> new Profile(PreviewShape.ZONE_RING, 25.0, 4.0, 0.0, 2.5, false);
            case THOR_HAMMER, THOR_HAMMER_PLUS -> new Profile(PreviewShape.ZONE_RING, 60.0, 10.0, 0.0, 3.0, false);
            case RESKYDIVE_TARGET -> new Profile(PreviewShape.ZONE_RING, 60.0, 5.0, 0.0, 3.0, false);
            case WARP_PEARL -> new Profile(PreviewShape.BEAM_RAY, 35.0, 1.0, 0.08, 3.0, false);
            case GRAPPLE_HOOK -> new Profile(PreviewShape.BEAM_RAY, 15.0, 0.45, 0.08, 0.45, false);
            case FIRE_DRILL -> new Profile(PreviewShape.BEAM_RAY, 28.0, 3.0, 0.08, 2.0, false);
            case QUICK_CEMENT -> new Profile(PreviewShape.WALL_BOX, 22.0, 0.0, 4.0, 2.0, true);
            case SNOW_WALL -> new Profile(PreviewShape.WALL_BOX, 22.0, 0.0, 1.0, 4.0, true);
            case FIRE_WALL -> new Profile(PreviewShape.WALL_BOX, 15.0, 0.0, 1.0, 4.0, false);
            case PHASE_TUNNEL -> new Profile(PreviewShape.WALL_BOX, 3.5, 12.0, 2.0, 2.0, false);
            case UPDRAFT -> new Profile(PreviewShape.COLUMN_PRISM, 22.0, 1.5, 0.0, 17.0, true);
            case SPRING_PAD -> new Profile(PreviewShape.DEPLOY_BOX, 22.0, 0.85, 1.5, 0.45, true);
            case BLACK_HOLE -> new Profile(PreviewShape.ZONE_RING, 28.0, 7.0, 0.0, 1.8, false);
            case FREEZE_BOMB, MAGNET_GRENADE, STINK_BOMB, SLOW_BALL, GAS_GRENADE ->
                new Profile(PreviewShape.ZONE_RING, 22.0, 5.0, 0.0, 1.6, true);
            case ROOT_ORB -> new Profile(PreviewShape.ZONE_RING, 22.0, 4.5, 0.0, 1.6, true);
            case DRAGON_BOMB -> new Profile(PreviewShape.ZONE_RING, 22.0, 3.5, 0.0, 1.6, true);
            case WIND_BOMB -> new Profile(PreviewShape.ZONE_RING, 22.0, 3.0, 0.0, 1.6, true);
            case SONIC_BOMB -> new Profile(PreviewShape.ZONE_RING, 22.0, 8.0, 0.0, 1.6, true);
            case STATIC_COIL -> new Profile(PreviewShape.ZONE_RING, 22.0, 6.0, 0.0, 1.8, true);
            case BOMB_PACK -> new Profile(PreviewShape.ZONE_RING, 18.0, 4.0, 0.0, 1.5, true);
            case SMOKE_BURST -> new Profile(PreviewShape.ZONE_RING, 8.0, 8.0, 0.0, 2.5, false);
            case BLIND_ORB -> new Profile(PreviewShape.WALL_BOX, 12.0, 0.0, 3.0, 3.0, false);
            case FLASH_TRIPWIRE, QUAKE_TRIPWIRE, ROOT_TRIPWIRE ->
                new Profile(PreviewShape.BEAM_RAY, 20.0, 10.0, 0.08, 0.5, true);
            case RECON_MINE, LAND_MINE, FIRE_MINE, SHOCK_MINE ->
                new Profile(PreviewShape.DEPLOY_BOX, 4.5, 2.5, 0.8, 0.5, false);
            case FAKE_CRATE_LOW, FAKE_CRATE_MID, FAKE_CRATE_HIGH, FAKE_SOUND ->
                new Profile(PreviewShape.DEPLOY_BOX, 3.0, 0.6, 1.0, 1.0, false);
            default -> null;
        };
    }

    public static int encodeSyncCode(@Nullable SpecialType type) {
        return type == null ? 0 : type.ordinal() + 1;
    }

    @Nullable
    public static SpecialType decodeSyncCode(int code) {
        if (code <= 0) return null;
        SpecialType[] all = SpecialType.values();
        return code <= all.length ? all[code - 1] : null;
    }

    /** 單向欄位安全鎖（規則 1／3）：滾輪與數字鍵僅能切換至 0..8 一般快捷欄位；特殊欄位僅能由「特殊道具使用鍵」進入。 */
    public static boolean isNormalHotbarSlot(int slot) {
        return slot >= 0 && slot < 9;
    }

    /** 預瞄中按下滾輪切回一般欄位時，依保存之原本快捷欄計算平滑鄰格索引（0..8）。 */
    public static int resolveScrollReturnSlot(int savedSlot, double scrollDelta) {
        int base = isNormalHotbarSlot(savedSlot) ? savedSlot : 0;
        if (Math.abs(scrollDelta) < 1.0e-4) return base;
        int step = scrollDelta > 0.0 ? -1 : 1;
        return (base + step + 9) % 9;
    }
}
