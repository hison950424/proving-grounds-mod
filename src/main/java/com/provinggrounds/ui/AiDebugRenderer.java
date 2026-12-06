package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.network.AiDebugPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

import java.util.List;

/**
 * 檔案: AiDebugRenderer.java
 * 目的: 管理員的 AI 行為監控畫面（只在客戶端）：AI 頭上的狀態文字、綠色尋路折線與節點方塊、
 *       目標連線（紅 = 交戰、黃 = 搜刮）、受困時的紫色警報框。伺服器超過 2 秒沒送資料就不畫。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class AiDebugRenderer {

    private static volatile List<AiDebugPacket.Entry> entries = List.of();
    private static volatile long received;

    private AiDebugRenderer() {}

    public static void set(List<AiDebugPacket.Entry> list) {
        entries = List.copyOf(list);
        received = System.currentTimeMillis();
    }

    @SubscribeEvent
    public static void onRender(SubmitCustomGeometryEvent event) {
        List<AiDebugPacket.Entry> list = entries;
        Minecraft mc = Minecraft.getInstance();
        if (list.isEmpty() || mc.level == null || System.currentTimeMillis() - received > 2000) return;
        LevelRenderState lrs = event.getLevelRenderState();
        CameraRenderState crs = lrs.cameraRenderState;
        Vec3 cam = crs.pos;
        float pt = lrs.worldPartialTicks;
        PoseStack pose = event.getPoseStack();
        SubmitNodeCollector collector = event.getSubmitNodeCollector();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        collector.submitCustomGeometry(pose, RenderTypes.lines(), (p, lines) -> {
            for (AiDebugPacket.Entry e : list) {
                Entity entity = mc.level.getEntity(e.entityId());
                Vec3 feet = entity != null ? entity.getPosition(pt) : e.pos();
                Vec3 from = feet.add(0, 0.2, 0);
                int link = e.line2().indexOf(AiDebugPacket.LINK);
                if (link >= 0) { // 隊員 → 指揮官的淡色編隊連線
                    try {
                        Entity lead = mc.level.getEntity(Integer.parseInt(e.line2().substring(link + 1)));
                        if (lead != null) line(p, lines, feet.add(0, 1.0, 0), lead.getPosition(pt).add(0, 1.0, 0), 0x99CCFF);
                    } catch (NumberFormatException ignored) {
                        // 格式不對就不畫
                    }
                }
                for (Vec3 node : e.path()) {
                    Vec3 to = node.add(0, 0.2, 0);
                    line(p, lines, from, to, 0x33FF4D);
                    PgClientCompat.addBoxLines(lines, p, to.x - 0.12, to.y - 0.12, to.z - 0.12,
                        to.x + 0.12, to.y + 0.12, to.z + 0.12, 0x33FF4D, 1f, 2f);
                    from = to;
                }
                // 正在附身觀看的那一位：不畫從自己眼睛出發的線
                if (e.focusKind() != 0 && entity != mc.getCameraEntity()) {
                    boolean combat = e.focusKind() == 1;
                    line(p, lines, feet.add(0, 1.55, 0), e.focus(), combat ? 0xFF261A : 0xFFE61A);
                }
                if (e.stuck()) {
                    PgClientCompat.addBoxLines(lines, p, feet.x - 0.5, feet.y, feet.z - 0.5,
                        feet.x + 0.5, feet.y + 2.2, feet.z + 0.5, 0xFF33FF, 1f, 2f);
                }
            }
        });

        Font font = mc.font;
        for (AiDebugPacket.Entry e : list) {
            Entity entity = mc.level.getEntity(e.entityId());
            if (entity != null && entity == mc.getCameraEntity()) continue;
            Vec3 feet = entity != null ? entity.getPosition(pt) : e.pos();
            pose.pushPose();
            pose.translate(feet.x, feet.y + 2.9, feet.z);
            pose.rotate(crs.orientation);
            pose.scale(-0.022f, -0.022f, 0.022f);
            // line1 可以含換行：第一列是原本的狀態，之後是戰鬥三段式標籤
            String[] head = e.line1().split("\n");
            java.util.List<String> text = new java.util.ArrayList<>();
            text.add(head[0] + (e.stuck() ? " ⚠受困" : ""));
            for (int i = 1; i < head.length; i++) text.add(head[i]);
            text.add(AiDebugPacket.visible(e.line2()));
            text.add(e.line3());
            for (int i = 0; i < text.size(); i++) {
                String row = text.get(i);
                int color = i == 0 ? 0xFFFFE060 : i < head.length ? 0xFF80E0FF : 0xFFFFFFFF;
                collector.submitText(pose, -font.width(row) / 2f, i * 10f,
                    FormattedCharSequence.forward(row, Style.EMPTY),
                    false, Font.DisplayMode.SEE_THROUGH, LightCoordsUtil.FULL_BRIGHT, color, 0x60000000, 0);
            }
            pose.popPose();
        }
        pose.popPose();
    }

    private static void line(PoseStack.Pose p, VertexConsumer out, Vec3 a, Vec3 b, int rgb) {
        PgClientCompat.addLine(out, p, a.x, a.y, a.z, b.x, b.y, b.z, rgb, 1f, 2f);
    }
}
