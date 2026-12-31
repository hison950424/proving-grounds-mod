package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.LiftMath;
import com.provinggrounds.lift.LiftPanel;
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
    /** 會動的門板：左整片、右整片、左半片、右半片。 */
    public static final ResourceLocation[] DOOR = {
        new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/elevator_door_left"), new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/elevator_door_right"),
        new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/elevator_door_half_left"), new ResourceLocation(ProvingGroundsMod.MOD_ID, "block/elevator_door_half_right") };
    private static final double DOOR_VIEW = 64;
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
        ClientLift.PanelHit hover = mc.player == null || mc.screen != null ? null : ClientLift.panelHit(mc, mc.player); // 準心正指著的按鈕（畫白色反白）
        for (Lift l : Lifts.all(mc.level)) {
            any |= doors(event, mc, l, ps, buf, cam, partial);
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
                if (c.equals(l.panelCell()) && l.stops().length > 0) panel(mc, ps, buf, cam, l, c, y, light, panel, hover);
            }
        }
        if (any) buf.endBatch();
    }

    /** 面板（背貼牆；樓層字、亮燈、準心反白都在這裡畫，面板本體是靜態模型）。座標單位是 1/16 格，原點在面板左下角，見 LiftPanel。 */
    private static void panel(Minecraft mc, PoseStack ps, MultiBufferSource buf, Vec3 cam, Lift l, BlockPos c, double y, int light,
                              BakedModel model, ClientLift.PanelHit hover) {
        ps.pushPose();
        ps.translate(c.getX() + 0.5 - cam.x, y - cam.y, c.getZ() + 0.5 - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(180 - l.panelSide().toYRot())); // 模型的面板靠北牆、面朝南
        ps.pushPose();
        ps.translate(-0.5, LiftPanel.BOTTOM, -0.5);
        model(mc, ps, buf, model, light);
        ps.popPose();
        ps.translate(0, LiftPanel.BOTTOM, 0);
        double face = -LiftPanel.faceOffset(); // 面板面所在的 z（朝南看得到，viewer 在 z 較大那邊）
        VertexConsumer glow = buf.getBuffer(RenderType.debugQuads());
        int here = l.moving() ? -1 : LiftMath.nearest(l.stops(), l.surface());
        int n = l.stops().length;
        for (int b = 0; b < LiftPanel.COUNT; b++) {
            LiftPanel.Rect r = LiftPanel.rect(b);
            boolean floor = LiftPanel.isFloor(b), exists = floor && b < n;
            int color = 0;
            if (exists && l.lit(l.stops()[b])) color = 0xA0FFBE28;                       // 有人按了：琥珀色
            else if (exists && b == here) color = 0x9040FF70;                            // 電梯停在這一層：綠色
            if (color != 0) quad(ps, glow, r, face + 0.0015, color);
            if (ClientLift.justPressed(l, b)) quad(ps, glow, r, face + 0.0025, 0xB0FFFFFF);
            else if (hover != null && hover.lift() == l && hover.button() == b && (exists || !floor)) quad(ps, glow, r, face + 0.0025, 0x50FFFFFF);
        }
        for (int b = 0; b < n; b++) { // 有這一層才寫數字；沒有的就是空按鈕
            LiftPanel.Rect r = LiftPanel.rect(b);
            boolean on = l.lit(l.stops()[b]) || b == here;
            ps.pushPose();
            ps.translate((r.cx() - LiftPanel.WIDTH / 2) / 16.0, r.cy() / 16.0, face + 0.0035);
            text(mc.font, ps, buf, LiftPanel.label(b), 0.0145f, on ? 0xFF101418 : 0xFFFFFFFF);
            ps.popPose();
        }
        LiftPanel.Rect h = LiftPanel.HEADER;
        ps.translate((h.cx() - LiftPanel.WIDTH / 2) / 16.0, h.cy() / 16.0, face + 0.0035);
        text(mc.font, ps, buf, ClientLift.floorText(l), 0.0175f, l.status() == Lift.Status.OK ? 0xFF7CF0FF : 0xFFFF6A5A);
        ps.popPose();
    }

    /** 在面板面上畫一塊有顏色的方形（單位 1/16 格；z 是面板面往外多少）。 */
    private static void quad(PoseStack ps, VertexConsumer vc, LiftPanel.Rect r, double z, int argb) {
        var m = ps.last().pose();
        float x0 = (float) ((r.x0() - LiftPanel.WIDTH / 2) / 16.0), x1 = (float) ((r.x1() - LiftPanel.WIDTH / 2) / 16.0);
        float y0 = (float) (r.y0() / 16.0), y1 = (float) (r.y1() / 16.0), zz = (float) z;
        int a = argb >>> 24 & 255, red = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        vc.vertex(m, x0, y0, zz).color(red, g, b, a).endVertex();
        vc.vertex(m, x1, y0, zz).color(red, g, b, a).endVertex();
        vc.vertex(m, x1, y1, zz).color(red, g, b, a).endVertex();
        vc.vertex(m, x0, y1, zz).color(red, g, b, a).endVertex();
    }

    /** 正在開關的門：左右門板各自往兩側滑進牆裡。回傳有沒有畫東西。 */
    private static boolean doors(RenderLevelStageEvent event, Minecraft mc, Lift l, PoseStack ps, MultiBufferSource buf, Vec3 cam, float partial) {
        boolean any = false;
        for (Lift.Row r : l.rows()) {
            if (!r.animated() || Vec3.atCenterOf(r.start).distanceToSqr(cam) > DOOR_VIEW * DOOR_VIEW
                || !event.getFrustum().isVisible(new AABB(r.cell(0, 0)).minmax(new AABB(r.cell(r.width - 1, r.height - 1))).inflate(1))) continue;
            any = true;
            float open = r.open(partial);
            double slide = open * open * (3 - 2 * open) * r.width / 2.0;
            Direction left = r.facing.getClockWise();
            BlockPos front = r.start.relative(r.facing);
            for (int i = 0; i < r.width; i++) for (int h = 0; h < r.height; h++) {
                BlockPos c = r.cell(i, h);
                int light = LevelRenderer.getLightColor(mc.level, front.relative(left.getOpposite(), i).above(h));
                boolean middle = r.width % 2 == 1 && i == r.width / 2;
                if (middle || i < r.width / 2) leaf(mc, ps, buf, cam, c, r.facing, left, slide, middle ? 2 : 0, light);
                if (middle || i >= r.width / 2) leaf(mc, ps, buf, cam, c, r.facing, left, -slide, middle ? 3 : 1, light);
            }
        }
        return any;
    }

    private static void leaf(Minecraft mc, PoseStack ps, MultiBufferSource buf, Vec3 cam, BlockPos c, Direction facing, Direction left, double slide, int model, int light) {
        ps.pushPose();
        ps.translate(c.getX() + 0.5 + left.getStepX() * slide - cam.x, c.getY() - cam.y, c.getZ() + 0.5 + left.getStepZ() * slide - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot())); // 模型朝北
        ps.translate(-0.5, 0, -0.5);
        model(mc, ps, buf, mc.getModelManager().getModel(DOOR[model]), light);
        ps.popPose();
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

    private static boolean holds(ItemStack s) { return s.is(PGBlocks.ELEVATOR_ITEM.get()) || s.is(PGBlocks.ELEVATOR_BUTTON_ITEM.get()) || s.is(PGBlocks.ELEVATOR_DOOR_ITEM.get()); }

    private static void hints(RenderLevelStageEvent event, Minecraft mc) {
        var p = mc.player;
        if (!p.isCreative() || mc.options.hideGui || !(holds(p.getMainHandItem()) || holds(p.getOffhandItem()))) return;
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        long now = mc.level.getGameTime();
        boolean door = p.getMainHandItem().is(PGBlocks.ELEVATOR_DOOR_ITEM.get()) || p.getOffhandItem().is(PGBlocks.ELEVATOR_DOOR_ITEM.get());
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
                label(ps, buf, mc.font, camera, new Vec3(shaft.getCenter().x, stops[i] + 0.6, shaft.getCenter().z), LiftMath.label(i) + (l.hasDoor(stops[i]) ? " 停靠（有門）" : " 停靠"), 0xFF80E8FF);
                if (door) box(ps, buf, cam, l.bounds(stops[i], stops[i] + 2).inflate(1, 0, 1), 0xC080FF); // 滑門要放在井道外圍這一圈、這兩格高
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
