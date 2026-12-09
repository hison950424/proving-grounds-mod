package com.provinggrounds.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.mixin.ClientInputAccessor;
import com.provinggrounds.special.PlanGSpecials;
import com.provinggrounds.special.SpecialHooks;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.entity.BoomMelonEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec2;
import net.neoforged.neoforge.client.renderstate.AvatarRenderStateModifier;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;

/**
 * 檔案: PgClientCompat.java
 * 目的: 集中提供 Minecraft 26.3 / NeoForge 26.3 客戶端共用渲染與輸入輔助（Input 修改、RenderState ContextKey、Item/Atlas 提交），避免各客戶端模組重複實作。
 */
public final class PgClientCompat {

    private static final com.google.common.reflect.TypeToken<LivingEntityRenderer<LivingEntity, LivingEntityRenderState, ?>> LIVING_RENDERER_TOKEN =
        new com.google.common.reflect.TypeToken<>() {};

    public static final ContextKey<Float> SCALE_KEY =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_scale"));
    public static final ContextKey<Boolean> BIG_HEAD_KEY =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_big_head"));
    public static final ContextKey<Boolean> REFLECT_SHIELD_KEY =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_reflect_shield"));
    public static final ContextKey<net.minecraft.client.renderer.item.ItemStackRenderState> PARACHUTE_CANOPY_KEY =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_parachute_canopy"));
    public static final ContextKey<net.minecraft.client.renderer.block.BlockModelRenderState> MIMIC_BLOCK_KEY =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_mimic_block"));
    public static final ContextKey<Boolean> HIDDEN_INVISIBLE_KEY =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pg_hidden_invisible"));

