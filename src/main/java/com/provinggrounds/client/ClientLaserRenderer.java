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
 * 目的: 計畫書 v0.52.15 真實跟隨槍械朝向＋距離漸變透明戰術紅外線雷射（laser_sight）：
 *   1. 即時抓取槍械模型紅外線發射器 (laser_emitter / 側導軌) 的世界座標與真實槍管前向方向向量進行碰撞，
 *      奔跑擺動、換彈側傾與後座上跳皆真實牽引光束方向。
 *   2. 最大有效距離 MAX_LASER_RANGE = 32.0m（超過截斷），依距離 d 平滑衰減不透明度（0.75f → 0.0f），
 *      落點繪製隨距離淡化的立體紅點光斑。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientLaserRenderer {

    public static final double MAX_LASER_RANGE = 32.0;
    public static final float MAX_BEAM_ALPHA = 0.75f;
    private static final int BEAM_RGB = 0xFF1A1A;
    private static final int BEAM_SEGMENTS = 12;

    private ClientLaserRenderer() {}

    private record BeamRenderData(Vec3 start, Vec3 end, double hitDist, boolean hitSurface) {}

    /** 依距離計算紅外線不透明度：近端 ≈ 0.75f，隨距離平滑淡化至 32.0m 趨近 0.0f。 */
    public static float computeBeamAlphaAtDistance(double distMeters) {
        if (distMeters < 0.0 || distMeters >= MAX_LASER_RANGE) return 0.0f;
        return MAX_BEAM_ALPHA * (float) (1.0 - distMeters / MAX_LASER_RANGE);
    }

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
            if (!GunDataHelper.isNativeGun(held) || !GunDataHelper.isLaserActive(held)) {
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
                Vec3 total = b.end().subtract(b.start());
                double len = total.length();
                if (len < 1.0e-4) continue;
                int segs = Math.max(2, Math.min(BEAM_SEGMENTS, (int) Math.ceil(len / 2.2)));
                for (int i = 0; i < segs; i++) {
                    double t0 = i / (double) segs;
                    double t1 = (i + 1) / (double) segs;
                    double dMid = len * ((t0 + t1) * 0.5);
                    float alpha = computeBeamAlphaAtDistance(dMid);
                    if (alpha <= 0.01f) continue;
                    Vec3 p0 = b.start().add(total.scale(t0));
                    Vec3 p1 = b.start().add(total.scale(t1));
                    PgClientCompat.addLine(vc, pose, p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, BEAM_RGB, alpha, 2.0f);
                }
            }
        });

        event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, vc) -> {
            Matrix4f m = pose.pose();
            for (BeamRenderData b : beams) {
                if (b.hitSurface()) {
                    float dotScale = Math.max(0.15f, computeBeamAlphaAtDistance(b.hitDist()) / MAX_BEAM_ALPHA);
                    drawLaserDot(vc, m, b.end(), dotScale);
                }
            }
        });

        ps.popPose();
    }

    private static BeamRenderData traceBeam(Level level, Player player, boolean firstPerson, float partialTick) {
        com.provinggrounds.gun.WeaponDefinition def = GunDataHelper.resolveWeapon(player.getMainHandItem());
        var ray = com.provinggrounds.ui.ClientGunAnim.computeWorldLaserRay(player, def, partialTick, firstPerson);
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 muzzle = ray.origin();
        Vec3 dir = ray.dir();

        // 若槍口緊貼方塊牆壁（眼睛至槍口間已撞牆），退回撞擊點安全處防止雷射穿牆
        BlockHitResult clipFromEye = level.clip(new ClipContext(
            eye, muzzle, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (clipFromEye.getType() == HitResult.Type.BLOCK) {
            muzzle = clipFromEye.getLocation().subtract(dir.scale(0.03));
        }

        Vec3 rayEnd = muzzle.add(dir.scale(MAX_LASER_RANGE));
        double bestDist = MAX_LASER_RANGE;
        boolean hit = false;

        BlockHitResult blockHit = level.clip(new ClipContext(
            muzzle, rayEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            bestDist = blockHit.getLocation().distanceTo(muzzle);
            rayEnd = blockHit.getLocation();
            hit = true;
        }

        AABB searchBox = new AABB(muzzle, rayEnd).inflate(0.5);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, searchBox,
            e -> e != player && e.isAlive() && !e.isSpectator())) {
            AABB box = target.getBoundingBox().inflate(0.05);
            Optional<Vec3> opt = box.clip(muzzle, rayEnd);
            if (opt.isPresent()) {
                double d = opt.get().distanceTo(muzzle);
                if (d < bestDist) {
                    bestDist = d;
                    rayEnd = opt.get();
                    hit = true;
                }
            }
        }

        // 稍微往反方向退回 0.015 格防止紅點嵌入方塊發生 Z-fighting
        Vec3 dotPos = hit ? rayEnd.subtract(dir.scale(0.015)) : rayEnd;
        return new BeamRenderData(muzzle, dotPos, bestDist, hit);
    }

    private static void drawLaserDot(VertexConsumer vc, Matrix4f m, Vec3 p, float alphaScale) {
        double rOuter = 0.036;
        CuboidRenderUtil.addCuboidBox(vc, m,
            p.x - rOuter, p.y - rOuter, p.z - rOuter,
            p.x + rOuter, p.y + rOuter, p.z + rOuter,
            1.0f, 0.12f, 0.12f, 0.55f * alphaScale);
        double rCore = 0.017;
        CuboidRenderUtil.addCuboidBox(vc, m,
            p.x - rCore, p.y - rCore, p.z - rCore,
            p.x + rCore, p.y + rCore, p.z + rCore,
            1.0f, 0.72f, 0.72f, 0.95f * alphaScale);
    }
}
