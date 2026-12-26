package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: AirStrafePhysics.java
 * 目的: 計畫書 Phase 1 [P1-01] & [P1-02] #4 雙端共用純物理運算核心（嚴格不含任何客戶端類別，確保 Dedicated Server 零依賴崩潰）：
 *   1. 空中弧線轉向／反向變向純數學運算：只能改變方向，水平合速度嚴格鎖在起跳速度（{@link #airSpeedCap}），不能靠甩視角或切方向鍵疊速。
 *   2. 空中逆向急停制動（Air Brake）：每 tick 衰減 22% 水平速度，降到接近 0 後反向速度封頂 0.08 格／tick。
 *   3. 高階 AI（[惡夢] 45%／[強] 25%）JUMP_PEEK 空中急停／弧線折返掩體運算。
 *   4. 伺服器端「主動跳躍滯空（airJumping）」狀態管理，供 AirStepHeightMixin 於空中將 stepHeight 歸零。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AirStrafePhysics {

    public static final double STRAFE_CAP_MULT = 1.0;
    public static final double MAX_SYSTEM_AIR_SPEED = 0.44;
    /** 從冰塊起跳／滑出時放寬的空中速度上限（超過 0.75 原本就視為被彈飛、不限速）。 */
    public static final double MAX_ICE_AIR_SPEED = 0.75;
    public static final double BRAKE_DECAY = 0.78; // 每 tick 衰減 22%
    public static final double REVERSE_CAP = 0.08;
    public static final byte MODE_NONE = 0, MODE_NORMAL = 1, MODE_STRAFE = 2, MODE_BRAKE = 3, MODE_COUNTER_STRAFE = 4;

    /** 原地起跳時仍保有的最低空中操控速度（原版步行，格／tick）。 */
    public static final double MIN_AIR_CONTROL_SPEED = 0.2158;
    public static final double COUNTER_STRAFE_ACCEL = 0.088;
    public static final double AIR_STRAFE_ACCEL = 0.056;

    public static final class ServerState {
        public boolean airJumping;
        public float takeoffSpeed;
        public byte mode;
    }

    private static final Map<UUID, ServerState> SERVER = new ConcurrentHashMap<>();

    private AirStrafePhysics() {}

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER.remove(event.getEntity().getUUID());
    }

    public static void clearServer() {
        SERVER.clear();
    }

    public static void applySyncPacket(UUID id, boolean airJumping, float takeoffSpeed, byte mode) {
        if (!airJumping && mode == MODE_NONE) {
            SERVER.remove(id);
            return;
        }
        ServerState st = SERVER.computeIfAbsent(id, k -> new ServerState());
        st.airJumping = airJumping;
        st.takeoffSpeed = takeoffSpeed;
        st.mode = mode;
    }

    /** 雙端通用的基本互斥檢查（飛撲、攀爬、蹬牆跳、窺探衝刺、水中／梯子／鞘翅／飛行／趴下）。 */
    public static boolean isBaseExcluded(Player p) {
        if (p == null || !p.isAlive() || p.isSpectator() || p.isPassenger()) return true;
        if (p.getAbilities().flying || p.isFallFlying() || p.isInWater() || p.isInLava() || p.onClimbable()) return true;
        if (PoseOverride.mustCrawl(p)) return true;
        if (WallClimb.isClimbing(p) || WallClimb.isWallJumping(p) || DiveLock.dashing(p)) return true;
        if (!p.level().isClientSide() && ProneManager.isMidairDiving(p)) return true;
        return false;
    }

    /** 伺服器端檢查：玩家／AI 是否處於一般跳躍滯空中，應將 stepHeight 歸零。 */
    public static boolean shouldZeroServerStepHeight(Player p) {
        if (p == null || p.level().isClientSide() || p.onGround() || isBaseExcluded(p)) return false;
        ServerState st = SERVER.get(p.getUUID());
        return st != null && st.airJumping;
    }

    public static void onServerAiJumpTakeoff(ServerPlayer ai) {
        if (ai == null || isBaseExcluded(ai)) return;
        Vec3 v = ai.getDeltaMovement();
        ServerState st = SERVER.computeIfAbsent(ai.getUUID(), k -> new ServerState());
        st.airJumping = true;
        st.takeoffSpeed = (float) Math.hypot(v.x, v.z);
        st.mode = MODE_NORMAL;
    }

    public static void tickAiGroundReset(ServerPlayer ai) {
        if (ai == null) return;
        ServerState st = SERVER.get(ai.getUUID());
        if (st != null && (ai.onGround() || isBaseExcluded(ai))) {
            SERVER.remove(ai.getUUID());
        }
    }

    /** 高階 AI 轉角跳拉後搭配空中急停或弧線折返掩體。 */
    public static void applyAiPeekAirReturn(ServerPlayer ai, Vec3 returnTarget) {
        if (ai == null || ai.onGround() || isBaseExcluded(ai)) return;
        Vec3 v = ai.getDeltaMovement();
        Vec3 toCover = new Vec3(returnTarget.x - ai.getX(), 0, returnTarget.z - ai.getZ());
        double dist = toCover.length();
        if (dist < 0.25) {
            ai.setDeltaMovement(v.x * BRAKE_DECAY, v.y, v.z * BRAKE_DECAY);
            return;
        }
        ServerState st = SERVER.get(ai.getUUID());
        double cap = Math.min(MAX_SYSTEM_AIR_SPEED, Math.max(st != null ? st.takeoffSpeed : 0.25, 0.22) * STRAFE_CAP_MULT);
        Vec3 desired = toCover.normalize();
        double curH = Math.hypot(v.x, v.z);
        double blendX = v.x * 0.72 + desired.x * Math.max(curH, cap * 0.85) * 0.28;
        double blendZ = v.z * 0.72 + desired.z * Math.max(curH, cap * 0.85) * 0.28;
        double len = Math.hypot(blendX, blendZ);
        if (len > cap && len > 1e-6) {
            blendX = blendX / len * cap;
            blendZ = blendZ / len * cap;
        }
        ai.setDeltaMovement(blendX, v.y, blendZ);
    }

    /**
     * 逆向急停制動核心：每 tick 衰減 22% 水平速度；降到接近 0 後，向後微調封頂 0.08 格／tick。
     */
    public static Vec3 applyBrakeDecay(Vec3 vel) {
        return new Vec3(vel.x * BRAKE_DECAY, vel.y, vel.z * BRAKE_DECAY);
    }

    public static Vec3 clampReverseSpeed(Vec3 vel, float yawDeg, boolean brakedZero) {
        double rad = Math.toRadians(yawDeg);
        double lookX = -Math.sin(rad);
        double lookZ = Math.cos(rad);
        double dot = vel.x * lookX + vel.z * lookZ;
        if (brakedZero || dot < 0.0) {
            double h = Math.hypot(vel.x, vel.z);
            if (h > REVERSE_CAP && h > 1e-6) {
                double k = REVERSE_CAP / h;
                return new Vec3(vel.x * k, vel.y, vel.z * k);
            }
        }
        return vel;
    }

    /**
     * 空中弧線旋轉跳核心：
     *   - 依「視角轉向角速度 × 側向輸入向量」施加垂直向心引導力；
     *   - 維持起跳切線動量（不因轉向劇烈掉速），嚴格鎖死上限 <= {@link #airSpeedCap}。
     */
    public static Vec3 stepAirCurve(Vec3 vel, float yawDeg, double preStepSpeed, double takeoffSpeed,
                                    float yawDeltaDeg, float sideInput) {
        double maxSpeed = airSpeedCap(takeoffSpeed);
        double curH = Math.hypot(vel.x, vel.z);
        double targetSpeed = Mth.clamp(Math.max(curH, preStepSpeed * 0.995), 0.0, maxSpeed);
        if (targetSpeed < 1e-4) return vel;

        double rad = Math.toRadians(yawDeg);
        double leftX = Math.cos(rad);
        double leftZ = Math.sin(rad);
        double sign = Math.signum(sideInput);
        double centripetal = Math.min(Math.abs(yawDeltaDeg) * Math.abs(sideInput) * 0.0085, 0.16);

        double nx = vel.x + leftX * sign * centripetal;
        double nz = vel.z + leftZ * sign * centripetal;
        double len = Math.hypot(nx, nz);
        if (len < 1e-6) return vel;
        return new Vec3((nx / len) * targetSpeed, vel.y, (nz / len) * targetSpeed);
    }

    /** 依視角 yawDeg 與移動輸入 (fwd, strafe: A=+1, D=-1) 計算世界 XZ 平面單位期望方向。 */
    public static Vec3 wishDirWorldXZ(float yawDeg, float fwdInput, float strafeInput) {
        double mag = Math.hypot(fwdInput, strafeInput);
        if (mag < 1e-4) return Vec3.ZERO;
        double rad = Math.toRadians(yawDeg);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        double wx = strafeInput * cos - fwdInput * sin;
        double wz = fwdInput * cos + strafeInput * sin;
        double len = Math.hypot(wx, wz);
        return len > 1e-6 ? new Vec3(wx / len, 0.0, wz / len) : Vec3.ZERO;
    }

    /** 當滯空水平輸入方向與目前水平速度夾角大於 90°（點積小於 0）時，判定為空中反方向變向（Counter-Strafe）。 */
    public static boolean isCounterStrafeInput(Vec3 vel, float yawDeg, float fwdInput, float strafeInput) {
        double hSpd = Math.hypot(vel.x, vel.z);
        // 前飛的速度被反向輸入煞到幾乎停住後，仍要能繼續往後退（不再被 0.08 的反向速度上限卡死）
        if (hSpd < 0.04) return fwdInput < -0.1f;
        Vec3 wish = wishDirWorldXZ(yawDeg, fwdInput, strafeInput);
        if (wish.lengthSqr() < 1e-6) return false;
        double dot = (vel.x / hSpd) * wish.x + (vel.z / hSpd) * wish.z;
        return dot < -1e-4;
    }

    /** 本次滯空的水平速度上限＝起跳速度（夾在步行速度與系統上限之間），整段滯空固定不變。 */
    public static double airSpeedCap(double takeoffSpeed) {
        return airSpeedCap(takeoffSpeed, MAX_SYSTEM_AIR_SPEED);
    }

    /** 同上，系統上限可指定（冰上起跳用 {@link #MAX_ICE_AIR_SPEED}）。 */
    public static double airSpeedCap(double takeoffSpeed, double systemMax) {
        return Math.min(systemMax, Math.max(takeoffSpeed, MIN_AIR_CONTROL_SPEED) * STRAFE_CAP_MULT);
    }

    /** 水平合速度超過上限時等比縮回（垂直速度不動）。 */
    public static Vec3 limitHorizontal(Vec3 vel, double cap) {
        double h = Math.hypot(vel.x, vel.z);
        if (h <= cap || h < 1e-6) return vel;
        double s = cap / h;
        return new Vec3(vel.x * s, vel.y, vel.z * s);
    }

    /**
     * 空中反方向變向（Counter-Strafe）／側向引導（Air Strafe）：
     *   - 夾角 > 90° 反方向輸入：快速反向修正；
     *   - 側向輸入：往期望方向偏轉；
     *   - 結果一律以 {@link #airSpeedCap} 封頂，只改方向不加速。
     */
    public static Vec3 stepCounterStrafeAir(Vec3 vel, float yawDeg, float fwdInput, float strafeInput,
                                            double takeoffSpeed, boolean curveStrafe) {
        return stepCounterStrafeAir(vel, yawDeg, fwdInput, strafeInput, takeoffSpeed, curveStrafe, MAX_SYSTEM_AIR_SPEED);
    }

    public static Vec3 stepCounterStrafeAir(Vec3 vel, float yawDeg, float fwdInput, float strafeInput,
                                            double takeoffSpeed, boolean curveStrafe, double systemMax) {
        double cap = airSpeedCap(takeoffSpeed, systemMax);
        Vec3 wish = wishDirWorldXZ(yawDeg, fwdInput, strafeInput);
        if (wish.lengthSqr() < 1e-6) return limitHorizontal(vel, cap);

        double vx = vel.x;
        double vz = vel.z;
        if (isCounterStrafeInput(vel, yawDeg, fwdInput, strafeInput)) {
            vx += wish.x * COUNTER_STRAFE_ACCEL;
            vz += wish.z * COUNTER_STRAFE_ACCEL;
        } else if (curveStrafe || Math.abs(strafeInput) > 0.1f || fwdInput < -0.1f) { // 按住後退也能加速退回（上限仍是起跳速度）
            double add = cap - (vx * wish.x + vz * wish.z);
            if (add > 0.0) {
                double accel = Math.min(add, AIR_STRAFE_ACCEL);
                vx += wish.x * accel;
                vz += wish.z * accel;
            }
        }
        return limitHorizontal(new Vec3(vx, vel.y, vz), cap);
    }
}
