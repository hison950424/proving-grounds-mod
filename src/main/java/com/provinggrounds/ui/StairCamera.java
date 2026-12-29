package com.provinggrounds.ui;

import com.provinggrounds.core.PoseOverride;
import com.provinggrounds.core.SlabRampShapes;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.core.WallMovementMath;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.reflect.Method;

/**
 * 檔案: StairCamera.java
 * 目的: 計畫書 Phase 1 [P1-02] 第一人稱相機平滑與趴下樓梯／半磚防穿模修正（只在客戶端）：
 *   1 & 2. 在實體地面行走／踏上或踏下 0.5 格高度差樓梯／半磚時，對第一人稱相機 Y 軸進行 3 ticks（150ms）線性平滑插值，
 *          消除下階頓挫下拽與上階視角跳動。
 *   3. 趴下狀態（0.6 格碰撞箱）接觸或爬上樓梯／半磚時，檢測相機前方與上方 0.35 格內體素碰撞箱（VoxelShape），
 *      若落入實體內部則沿法線安全抬升或微幅後退至視線淨空平面，徹底杜絕穿模看穿方塊。
 */
public final class StairCamera {

    private static final double CAMERA_PAD = 0.10;
    private static final double PROBE_RANGE = 0.35;
    private static final double SMOOTH_TICKS = 3.0;
    private static final double MAX_OFFSET = 0.65;

    static final CameraContinuity CONTINUITY = new CameraContinuity();

    private static LocalPlayer owner;
    private static double prevRawY;
    private static double offsetY;
    private static double linearRatePerTick;
    private static long lastNano;
    private static double climbMonoY = Double.NaN;

    private static Method setPositionMethod;
    private static boolean methodLookedUp;

    private StairCamera() {}

    public static void clear() {
        CONTINUITY.reset();
        owner = null;
        offsetY = 0.0;
        linearRatePerTick = 0.0;
        lastNano = 0L;
        climbMonoY = Double.NaN;
    }

    public static void applyToCamera(Camera camera) {
        if (camera == null || camera.isDetached()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || camera.getEntity() != p) return;

        Vec3 raw = camera.getPosition();
        long now = System.nanoTime();
        Vec3 target = computeAdjustedPosition(p, raw, now);
        double[] c = CONTINUITY.position(WallClimb.clientActiveKind(p.getId()), target.x, target.y, target.z, now);
        Vec3 adjusted = new Vec3(c[0], c[1], c[2]);
        if (Math.abs(adjusted.x - raw.x) < 1e-6 && Math.abs(adjusted.y - raw.y) < 1e-6 && Math.abs(adjusted.z - raw.z) < 1e-6) {
            return;
        }
        invokeSetPosition(camera, adjusted.x, adjusted.y, adjusted.z);
    }

    static Vec3 computeAdjustedPosition(LocalPlayer p, Vec3 raw, long nowNano) {
        double peekY = WallClimb.clientPeekCameraY(p, raw.y,
            Minecraft.getInstance().getFrameTime());
        if (!Double.isNaN(peekY)) {
            // 窺探：鏡頭高度只由牆緣決定，不沿用進入時的高度（單調遞增鎖只留給翻越）
            climbMonoY = Double.NaN;
            owner = p;
            prevRawY = raw.y;
            offsetY = 0.0;
            linearRatePerTick = 0.0;
            lastNano = nowNano;
            return pushOffWall(p, raw.x, peekY, raw.z);
        }
        if (WallClimb.isActivelyVaultingOrPeeking(p.getId())) {
            // [AX-01] 攀爬／窺探期間鎖定相機 Y 單調遞增（防高速下墜回彈抖動），並沿牆面外法線外推 0.15 格防穿模
            if (owner != p || Double.isNaN(climbMonoY) || Math.abs(raw.y - climbMonoY) > 2.5 || WallClimb.onLift(p, null)) { // 掛在電梯上：跟著平台上下
                climbMonoY = raw.y;
            }
            owner = p;
            prevRawY = raw.y;
            offsetY = 0.0;
            linearRatePerTick = 0.0;
            lastNano = nowNano;
            double monoY = WallMovementMath.resolveMonotonicClimbY(climbMonoY, raw.y);
            climbMonoY = monoY;
            // 階梯：外推會隨微階梯忽開忽關造成高頻抖動，直接沿平滑路徑
            if (WallClimb.isStairVault(p)) return new Vec3(raw.x, monoY, raw.z);
            return pushOffWall(p, raw.x, monoY, raw.z);
        }
        climbMonoY = Double.NaN;
        double smoothedY = smoothCameraY(p, raw.y, nowNano);
        Vec3 out = new Vec3(raw.x, smoothedY, raw.z);
        if (isProneCrawling(p)) {
            out = preventProneVoxelClip(p, out);
        }
        return out;
    }

