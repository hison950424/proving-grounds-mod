package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.gun.WeaponTransformHelper;
import com.provinggrounds.item.PgMeleeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Vector3f;

/**
 * 檔案: ClientMeleeAnim.java
 * 目的: 計畫書 v0.52.7 近戰武器（1.0 原版手臂比例 ＋ 刀柄握持校準 ＋ 共用父節點揮砍）：
 *   1. mainHandGripFor(style) 將主手拳心對齊刀柄／握把中段（Handle Center），確保刀刃完全伸出在拳頭前方、絕不抓在刀刃上。
 *   2. 切刀出鞘、3 段輕擊連招與重擊動畫矩陣統一套用於「主手臂＋近戰武器」共同父節點（ARM_ANCHOR 空間），
 *      確保從切刀第 0 幀與每次揮砍開始，原版 1.0 整隻手臂與拳頭始終緊握刀柄同步揮動。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientMeleeAnim {

    private static final long DRAW_DURATION_MS = 380L;
    private static final long LIGHT_COMBO_WINDOW_MS = 1150L;

    private enum AnimKind { NONE, LIGHT, HEAVY }

    private static int lastSlot = -1;
    private static boolean wasHoldingMelee;
    private static long drawStartMs;

    private static AnimKind activeAnim = AnimKind.NONE;
    private static int comboIndex;
    private static long swingStartMs;
    private static long swingDurationMs = 340L;
    private static long lastLightMs;
    private static boolean swingImpactShook;

    private static float walkPhase;
    private static float walkSpeedSmooth;
    private static long lastFrameNs;

    private ClientMeleeAnim() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            lastSlot = -1;
            wasHoldingMelee = false;
            activeAnim = AnimKind.NONE;
            return;
        }
        int slot = player.getInventory().getSelectedSlot();
        ItemStack held = player.getMainHandItem();
        boolean holdsMelee = held.getItem() instanceof PgMeleeItem;
        if (holdsMelee && (slot != lastSlot || !wasHoldingMelee)) {
            drawStartMs = System.currentTimeMillis();
            activeAnim = AnimKind.NONE;
            comboIndex = 0;
            PgMeleeItem melee = (PgMeleeItem) held.getItem();
            float pitch = switch (melee.style()) {
                case KARAMBIT -> 1.45f;
                case DAGGER -> 1.25f;
                case BASEBALL_BAT -> 0.85f;
            };
            player.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.25f, pitch);
        }
        lastSlot = slot;
        wasHoldingMelee = holdsMelee;
    }

    @SubscribeEvent
    public static void onLightAttackInput(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() != null) return;
        ItemStack held = mc.player.getMainHandItem();
        if (!(held.getItem() instanceof PgMeleeItem melee)) return;

        long now = System.currentTimeMillis();
        if (activeAnim == AnimKind.HEAVY && (now - swingStartMs) < swingDurationMs * 0.72f) return;

        if (now - lastLightMs <= LIGHT_COMBO_WINDOW_MS) {
            comboIndex = (comboIndex + 1) % 3;
        } else {
            comboIndex = 0;
        }
        lastLightMs = now;
        activeAnim = AnimKind.LIGHT;
        swingStartMs = now;
        swingImpactShook = false;
        swingDurationMs = switch (melee.style()) {
            case DAGGER -> 300L;
            case KARAMBIT -> 270L;
            case BASEBALL_BAT -> 430L;
        };
    }

    @SubscribeEvent
    public static void onHeavyMouseInput(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != InputConstants.MOUSE_BUTTON_RIGHT || event.getAction() != InputConstants.PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() != null) return;
        ItemStack held = mc.player.getMainHandItem();
        if (!(held.getItem() instanceof PgMeleeItem melee)) return;
        if (mc.player.getCooldowns().isOnCooldown(held)) return;

        activeAnim = AnimKind.HEAVY;
        swingStartMs = System.currentTimeMillis();
        swingImpactShook = false;
        swingDurationMs = switch (melee.style()) {
            case DAGGER -> 460L;
            case KARAMBIT -> 430L;
            case BASEBALL_BAT -> 620L;
        };
    }

    /**
     * 依各近戰武器 3D 模型（melee_disp: fp_rot=(-14,10,-8), fp_trans=(-1.0,3.6,-0.5), fp_scale=0.82）
     * 實際幾何邊界推算刀柄握持中心點：確保拳心實實在在握在刀柄中段，護手與刀刃完整伸出拳頭前方。
     */
    public static Vector3f mainHandGripFor(PgMeleeItem.Style style, float side) {
        return switch (style) {
            case DAGGER -> new Vector3f(side * -0.088f, -0.008f, 0.020f);
            case KARAMBIT -> new Vector3f(side * -0.080f, 0.045f, 0.014f);
            case BASEBALL_BAT -> new Vector3f(side * -0.088f, -0.005f, 0.018f);
        };
    }

    /** 接管近戰武器主手渲染：單臂原版 1.0 比例 ＋ 手臂與武器共用父節點揮砍出鞘。 */
    public static void onRenderMainHand(RenderHandEvent event, LocalPlayer player, PgMeleeItem.Style style) {
        ItemStack stack = event.getItemStack();
        PoseStack pose = event.getPoseStack();
        float side = ClientGunAnim.mainHandSide(player);

        long nowNs = System.nanoTime();
        double dt = lastFrameNs == 0L ? 0.016 : Math.min(0.05, (nowNs - lastFrameNs) / 1.0e9);
        lastFrameNs = nowNs;

        float rawSpeed = player.onGround()
            ? Mth.clamp((float) player.getDeltaMovement().horizontalDistance() * 5.0f, 0.0f, 1.25f)
            : 0.0f;
        walkSpeedSmooth += (float) ((rawSpeed - walkSpeedSmooth) * Math.min(1.0, dt * 10.0));
        walkPhase = (walkPhase + (float) (dt * (4.4f + walkSpeedSmooth * 6.5f))) % (Mth.TWO_PI * 16.0f);

        Vector3f handleGrip = mainHandGripFor(style, side);

        event.setCanceled(true);
        pose.pushPose();
        // 共同父節點原點位於 ARM_ANCHOR；切刀出鞘、3 段輕擊、重擊全數套於此父節點，帶動手臂與武器整組同步動作
        pose.translate(side * WeaponTransformHelper.ARM_ANCHOR_X, WeaponTransformHelper.ARM_ANCHOR_Y, WeaponTransformHelper.ARM_ANCHOR_Z);
        applySharedMeleeParentTransform(pose, player, side, style, handleGrip);

        // 在同一父節點下：主手臂肩基準位於右／左下緣，拳心鎖定於 handleGrip 刀柄中段
        Vector3f localShoulder = new Vector3f(side * 0.42f, -0.62f, 0.36f);
        ClientGunAnim.renderMeleeGripArm(player, pose, event.getSubmitNodeCollector(), event.getPackedLight(),
            side, new Vector3f(handleGrip), localShoulder);

        ItemDisplayContext ctx = side >= 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        PgClientCompat.submitLivingItem(stack, ctx, player, pose, event.getSubmitNodeCollector(), event.getPackedLight());
        pose.popPose();
    }

    private static void applySharedMeleeParentTransform(PoseStack pose, LocalPlayer player, float side,
                                                        PgMeleeItem.Style style, Vector3f pivot) {
        long nowMs = System.currentTimeMillis();

        // 1. 步行／衝刺擺動
        float sprintMix = player.isSprinting() ? 1.0f : 0.0f;
        if (walkSpeedSmooth > 0.01f) {
            float sx = Mth.sin(walkPhase) * 0.014f * walkSpeedSmooth;
            float sy = (Math.abs(Mth.cos(walkPhase)) - 0.5f) * 0.016f * walkSpeedSmooth;
            pose.translate(side * sx, sy, 0.0f);
            rotateAroundPivot(pose, pivot, 0.0f, 0.0f, side * Mth.sin(walkPhase) * 2.0f * walkSpeedSmooth);
        }
        if (sprintMix > 0.01f) {
            pose.translate(side * (-0.05f * sprintMix), 0.04f * sprintMix, -0.02f * sprintMix);
            rotateAroundPivot(pose, pivot,
                (style == PgMeleeItem.Style.BASEBALL_BAT ? 16.0f : -14.0f) * sprintMix,
                side * (22.0f * sprintMix),
                side * (-12.0f * sprintMix));
        }

        // 2. 切刀出鞘（手臂與武器整組同步從下方戰術抬起並腕部甩出鎖刃）
        long drawElapsed = nowMs - drawStartMs;
        if (drawElapsed >= 0L && drawElapsed < DRAW_DURATION_MS && activeAnim == AnimKind.NONE) {
            float p = Mth.clamp(drawElapsed / (float) DRAW_DURATION_MS, 0.0f, 1.0f);
            float inv = 1.0f - WeaponTransformHelper.overshootSpring(p, 7.6f, 10.8f);
            float flick = WeaponTransformHelper.bell(p, 0.42f, 0.36f);
            pose.translate(side * (0.08f * inv), -0.30f * inv + 0.04f * flick, 0.08f * inv);
            switch (style) {
                case KARAMBIT -> rotateAroundPivot(pose, pivot, -24.0f * inv, side * (-16.0f * inv), side * (36.0f * flick - 24.0f * inv));
                case DAGGER -> rotateAroundPivot(pose, pivot, 28.0f * flick - 36.0f * inv, 0.0f, side * (-22.0f * inv));
                case BASEBALL_BAT -> rotateAroundPivot(pose, pivot, 38.0f * inv, 0.0f, side * (-28.0f * inv));
            }
            return;
        }

        // 3. 3 段輕擊連招與重擊（整條手臂＋拳頭與武器共同父節點揮砍）
        if (activeAnim == AnimKind.NONE) return;
        long elapsed = nowMs - swingStartMs;
        if (elapsed >= swingDurationMs) {
            activeAnim = AnimKind.NONE;
            return;
        }
        float p = Mth.clamp(elapsed / (float) swingDurationMs, 0.0f, 1.0f);

        if (activeAnim == AnimKind.LIGHT) {
            applyLightCombo(pose, side, style, comboIndex, p, pivot);
        } else {
            applyHeavyAttack(pose, side, style, p, pivot);
        }
    }

    private static void applyLightCombo(PoseStack pose, float side, PgMeleeItem.Style style, int combo, float p, Vector3f pivot) {
        float strike;
        if (p < 0.20f) {
            strike = -0.22f * WeaponTransformHelper.snappyStep(p / 0.20f);
        } else if (p < 0.48f) {
            strike = Mth.lerp(WeaponTransformHelper.snappyStep((p - 0.20f) / 0.28f), -0.22f, 1.0f);
        } else {
            strike = 1.0f - WeaponTransformHelper.smooth((p - 0.48f) / 0.52f);
        }
        if (!swingImpactShook && p >= 0.32f) {
            swingImpactShook = true;
            ClientGunInput.triggerCameraMicroShake(0.45f, 0.25f * side * (combo == 1 ? -1.0f : 1.0f), 0.35f * side);
        }

        float reach = style == PgMeleeItem.Style.BASEBALL_BAT ? 1.15f : 1.0f;
        switch (combo) {
            case 0 -> {
                pose.translate(side * (-0.30f * strike * reach), -0.10f * strike, -0.22f * strike);
                rotateAroundPivot(pose, pivot, -58.0f * strike * reach, side * (30.0f * strike), side * (46.0f * strike));
            }
            case 1 -> {
                pose.translate(side * (0.20f * strike * reach - 0.12f), 0.10f * strike - 0.04f, -0.22f * strike);
                rotateAroundPivot(pose, pivot, -48.0f * strike, side * (-36.0f * strike), side * (-54.0f * strike));
            }
            default -> {
                if (style == PgMeleeItem.Style.BASEBALL_BAT) {
                    pose.translate(side * (-0.14f * strike), -0.18f * strike + 0.06f, -0.22f * strike);
                    rotateAroundPivot(pose, pivot, -82.0f * strike, 0.0f, side * (12.0f * strike));
                } else {
                    float thrust = WeaponTransformHelper.bell(p, 0.36f, 0.28f);
                    pose.translate(side * (-0.18f * thrust), 0.04f * thrust, -0.36f * thrust);
                    rotateAroundPivot(pose, pivot, -68.0f * thrust, 0.0f, side * (14.0f * thrust));
                }
            }
        }
    }

    private static void applyHeavyAttack(PoseStack pose, float side, PgMeleeItem.Style style, float p, Vector3f pivot) {
        float windup = WeaponTransformHelper.snappyStep(p / 0.34f) * (1.0f - WeaponTransformHelper.snappyStep((p - 0.34f) / 0.14f));
        float burst = p < 0.34f ? 0.0f
            : (p < 0.56f ? WeaponTransformHelper.snappyStep((p - 0.34f) / 0.22f)
                         : 1.0f - WeaponTransformHelper.smooth((p - 0.56f) / 0.44f));

        if (!swingImpactShook && p >= 0.40f) {
            swingImpactShook = true;
            ClientGunInput.triggerCameraMicroShake(-0.95f, 0.65f * side, 1.15f * side);
        }

        switch (style) {
            case DAGGER -> {
                pose.translate(side * (0.08f * windup - 0.20f * burst), 0.04f * windup - 0.03f * burst, 0.16f * windup - 0.42f * burst);
                rotateAroundPivot(pose, pivot, 22.0f * windup - 74.0f * burst, 0.0f, side * (-20.0f * windup + 16.0f * burst));
            }
            case KARAMBIT -> {
                pose.translate(side * (0.12f * windup - 0.34f * burst), 0.08f * windup - 0.10f * burst, 0.12f * windup - 0.28f * burst);
                rotateAroundPivot(pose, pivot, -56.0f * burst, side * (-28.0f * windup + 52.0f * burst), side * (-32.0f * windup + 72.0f * burst));
            }
            case BASEBALL_BAT -> {
                pose.translate(side * (0.16f * windup - 0.38f * burst), 0.12f * windup - 0.10f * burst, 0.12f * windup - 0.30f * burst);
                rotateAroundPivot(pose, pivot, 18.0f * windup - 52.0f * burst, side * (-38.0f * windup + 68.0f * burst), side * (-44.0f * windup + 62.0f * burst));
            }
        }
    }

    private static void rotateAroundPivot(PoseStack pose, Vector3f pivot, float rxDeg, float ryDeg, float rzDeg) {
        pose.translate(pivot.x, pivot.y, pivot.z);
        if (Math.abs(ryDeg) > 0.01f) pose.rotate(Axis.YP.rotationDegrees(ryDeg));
        if (Math.abs(rzDeg) > 0.01f) pose.rotate(Axis.ZP.rotationDegrees(rzDeg));
        if (Math.abs(rxDeg) > 0.01f) pose.rotate(Axis.XP.rotationDegrees(rxDeg));
        pose.translate(-pivot.x, -pivot.y, -pivot.z);
    }
}
