package com.provinggrounds.ui;

/**
 * 檔案: HudAnchors.java
 * 目的: HUD 元件相對螢幕四邊的動態錨點（純數學，GUI 縮放後的座標；不碰 net.minecraft.client，方便單元測試）。
 *   解析度改為原生螢幕比例後（16:9、16:10、21:9、直式串流等），右下角武器／彈藥面板與換彈進度條（畫在面板內）
 *   一律貼右下角、邊距依畫面短邊縮放，並避開置中的原版快捷欄，不跑位、不重疊。
 */
public final class HudAnchors {

    /** 原版快捷欄寬度的一半（182／2）與快捷欄＋經驗條＋狀態列佔用的底部高度。 */
    public static final int HOTBAR_HALF_W = 91;
    public static final int HOTBAR_ZONE_H = 40;
    /** 面板與快捷欄右緣至少隔開的距離。 */
    public static final int HOTBAR_GAP = 4;
    /** 邊距＝畫面短邊 × 此比例（下限 {@link #MIN_MARGIN}）。 */
    public static final float MARGIN_FRAC = 0.02f;
    public static final int MIN_MARGIN = 6;

    private HudAnchors() {}

    public static int margin(int sw, int sh) {
        return Math.max(MIN_MARGIN, Math.round(Math.min(sw, sh) * MARGIN_FRAC));
    }

    /**
     * 右下角武器面板左上角座標 {x, y}：貼右邊與下邊；若面板左緣會跟快捷欄重疊，就抬到快捷欄區塊上方。
     * 畫面比面板還窄時貼齊左邊距，不會跑出螢幕。
     */
    public static int[] weaponPanel(int sw, int sh, int boxW, int boxH) {
        int m = margin(sw, sh);
        int x = Math.max(m, sw - boxW - m);
        int y = sh - boxH - m;
        int hotbarRight = sw / 2 + HOTBAR_HALF_W + HOTBAR_GAP;
        if (x < hotbarRight) {
            y = sh - HOTBAR_ZONE_H - boxH - m;
        }
        return new int[]{x, Math.max(m, y)};
    }
}
