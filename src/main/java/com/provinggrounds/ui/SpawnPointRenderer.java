package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.admin.AdminTools;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.item.AdminToolItem;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

import java.util.List;

/**
 * 檔案: SpawnPointRenderer.java
 * 目的: 畫出箱子生成點的方框（計畫書 B9，只在客戶端）。可以穿牆看到（關掉深度測試），亮黃色外框；
 *   只畫玩家周圍 spawn_view_range（預設 64）格內的點，點很多時也不掉幀（每幀只送一批線段）。
 *   點位由伺服器只送給按下顯示的那位管理員；登出時清除。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class SpawnPointRenderer {

    private static volatile List<BlockPos> points = List.of();
    private static volatile boolean show;

    private SpawnPointRenderer() {}

    public static void set(boolean visible, List<BlockPos> list) {
        show = visible;
        points = visible ? List.copyOf(list) : List.of();
    }

    public static void clear() {
        set(false, List.of());
        flashPos = null;
    }

    // 剛被刪除的生成點：閃紅框 3 秒（不管有沒有開顯示）
    private static volatile BlockPos flashPos;
    private static volatile long flashUntil;

    public static void flash(BlockPos pos) {
        flashPos = pos;
        flashUntil = System.currentTimeMillis() + 3000;
    }

    @SubscribeEvent
    public static void onRender(SubmitCustomGeometryEvent event) {
        BlockPos fp = flashPos;
        long now = System.currentTimeMillis();
        if (fp != null && now > flashUntil) { flashPos = null; fp = null; }
        List<BlockPos> list = show ? points : List.of();

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        BlockPos aimPlace = null;
        BlockPos aimRemove = null;
        if (player != null && mc.level != null && AdminTools.allowed(player)) {
            if (isHolding(player, AdminToolItem.Tool.SPAWN_PLACER)) {
                aimPlace = AdminTools.raycastPlacePos(player);
            }
            if (isHolding(player, AdminToolItem.Tool.SPAWN_REMOVER)) {
                aimRemove = AdminTools.raycastLootPoint(player, list);
            }
        }

        if (list.isEmpty() && fp == null && aimPlace == null && aimRemove == null) return;
        Vec3 cam = event.getLevelRenderState().cameraRenderState.pos;
        double range;
        try {
            range = PGConfig.SERVER.adminSpawnViewRange.get();
        } catch (IllegalStateException e) {
            range = 64;
        }
        double rangeSq = range * range;

        List<BlockPos> near = new java.util.ArrayList<>();
        for (BlockPos p : list) {
            if (!p.equals(aimRemove) && p.distToCenterSqr(cam) <= rangeSq) near.add(p);
        }
        boolean blink = fp != null && (now / 250) % 2 == 0; // 每 0.25 秒閃一次
        if (near.isEmpty() && !blink && aimPlace == null && aimRemove == null) return;

        PoseStack pose = event.getPoseStack();
        SubmitNodeCollector collector = event.getSubmitNodeCollector();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        // 1) 透視層：周圍黃色生成點 + 紅色準星鎖定刪除預覽框 + 剛刪除閃爍框
        final BlockPos fAimRemove = aimRemove;
        final BlockPos fFp = fp;
        if (!near.isEmpty() || blink || fAimRemove != null) {
            collector.submitCustomGeometry(pose, PgClientCompat.SEE_THROUGH_LINES, (p, vc) -> {
                for (BlockPos bp : near) {
                    PgClientCompat.addBoxLines(vc, p, bp.getX() + 0.05, bp.getY() + 0.05, bp.getZ() + 0.05,
                        bp.getX() + 0.95, bp.getY() + 0.95, bp.getZ() + 0.95, YELLOW_RGB, 0.9f, 2f);
                }
                if (fAimRemove != null) {
                    double x0 = fAimRemove.getX() - 0.08, y0 = fAimRemove.getY() - 0.08, z0 = fAimRemove.getZ() - 0.08;
                    double x1 = fAimRemove.getX() + 1.08, y1 = fAimRemove.getY() + 1.08, z1 = fAimRemove.getZ() + 1.08;
                    PgClientCompat.addBoxLines(vc, p, x0, y0, z0, x1, y1, z1, LOCK_RED_RGB, 1f, 2.5f);
                    crossX(vc, p, x0, y0, z0, x1, z1, LOCK_RED_RGB, 1f);
                    crossX(vc, p, x0, y1, z0, x1, z1, LOCK_RED_RGB, 1f);
                }
                if (blink && fFp != null) {
                    PgClientCompat.addBoxLines(vc, p, fFp.getX() - 0.1, fFp.getY() - 0.1, fFp.getZ() - 0.1,
                        fFp.getX() + 1.1, fFp.getY() + 1.1, fFp.getZ() + 1.1, RED_RGB, 1f, 2.5f);
                }
            });
        }

        // 2) 深度層：準星放置預覽框（新點位亮綠，已有點位橘色提醒）
        if (aimPlace != null) {
            final BlockPos fAimPlace = aimPlace;
            final boolean exists = list.contains(aimPlace);
            collector.submitCustomGeometry(pose, RenderTypes.lines(), (p, vc) -> {
                int rgb = exists ? EXISTS_ORANGE_RGB : PLACE_GREEN_RGB;
                double x0 = fAimPlace.getX() + 0.02, y0 = fAimPlace.getY() + 0.02, z0 = fAimPlace.getZ() + 0.02;
                double x1 = fAimPlace.getX() + 0.98, y1 = fAimPlace.getY() + 0.98, z1 = fAimPlace.getZ() + 0.98;
                PgClientCompat.addBoxLines(vc, p, x0, y0, z0, x1, y1, z1, rgb, 0.95f, 2f);
                crossX(vc, p, x0, y0, z0, x1, z1, rgb, 0.95f);
            });
        }

        pose.popPose();
    }

    private static boolean isHolding(Player p, AdminToolItem.Tool tool) {
        Item item = PGBlocks.ADMIN_TOOLS.get(tool).get();
        ItemStack main = p.getMainHandItem();
        ItemStack off = p.getOffhandItem();
        return main.is(item) || off.is(item);
    }

    private static final int YELLOW_RGB = 0xE8D060;
    private static final int RED_RGB = 0xFF3333;
    private static final int PLACE_GREEN_RGB = 0x40F273;
    private static final int EXISTS_ORANGE_RGB = 0xFF9E26;
    private static final int LOCK_RED_RGB = 0xFF3838;

    private static void crossX(VertexConsumer vc, PoseStack.Pose p, double x0, double y, double z0, double x1, double z1, int rgb, float a) {
        PgClientCompat.addLine(vc, p, x0, y, z0, x1, y, z1, rgb, a, 2f);
        PgClientCompat.addLine(vc, p, x1, y, z0, x0, y, z1, rgb, a, 2f);
    }
}
