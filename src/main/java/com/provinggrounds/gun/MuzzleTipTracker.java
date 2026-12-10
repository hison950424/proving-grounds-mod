package com.provinggrounds.gun;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 檔案: MuzzleTipTracker.java
 * 目的: 第一人稱「每幀實際畫出來的 3D 槍口尖端」位置（2026-12）。
 *   渲染端（ClientGunAnim 的 Bedrock 路徑）每幀在畫完骨架後，把 muzzle_point 骨骼的最終矩陣（已含腰射、開鏡、開火後座、
 *   換彈、收槍、腰射飄移、重量限速、空中慣性、步態晃動……所有疊加層）換算成「未套原版視角晃動的 HUD 相機空間」記下來；
 *   本人的曳光起點與世界空間的槍口特效都從這裡取，跟畫面上的槍口像素級對齊。
 *   邏輯射線（伺服器命中判定）仍從準心線出發，這裡只影響視覺。
 *   純數學、無客戶端依賴，可單元測試。
 */
public final class MuzzleTipTracker {

    /** 超過這麼久沒畫（收槍、切到第三人稱、打開選單）就作廢，改用舊的掛點推算。 */
    public static final long STALE_MS = 250L;

    private static volatile String weaponId = "";
    private static volatile Vector3f tipCam;
    private static volatile Vector3f dirCam;
    private static volatile long frameMs;

    private MuzzleTipTracker() {}

    /**
     * @param base      這一幀 RenderHandEvent 開始時 PoseStack 的矩陣（含原版晃動，要扣掉）
     * @param muzzleMat 骨架走到 muzzle_point 時的 PoseStack 矩陣（BedrockGeoRenderer.RenderResult.muzzleMatrix）
     */
    public static void record(String weapon, Matrix4f base, Matrix4f muzzleMat, long nowMs) {
        Matrix4f rel = new Matrix4f(base).invert().mul(muzzleMat);
        weaponId = weapon != null ? weapon : "";
        tipCam = rel.transformPosition(new Vector3f());
        dirCam = rel.transformDirection(new Vector3f(0.0f, 0.0f, -1.0f)).normalize();
        frameMs = nowMs;
    }

    public static void clear() {
        tipCam = null;
        dirCam = null;
        weaponId = "";
    }

    /** 最近一幀畫出的槍口尖端（HUD 相機空間，公尺）；沒有、太舊或不是這把槍回傳 null。 */
    public static Vector3f latestTip(String weapon, long nowMs) {
        Vector3f tip = tipCam;
        if (tip == null || nowMs - frameMs > STALE_MS) return null;
        if (weapon != null && !weapon.equals(weaponId)) return null;
        return new Vector3f(tip);
    }

    /** 最近一幀槍管朝向（HUD 相機空間單位向量）。 */
    public static Vector3f latestDir(String weapon, long nowMs) {
        Vector3f d = dirCam;
        if (d == null || latestTip(weapon, nowMs) == null) return null;
        return new Vector3f(d);
    }

    /**
     * HUD 相機空間點 → 世界座標，讓它在世界相機（不同 FOV）下投影到同一個畫面位置：
     * 同深度、橫縱等比放大 tan(世界半視角)/tan(手持物半視角)。
     *
     * @param eye     世界相機位置
     * @param forward 世界相機前方（單位向量）
     * @param up      世界相機上方（單位向量，與 forward 垂直）
     * @param right   世界相機右方（單位向量）
     * @return {x, y, z}
     */
    public static double[] hudToWorld(double[] eye, double[] forward, double[] up, double[] right,
                                      Vector3f hudCam, float hudToWorldScale) {
        double sx = hudCam.x * hudToWorldScale, sy = hudCam.y * hudToWorldScale, depth = -hudCam.z;
        return new double[]{
            eye[0] + right[0] * sx + up[0] * sy + forward[0] * depth,
            eye[1] + right[1] * sx + up[1] * sy + forward[1] * depth,
            eye[2] + right[2] * sx + up[2] * sy + forward[2] * depth,
        };
    }
}
