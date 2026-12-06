package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.core.Hitbox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

import java.util.List;

/**
 * 檔案: HitboxDebugRenderer.java
 * 目的: 管理員按 F3＋B 時，繪製精準命中判定的實際動畫部位框（只在客戶端）：
 *   - 頭（紅色）與身體／四肢（黃色）直接使用 Hitbox.computeParts(player, partialTick)，
 *     完整跟隨走路擺動、蹲下、拿物品／舉盾／拉弓、拿 原生槍械 槍械／開鏡、趴下過渡插值與趴下爬行動畫。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class HitboxDebugRenderer {

    private HitboxDebugRenderer() {}

    private static final int[][] EDGES = {
        {0, 1}, {2, 3}, {4, 5}, {6, 7},
        {0, 2}, {1, 3}, {4, 6}, {5, 7},
        {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    @SubscribeEvent
    public static void onRender(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null
            || !mc.player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
            || !mc.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES)) return;
        LevelRenderState lrs = event.getLevelRenderState();
        float pt = lrs.worldPartialTicks;
        Vec3 cam = lrs.cameraRenderState.pos;
        PoseStack ps = event.getPoseStack();
        event.getSubmitNodeCollector().submitCustomGeometry(ps, RenderTypes.lines(), (poseEntry, lines) -> {
            for (Player p : mc.level.players()) {
                if (p == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
                if (p.isSpectator() || p.isPassenger() || p.isFallFlying() || p.isSleeping()) continue;
                Pose pose = p.getPose();
                if (pose != Pose.STANDING && pose != Pose.CROUCHING && pose != Pose.SWIMMING && p.getSwimAmount(pt) <= 0.0001f) continue;
                double x = Mth.lerp(pt, p.xo, p.getX()) - cam.x;
                double y = Mth.lerp(pt, p.yo, p.getY()) - cam.y;
                double z = Mth.lerp(pt, p.zo, p.getZ()) - cam.z;
                List<Hitbox.PartBox> parts = Hitbox.computeParts(p, pt);
                for (Hitbox.PartBox part : parts) {
                    drawPart(lines, poseEntry, x, y, z, part, part.kind() == 5 ? 0xFF4040 : 0xFFE040);
                }
            }
        });
    }

    private static void drawPart(VertexConsumer vc, PoseStack.Pose pose, double ox, double oy, double oz, Hitbox.PartBox p, int rgb) {
        double[][] c = new double[8][];
        int k = 0;
        for (float lx : new float[] { p.minX(), p.maxX() }) {
            for (float ly : new float[] { p.minY(), p.maxY() }) {
                for (float lz : new float[] { p.minZ(), p.maxZ() }) {
                    c[k++] = Hitbox.partToWorld(ox, oy, oz, p, lx, ly, lz);
                }
            }
        }
        for (int[] e : EDGES) {
            double[] a = c[e[0]], bb = c[e[1]];
            PgClientCompat.addLine(vc, pose, a[0], a[1], a[2], bb[0], bb[1], bb[2], rgb, 1f, 2f);
        }
    }
}
