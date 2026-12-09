package com.provinggrounds.core;

/**
 * 檔案: ViewBobPolicy.java
 * 目的: 原版步伐晃動分成兩條各自決定：鏡頭（世界畫面）與手持模型。0＝不晃，1＝原版幅度。
 */
public final class ViewBobPolicy {

    private ViewBobPolicy() {}

    /** 鏡頭晃動：持槍走路／衝刺照常；開鏡時隨開鏡進度平滑收掉；「伺服器卡了」完全停住。 */
    public static float cameraScale(float adsProgress, boolean lagged) {
        if (lagged) return 0.0f;
        return 1.0f - Math.max(0.0f, Math.min(1.0f, adsProgress));
    }

    /** 手持模型晃動：本模組槍械一律不套原版（由武器動畫控制）。 */
    public static float handScale(boolean holdingGun, float adsProgress, boolean lagged) {
        return holdingGun ? 0.0f : cameraScale(adsProgress, lagged);
    }
}
