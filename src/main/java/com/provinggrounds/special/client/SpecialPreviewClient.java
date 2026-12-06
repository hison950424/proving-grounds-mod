package com.provinggrounds.special.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.ClientGunAim;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialUsePacket;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialPreviewManager;
import com.provinggrounds.special.SpecialPreviewSpec;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialType;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.ui.CuboidRenderUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: SpecialPreviewClient.java
 * 目的: 計畫書 AX-03 / AY-09（只在客戶端）特殊道具「Q 鍵拿取／收起 → 滑鼠右鍵施放」與 3D 長方體範圍預覽：
 *   1. 按一次特殊道具鍵（Q）拿取至特殊欄位手持，第一／三人稱手部皆實際顯示該道具模型；再按一次 Q 收起切回原武器。
 *   2. 準心指定／部署／牆體／投擲類道具手持時於目標處渲染六面封閉 3D 長方體範圍特效（合法青綠色、非法／超距紅色）。
 *   3. 持握期間允許滑鼠滾輪或數字鍵 1～9 隨時切回一般武器並立刻取消；點擊左鍵不誤擊、右鍵（不開門箱）依類型執行施放或長按拔銷鬆手丟出。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class SpecialPreviewClient {

    private record PreviewResult(SpecialPreviewSpec.Profile profile, Vec3 origin, Vec3 target,
                                 @Nullable Vec3 anchor, float yaw, boolean valid) {}

    private static volatile @Nullable SpecialType localPreviewType;
    private static volatile int savedReturnSlot = -1;
    private static volatile boolean pinPulled;
    private static final Map<Integer, SpecialType> REMOTE_PREVIEWS = new ConcurrentHashMap<>();

    static {
        SpecialPreviewManager.setClientPreviewProvider(p -> {
            if (p == null) return null;
            if (p.isLocalPlayer() && localPreviewType != null) return localPreviewType;
            return REMOTE_PREVIEWS.get(p.getId());
        });
        SpecialPreviewManager.setClientPinProvider(p -> p != null && p.isLocalPlayer() && pinPulled);
    }

    private SpecialPreviewClient() {}

    public static boolean isLocalPreviewing() {
        return localPreviewType != null;
    }

    public static boolean isPinPulled() {
        return localPreviewType != null && pinPulled;
    }

    @Nullable
    public static SpecialType localPreviewType() {
        return localPreviewType;
    }

    /** 第三人稱渲染用：取得指定玩家目前正在預瞄的特殊道具模型（非預瞄中回傳 ItemStack.EMPTY）。 */
    public static ItemStack remotePreviewStack(int entityId) {
        SpecialType t = REMOTE_PREVIEWS.get(entityId);
        if (t == null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.getId() == entityId) t = localPreviewType;
        }
        return t == null ? ItemStack.EMPTY : new ItemStack(SpecialRegistry.item(t));
    }

    public static void clear() {
        localPreviewType = null;
        pinPulled = false;
        savedReturnSlot = -1;
        REMOTE_PREVIEWS.clear();
    }

    /** 接收伺服器 PREVIEW_SYNC 同步封包，更新本地與遠端第三人稱手持道具顯示。 */
    public static void applySync(int entityId, int code) {
        SpecialType t = SpecialPreviewSpec.decodeSyncCode(code);
        if (t == null) REMOTE_PREVIEWS.remove(entityId);
        else REMOTE_PREVIEWS.put(entityId, t);

        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getId() == entityId) {
            if (t == null) {
                localPreviewType = null;
                pinPulled = false;
                if (SpecialPreviewSpec.isNormalHotbarSlot(savedReturnSlot) && mc.player.getInventory().selected != savedReturnSlot) {
                    mc.player.getInventory().selected = savedReturnSlot;
                }
                savedReturnSlot = -1;
            } else {
                if (localPreviewType == null) {
                    savedReturnSlot = SpecialPreviewSpec.isNormalHotbarSlot(mc.player.getInventory().selected)
                        ? mc.player.getInventory().selected : 0;
                    pinPulled = false;
                }
                localPreviewType = t;
            }
        }
    }

    /** [AY-09] 按下特殊道具鍵（預設 Q）：拿取道具至特殊欄位手持（已拿取再按 Q 則收起切回原武器；跟進動作直接觸發）。 */
    public static void handleUseKey(LocalPlayer p) {
        if (p == null) return;
        if (localPreviewType == null) {
            ItemStack stack = SpecialSlot.get(p);
            SpecialType type = SpecialItem.typeOf(stack);
            boolean shield = holdingShield(p);
            boolean drone = p.hasEffect(SpecialRegistry.DRONE_CTRL.get());
            if (SpecialPreviewSpec.canHoldWithUseKey(type, SpecialHotbar.pearlFlying, shield, drone)) {
                savedReturnSlot = SpecialPreviewSpec.isNormalHotbarSlot(p.getInventory().selected)
                    ? p.getInventory().selected : 0;
                localPreviewType = type;
                pinPulled = false;
                REMOTE_PREVIEWS.put(p.getId(), type);
                ClientGunAim.cancelForClimb(p);
                p.stopUsingItem();
                PGNetwork.sendToServer(SpecialUsePacket.key());
                return;
            }
            PGNetwork.sendToServer(SpecialUsePacket.key());
            return;
        }
        // 已拿取在手中時，再按 Q ＝ 收起特殊道具並切回原先武器
        int ret = SpecialPreviewSpec.isNormalHotbarSlot(savedReturnSlot) ? savedReturnSlot : p.getInventory().selected;
        cancelFromClient(p, ret);
    }

    /** [AY-09] 滑鼠右鍵施放入口（瞬發／準心指定／部署點擊立即施放；投擲類長按拔銷鬆手丟出）。 */
    private static void handleRightUsePress(LocalPlayer p) {
        if (p == null || localPreviewType == null) return;
        ItemStack stack = SpecialSlot.get(p);
        int usesLeft = SpecialItem.usesLeft(stack);
        if (SpecialPreviewSpec.isThrowableSpecial(localPreviewType, usesLeft, SpecialHotbar.pearlFlying)) {
            if (!pinPulled) {
                pinPulled = true;
                p.playSound(SoundEvents.LEVER_CLICK, 0.55f, 1.45f);
                PGNetwork.sendToServer(SpecialUsePacket.pinStart());
            }
            return;
        }
        confirmRightClickUse(p);
    }

    private static void confirmRightClickUse(LocalPlayer p) {
        if (p == null || localPreviewType == null) return;
        pinPulled = false;
        ItemStack stack = SpecialSlot.get(p);
        int usesLeft = SpecialItem.usesLeft(stack);
        if (SpecialPreviewSpec.requiresAimPreview(localPreviewType, usesLeft, SpecialHotbar.pearlFlying, holdingShield(p),
            p.hasEffect(SpecialRegistry.DRONE_CTRL.get()))) {
            PreviewResult res = computePreview(p, localPreviewType);
            if (!res.valid()) {
                p.displayClientMessage(Component.literal("目標位置超出射程或不合法").withStyle(ChatFormatting.RED), true);
                p.playSound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.75f);
                PGNetwork.sendToServer(SpecialUsePacket.pinCancel());
                return;
            }
        }
        PGNetwork.sendToServer(SpecialUsePacket.confirm());
        int ret = savedReturnSlot;
        localPreviewType = null;
        REMOTE_PREVIEWS.remove(p.getId());
        if (SpecialPreviewSpec.isNormalHotbarSlot(ret)) {
            p.getInventory().selected = ret;
        }
        savedReturnSlot = -1;
    }

    private static void cancelFromClient(LocalPlayer p, int targetHotbarSlot) {
        if (localPreviewType == null) return;
        localPreviewType = null;
        pinPulled = false;
        savedReturnSlot = -1;
        if (p != null) {
            REMOTE_PREVIEWS.remove(p.getId());
            if (SpecialPreviewSpec.isNormalHotbarSlot(targetHotbarSlot)) {
                p.getInventory().selected = targetHotbarSlot;
            }
        }
        if (Minecraft.getInstance().getConnection() != null) {
            PGNetwork.sendToServer(SpecialUsePacket.cancel());
        }
    }

    // ── 單向解鎖與右鍵施放／拔銷輸入攔截 ──

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || localPreviewType == null) return;
        int ret = SpecialPreviewSpec.resolveScrollReturnSlot(savedReturnSlot, event.getScrollDelta());
        event.setCanceled(true);
        cancelFromClient(mc.player, ret);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKeyInput(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || localPreviewType == null) return;
        if (event.getAction() == GLFW.GLFW_PRESS) {
            for (int i = 0; i < 9; i++) {
                if (mc.options.keyHotbarSlots[i].matches(event.getKey(), event.getScanCode())) {
                    cancelFromClient(mc.player, i);
                    return;
                }
            }
            if (mc.options.keyUse.matches(event.getKey(), event.getScanCode())) {
                while (mc.options.keyUse.consumeClick()) {}
                handleRightUsePress(mc.player);
            }
        } else if (event.getAction() == GLFW.GLFW_RELEASE && pinPulled
            && mc.options.keyUse.matches(event.getKey(), event.getScanCode())) {
            while (mc.options.keyUse.consumeClick()) {}
            confirmRightClickUse(mc.player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseButtonPre(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || localPreviewType == null) return;
        if (event.getAction() == GLFW.GLFW_PRESS) {
            for (int i = 0; i < 9; i++) {
                if (mc.options.keyHotbarSlots[i].matchesMouse(event.getButton())) {
                    cancelFromClient(mc.player, i);
                    return;
                }
            }
            if (mc.options.keyAttack.matchesMouse(event.getButton())) {
                event.setCanceled(true);
                while (mc.options.keyAttack.consumeClick()) {}
                return;
            }
            if (mc.options.keyUse.matchesMouse(event.getButton())) {
                event.setCanceled(true);
                while (mc.options.keyUse.consumeClick()) {}
                handleRightUsePress(mc.player);
                return;
            }
        } else if (event.getAction() == GLFW.GLFW_RELEASE && pinPulled
            && mc.options.keyUse.matchesMouse(event.getButton())) {
            event.setCanceled(true);
            while (mc.options.keyUse.consumeClick()) {}
            confirmRightClickUse(mc.player);
        }
    }

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        Minecraft mc = Minecraft.getInstance();
        if (localPreviewType != null && mc.player != null) {
            cancelFromClient(mc.player, SpecialPreviewSpec.isNormalHotbarSlot(savedReturnSlot) ? savedReturnSlot : mc.player.getInventory().selected);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) { clear(); return; }
        if (localPreviewType == null) return;
        SpecialType held = SpecialItem.typeOf(SpecialSlot.get(p));
        if (!p.isAlive() || p.isSpectator() || held != localPreviewType) {
            cancelFromClient(p, SpecialPreviewSpec.isNormalHotbarSlot(savedReturnSlot) ? savedReturnSlot : p.getInventory().selected);
            return;
        }
        while (mc.options.keyUse.consumeClick()) {}
        if (pinPulled && !mc.options.keyUse.isDown() && mc.screen == null) {
            confirmRightClickUse(p);
        }
    }

    // ── 第一人稱手持特殊道具模型渲染（RenderHandEvent） ───────────────────

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        SpecialType type = localPreviewType;
        if (p == null || type == null || p.isInvisible() || WallClimb.isClientClimbing(p.getId())) return;
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            event.setCanceled(true);
            return;
        }
        ItemStack stack = new ItemStack(SpecialRegistry.item(type));
        event.setCanceled(true);
        PoseStack ps = event.getPoseStack();
        boolean right = p.getMainArm() == HumanoidArm.RIGHT;
        float side = right ? 1.0f : -1.0f;
        float bob = Mth.sin((p.tickCount + event.getPartialTick()) * 0.14f) * 0.012f;
        float cockY = pinPulled ? 0.08f : 0.0f;
        float cockZ = pinPulled ? 0.06f : 0.0f;
        ps.pushPose();
        ps.translate(side * 0.50f, -0.44f + bob + cockY, -0.68f + cockZ);
        ps.scale(0.85f, 0.85f, 0.85f);
        mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
            p, stack,
            right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
            !right, ps, event.getMultiBufferSource(), event.getPackedLight());
        ps.popPose();
    }

    // ── 準心落點 3D 長方體範圍特效渲染 ──────────────────────────────────────

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || localPreviewType == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        int usesLeft = SpecialItem.usesLeft(SpecialSlot.get(p));
        if (!SpecialPreviewSpec.requiresAimPreview(localPreviewType, usesLeft, SpecialHotbar.pearlFlying,
            holdingShield(p), p.hasEffect(SpecialRegistry.DRONE_CTRL.get()))) {
            return;
        }

        PreviewResult res = computePreview(p, localPreviewType);
        float r = res.valid() ? 0.16f : 0.94f;
        float g = res.valid() ? 0.94f : 0.22f;
        float b = res.valid() ? 0.63f : 0.22f;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = ps.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        drawPreviewCuboids(buf, m, res, r, g, b);
        BufferUploader.drawWithShader(buf.end());

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        ps.popPose();
    }

    private static void drawPreviewCuboids(BufferBuilder buf, Matrix4f m, PreviewResult res, float r, float g, float b) {
        SpecialPreviewSpec.Profile prof = res.profile();
        Vec3 c = res.target();
        switch (prof.shape()) {
            case ZONE_RING -> drawRingCuboids(buf, m, c, Math.max(0.5, prof.radius()), Math.max(0.45, prof.height()), 0.08, r, g, b, 0.55f);
            case COLUMN_PRISM -> {
                drawRingCuboids(buf, m, c, prof.radius(), prof.height(), 0.08, r, g, b, 0.40f);
                drawRingCuboids(buf, m, c, 0.35, prof.height(), 0.06, r, g, b, 0.55f);
            }
            case DEPLOY_BOX -> {
                double hw = Math.max(0.35, prof.width() * 0.5);
                CuboidRenderUtil.addCuboidBox(buf, m, c.x - hw, c.y, c.z - hw, c.x + hw, c.y + prof.height(), c.z + hw, r, g, b, 0.52f);
                if (prof.radius() > 0.9) {
                    drawRingCuboids(buf, m, c, prof.radius(), 0.35, 0.06, r, g, b, 0.45f);
                }
            }
            case WALL_BOX -> {
                double rad = Math.toRadians(res.yaw());
                double fx = -Math.sin(rad), fz = Math.cos(rad);
                double sx = Math.cos(rad), sz = Math.sin(rad);
                if (prof.width() >= 2.5 && prof.height() <= 3.1) {
                    // 寬 4 高 2 快乾水泥／3x3 黑霧：垂直於視線的立體長方體牆框
                    double halfW = prof.width() * 0.5;
                    Vec3 p0 = new Vec3(c.x - sx * halfW, c.y, c.z - sz * halfW);
                    Vec3 p1 = new Vec3(c.x + sx * halfW, c.y, c.z + sz * halfW);
                    CuboidRenderUtil.addCuboidWallSegment(buf, m, p0.x, p0.z, p1.x, p1.z, c.y, c.y + prof.height(), 0.5, r, g, b, 0.52f, 0.38f, true);
                } else if (prof.maxRange() >= 14.0 && prof.maxRange() <= 16.0) {
                    // 火牆（沿準心延伸 15 格、高 4 格）
                    Vec3 end = c.add(fx * prof.maxRange(), 0, fz * prof.maxRange());
                    CuboidRenderUtil.addCuboidWallSegment(buf, m, c.x, c.z, end.x, end.z, c.y, c.y + prof.height(), 0.14, r, g, b, 0.48f, 0.32f, true);
                } else {
                    // 穿牆術 2x2 / 雪牆路線
                    Vec3 end = c.add(fx * 3.5, 0, fz * 3.5);
                    CuboidRenderUtil.addCuboidWallSegment(buf, m, c.x, c.z, end.x, end.z, c.y, c.y + prof.height(), prof.width() * 0.5, r, g, b, 0.48f, 0.38f, true);
                }
            }
            case BEAM_RAY -> {
                Vec3 from = res.anchor() != null ? res.anchor() : res.origin();
                CuboidRenderUtil.addCuboidBeam(buf, m, from, c, CuboidRenderUtil.STANDARD_BEAM_HALF_WIDTH, r, g, b, 0.78f);
                drawRingCuboids(buf, m, c, Math.max(0.45, prof.radius()), prof.height(), 0.06, r, g, b, 0.55f);
            }
        }
    }

    private static void drawRingCuboids(BufferBuilder buf, Matrix4f m, Vec3 c, double radius, double height,
                                        double halfThick, float r, float g, float b, float alpha) {
        int n = 24;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            double x0 = c.x + Math.cos(a0) * radius, z0 = c.z + Math.sin(a0) * radius;
            double x1 = c.x + Math.cos(a1) * radius, z1 = c.z + Math.sin(a1) * radius;
            CuboidRenderUtil.addCuboidWallSegment(buf, m, x0, z0, x1, z1, c.y + 0.04, c.y + height, halfThick, r, g, b, alpha, alpha * 0.35f, false);
        }
    }

    // ── 準心與彈道落點計算 ──────────────────────────────────────────────────

    private static PreviewResult computePreview(LocalPlayer p, SpecialType type) {
        SpecialPreviewSpec.Profile prof = SpecialPreviewSpec.profileOf(type);
        if (prof == null) {
            return new PreviewResult(new SpecialPreviewSpec.Profile(SpecialPreviewSpec.PreviewShape.DEPLOY_BOX, 4, 1, 1, 1, false),
                p.getEyePosition(), p.position(), null, p.getYRot(), false);
        }
        Level level = p.level();
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle().normalize();

        if (type == SpecialType.FIRE_WALL || type == SpecialType.BLIND_ORB) {
            return new PreviewResult(prof, eye, p.position().add(look.x * 0.6, 0, look.z * 0.6), null, p.getYRot(), true);
        }
        if (type == SpecialType.SMOKE_BURST) {
            return new PreviewResult(prof, eye, p.position(), null, p.getYRot(), true);
        }
        if (type == SpecialType.RECON_MINE || type == SpecialType.LAND_MINE
            || type == SpecialType.FIRE_MINE || type == SpecialType.SHOCK_MINE) {
            return new PreviewResult(prof, eye, p.position(), null, p.getYRot(), p.onGround());
        }
        if (type == SpecialType.FAKE_CRATE_LOW || type == SpecialType.FAKE_CRATE_MID
            || type == SpecialType.FAKE_CRATE_HIGH || type == SpecialType.FAKE_SOUND) {
            Vec3 ahead = Vec3.atBottomCenterOf(p.blockPosition().relative(p.getDirection()));
            return new PreviewResult(prof, eye, ahead, null, p.getYRot(), true);
        }
        if (type == SpecialType.PHASE_TUNNEL) {
            BlockHitResult wallHit = level.clip(new ClipContext(eye, eye.add(look.scale(16.0)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            boolean ok = wallHit.getType() == HitResult.Type.BLOCK
                && wallHit.getLocation().distanceTo(eye) <= prof.maxRange();
            Vec3 at = wallHit.getType() == HitResult.Type.BLOCK ? wallHit.getLocation() : eye.add(look.scale(prof.maxRange()));
            return new PreviewResult(prof, eye, at.subtract(0, 1.0, 0), null, p.getYRot(), ok);
        }

        // 投擲類模擬微幅拋物弧線，其餘用直線準心射線
        Vec3 pos = eye.subtract(0, 0.1, 0);
        Vec3 target = eye.add(look.scale(prof.maxRange()));
        boolean hitBlock = false;
        if (prof.ballisticArc()) {
            Vec3 vel = look.scale(1.3);
            for (int t = 0; t < 40; t++) {
                Vec3 next = pos.add(vel);
                BlockHitResult hit = level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
                if (hit.getType() == HitResult.Type.BLOCK) {
                    target = hit.getLocation();
                    hitBlock = true;
                    break;
                }
                pos = next;
                vel = vel.scale(0.99).add(0, -0.03, 0);
                target = pos;
            }
        } else {
            BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(prof.maxRange())),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK) {
                target = hit.getLocation();
                hitBlock = true;
            }
        }

        boolean valid = target.distanceTo(eye) <= prof.maxRange() + 1.0;
        if (type == SpecialType.CHICKEN_STRIKE || type == SpecialType.THOR_HAMMER || type == SpecialType.THOR_HAMMER_PLUS
            || type == SpecialType.RESKYDIVE_TARGET || type == SpecialType.GRAPPLE_HOOK) {
            valid &= (hitBlock || type != SpecialType.CHICKEN_STRIKE);
        }

        Vec3 anchor = null;
        if (type.isTripwire()) {
            MineEntity firstNode = findPendingTripwireNode(level, p, type);
            if (firstNode != null) {
                anchor = firstNode.position().add(0, 0.1, 0);
                boolean clear = level.clip(new ClipContext(anchor, target.add(0, 0.1, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
                valid &= anchor.distanceTo(target) <= 10.0 && clear;
            }
        }
        return new PreviewResult(prof, eye.add(0, -0.25, 0), target, anchor, p.getYRot(), valid);
    }

    @Nullable
    private static MineEntity findPendingTripwireNode(Level level, LocalPlayer owner, SpecialType type) {
        AABB box = owner.getBoundingBox().inflate(32.0);
        MineEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (MineEntity m : level.getEntitiesOfClass(MineEntity.class, box)) {
            if (!m.isRemoved() && m.mineType() == type && owner.getUUID().equals(m.owner())) {
                double d = m.distanceToSqr(owner);
                if (d < bestDist) {
                    bestDist = d;
                    best = m;
                }
            }
        }
        return best;
    }

    private static boolean holdingShield(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getItem(i).is(SpecialRegistry.SHIELD_HELD.get())) return true;
        }
        return false;
    }
}
