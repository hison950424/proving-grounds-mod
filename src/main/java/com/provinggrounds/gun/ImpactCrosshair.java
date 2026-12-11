package com.provinggrounds.gun;

/**
 * 檔案: ImpactCrosshair.java
 * 目的: 腰射「實際著彈點準心」（2026-12）：每幀沿伺服器同一條槍管彈道線（MuzzleLine，穿過第一人稱 3D 槍口）找第一個方塊或目標，
 *   用目前世界相機（位置、朝向、世界 FOV、畫面比例）投影到畫面座標。
 *   沒被擋（槍管線命中的東西不比視線命中點近）＝準心平滑回到中心（腰射槍管本來就跟視線差 1° 左右，不算受阻）；
 *   槍口被牆、轉角掩體擋住或正在貼牆舉槍＝主準心移到牆上的實際著彈點並標示「槍口受阻」，中心留一個半透明定位點。
 *   伺服器開火與客戶端準心共用 barrelDiverts：沒有分流時子彈走視角中心（與開鏡同一條核心彈道）。
 *   純數學、無客戶端依賴，可單元測試。
 */
public final class ImpactCrosshair {

    /** 槍管命中點比視線命中點近這麼多（公尺，或視線距離的 OBSTRUCT_NEARER_FRAC，取大者）以上＝槍口前面有東西擋著。 */
    public static final double OBSTRUCT_NEARER_M = 0.75;
    public static final double OBSTRUCT_NEARER_FRAC = 0.10;
    /** 貼牆舉槍超過這個比例一律算受阻。 */
    public static final float OBSTRUCT_RAISE = 0.12f;
    /** 準心平滑跟隨速率（1/秒）與「回到中心就直接貼齊」的距離（px）。 */
    public static final float FOLLOW_RATE = 28.0f;
    public static final float SNAP_PX = 1.5f;

    /** 槍管偏離視線超過此角度（度）＝刻意偏開（貼牆舉槍超過 OBSTRUCT_RAISE、衝刺收槍），彈道跟著槍管。 */
    public static final double BARREL_DEFLECT_DEG = 6.0;
    /** 掩體擋槍口只算這個距離（公尺）以內；更遠的地面、牆緣不讓彈道離開準心。 */
    public static final double OBSTRUCT_MAX_M = 8.0;
    /** 找第一個方塊的射線長度（公尺）。 */
    public static final double TRACE_RANGE = 256.0;

    private ImpactCrosshair() {}

    /** 腰射這一發是否要改走槍管線（否則走視角中心）。伺服器與客戶端共用。 */
    public static boolean barrelDiverts(double deflectDeg, double barrelHitDist, double viewHitDist,
                                        boolean barrelHitSomething) {
        if (deflectDeg > BARREL_DEFLECT_DEG) return true;
        return barrelHitDist <= OBSTRUCT_MAX_M && obstructed(barrelHitDist, viewHitDist, barrelHitSomething, 0f);
    }

    /** 兩個單位向量的夾角（度）。 */
    public static double angleDeg(net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, a.normalize().dot(b.normalize())))));
    }

    /** 散布半角（度）在畫面上的半徑（GUI px），依目前世界垂直 FOV 投影。 */
    public static float spreadRadiusPx(double spreadDeg, float worldFovDeg, int guiH) {
        double tanHalf = Math.tan(Math.toRadians(Math.max(1.0f, Math.min(179.0f, worldFovDeg)) * 0.5));
        double r = Math.tan(Math.toRadians(Math.max(0.0, Math.min(45.0, spreadDeg)))) / tanHalf * guiH * 0.5;
        return (float) r;
    }

    /**
     * 世界點 → GUI 畫面座標。
     * @return {x, y, 是否在相機前方(1/0)}
     */
    public static float[] project(double[] eye, double[] forward, double[] up, double[] right,
                                  double[] point, float worldFovDeg, int guiW, int guiH) {
        double dx = point[0] - eye[0], dy = point[1] - eye[1], dz = point[2] - eye[2];
        double cx = dx * right[0] + dy * right[1] + dz * right[2];
        double cy = dx * up[0] + dy * up[1] + dz * up[2];
        double depth = dx * forward[0] + dy * forward[1] + dz * forward[2];
        if (depth <= 1.0e-4) return new float[]{guiW * 0.5f, guiH * 0.5f, 0f};
        double tanHalf = Math.tan(Math.toRadians(Math.max(1.0f, Math.min(179.0f, worldFovDeg)) * 0.5));
        double aspect = guiW / (double) Math.max(1, guiH);
        double ndcX = cx / depth / (tanHalf * aspect);
        double ndcY = cy / depth / tanHalf;
        return new float[]{(float) (guiW * 0.5 * (1.0 + ndcX)), (float) (guiH * 0.5 * (1.0 - ndcY)), 1f};
    }

    /**
     * 槍口是否受阻：正在貼牆舉槍，或槍管線先撞到比視線命中點近很多的東西（牆、轉角掩體、掩體邊緣、地面）。
     * 視線打到天空（viewHitDist＝無限大）而槍管撞到東西也算。
     */
    public static boolean obstructed(double barrelHitDist, double viewHitDist, boolean barrelHitSomething, float wallRaise) {
        if (wallRaise > OBSTRUCT_RAISE) return true;
        if (!barrelHitSomething) return false;
        if (Double.isInfinite(viewHitDist)) return true;
        return barrelHitDist + Math.max(OBSTRUCT_NEARER_M, viewHitDist * OBSTRUCT_NEARER_FRAC) < viewHitDist;
    }

    /** 準心位置平滑跟隨；目標就是中心時貼近到 SNAP_PX 內直接貼齊（完全重合中心線）。 */
    public static float[] follow(float[] shown, float targetX, float targetY, float centerX, float centerY, float dtSec) {
        float k = 1.0f - (float) Math.exp(-FOLLOW_RATE * Math.max(0.0f, Math.min(0.1f, dtSec)));
        float x = shown[0] + (targetX - shown[0]) * k;
        float y = shown[1] + (targetY - shown[1]) * k;
        boolean targetIsCenter = Math.abs(targetX - centerX) < 1.0e-3f && Math.abs(targetY - centerY) < 1.0e-3f;
        if (targetIsCenter && Math.hypot(x - centerX, y - centerY) < SNAP_PX) {
            x = centerX;
            y = centerY;
        }
        return new float[]{x, y};
    }
}