    public static final KeyMapping.Category KEY_CATEGORY =
        new KeyMapping.Category(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "provinggrounds"));

    public static final RenderPipeline SEE_THROUGH_QUADS_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pipeline/see_through_quads"))
        .withCull(false)
        .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
        .build();

    public static final RenderType SEE_THROUGH_QUADS = RenderType.create(
        "provinggrounds_see_through_quads",
        RenderSetup.builder(SEE_THROUGH_QUADS_PIPELINE).sortOnUpload().createRenderSetup()
    );

    public static final RenderPipeline SEE_THROUGH_LINES_PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "pipeline/see_through_lines"))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
        .build();

    public static final RenderType SEE_THROUGH_LINES = RenderType.create(
        "provinggrounds_see_through_lines",
        RenderSetup.builder(SEE_THROUGH_LINES_PIPELINE).createRenderSetup()
    );

    private static final BlockDisplayContext MIMIC_DISPLAY_CONTEXT = BlockDisplayContext.create();

    private PgClientCompat() {}

    /** 在 ClientModEvents 註冊 RenderState 修改器，將實體狀態萃取給 26.3 渲染事件使用。 */
    public static void registerRenderStateModifiers(RegisterRenderStateModifiersEvent event) {
        event.registerAvatarEntityModifier(new AvatarRenderStateModifier() {
            @Override
            public <T extends Avatar & ClientAvatarEntity> void accept(T avatar, AvatarRenderState state) {
                float scale = SpecialHooks.scaleOf(avatar);
                if (scale != 1f) state.setRenderData(SCALE_KEY, scale);
                if (SpecialHooks.hasFlag(avatar, PlanGSpecials.FLAG_BIG_HEAD)) {
                    state.setRenderData(BIG_HEAD_KEY, Boolean.TRUE);
                }
                if (avatar.hasEffect(SpecialRegistry.REFLECT_SHIELD)) {
                    state.setRenderData(REFLECT_SHIELD_KEY, Boolean.TRUE);
                }
                if (avatar instanceof Player p && com.provinggrounds.network.ChuteSyncPacket.isOpen(p.getId())
                        && !p.isInvisible() && !com.provinggrounds.ui.ClientSkydive.isLocallyLanded(p)) {
                    ItemStackRenderState chute = new ItemStackRenderState();
                    Minecraft.getInstance().getItemModelResolver().updateForTopItem(
                        chute,
                        new ItemStack(com.provinggrounds.registry.PGBlocks.PARACHUTE_CANOPY.get()),
                        ItemDisplayContext.FIXED,
                        p.level(),
                        null,
                        p.getId());
                    state.setRenderData(PARACHUTE_CANOPY_KEY, chute);
                }
                if (avatar instanceof Player p) {
                    Integer kind = SpecialHooks.CLIENT_MIMIC.get(p.getUUID());
                    if (kind != null) {
                        BlockState bs = switch (kind) {
                            case 1 -> com.provinggrounds.registry.PGBlocks.CRATE_MID.get().defaultBlockState();
                            case 2 -> com.provinggrounds.registry.PGBlocks.CRATE_HIGH.get().defaultBlockState();
                            default -> com.provinggrounds.registry.PGBlocks.CRATE_LOW.get().defaultBlockState();
                        };
                        BlockModelRenderState blockState = new BlockModelRenderState();
                        Minecraft.getInstance().getBlockModelResolver().update(blockState, bs, MIMIC_DISPLAY_CONTEXT);
                        state.setRenderData(MIMIC_BLOCK_KEY, blockState);
                    }
                }
                Player me = Minecraft.getInstance().player;
                if (avatar instanceof Player target && me != null && target != me && target.isInvisible() && target.isInvisibleTo(me)) {
                    state.setRenderData(HIDDEN_INVISIBLE_KEY, Boolean.TRUE);
                }
            }
        });
        event.registerEntityModifier(LIVING_RENDERER_TOKEN, (entity, state) -> {
            // 一定要在這裡寫：NeoForge 在 extractRenderState 之後會清空 RenderData，寫得太早查不到實體
            PgRenderStateKeys.attach(entity, state);
            if ((entity instanceof Villager || entity instanceof BoomMelonEntity)
                    && entity.hasEffect(SpecialRegistry.BIG_HEAD)) {
                state.setRenderData(BIG_HEAD_KEY, Boolean.TRUE);
            }
        });
    }

    /** 讀寫 MC 26.3 ClientInput 的移動向量（x = leftImpulse, y = forwardImpulse）。 */
    public static void setMoveVector(ClientInput input, float leftImpulse, float forwardImpulse) {
        ((ClientInputAccessor) input).pg$setMoveVector(new Vec2(leftImpulse, forwardImpulse));
    }

    /** 清空方向鍵、移動向量，並可選擇強制覆寫 jump / shift / sprint。 */
    public static void clearMovement(ClientInput input, boolean forceNoJump, boolean forceShift, boolean forceNoShift) {
        Input kp = input.keyPresses;
        boolean shift = forceShift || (!forceNoShift && kp.shift());
        boolean jump = !forceNoJump && kp.jump();
        input.keyPresses = new Input(false, false, false, false, jump, shift, false);
        setMoveVector(input, 0f, 0f);
    }

    /** 反轉前後左右與跳躍／潛行輸入（鍵盤進水了）。 */
    public static void invertMovement(ClientInput input) {
        Vec2 mv = input.getMoveVector();
        setMoveVector(input, -mv.x, -mv.y);
        Input kp = input.keyPresses;
        input.keyPresses = new Input(kp.backward(), kp.forward(), kp.right(), kp.left(), kp.shift(), kp.jump(), kp.sprint());
    }

    /** 強制設定 jump / shift / sprint 旗標並維持目前方向鍵與 moveVector。 */
    public static void withActions(ClientInput input, boolean jump, boolean shift, boolean sprint) {
        Input kp = input.keyPresses;
        input.keyPresses = new Input(kp.forward(), kp.backward(), kp.left(), kp.right(), jump, shift, sprint);
    }

    /** 從方塊圖集取得貼圖 Sprite。 */
    public static TextureAtlasSprite blockSprite(Identifier id) {
        return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getSprite(id);
    }

    /** 使用 26.3 ItemModelResolver 提交單一物品渲染（第一／三人稱）。 */
    public static void submitLivingItem(ItemStack stack, ItemDisplayContext ctx, LivingEntity entity,
                                        PoseStack ps, SubmitNodeCollector collector, int lightCoords) {
        ItemStackRenderState state = new ItemStackRenderState();
        Minecraft.getInstance().getItemModelResolver().updateForLiving(state, stack, ctx, entity);
        state.submit(ps, collector, lightCoords, OverlayTexture.NO_OVERLAY, 0);
    }

    /** 使用 26.3 ItemModelResolver 提交無實體綁定的物品渲染。 */
    public static void submitItem(ItemStack stack, ItemDisplayContext ctx, PoseStack ps,
                                  SubmitNodeCollector collector, int lightCoords, int outlineColor) {
        Minecraft mc = Minecraft.getInstance();
        ItemStackRenderState state = new ItemStackRenderState();
        mc.getItemModelResolver().updateForTopItem(state, stack, ctx, mc.level, null, 0);
        state.submit(ps, collector, lightCoords, OverlayTexture.NO_OVERLAY, outlineColor);
    }

    /** 比對滑鼠按鍵與 KeyMapping（MC 26.3）。 */
    public static boolean matchesMouse(KeyMapping mapping, int button) {
        return mapping.matches(InputConstants.Type.MOUSE.getOrCreate(button));
    }

    /** 提交帶有白光全色、OV/Light/Normal 的 3D 貼圖頂點。 */
    public static void texturedVertex(VertexConsumer vc, PoseStack.Pose pose,
                                      float x, float y, float z, float u, float v, int light,
                                      float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z)
            .setColor(255, 255, 255, 255)
            .setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, nx, ny, nz);
    }

    /** 以 MC 26.3 lines format 提交單條 3D 線段（POSITION_COLOR_NORMAL_LINE_WIDTH）。 */
    public static void addLine(VertexConsumer vc, PoseStack.Pose pose,
                               double x0, double y0, double z0, double x1, double y1, double z1,
                               int rgb, float alpha, float width) {
        float dx = (float) (x1 - x0), dy = (float) (y1 - y0), dz = (float) (z1 - z0);
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float nx = len > 1e-6f ? dx / len : 0f, ny = len > 1e-6f ? dy / len : 1f, nz = len > 1e-6f ? dz / len : 0f;
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255, a = Math.round(alpha * 255f);
        vc.addVertex(pose, (float) x0, (float) y0, (float) z0).setColor(r, g, b, a).setNormal(pose, nx, ny, nz).setLineWidth(width);
        vc.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz).setLineWidth(width);
    }

    private static final int[][] BOX_EDGES = {
        { 0, 1 }, { 1, 2 }, { 2, 3 }, { 3, 0 },
        { 4, 5 }, { 5, 6 }, { 6, 7 }, { 7, 4 },
        { 0, 4 }, { 1, 5 }, { 2, 6 }, { 3, 7 }
    };

    /** 提交軸對齊 3D 線框盒（MC 26.3 lines format）。 */
    public static void addBoxLines(VertexConsumer vc, PoseStack.Pose pose,
                                   double x0, double y0, double z0, double x1, double y1, double z1,
                                   int rgb, float alpha, float width) {
        double[][] c = {
            { x0, y0, z0 }, { x1, y0, z0 }, { x1, y0, z1 }, { x0, y0, z1 },
            { x0, y1, z0 }, { x1, y1, z0 }, { x1, y1, z1 }, { x0, y1, z1 }
        };
        for (int[] e : BOX_EDGES) {
            addLine(vc, pose, c[e[0]][0], c[e[0]][1], c[e[0]][2], c[e[1]][0], c[e[1]][1], c[e[1]][2], rgb, alpha, width);
        }
    }
}
