package com.provinggrounds.core;

/**
 * 檔案: SpatialFootstepMath.java
 * 目的: Phase 3 [P3-02][P3-03] 戰術腳步聲與落地聲的三段式非線性距離衰減、姿態參數、
 *       隔牆低通遮蔽、高頻材質柔化與自身／隊友／敵方降噪純數學引擎（可在 JUnit 直接測試）。
 */
public final class SpatialFootstepMath {

    public enum PoseKind {
        SPRINT(28.0, 0.95, 1.05),
        WALK(18.0, 0.78, 0.96),
        SLOW_WALK(9.0, 0.195, 0.90),
        PRONE_CRAWL(6.0, 0.38, 0.80),
        SNEAK(4.0, 0.28, 0.85),
        LAND_NORMAL(22.0, 0.88, 0.82),
        LAND_DIVE(32.0, 1.00, 0.75);

        public final double maxRange;
        public final double baseVolume;
        public final double basePitch;

        PoseKind(double maxRange, double baseVolume, double basePitch) {
            this.maxRange = maxRange;
            this.baseVolume = baseVolume;
            this.basePitch = basePitch;
        }
    }

    public enum Relation {
        SELF(0.50),
        TEAMMATE(0.45),
        ENEMY(1.00);

        public final double volumeMultiplier;

        Relation(double volumeMultiplier) {
            this.volumeMultiplier = volumeMultiplier;
        }
    }

    public record AudioOutput(float volume, float pitch) {
        public boolean audible() { return volume > 0.001f; }
    }

    public static final double FIRST_SPRINT_BOOST = 1.12;
    public static final double OCCLUDED_VOLUME = 0.65;
    public static final double OCCLUDED_PITCH = 0.88;
    public static final double SOFTENED_VOLUME = 0.78;
    public static final double SOFTENED_PITCH = 0.92;

    private SpatialFootstepMath() {}

    /**
     * 三段式非線性距離衰減曲線：
     * - 0% ～ 35%：近距清晰定位（極緩衰減 1.00 → 0.85）
     * - 35% ～ 75%：中距線性過渡（0.85 → 0.25）
     * - 75% ～ 100%：邊界平滑收尾（0.25 → 0.00）
     * - >= 100%：0.00（不可聽見）
     */
    public static double distanceAttenuation(double distance, double maxRange) {
        if (maxRange <= 0 || distance >= maxRange) return 0.0;
        if (distance <= 0) return 1.0;
        double ratio = distance / maxRange;
        if (ratio <= 0.35) {
            return 1.0 - 0.15 * (ratio / 0.35);
        }
        if (ratio <= 0.75) {
            return 0.85 - 0.60 * ((ratio - 0.35) / 0.40);
        }
        return Math.max(0.0, 0.25 * (1.0 - (ratio - 0.75) / 0.25));
    }

    /** 依姿態、聽者關係、距離、是否衝刺首步、隔牆遮蔽、高頻材質計算最終音量與音高。 */
    public static AudioOutput computeOutput(PoseKind pose, Relation relation, double distance,
                                            boolean firstSprintStep, boolean occluded, boolean highFreqMaterial) {
        if (pose == null || relation == null) return new AudioOutput(0f, 1f);
        double atten = distanceAttenuation(distance, pose.maxRange);
        if (atten <= 1e-5) return new AudioOutput(0f, (float) pose.basePitch);

        double vol = pose.baseVolume * atten;
        if (pose == PoseKind.SPRINT && firstSprintStep) {
            vol *= FIRST_SPRINT_BOOST;
        }
        double pitch = pose.basePitch;
        if (highFreqMaterial) {
            vol *= SOFTENED_VOLUME;
            pitch *= SOFTENED_PITCH;
        }
        if (occluded) {
            vol *= OCCLUDED_VOLUME;
            pitch *= OCCLUDED_PITCH;
        }
        vol *= relation.volumeMultiplier;
        return new AudioOutput((float) Math.max(0.0, vol), (float) Math.max(0.40, pitch));
    }
}
