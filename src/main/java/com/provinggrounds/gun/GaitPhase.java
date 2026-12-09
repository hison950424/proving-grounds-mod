package com.provinggrounds.gun;

/**
 * 檔案: GaitPhase.java
 * 目的: 第一人稱持槍走路／衝刺的步態相位，鎖定在玩家實際走過的水平距離（walkDist），與腳步聲 1:1 同拍。
 *
 * 原版腳步聲規則（26.3 {@code Entity.applyMovementEmissionAndPlaySound}）：
 *   moveDist 每次移動累加「水平位移 × 0.6」，超過 nextStep 就踩一聲，nextStep＝(int)moveDist＋1，
 *   也就是 moveDist 每跨過一個整數響一聲；本機玩家的 walkDist 用同樣的「水平位移 × 0.6」累加。
 * 所以相位 θ＝π·walkDist：走 1 單位＝半圈＝一聲腳步，一圈 2π＝左右各一步，走路與衝刺都同一個係數
 * （速度快只會讓 walkDist 長得快，不另外加倍頻）。
 *
 * 另加固定 π/2 相位：腳步聲在 walkDist 整數點響，此時 sin θ＝±1，
 *   左右擺動 sin θ 到左／右極值、垂直下沉 −|sin θ| 到最低點，正好落在踩踏那一刻
 *   （若不加，最低點會落在兩聲腳步的正中間，差半拍）。
 * 純數學，不引用任何客戶端類別，單元測試可直接驗證。
 */
public final class GaitPhase {

    private GaitPhase() {}

    /** 走 1 單位 walkDist（＝一聲腳步）相位前進 π。 */
    public static final float RADIANS_PER_WALK_UNIT = (float) Math.PI;
    /** 讓 sin θ 的極值對齊腳步聲（walkDist 整數點）。 */
    public static final float FOOTFALL_PHASE_OFFSET = (float) (Math.PI / 2.0);
    private static final double TWO_PI = Math.PI * 2.0;

    /** 渲染插值後的步伐距離：walkDistO＋(walkDist−walkDistO)×partialTick。 */
    public static float walkDistLerp(float walkDistO, float walkDist, float partialTick) {
        return walkDistO + (walkDist - walkDistO) * partialTick;
    }

    /**
     * 步態相位。
     * @param walkDistLerp 插值後的 walkDist
     * @param stepGridOffset moveDist − walkDist（爬梯等只算進 moveDist 的位移造成的錯位；平地為 0）
     */
    public static float theta(float walkDistLerp, float stepGridOffset) {
        // 只取小數位，避免長時間遊玩後浮點數變大失去精度
        double d = (double) walkDistLerp + stepGridOffset;
        double frac = d - 2.0 * Math.floor(d / 2.0); // 0 ≤ frac < 2（一圈＝2 單位）
        return (float) (frac * Math.PI + FOOTFALL_PHASE_OFFSET);
    }

    /** 左右擺動（X 位移／Yaw／Roll）：一圈＝兩聲腳步，左右腳落地各到一側極值。 */
    public static float sway(float theta) {
        return (float) Math.sin(theta);
    }

    /** U 型垂直下沉（Y 位移／Pitch）：半圈＝一聲腳步，落地那刻最低（−1），兩步中間回到 0。 */
    public static float dip(float theta) {
        return (float) -Math.abs(Math.sin(theta));
    }

    /** 橫移速度（擺動的微分方向），給槍口偏航慣性用。 */
    public static float lateralVelocity(float theta) {
        return (float) Math.cos(theta);
    }

    /** 把相位換成迴圈動畫軌道（walk／sprint，一個迴圈＝θ 一圈）的時間點。 */
    public static float clipTime(float theta, float clipLength) {
        double cycle = theta / TWO_PI;
        return (float) ((cycle - Math.floor(cycle)) * clipLength);
    }
}
