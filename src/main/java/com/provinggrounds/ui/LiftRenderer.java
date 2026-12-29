package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.LiftMath;
import com.provinggrounds.lift.Lifts;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 檔案: LiftRenderer.java（第 28 批，只在客戶端）
 * 目的: 畫電梯平台與樓層面板（不走方塊實體繪製：平台會離開底座很遠，容易被剔除），
 *   以及創造模式手持電梯底座或呼叫按鈕時的提示範圍：井道（綠＝淨空、紅＝有障礙）、各層停靠線、障礙物紅框。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class LiftRenderer {

    public static final ResourceLocation PLATFORM = new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/elevator_platform"),
        PANEL = new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/elevator_panel");
    private static final double VIEW = 160, HINT_VIEW = 48;

    private record Scan(long tick, List<BlockPos> blocks) {}
    private static final Map<Lift, Scan> SCANS = new WeakHashMap<>();

    private LiftRenderer() {}

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || Lifts.all(mc.level).isEmpty() && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) platforms(event, mc);
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) hints(event, mc);
    }

    private static void platforms(RenderLevelStageEvent event, Minecraft mc) {
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        BakedModel slab = mc.getModelManager().getModel(PLATFORM), panel = mc.getModelManager().getModel(PANEL);
        float partial = mc.isPaused() ? 1f : event.getPartialTick();
        boolean any = false;
        for (Lift l : Lifts.all(mc.level)) {
            double y = l.surface(partial);
            AABB box = l.bounds(y - LiftMath.SLAB, y + 1.6);
            if (box.getCenter().distanceToSqr(cam) > VIEW * VIEW || !event.getFrustum().isVisible(box)) continue;
            any = true;
            boolean out = y > l.restY() + 0.002; // 收在底座裡時底座自己的頂面就是平台
            for (BlockPos c : l.cells()) {
                int light = LevelRenderer.getLightColor(mc.level, new BlockPos(c.getX(), Mth.floor(y + 0.1), c.getZ()));
                if (out) {
                    ps.pushPose();
                    ps.translate(c.getX() - cam.x, y - LiftMath.SLAB - cam.y, c.getZ() - cam.z);
                    model(mc, ps, buf, slab, light);
                    ps.popPose();
                }
                if (c.equals(l.panelCell()) && l.stops().length > 0) {
                    ps.pushPose();
                    ps.translate(c.getX() + 0.5 - cam.x, y - cam.y, c.getZ() + 0.5 - cam.z);
                    ps.mulPose(Axis.YP.rotationDegrees(180 - l.panelSide().toYRot())); // 模型的面板靠北側、螢幕朝南
                    ps.pushPose();
                    ps.translate(-0.5, 0, -0.5);
                    model(mc, ps, buf, panel, light);
                    ps.popPose();
                    ps.translate(0, 1.2, -0.352);
                    text(mc.font, ps, buf, ClientLift.floorText(l), 0.018f, l.status() == Lift.Status.OK ? 0xFF7CF0FF : 0xFFFF6A5A);
                    ps.popPose();
                }
            }
        }
        if (any) buf.endBatch();
    }

    private static void model(Minecraft mc, PoseStack ps, MultiBufferSource buf, BakedModel m, int light) {
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buf.getBuffer(Sheets.cutoutBlockSheet()), null, m, 1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY);
    }

    /** 在目前位置畫一行置中的字，朝 +z。 */
    static void text(Font font, PoseStack ps, MultiBufferSource buf, String s, float scale, int color) {
        ps.pushPose();
        ps.scale(scale, -scale, scale);
        font.drawInBatch(s, -font.width(s) / 2f, -4, color, false, ps.last().pose(), buf, Font.DisplayMode.POLYGON_OFFSET, 0, 0xF000F0);
        ps.popPose();
    }

    // ── 創造模式提示範圍 ────────────────────────────────────────────────────

    private static boolean holds(ItemStack s) { return s.is(PGBlocks.ELEVATOR_ITEM.get()) || s.is(PGBlocks.ELEVATOR_BUTTON_ITEM.get()); }

    private static void hints(RenderLevelStageEvent event, Minecraft mc) {
        var p = mc.player;
        if (!p.isCreative() || mc.options.hideGui || !(holds(p.getMainHandItem()) || holds(p.getOffhandItem()))) return;
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        long now = mc.level.getGameTime();
        for (Lift l : Lifts.all(mc.level)) {
            AABB shaft = l.bounds(l.baseY() + 1, l.topStop() + 2);
            if (shaft.distanceToSqr(cam) > HINT_VIEW * HINT_VIEW) continue;
            Scan scan = SCANS.get(l);
            if (scan == null || now - scan.tick >= 10 || now < scan.tick) SCANS.put(l, scan = new Scan(now, Lifts.obstacles(l, 64)));
            boolean clear = scan.blocks.isEmpty();
            box(ps, buf, cam, shaft.inflate(0.01), clear ? 0x40FF60 : 0xFF4040);
            for (BlockPos b : scan.blocks) box(ps, buf, cam, new AABB(b).inflate(0.03), 0xFF2020);
            box(ps, buf, cam, shaft.setMaxY(l.baseY() + 1.02).inflate(LiftMath.BUTTON_REACH, 0, LiftMath.BUTTON_REACH), 0xFFD040); // 按鈕要放在這個範圍內
            int[] stops = l.stops();
            for (int i = 0; i < stops.length; i++) {
                box(ps, buf, cam, l.bounds(stops[i], stops[i] + 0.02).inflate(0.04, 0, 0.04), 0x40D0FF);
                label(ps, buf, mc.font, camera, new Vec3(shaft.getCenter().x, stops[i] + 0.6, shaft.getCenter().z), LiftMath.label(i) + " 停靠", 0xFF80E8FF);
            }
            if (stops.length == 0) label(ps, buf, mc.font, camera, shaft.getCenter().add(0, 1.5, 0), "還沒有呼叫按鈕（放在水平 2 格內、地板上第 2 格）", 0xFFFFD040);
            if (!clear) label(ps, buf, mc.font, camera, new Vec3(shaft.getCenter().x, l.baseY() + 2.4, shaft.getCenter().z), "井道有障礙物，電梯不會運行", 0xFFFF6060);
        }
        // 手持按鈕：準心位置放下去會停在哪裡
        if ((p.getMainHandItem().is(PGBlocks.ELEVATOR_BUTTON_ITEM.get()) || p.getOffhandItem().is(PGBlocks.ELEVATOR_BUTTON_ITEM.get()))
            && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos at = mc.level.getBlockState(hit.getBlockPos()).canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
            Lift l = Lifts.forButton(mc.level, at);
            if (l == null) label(ps, buf, mc.font, camera, Vec3.atCenterOf(at), "這裡 2 格內沒有電梯底座", 0xFFFF6060);
            else {
                int stop = LiftMath.stopOfButton(at.getY());
                box(ps, buf, cam, l.bounds(stop - LiftMath.SLAB, stop).inflate(0.02, 0, 0.02), 0xFFFFFF);
                label(ps, buf, mc.font, camera, new Vec3(l.bounds(0, 0).getCenter().x, stop + 0.3, l.bounds(0, 0).getCenter().z), "預計停靠", 0xFFFFFFFF);
            }
        }
        buf.endBatch();
    }

    private static void box(PoseStack ps, MultiBufferSource buf, Vec3 cam, AABB b, int rgb) {
        VertexConsumer vc = buf.getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(ps, vc, b.move(-cam.x, -cam.y, -cam.z), (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, 1f);
    }

    private static void label(PoseStack ps, MultiBufferSource buf, Font font, Camera camera, Vec3 at, String s, int color) {
        Vec3 d = at.subtract(camera.getPosition());
        ps.pushPose();
        ps.translate(d.x, d.y, d.z);
        ps.mulPose(camera.rotation());
        float k = 0.02f * (float) Math.max(1, d.length() / 10);
        ps.scale(-k, -k, k);
        font.drawInBatch(s, -font.width(s) / 2f, 0, color, false, ps.last().pose(), buf, Font.DisplayMode.SEE_THROUGH, 0x60000000, 0xF000F0);
        ps.popPose();
    }
}
