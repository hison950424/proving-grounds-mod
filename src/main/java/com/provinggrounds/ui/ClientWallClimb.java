package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.compat.ClientGunAim;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WallClimbPacket;
import com.provinggrounds.special.client.ClientPlan9Specials;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 檔案: ClientWallClimb.java
 * 目的: 客戶端「跳躍後再按空白鍵翻爬方塊」輸入偵測、第一人稱雙手撐起與切槍／切刀動畫控制（只在客戶端）：
 *   1. 僅在離地跳躍狀態（!p.onGround()）且非跳傘／趴下／開介面時按下空白鍵 → 偵測前方 ±45° 內不高於頭頂的方塊，觸發翻爬。
 *   2. 攀爬期間於 RenderHandEvent 先向下收起物品並隱藏手持模型，改繪製第一人稱雙手伸前抓牆再撐起的動作。
 *   4. 計畫書 AO：大逃殺以外同樣的按法改成「窺探」懸掛；空白／前進鬆手垂直掉落，後／左／右衝刺彈離；不顯示文字；第一人稱只畫雙手抓牆（AP-12）。
 *   3. 翻上平台瞬間重置原版舉起高度並重播 TACZ 槍械／lrtactical 近戰刀械切出動畫（重新切刀畫面）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientWallClimb {

    static {
        WallClimb.setLocalFinishHandler(p -> {
            if (p instanceof LocalPlayer lp) {
                triggerEquipRaise(Minecraft.getInstance(), lp);
            }
        });
        // 只有大逃殺裡、自己落地存活時能翻爬（大廳、團隊死鬥、佔點、槍王之王按空白鍵只是普通跳躍）
        WallClimb.setClientModeAllowed(p ->
            com.provinggrounds.client.ClientBRState.get().selfState() == com.provinggrounds.client.ClientBRState.SELF_ALIVE);
        // 計畫書 AO：不在大逃殺裡的人改用窺探
        WallClimb.setClientPeekAllowed(p ->
            com.provinggrounds.client.ClientBRState.get().selfState() == com.provinggrounds.client.ClientBRState.SELF_NONE);
    }

    private static boolean jumpWas, forwardWas, backWas, leftWas, rightWas;
    private static Field fMainHeight, fOMainHeight, fOffHeight, fOOffHeight;
    private static boolean heightFieldsReady, heightFieldsFailed;
    private static Method mRenderPlayerArm;
    private static boolean armMethodReady, armMethodFailed;

    private ClientWallClimb() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.getEntity() instanceof LocalPlayer p) || p != mc.player) return;

        boolean jumpDown = mc.screen == null && mc.options.keyJump.isDown();
        boolean jumpPressed = jumpDown && !jumpWas;
        jumpWas = jumpDown;

        boolean backDown = mc.screen == null && mc.options.keyDown.isDown();
        boolean leftDown = mc.screen == null && mc.options.keyLeft.isDown();
        boolean rightDown = mc.screen == null && mc.options.keyRight.isDown();
        boolean backPressed = backDown && !backWas;
        boolean leftPressed = leftDown && !leftWas;
        boolean rightPressed = rightDown && !rightWas;
        backWas = backDown;
        leftWas = leftDown;
        rightWas = rightDown;

        boolean forwardDown = mc.screen == null && mc.options.keyUp.isDown();
        boolean forwardPressed = forwardDown && !forwardWas;
        forwardWas = forwardDown;

        var in = event.getInput();
        if (WallClimb.isPeeking(p)) { // 計畫書 AO：只認「新按下」的鍵（起跳掛邊時本來就按著前進）
            if (jumpPressed || forwardPressed) {
                if (WallClimb.dropClientLocal(p)) PGNetwork.sendToServer(WallClimbPacket.drop());
            } else if (backPressed || leftPressed || rightPressed) {
                float fwd = backDown ? -1.0f : 0.0f;
                float strafe = (leftDown ? 1.0f : 0.0f) - (rightDown ? 1.0f : 0.0f);
                if (fwd == 0.0f && strafe == 0.0f) fwd = -1.0f;
                if (cancelWithDash(p, strafe, fwd)) {
                    in.forwardImpulse = fwd;
                    in.leftImpulse = strafe;
                    in.jumping = false;
                    in.shiftKeyDown = false;
                    return;
                }
            }
            in.forwardImpulse = 0.0f;
            in.leftImpulse = 0.0f;
            in.jumping = false;
            in.shiftKeyDown = false;
            if (p.isUsingItem()) p.stopUsingItem();
            return;
        }
        if (WallClimb.isClientClimbing(p.getId())) {
            boolean cancelTriggered = backPressed || leftPressed || rightPressed
                || (backDown && WallClimb.clientClimbTick(p.getId()) >= 2);
            if (cancelTriggered) {
                float fwd = backDown ? -1.0f : 0.0f;
                float strafe = (leftDown ? 1.0f : 0.0f) - (rightDown ? 1.0f : 0.0f);
                if (fwd == 0.0f && strafe == 0.0f) fwd = -1.0f;
                if (cancelWithDash(p, strafe, fwd)) {
                    in.forwardImpulse = fwd;
                    in.leftImpulse = strafe;
                    in.jumping = false;
                    in.shiftKeyDown = false;
                    return;
                }
            }
            in.forwardImpulse = 0.0f;
            in.leftImpulse = 0.0f;
            in.jumping = false;
            in.shiftKeyDown = false;
            if (p.isUsingItem()) p.stopUsingItem();
            return;
        }

        if (!jumpPressed || mc.screen != null || p.onGround()) return;
        if (isSkydiveActive(p)) return;
        if (ClientProneData.isProne(p.getUUID()) || ClientBRState.get().crawling().contains(p.getUUID())) return;

        WallClimb.ClimbTarget target = WallClimb.findClimbTarget(p);
        if (target == null) target = WallClimb.findPeekTarget(p); // 大逃殺以外
        if (target == null) return;

        in.jumping = false;
        WallClimb.startClientLocal(p, target);
        ClientGunAim.cancelForClimb(p);
        PGNetwork.sendToServer(new WallClimbPacket(target.wallPos(), target.yaw()));
    }

    /** 翻爬取消與窺探脫離共用：依方向鍵（相對目前視角）推離牆面並通知伺服器。 */
    private static boolean cancelWithDash(LocalPlayer p, float strafe, float fwd) {
        double len = Math.hypot(strafe, fwd);
        double nx = strafe / len;
        double nz = fwd / len;
        float rad = p.getYRot() * ((float) Math.PI / 180.0F);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        if (!WallClimb.cancelClientLocal(p, nx * cos - nz * sin, nz * cos + nx * sin)) return false;
        PGNetwork.sendToServer(WallClimbPacket.cancel());
        return true;
    }

    private static boolean isSkydiveActive(LocalPlayer p) {
        byte s = ClientBRState.get().selfState();
        if (s == ClientBRState.SELF_PLANE || s == ClientBRState.SELF_GLIDE
                || s == ClientBRState.SELF_FREEFALL || s == ClientBRState.SELF_CHUTE) {
            return true;
        }
        return ClientPlan9Specials.freeSkydiveState(p.getUUID()) != 0;
    }

    /** 攀爬中第一人稱：前 4 tick（STOW_TICKS）收起手上物品／刀／槍，之後隱藏物品並繪製雙手前抓＋撐起手臂動畫。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !WallClimb.isClientClimbing(p.getId())) return;
        if (WallClimb.isPeeking(p)) { // 窺探：不畫手上物品，只畫雙手抓牆（計畫書 AP-12：翻爬動畫定格在一半）
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND && !p.isInvisible()) {
                renderClimbArms(mc.gameRenderer.itemInHandRenderer, event.getPoseStack(), event.getMultiBufferSource(),
                    event.getPackedLight(), WallClimb.PEEK_ARM_POSE, WallClimb.KIND_PEEK);
            }
            return;
        }

        float pt = event.getPartialTick();
        if (!WallClimb.isHandsStowed(p, pt)) {
            float stow = WallClimb.stowProgress(p, pt);
            if (stow > 0.0f) {
                event.getPoseStack().translate(0.0, -stow * 0.85, 0.0);
            }
            return;
        }

        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND || p.isInvisible()) return;
        renderClimbArms(mc.gameRenderer.itemInHandRenderer, event.getPoseStack(), event.getMultiBufferSource(),
            event.getPackedLight(), WallClimb.progress(p, pt), WallClimb.kind(p));
    }

    private static void renderClimbArms(ItemInHandRenderer renderer, PoseStack ps, MultiBufferSource buf, int light, float t, int kind) {
        if (!ensureArmMethod()) return;
        if (kind == WallClimb.KIND_LOW) {
            // 低牆跨翻：左手快速撐一下牆頂就帶過去（只畫左手），鏡頭前的手往右下掃
            float u = smooth(t);
            float dip = Mth.sin(t * (float) Math.PI);
            ps.pushPose();
            ps.translate(Mth.lerp(u, 0.05f, 0.45f), -0.75f + dip * 0.50f, -0.12f - dip * 0.22f);
            ps.mulPose(Axis.XP.rotationDegrees(Mth.lerp(u, 10.0f, 55.0f)));
            ps.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(u, 6.0f, -32.0f)));
            try {
                mRenderPlayerArm.invoke(renderer, ps, buf, light, 0.0f, 0.0f, HumanoidArm.LEFT);
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
            ps.popPose();
            return;
        }
        if (kind == WallClimb.KIND_HIGH) {
            // 高牆全力攀拉：雙手舉得更高並多拉一次（前 55% 往上扣、往下拉兩段），之後照標準撐起收尾
            ps.pushPose();
            float tug = t < 0.55f ? Mth.sin(t / 0.55f * (float) Math.PI * 2.0f) : 0.0f;
            ps.translate(0.0f, 0.16f * (1.0f - t) + tug * 0.14f, -0.05f * (1.0f - t));
            float remapped = t < 0.55f ? Mth.lerp(t / 0.55f, 0.0f, 0.30f) : Mth.lerp((t - 0.55f) / 0.45f, 0.30f, 1.0f);
            drawSingleClimbArm(renderer, ps, buf, light, remapped, HumanoidArm.LEFT, -1.0f);
            drawSingleClimbArm(renderer, ps, buf, light, remapped, HumanoidArm.RIGHT, 1.0f);
            ps.popPose();
            return;
        }
        drawSingleClimbArm(renderer, ps, buf, light, t, HumanoidArm.LEFT, -1.0f);
        drawSingleClimbArm(renderer, ps, buf, light, t, HumanoidArm.RIGHT, 1.0f);
    }

    private static void drawSingleClimbArm(ItemInHandRenderer renderer, PoseStack ps, MultiBufferSource buf,
                                           int light, float t, HumanoidArm arm, float side) {
        float yOff;
        float zOff;
        float xInward;
        float pitchDeg;
        float yawDeg;
        float rollDeg;
        if (t < 0.25f) {
            // 第一段：雙手快速前伸抬高，明確扣住牆頂邊緣
            float u = smooth(t / 0.25f);
            yOff = Mth.lerp(u, -0.52f, 0.42f);
            zOff = Mth.lerp(u, 0.16f, -0.34f);
            xInward = Mth.lerp(u, 0.06f, -0.14f);
            pitchDeg = Mth.lerp(u, -22.0f, 28.0f);
            yawDeg = Mth.lerp(u, -6.0f, -16.0f);
            rollDeg = Mth.lerp(u, -4.0f, -14.0f);
        } else if (t < 0.78f) {
            // 第二段：雙手用力下壓撐起身體（大幅度往下拉＋手腕外展撐頂）
            float u = smooth((t - 0.25f) / 0.53f);
            yOff = Mth.lerp(u, 0.42f, -0.56f);
            zOff = Mth.lerp(u, -0.34f, -0.04f);
            xInward = -0.14f - Mth.sin(u * (float) Math.PI) * 0.06f;
            pitchDeg = Mth.lerp(u, 28.0f, 68.0f);
            yawDeg = Mth.lerp(u, -16.0f, -22.0f);
            rollDeg = Mth.lerp(u, -14.0f, -24.0f);
        } else {
            // 第三段：推離平台並迅速收手準備切回武器
            float u = smooth((t - 0.78f) / 0.22f);
            yOff = Mth.lerp(u, -0.56f, -0.92f);
            zOff = Mth.lerp(u, -0.04f, 0.20f);
            xInward = Mth.lerp(u, -0.14f, 0.04f);
            pitchDeg = Mth.lerp(u, 68.0f, 12.0f);
            yawDeg = Mth.lerp(u, -22.0f, -8.0f);
            rollDeg = Mth.lerp(u, -24.0f, -6.0f);
        }
        // 左右手微幅交替撐起，增強攀爬出力節奏感
        float stagger = side * Mth.sin(t * ((float) Math.PI * 2.0f)) * 0.055f;

        ps.pushPose();
        ps.translate(side * xInward, yOff + stagger, zOff - stagger * 0.6f);
        ps.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        ps.mulPose(Axis.YP.rotationDegrees(side * yawDeg));
        ps.mulPose(Axis.ZP.rotationDegrees(side * rollDeg));
        try {
            mRenderPlayerArm.invoke(renderer, ps, buf, light, 0.0f, 0.0f, arm);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
        ps.popPose();
    }

    private static float smooth(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return c * c * (3.0f - 2.0f * c);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            jumpWas = false;
            forwardWas = false;
            backWas = false;
            leftWas = false;
            rightWas = false;
            return;
        }
        WallClimb.tickRemoteClients(mc.player != null ? mc.player.getId() : -1);
    }

    private static void triggerEquipRaise(Minecraft mc, LocalPlayer p) {
        resetVanillaHandHeight(mc, p);
        ClientGunAim.triggerItemDraw(p);
    }

    private static void resetVanillaHandHeight(Minecraft mc, LocalPlayer p) {
        if (!ensureHeightFields()) return;
        ItemInHandRenderer renderer = mc.gameRenderer.itemInHandRenderer;
        try {
            if (!p.getMainHandItem().isEmpty()) {
                fMainHeight.setFloat(renderer, 0.0f);
                fOMainHeight.setFloat(renderer, 0.0f);
                renderer.itemUsed(InteractionHand.MAIN_HAND);
            }
            if (!p.getOffhandItem().isEmpty()) {
                fOffHeight.setFloat(renderer, 0.0f);
                fOOffHeight.setFloat(renderer, 0.0f);
                renderer.itemUsed(InteractionHand.OFF_HAND);
            }
        } catch (IllegalAccessException | RuntimeException ignored) {}
    }

    private static boolean ensureHeightFields() {
        if (heightFieldsReady) return true;
        if (heightFieldsFailed) return false;
        try {
            fMainHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109302_");
            fOMainHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109303_");
            fOffHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109304_");
            fOOffHeight = ObfuscationReflectionHelper.findField(ItemInHandRenderer.class, "f_109305_");
            heightFieldsReady = true;
            return true;
        } catch (RuntimeException e) {
            heightFieldsFailed = true;
            ProvingGroundsMod.LOGGER.warn("ItemInHandRenderer height fields unavailable: {}", e.toString());
            return false;
        }
    }

    private static boolean ensureArmMethod() {
        if (armMethodReady) return true;
        if (armMethodFailed) return false;
        try {
            mRenderPlayerArm = ObfuscationReflectionHelper.findMethod(
                ItemInHandRenderer.class, "m_109346_",
                PoseStack.class, MultiBufferSource.class, int.class, float.class, float.class, HumanoidArm.class);
            armMethodReady = true;
            return true;
        } catch (RuntimeException e) {
            armMethodFailed = true;
            ProvingGroundsMod.LOGGER.warn("ItemInHandRenderer.renderPlayerArm unavailable: {}", e.toString());
            return false;
        }
    }
}