    /** 沿牆面外法線外推 0.15 格防穿模（外推後會進方塊就維持原位）。 */
    private static Vec3 pushOffWall(LocalPlayer p, double x, double y, double z) {
        double[] normal = WallClimb.activeClimbOutwardNormal(p);
        if (normal != null) {
            double[] shifted = WallMovementMath.offsetCameraAlongNormal(
                x, y, z, normal[0], normal[1], WallMovementMath.WALL_CLIMB_CAMERA_OUTWARD_BUFFER);
            Vec3 camOut = new Vec3(shifted[0], shifted[1], shifted[2]);
            if (!isPointInsideSolid(p.level(), p, CollisionContext.of(p), camOut)) return camOut;
        }
        return new Vec3(x, y, z);
    }

    /** 3 ticks（150ms）線性平滑插值：緩衝地面／樓梯／半磚之間 0.5 格階梯躍遷，不影響跳躍與傳送。 */
    private static double smoothCameraY(LocalPlayer p, double rawY, long nowNano) {
        if (owner != p || lastNano == 0L || Math.abs(rawY - prevRawY) > 1.15
            || ClientLift.carried() // 站在移動中的電梯上：高度本來就是平順的，不可再平滑
            || WallClimb.isClientClimbing(p.getId()) || p.isPassenger() || p.isFallFlying() || p.getAbilities().flying) {
            owner = p;
            prevRawY = rawY;
            offsetY = 0.0;
            linearRatePerTick = 0.0;
            lastNano = nowNano;
            return rawY;
        }

        double dtTicks = Math.min(1.5, Math.max(0.0, (nowNano - lastNano) / 50_000_000.0));
        lastNano = nowNano;

        double deltaRawY = rawY - prevRawY;
        prevRawY = rawY;

        boolean groundTransition = p.onGround() || StairMovement.recentlySteppedDown();
        if (groundTransition && !p.input.jumping && Math.abs(deltaRawY) > 0.015 && Math.abs(deltaRawY) <= MAX_OFFSET) {
            offsetY = Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, offsetY - deltaRawY));
            linearRatePerTick = Math.max(Math.abs(offsetY) / SMOOTH_TICKS, 0.5 / SMOOTH_TICKS);
        } else if (!groundTransition && !p.onGround()) {
            // 跳躍／掉落時快速收斂（不拖累空中手感）
            linearRatePerTick = Math.max(linearRatePerTick, 0.45);
        }

        if (Math.abs(offsetY) > 1e-4 && dtTicks > 0.0) {
            double rate = Math.max(linearRatePerTick, Math.abs(offsetY) / SMOOTH_TICKS);
            double step = rate * dtTicks;
            if (Math.abs(offsetY) <= step) {
                offsetY = 0.0;
                linearRatePerTick = 0.0;
            } else {
                offsetY += offsetY > 0 ? -step : step;
            }
        }
        return rawY + offsetY;
    }

    private static boolean isProneCrawling(LocalPlayer p) {
        if (SpecialHooks.isGiant(p) || SpecialHooks.isEthereal(p)) return false;
        return PoseOverride.mustCrawl(p) || (p.getPose() == Pose.SWIMMING && !p.isInWater());
    }

    /**
     * [P1-02] #3：趴下接觸／爬上樓梯或半磚時，檢測相機前方與上方 0.35 格內體素碰撞箱，
     * 若落入方塊內部則優先沿頂面法線抬升至淨空平面，若上方有矮天花板則沿表面法線微幅後退。
     */
    private static Vec3 preventProneVoxelClip(LocalPlayer p, Vec3 cam) {
        Level level = p.level();
        Vec3 look = p.getLookAngle();
        Vec3 probePt = cam.add(look.x * PROBE_RANGE, Math.max(0.0, look.y * PROBE_RANGE) + PROBE_RANGE * 0.5, look.z * PROBE_RANGE);
        int minX = (int) Math.floor(Math.min(cam.x, probePt.x) - 0.35);
        int maxX = (int) Math.floor(Math.max(cam.x, probePt.x) + 0.35);
        int minY = (int) Math.floor(Math.min(cam.y, probePt.y) - 0.35);
        int maxY = (int) Math.floor(Math.max(cam.y, probePt.y) + 0.35);
        int minZ = (int) Math.floor(Math.min(cam.z, probePt.z) - 0.35);
        int maxZ = (int) Math.floor(Math.max(cam.z, probePt.z) + 0.35);

        CollisionContext ctx = CollisionContext.of(p);
        boolean nearRamp = false;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int bx = minX; bx <= maxX && !nearRamp; bx++) {
            for (int by = minY; by <= maxY && !nearRamp; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    mp.set(bx, by, bz);
                    BlockState st = level.getBlockState(mp);
                    if (st.getBlock() instanceof StairBlock || st.getBlock() instanceof SlabBlock || SlabRampShapes.isRampBlock(level, mp, st)) {
                        nearRamp = true;
                        break;
                    }
                }
            }
        }
        if (!nearRamp) return cam;

        Vec3 out = cam;
        for (int iter = 0; iter < 2; iter++) {
            boolean shifted = false;
            for (int bx = minX; bx <= maxX; bx++) {
                for (int by = minY; by <= maxY; by++) {
                    for (int bz = minZ; bz <= maxZ; bz++) {
                        mp.set(bx, by, bz);
                        BlockState st = level.getBlockState(mp);
                        if (!(st.getBlock() instanceof StairBlock || st.getBlock() instanceof SlabBlock || SlabRampShapes.isRampBlock(level, mp, st))) {
                            continue;
                        }
                        VoxelShape shape = st.getCollisionShape(level, mp, ctx);
                        if (shape.isEmpty()) continue;
                        for (AABB localBox : shape.toAabbs()) {
                            AABB box = localBox.move(bx, by, bz);
                            if (out.x < box.minX - CAMERA_PAD || out.x > box.maxX + CAMERA_PAD
                                || out.y < box.minY - CAMERA_PAD || out.y > box.maxY + CAMERA_PAD
                                || out.z < box.minZ - CAMERA_PAD || out.z > box.maxZ + CAMERA_PAD) {
                                continue;
                            }
                            double liftY = box.maxY + CAMERA_PAD;
                            double dy = liftY - out.y;
                            if (dy > 0.0 && dy <= 0.48) {
                                Vec3 lifted = new Vec3(out.x, liftY, out.z);
                                if (!isPointInsideSolid(level, p, ctx, lifted)) {
                                    out = lifted;
                                    shifted = true;
                                    continue;
                                }
                            }
                            // 頭頂受限或正面貼臉：沿最小水平逃離法線微幅後退（上限 0.35 格）
                            double penW = out.x - (box.minX - CAMERA_PAD);
                            double penE = (box.maxX + CAMERA_PAD) - out.x;
                            double penN = out.z - (box.minZ - CAMERA_PAD);
                            double penS = (box.maxZ + CAMERA_PAD) - out.z;
                            double minHoriz = Math.min(Math.min(penW, penE), Math.min(penN, penS));
                            if (minHoriz > 0.0 && minHoriz <= PROBE_RANGE) {
                                Vec3 cand = out;
                                if (minHoriz == penW) cand = new Vec3(box.minX - CAMERA_PAD, out.y, out.z);
                                else if (minHoriz == penE) cand = new Vec3(box.maxX + CAMERA_PAD, out.y, out.z);
                                else if (minHoriz == penN) cand = new Vec3(out.x, out.y, box.minZ - CAMERA_PAD);
                                else cand = new Vec3(out.x, out.y, box.maxZ + CAMERA_PAD);
                                if (!isPointInsideSolid(level, p, ctx, cand)) {
                                    out = cand;
                                    shifted = true;
                                }
                            }
                        }
                    }
                }
            }
            if (!shifted) break;
        }
        return out;
    }

    private static boolean isPointInsideSolid(Level level, LocalPlayer p, CollisionContext ctx, Vec3 pt) {
        BlockPos bp = BlockPos.containing(pt.x, pt.y, pt.z);
        BlockState st = level.getBlockState(bp);
        VoxelShape shape = st.getCollisionShape(level, bp, ctx);
        if (shape.isEmpty()) return false;
        for (AABB box : shape.toAabbs()) {
            AABB worldBox = box.move(bp.getX(), bp.getY(), bp.getZ());
            if (pt.x >= worldBox.minX - 0.04 && pt.x <= worldBox.maxX + 0.04
                && pt.y >= worldBox.minY - 0.04 && pt.y <= worldBox.maxY + 0.04
                && pt.z >= worldBox.minZ - 0.04 && pt.z <= worldBox.maxZ + 0.04) {
                return true;
            }
        }
        return false;
    }

    private static void invokeSetPosition(Camera cam, double x, double y, double z) {
        if (!methodLookedUp) {
            methodLookedUp = true;
            for (String name : new String[] { "setPosition", "m_90584_" }) {
                try {
                    Method m = Camera.class.getDeclaredMethod(name, double.class, double.class, double.class);
                    m.setAccessible(true);
                    setPositionMethod = m;
                    break;
                } catch (NoSuchMethodException ignored) {}
            }
        }
        if (setPositionMethod != null) {
            try {
                setPositionMethod.invoke(cam, x, y, z);
            } catch (Exception ignored) {}
        }
    }
}
