package com.provinggrounds.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.ui.CuboidRenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.joml.Matrix4f;

import java.util.Optional;

/**
 * 檔案: ClientLaserRenderer.java
 * 目的: 計畫書 v0.51.0 戰術紅外線雷射指示器（laser_sight）第一／三人稱 3D 紅色雷射光束與牆面／實體紅點渲染：
 *   1. 使用深度測試渲染管線並搭配方塊與實體雙重 Raycast，於首個碰撞點精準止步，絕不穿牆。
 *   2. 顏色為 0x88FF1A1A 半透明紅光，落點繪製高亮 3D 紅點立體光斑。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientLaserRenderer {

    private static final double MAX_LASER_RANGE = 48.0;
    private static final int BEAM_RGB = 0xFF1A1A;
    private static final float BEAM_ALPHA = 0x88 / 255.0f;

    private ClientLaserRenderer() {}

    private record BeamRenderData(Vec3 start, Vec3 end, boolean hitSurface) {}

    @SubscribeEvent
    public static void onRenderLevel(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || mc.player == null) return;

        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getLevelRenderState().cameraRenderState.pos;
        boolean firstPersonLocal = mc.options.getCameraType().isFirstPerson();

        java.util.List<BeamRenderData> beams = new java.util.ArrayList<>();
        for (Player p : level.players()) {
            if (!p.isAlive() || p.isSpectator() || p.isInvisible()) continue;
            if (p != mc.player && p.distanceToSqr(mc.player) > 64.0 * 64.0) continue;

            ItemStack held = p.getMainHandItem();
            if (!GunDataHelper.isNativeGun(held) || !GunDataHelper.isLaserActive(held) || GunDataHelper.isReloading(held)) {
                continue;
            }
            BeamRenderData data = traceBeam(level, p, p == mc.player && firstPersonLocal, pt);
            if (data != null) beams.add(data);
        }
        if (beams.isEmpty()) return;

        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);

        event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.linesTranslucentNoDepthWrite(), (pose, vc) -> {
            for (BeamRenderData b : beams) {
                PgClientCompat.addLine(vc, pose,
                    b.start().x, b.start().y, b.start().z,
                    b.end().x, b.end().y, b.end().z,
                    BEAM_RGB, BEAM_ALPHA, 2.2f);
            }
        });

        event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
            Matrix4f m = pose.pose();
            for (BeamRenderData b : beams) {
                if (b.hitSurface()) {
                    drawLaserDot(vc, m, b.end());
                }
            }
        });

        ps.popPose();
    }

    private static BeamRenderData traceBeam(Level level, Player player, boolean firstPerson, float partialTick) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick).normalize();
        Vec3 worldUp = Math.abs(look.y) > 0.96 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 right = look.cross(worldUp).normalize();
        Vec3 up = right.cross(look).normalize();
        float handSign = com.provinggrounds.ui.ClientGunAnim.mainHandSide(player);

        Vec3 rayEnd = eye.add(look.scale(MAX_LASER_RANGE));
        double bestDist = MAX_LASER_RANGE;
        boolean hit = false;

        BlockHitResult blockHit = level.clip(new ClipContext(
            eye, rayEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            bestDist = blockHit.getLocation().distanceTo(eye);
            rayEnd = blockHit.getLocation();
            hit = true;
        }

        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(bestDist)).inflate(0.75);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, searchBox,
            e -> e != player && e.isAlive() && !e.isSpectator())) {
            AABB box = target.getBoundingBox().inflate(0.05);
            Optional<Vec3> opt = box.clip(eye, rayEnd);
            if (opt.isPresent()) {
                double d = opt.get().distanceTo(eye);
                if (d < bestDist) {
                    bestDist = d;
                    rayEnd = opt.get();
                    hit = true;
                }
            }
        }

        // 稍微往視線反方向退回 0.015 格，防止紅點嵌入方塊幾何發生 Z-fighting
        Vec3 dotPos = hit ? rayEnd.subtract(look.scale(0.015)) : rayEnd;

        Vec3 muzzle;
        com.provinggrounds.gun.WeaponDefinition def = GunDataHelper.resolveWeapon(player.getMainHandItem());
        if (def != null) {
            muzzle = com.provinggrounds.ui.ClientGunAnim.computeWorldSocket(
                player, def.sockets().muzzlePos(), partialTick, firstPerson);
        } else if (firstPerson) {
            float ads = PgWeaponRuntime.adsProgress(player);
            double xOff = handSign * (0.20 * (1.0 - 0.85 * ads));
            double yOff = -0.13 + 0.055 * ads;
            double fwdOff = 0.42;
            muzzle = eye.add(right.scale(xOff)).add(up.scale(yOff)).add(look.scale(fwdOff));
        } else {
            double xOff = handSign * 0.24;
            double yOff = -0.22;
            double fwdOff = 0.58;
            muzzle = eye.add(right.scale(xOff)).add(up.scale(yOff)).add(look.scale(fwdOff));
        }

        if (bestDist < 0.55) {
            muzzle = eye.add(look.scale(0.12));
        }
        return new BeamRenderData(muzzle, dotPos, hit);
    }

    private static void drawLaserDot(VertexConsumer vc, Matrix4f m, Vec3 p) {
        double rOuter = 0.038;
        CuboidRenderUtil.addCuboidBox(vc, m,
            p.x - rOuter, p.y - rOuter, p.z - rOuter,
            p.x + rOuter, p.y + rOuter, p.z + rOuter,
            1.0f, 0.12f, 0.12f, 0.55f);
        double rCore = 0.018;
        CuboidRenderUtil.addCuboidBox(vc, m,
            p.x - rCore, p.y - rCore, p.z - rCore,
            p.x + rCore, p.y + rCore, p.z + rCore,
            1.0f, 0.72f, 0.72f, 0.95f);
    }
}
