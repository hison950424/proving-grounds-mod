package com.provinggrounds.block;

/**
 * 檔案: TacticalGlassVariant.java
 * 目的: 計畫書 AZ-01 / v0.51.0 原生無縫連接戰術玻璃與玻璃片變體定義表（無色透明、深灰防眩光、以及 16 種完整標準染色；
 *       保持純粹常數枚舉不觸發方塊註冊表初始化，方便雙端與單元測試）。
 */
public enum TacticalGlassVariant {

    CLEAR("tactical_clear_glass", "clear", "無色透明戰術玻璃", "Tactical Clear Glass", 0xDCEEF8, 0xFFFFFF, false),
    TINTED("tactical_tinted_glass", "tinted", "深灰防眩光戰術玻璃", "Tactical Tinted Glass", 0x303640, 0x5A6475, true),

    WHITE("tactical_white_glass", "white", "白色戰術連接玻璃", "Tactical White Glass", 0xEEF2F6, 0xFFFFFF, false),
    LIGHT_GRAY("tactical_light_gray_glass", "light_gray", "淺灰色戰術連接玻璃", "Tactical Light Gray Glass", 0xA8B0BA, 0xD3DAE3, false),
    GRAY("tactical_gray_glass", "gray", "灰色戰術連接玻璃", "Tactical Gray Glass", 0x626A75, 0x8A94A3, false),
    BLACK("tactical_black_glass", "black", "黑色戰術連接玻璃", "Tactical Black Glass", 0x22262E, 0x454D5C, false),
    BLUE("tactical_blue_glass", "blue", "藍色戰術連接玻璃", "Tactical Blue Glass", 0x3D62CC, 0x769CFF, false),
    LIGHT_BLUE("tactical_light_blue_glass", "light_blue", "淺藍色戰術連接玻璃", "Tactical Light Blue Glass", 0x5AB2E8, 0xA6DCFF, false),
    CYAN("tactical_cyan_glass", "cyan", "青色戰術連接玻璃", "Tactical Cyan Glass", 0x2E9BA6, 0x7CE6F0, false),

    RED("tactical_red_glass", "red", "紅色戰術連接玻璃", "Tactical Red Glass", 0xC94646, 0xFF8A8A, false),
    ORANGE("tactical_orange_glass", "orange", "橙色戰術連接玻璃", "Tactical Orange Glass", 0xDF7F32, 0xFFB878, false),
    YELLOW("tactical_yellow_glass", "yellow", "黃色戰術連接玻璃", "Tactical Yellow Glass", 0xE0C644, 0xFFF099, false),
    LIME("tactical_lime_glass", "lime", "淺綠色戰術連接玻璃", "Tactical Lime Glass", 0x7ACB42, 0xB8F582, false),
    GREEN("tactical_green_glass", "green", "綠色戰術連接玻璃", "Tactical Green Glass", 0x4C8C46, 0x85C47E, false),
    PURPLE("tactical_purple_glass", "purple", "紫色戰術連接玻璃", "Tactical Purple Glass", 0x894EC4, 0xC392F5, false),
    MAGENTA("tactical_magenta_glass", "magenta", "洋紅色戰術連接玻璃", "Tactical Magenta Glass", 0xC655B8, 0xF59CE8, false),
    PINK("tactical_pink_glass", "pink", "粉紅色戰術連接玻璃", "Tactical Pink Glass", 0xE58DB2, 0xFFC4DD, false),
    BROWN("tactical_brown_glass", "brown", "棕色戰術連接玻璃", "Tactical Brown Glass", 0x82593C, 0xB38362, false);

    public final String id;
    public final String paneId;
    public final String colorKey;
    public final String zhTwName;
    public final String enUsName;
    public final String zhTwPaneName;
    public final String enUsPaneName;
    public final int borderRgb;
    public final int glintRgb;
    public final boolean tinted;

    TacticalGlassVariant(String id, String colorKey, String zhTwName, String enUsName,
                         int borderRgb, int glintRgb, boolean tinted) {
        this.id = id;
        this.paneId = id + "_pane";
        this.colorKey = colorKey;
        this.zhTwName = zhTwName;
        this.enUsName = enUsName;
        this.zhTwPaneName = zhTwName + "片";
        this.enUsPaneName = enUsName + " Pane";
        this.borderRgb = borderRgb;
        this.glintRgb = glintRgb;
        this.tinted = tinted;
    }
}
