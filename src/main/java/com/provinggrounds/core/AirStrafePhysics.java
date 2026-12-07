package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: AirStrafePhysics.java
 * 目的: 計畫書 Phase 1 [P1-01] & [P1-02] #4 雙端共用純物理運算核心（嚴格不含任何客戶端類別，確保 Dedicated Server 零依賴崩潰）：
 *   1. 《特戰英豪》式空中弧線旋轉跳（Air Strafe）純數學運算，嚴格鎖死上限 <= min(takeoffSpeed * 1.05, MAX_SYSTEM_AIR_SPEED)。
 *   2. 空中逆向急停制動（Air Brake）：每 tick 衰減 22% 水平速度，降到接近 0 後反向速度封頂 0.08 格／tick。
 *   3. 高階 AI（[惡夢] 45%／[強] 25%）JUMP_PEEK 空中急停／弧線折返掩體運算。
 *   4. 伺服器端「主動跳躍滯空（airJumping）」狀態管理，供 AirStepHeightMixin 於空中將 stepHeight 歸零。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AirStrafePhysics {

    public static final double STRAFE_CAP_MULT = 1.05;
    public static final double MAX_SYSTEM_AIR_SPEED = 0.44;
    public static final double BRAKE_DECAY = 0.78; // 每 tick 衰減 22%
    public static final double REVERSE_CAP = 0.08;
    public static final byte MODE_NONE = 0, MODE_NORMAL = 1, MODE_STRAFE = 2, MODE_BRAKE = 3, MODE_COUNTER_STRAFE = 4;

    public static final double BASE_AIR_RUN_SPEED = 0.285;
    public static final double MAX_OVERDRIVE_AIR_SPEED = 0.54;
    public static final double COUNTER_STRAFE_ACCEL = 0.088;
    public static final double AIR_STRAFE_OVERDRIVE_ACCEL = 0.056;
    public static final double LANDING_FRICTION_EXCESS_DECAY = 0.72;

    public static final class ServerState {
        public boolean airJumping;
        public float takeoffSpeed;
        public byte mode;
        public boolean overdrivePeak;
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
            ServerState cur = SERVER.get(id);
            if (cur == null || !cur.overdrivePeak) {
                SERVER.remove(id);
            } else {
                cur.airJumping = false;
                cur.mode = MODE_NONE;
            }
            return;
        }
        ServerState st = SERVER.computeIfAbsent(id, k -> new ServerState());
        st.airJumping = airJumping;
        st.takeoffSpeed = takeoffSpeed;
        st.mode = mode;
        if (mode == MODE_STRAFE || mode == MODE_COUNTER_STRAFE) {
            st.overdrivePeak = true;
        }
    }

    @SubscribeEvent
    public static void onServerPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        ServerState st = SERVER.get(sp.getUUID());
        if (st == null || !st.overdrivePeak) return;
        if (isBaseExcluded(sp)) {
            SERVER.remove(sp.getUUID());
            return;
        }
        if (sp.onGround()) {
            Vec3 decayed = applyLandingFriction(sp.getDeltaMovement(), BASE_AIR_RUN_SPEED);
            sp.setDeltaMovement(decayed);
            if (Math.hypot(decayed.x, decayed.z) <= BASE_AIR_RUN_SPEED + 0.006) {
                st.overdrivePeak = false;
                if (!st.airJumping) SERVER.remove(sp.getUUID());
            }
        }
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
     *   - 維持起跳切線動量（不因轉向劇烈掉速），嚴格鎖死上限 <= min(takeoffSpeed * 1.05, MAX_SYSTEM_AIR_SPEED)。
     */
    public static Vec3 stepAirCurve(Vec3 vel, float yawDeg, double preStepSpeed, double takeoffSpeed,
                                    float yawDeltaDeg, float sideInput) {
        double maxSpeed = Math.min(MAX_SYSTEM_AIR_SPEED, Math.max(takeoffSpeed, 0.2158) * STRAFE_CAP_MULT);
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
        if (hSpd < 0.04) return false;
        Vec3 wish = wishDirWorldXZ(yawDeg, fwdInput, strafeInput);
        if (wish.lengthSqr() < 1e-6) return false;
        double dot = (vel.x / hSpd) * wish.x + (vel.z / hSpd) * wish.z;
        return dot < -1e-4;
    }

    /**
     * 競技空中反方向變向（Counter-Strafe）／側向弧線（Air Strafe）突破原版速度上限：
     *   - 夾角 > 90° 反方向輸入：解除基礎跑速與起跳上限鉗制，快速轉向並加速至最高 MAX_OVERDRIVE_AIR_SPEED。
     *   - 側向轉向（curveStrafe）：依投射速度疊加切線加速，平滑突破起跳速度上限並維持動量至落地前。
     */
    public static Vec3 stepCounterStrafeAir(Vec3 vel, float yawDeg, float fwdInput, float strafeInput,
                                            double takeoffSpeed, boolean curveStrafe) {
        Vec3 wish = wishDirWorldXZ(yawDeg, fwdInput, strafeInput);
        if (wish.lengthSqr() < 1e-6) return vel;

        double vx = vel.x;
        double vz = vel.z;
        boolean counter = isCounterStrafeInput(vel, yawDeg, fwdInput, strafeInput);
        if (counter) {
            vx += wish.x * COUNTER_STRAFE_ACCEL;
            vz += wish.z * COUNTER_STRAFE_ACCEL;
        } else if (curveStrafe || Math.abs(strafeInput) > 0.1f) {
            double proj = vx * wish.x + vz * wish.z;
            double add = MAX_OVERDRIVE_AIR_SPEED - proj;
            if (add > 0.0) {
                double accel = Math.min(add, AIR_STRAFE_OVERDRIVE_ACCEL);
                vx += wish.x * accel;
                vz += wish.z * accel;
            }
        }
        double newH = Math.hypot(vx, vz);
        double ceiling = Math.max(MAX_OVERDRIVE_AIR_SPEED, takeoffSpeed);
        if (newH > ceiling && newH > 1e-6) {
            double s = ceiling / newH;
            vx *= s;
            vz *= s;
        }
        return new Vec3(vx, vel.y, vz);
    }

    /** 落地後戰術摩擦力自然衰減：超出正常跑速上限之多餘動量每 tick 依 LANDING_FRICTION_EXCESS_DECAY 平滑回落。 */
    public static Vec3 applyLandingFriction(Vec3 vel, double normalMaxHoriz) {
        double curH = Math.hypot(vel.x, vel.z);
        if (curH <= normalMaxHoriz || curH < 1e-6) return vel;
        double excess = curH - normalMaxHoriz;
        double targetH = excess < 0.005 ? normalMaxHoriz : normalMaxHoriz + excess * LANDING_FRICTION_EXCESS_DECAY;
        double scale = targetH / curH;
        return new Vec3(vel.x * scale, vel.y, vel.z * scale);
    }
}
