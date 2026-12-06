package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.special.entity.BoomMelonEntity;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.npc.VillagerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;

/**
 * 檔案: BoomMelonRenderer.java
 * 目的: 阿拉花瓜的外觀（只在客戶端）：縮小成一半的村民模型（小村民），空中時頭上畫紅白相間的降落傘與四條傘繩。
 */
public class BoomMelonRenderer extends LivingEntityRenderer<BoomMelonEntity, BoomMelonRenderer.BoomMelonRenderState, VillagerModel> {

    private static final Identifier TEX = Identifier.fromNamespaceAndPath("minecraft", "textures/entity/villager/villager.png");
    private static final Identifier RED = Identifier.fromNamespaceAndPath("minecraft", "block/red_wool");
    private static final Identifier WHITE = Identifier.fromNamespaceAndPath("minecraft", "block/white_wool");

    public BoomMelonRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new VillagerModel(ctx.bakeLayer(ModelLayers.VILLAGER)), 0.25f);
    }

    @Override
    public BoomMelonRenderState createRenderState() {
        return new BoomMelonRenderState();
    }

    @Override
    public void extractRenderState(BoomMelonEntity e, BoomMelonRenderState state, float partialTicks) {
        super.extractRenderState(e, state, partialTicks);
        state.chuteVisible = e.chuteOpen() && !e.onGround() && !e.isInWater();
    }

    @Override
    public Identifier getTextureLocation(BoomMelonRenderState state) { return TEX; }

    @Override
    protected void scale(BoomMelonRenderState state, PoseStack ps) { ps.scale(0.5f, 0.5f, 0.5f); }

    @Override
    public void submit(BoomMelonRenderState state, PoseStack ps, SubmitNodeCollector collector, CameraRenderState camera) {
        super.submit(state, ps, collector, camera);
        if (!state.chuteVisible) return;
        TextureAtlasSprite red = PgClientCompat.blockSprite(RED), white = PgClientCompat.blockSprite(WHITE);
        int light = state.lightCoords;
        collector.submitCustomGeometry(ps, RenderTypes.entityCutout(TextureAtlas.LOCATION_BLOCKS), (pose, vc) -> {
            float y = 1.45f, r = 0.8f;
            // 傘面：3×3 紅白相間的小方片，中央略高
            float c = r * 2f / 3f;
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    float x0 = -r + i * c, z0 = -r + j * c;
                    float h = (i == 1 && j == 1) ? 0.12f : 0f;
                    quad(vc, pose, ((i + j) & 1) == 0 ? red : white, light, x0, y + h, z0, x0 + c, y + h, z0 + c);
                }
            }
            // 四條傘繩（細長直立面片）
            float[][] corners = { { -r, -r }, { r, -r }, { -r, r }, { r, r } };
            for (float[] k : corners) {
                quadV(vc, pose, white, light, k[0], y, k[1], k[0] * 0.05f, 0.75f, k[1] * 0.05f);
            }
        });
    }

    /** 水平方片（雙面）。 */
    private static void quad(VertexConsumer vc, PoseStack.Pose p, TextureAtlasSprite s, int light, float x0, float y, float z0, float x1, float y1, float z1) {
        float u0 = s.getU0(), u1 = s.getU1(), v0 = s.getV0(), v1 = s.getV1();
        for (int side = 0; side < 2; side++) {
            float ny = side == 0 ? 1f : -1f;
            PgClientCompat.texturedVertex(vc, p, x0, y, z0, u0, v0, light, 0f, ny, 0f);
            PgClientCompat.texturedVertex(vc, p, x0, y1, z1, u0, v1, light, 0f, ny, 0f);
            PgClientCompat.texturedVertex(vc, p, x1, y1, z1, u1, v1, light, 0f, ny, 0f);
            PgClientCompat.texturedVertex(vc, p, x1, y, z0, u1, v0, light, 0f, ny, 0f);
        }
    }

    /** 細繩：從 (x, y, z) 拉到 (x2, y2, z2) 的 0.03 寬面片（兩面）。 */
    private static void quadV(VertexConsumer vc, PoseStack.Pose p, TextureAtlasSprite s, int light, float x, float y, float z, float x2, float y2, float z2) {
        float u0 = s.getU0(), u1 = s.getU0() + (s.getU1() - s.getU0()) * 0.1f, v0 = s.getV0(), v1 = s.getV1();
        float w = 0.015f;
        for (int side = 0; side < 2; side++) {
            float nx = side == 0 ? 1f : -1f;
            PgClientCompat.texturedVertex(vc, p, x - w, y, z, u0, v0, light, nx, 0f, 0f);
            PgClientCompat.texturedVertex(vc, p, x2 - w, y2, z2, u0, v1, light, nx, 0f, 0f);
            PgClientCompat.texturedVertex(vc, p, x2 + w, y2, z2, u1, v1, light, nx, 0f, 0f);
            PgClientCompat.texturedVertex(vc, p, x + w, y, z, u1, v0, light, nx, 0f, 0f);
        }
    }

    public static class BoomMelonRenderState extends VillagerRenderState {
        public boolean chuteVisible;
    }
}
