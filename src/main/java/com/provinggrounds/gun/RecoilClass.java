package com.provinggrounds.gun;

import java.util.Locale;

/**
 * 檔案: RecoilClass.java
 * 目的: 武器後座分級標籤（weapon JSON animation_profile.recoil_class）。只影響開鏡時第一人稱槍身模型的
 *   垂直上揚旋轉（Viewmodel Pitch Kick）與上抬位移保留比例；玩家視角後座（AdsRecoil）與彈道不受影響。
 *   - STANDARD：常規全自動步槍／衝鋒槍／手槍（M416、Glock 17）。開鏡只保留沿槍軸往玩家方向的 Z 軸抵肩後座，
 *     上揚、上抬與橫滾壓到 12%（≤ 15% 微震），鏡框與準心視野不被槍模遮擋。
 *   - HEAVY：單發／大口徑／高後座（栓動狙擊、連狙 DMR、重口徑）。開鏡保留 100% 槍口上跳回饋。
 * 未填時依類別：SR、DMR 為 HEAVY，其餘 STANDARD。
 */
public enum RecoilClass {
    STANDARD(0.12f),
    HEAVY(1.0f);

    /** 開鏡到位時槍身垂直上揚（含上抬位移與橫滾）保留比例。 */
    public final float adsViewmodelPitchKeep;

    RecoilClass(float adsViewmodelPitchKeep) {
        this.adsViewmodelPitchKeep = adsViewmodelPitchKeep;
    }

    public static RecoilClass defaultFor(WeaponCategory category) {
        return category == WeaponCategory.SR || category == WeaponCategory.DMR ? HEAVY : STANDARD;
    }

    /** JSON 字串（standard／heavy，大小寫不拘）；無法辨識回傳 fallback。 */
    public static RecoilClass parse(String raw, RecoilClass fallback) {
        if (raw == null) return fallback;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "standard", "normal", "auto" -> STANDARD;
            case "heavy", "high", "high_recoil", "single_shot", "large_caliber" -> HEAVY;
            default -> fallback;
        };
    }

    public String jsonName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
