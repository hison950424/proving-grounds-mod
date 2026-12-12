package com.provinggrounds.gun;

import java.util.Locale;

/**
 * 檔案: RecoilClass.java
 * 目的: 口徑／重型後座視覺等級（weapon JSON animation_profile.recoil_class）。只管第一人稱畫面；
 *   玩家視角後座（AdsRecoil）的數值在各武器 JSON 的 recoil_pitch／spray，彈道不受影響。
 *   - STANDARD（"standard"）：標準口徑步槍／衝鋒槍／手槍（M416 5.56、Glock 17 9mm）。腰射與開鏡的槍口上跳、
 *     左右擺、橫滾與前頓下點只剩 60%（護眼緊實），前後軸向抵肩與槍機復進前頓完整保留；
 *     開鏡時上揚再壓到 12%，鏡框與準心視野不被槍模遮擋。
 *   - HEAVY（"high_caliber"／"heavy"）：大口徑／高後座（7.62 戰鬥步槍、狙擊、DMR、霰彈）。
 *     上跳與晃動 100%，開鏡也保留 100% 槍口上跳回饋。
 * 未填時依類別：SR、DMR、SG 為 HEAVY，其餘 STANDARD；7.62 戰鬥步槍（類別 AR）要在 JSON 明寫 high_caliber。
 */
public enum RecoilClass {
    STANDARD(0.12f, 0.60f),
    HEAVY(1.0f, 1.0f);

    /** 開鏡到位時槍身垂直上揚（含上抬位移與橫滾）保留比例。 */
    public final float adsViewmodelPitchKeep;

    /** 第一人稱槍口上跳／左右擺／橫滾／前頓下點的幅度倍率（腰射與開鏡相同；前後軸向位移不乘）。 */
    public final float visualShakeScale;

    RecoilClass(float adsViewmodelPitchKeep, float visualShakeScale) {
        this.adsViewmodelPitchKeep = adsViewmodelPitchKeep;
        this.visualShakeScale = visualShakeScale;
    }

    public static RecoilClass defaultFor(WeaponCategory category) {
        return category == WeaponCategory.SR || category == WeaponCategory.DMR || category == WeaponCategory.SG
            ? HEAVY : STANDARD;
    }

    /** JSON 字串（standard／high_caliber／heavy，大小寫不拘）；無法辨識回傳 fallback。 */
    public static RecoilClass parse(String raw, RecoilClass fallback) {
        if (raw == null) return fallback;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "standard", "normal", "auto" -> STANDARD;
            case "heavy", "high_caliber", "high", "high_recoil", "single_shot", "large_caliber" -> HEAVY;
            default -> fallback;
        };
    }

    public String jsonName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
