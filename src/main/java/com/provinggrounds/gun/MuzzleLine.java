package com.provinggrounds.gun;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * 檔案: MuzzleLine.java
 * 目的: 彈道＝槍管實際指向。offset 為起點相對眼睛的世界座標位移，dir 為槍管前向單位向量。
 *   第一人稱槍模畫在鏡頭前一公尺多，起點沿同一條槍管直線退回眼睛平面，貼臉的目標才不會被跳過。
 */
public record MuzzleLine(Vec3 offset, Vec3 dir) {

    /** 伺服器容許槍管偏離視線的最大角度（衝刺 High-Ready 約 35 度）與起點離眼睛的最大距離。 */
    public static final double MAX_ANGLE_DEG = 60.0;
    public static final double MAX_OFFSET = 1.0;

    /** camPos／camDir 為相機空間（公尺；+X 右、+Y 上、-Z 前）的槍口位置與槍管前向。 */
    public static MuzzleLine fromCameraSpace(Vector3f camPos, Vector3f camDir, float yawDeg, float pitchDeg) {
        Vec3 forward = Vec3.directionFromRotation(pitchDeg, yawDeg);
        double yaw = Math.toRadians(yawDeg);
        Vec3 right = new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
        Vec3 up = right.cross(forward);
        Vec3 dir = toWorld(camDir, right, up, forward).normalize();
        Vec3 pos = toWorld(camPos, right, up, forward);
        return new MuzzleLine(pos.subtract(dir.scale(pos.dot(dir))), dir);
    }

    private static Vec3 toWorld(Vector3f v, Vec3 right, Vec3 up, Vec3 forward) {
        return right.scale(v.x).add(up.scale(v.y)).add(forward.scale(-v.z));
    }

    /** 沒有第一人稱槍模可取（第三人稱視角、剛拿出來的第一幀）時：沿視線。 */
    public static MuzzleLine alongView(float yawDeg, float pitchDeg) {
        return new MuzzleLine(Vec3.ZERO, Vec3.directionFromRotation(pitchDeg, yawDeg));
    }

    /** 伺服器端檢查客戶端回報值；不合理就退回沿視線。 */
    public MuzzleLine sanitized(float yawDeg, float pitchDeg) {
        double len = dir.length();
        boolean finite = Double.isFinite(len) && Double.isFinite(offset.lengthSqr());
        if (!finite || len < 1.0e-6 || offset.length() > MAX_OFFSET) return alongView(yawDeg, pitchDeg);
        Vec3 unit = dir.scale(1.0 / len);
        if (unit.dot(Vec3.directionFromRotation(pitchDeg, yawDeg)) < Math.cos(Math.toRadians(MAX_ANGLE_DEG))) {
            return alongView(yawDeg, pitchDeg);
        }
        return new MuzzleLine(offset, unit);
    }
}
