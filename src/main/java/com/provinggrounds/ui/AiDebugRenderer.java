package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.AiDebugPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.List;

/**
 * 檔案: AiDebugRenderer.java
 * 目的: 管理員的 AI 行為監控畫面（只在客戶端）：AI 頭上的狀態文字、綠色尋路折線與節點方塊、
 *       目標連線（紅 = 交戰、黃 = 搜刮）、受困時的紫色警報框。伺服器超過 2 秒沒送資料就不畫。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class AiDebugRenderer {

    private static volatile List<AiDebugPacket.Entry> entries = List.of();
    private static volatile long received;

    private AiDebugRenderer() {}

    public static void set(List<AiDebugPacket.Entry> list) {
        entries = List.copyOf(list);
        received = System.currentTimeMillis();
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        List<AiDebugPacket.Entry> list = entries;
        Minecraft mc = Minecraft.getInstance();
        if (list.isEmpty() || mc.level == null || System.currentTimeMillis() - received > 2000) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (AiDebugPacket.Entry e : list) {
            Entity entity = mc.level.getEntity(e.entityId());
            Vec3 feet = entity != null ? entity.getPosition(event.getPartialTick()) : e.pos();
            Vec3 from = feet.add(0, 0.2, 0);
            int link = e.line2().indexOf(AiDebugPacket.LINK);
            if (link >= 0) { // 隊員 → 指揮官的淡色編隊連線
                try {
                    Entity lead = mc.level.getEntity(Integer.parseInt(e.line2().substring(link + 1)));
                    if (lead != null) line(pose, lines, feet.add(0, 1.0, 0), lead.getPosition(event.getPartialTick()).add(0, 1.0, 0), 0.6f, 0.8f, 1f);
                } catch (NumberFormatException ignored) {
                    // 格式不對就不畫
                }
            }
            for (Vec3 node : e.path()) {
                Vec3 to = node.add(0, 0.2, 0);
                line(pose, lines, from, to, 0.2f, 1f, 0.3f);
                LevelRenderer.renderLineBox(pose, lines, new AABB(to, to).inflate(0.12), 0.2f, 1f, 0.3f, 1f);
                from = to;
            }
            // 正在附身觀看的那一位：不畫從自己眼睛出發的線
            if (e.focusKind() != 0 && entity != mc.getCameraEntity()) {
                boolean combat = e.focusKind() == 1;
                line(pose, lines, feet.add(0, 1.55, 0), e.focus(), 1f, combat ? 0.15f : 0.9f, 0.1f);
            }
            if (e.stuck()) {
                LevelRenderer.renderLineBox(pose, lines, new AABB(feet.x - 0.5, feet.y, feet.z - 0.5, feet.x + 0.5, feet.y + 2.2, feet.z + 0.5),
                    1f, 0.2f, 1f, 1f);
            }
        }
        buffers.endBatch(RenderType.lines());

        Font font = mc.font;
        for (AiDebugPacket.Entry e : list) {
            Entity entity = mc.level.getEntity(e.entityId());
            if (entity != null && entity == mc.getCameraEntity()) continue;
            Vec3 feet = entity != null ? entity.getPosition(event.getPartialTick()) : e.pos();
            pose.pushPose();
            pose.translate(feet.x, feet.y + 2.9, feet.z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(-0.022f, -0.022f, 0.022f);
            Matrix4f m = pose.last().pose();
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
                font.drawInBatch(row, -font.width(row) / 2f, i * 10, color, false, m, buffers,
                    Font.DisplayMode.SEE_THROUGH, 0x60000000, 0xF000F0);
            }
            pose.popPose();
        }
        buffers.endBatch();
        pose.popPose();
    }

    private static void line(PoseStack pose, VertexConsumer out, Vec3 a, Vec3 b, float r, float g, float bl) {
        Vec3 n = b.subtract(a).normalize();
        var last = pose.last();
        out.vertex(last.pose(), (float) a.x, (float) a.y, (float) a.z).color(r, g, bl, 1f)
            .normal(last.normal(), (float) n.x, (float) n.y, (float) n.z).endVertex();
        out.vertex(last.pose(), (float) b.x, (float) b.y, (float) b.z).color(r, g, bl, 1f)
            .normal(last.normal(), (float) n.x, (float) n.y, (float) n.z).endVertex();
    }
}
