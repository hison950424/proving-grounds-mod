package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.gun.WeaponDefinition;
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
 * 目的: 計畫書 v0.52.6 近戰武器第一人稱單臂動態與握持精修：
 *   1. 全階段僅顯示主手單臂（副手強制隱藏），肩膀深沉於畫面下緣外側、絕對不擋中央視野。
 *   2. 先平移至 ARM_ANCHOR，再以武器「刀柄握把中心 (handlePivot)」為軸心執行轉刀、輕擊 3 段連招與重擊擺動，
 *      徹底根治切刀飛到右上角懸空與刀柄脫離手心之問題。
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

    /** 依各自 3D 模型 display.firstperson_righthand 推算之刀柄握把中心點（於 ARM_ANCHOR 空間內）。 */
    private static Vector3f handlePivotFor(PgMeleeItem.Style style, float side) {
        return switch (style) {
            case DAGGER -> new Vector3f(side * -0.075f, -0.031f, 0.031f);
            case KARAMBIT -> new Vector3f(side * -0.075f, 0.024f, 0.031f);
            case BASEBALL_BAT -> new Vector3f(side * -0.075f, -0.022f, 0.031f);
        };
    }

    /** 接管近戰武器主手渲染：單臂持握、拳心鎖定刀柄、腕心原地轉刀與 3 段輕擊／重擊。 */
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

        Vector3f handlePivot = handlePivotFor(style, side);

        event.setCanceled(true);
        pose.pushPose();
        // 先定位到 ARM_ANCHOR 手部基準點，所有轉動皆以「握把中心 (handlePivot)」為原點，絕不繞鏡頭眼心亂飛
        pose.translate(side * WeaponTransformHelper.ARM_ANCHOR_X, WeaponTransformHelper.ARM_ANCHOR_Y, WeaponTransformHelper.ARM_ANCHOR_Z);
        applyHandMotionAroundPivot(pose, player, side, style, handlePivot);

        // 1. 僅繪製主手單臂，且拳心座標精準貼合各武器刀柄中段
        ClientGunAnim.renderMeleeGripArm(player, pose, event.getSubmitNodeCollector(), event.getPackedLight(),
            side, new Vector3f(handlePivot), new WeaponDefinition.Vec3f(0.0f, 0.0f, 0.0f));

        // 2. 繪製近戰武器本體（切刀動畫時僅讓刀身／爪刀繞手心旋轉出鞘，手臂維持沉穩就位）
        pose.pushPose();
        applyInHandDrawSpin(pose, side, style, handlePivot);
        ItemDisplayContext ctx = side >= 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        PgClientCompat.submitLivingItem(stack, ctx, player, pose, event.getSubmitNodeCollector(), event.getPackedLight());
        pose.popPose();

        pose.popPose();
    }

    private static void applyHandMotionAroundPivot(PoseStack pose, LocalPlayer player, float side,
                                                   PgMeleeItem.Style style, Vector3f pivot) {
        long nowMs = System.currentTimeMillis();

        // 1. 輕快步行／衝刺擺動
        float sprintMix = player.isSprinting() ? 1.0f : 0.0f;
        if (walkSpeedSmooth > 0.01f) {
            float sx = Mth.sin(walkPhase) * 0.012f * walkSpeedSmooth;
            float sy = (Math.abs(Mth.cos(walkPhase)) - 0.5f) * 0.013f * walkSpeedSmooth;
            pose.translate(side * sx, sy, 0.0f);
            rotateAroundPivot(pose, pivot, 0.0f, 0.0f, side * Mth.sin(walkPhase) * 1.8f * walkSpeedSmooth);
        }
        if (sprintMix > 0.01f) {
            pose.translate(side * (-0.04f * sprintMix), -0.05f * sprintMix, 0.02f * sprintMix);
            rotateAroundPivot(pose, pivot,
                (style == PgMeleeItem.Style.BASEBALL_BAT ? 16.0f : -12.0f) * sprintMix,
                side * (18.0f * sprintMix),
                0.0f);
        }

        // 2. 切刀時主手臂僅由下方順滑抬至待命位，不跟著刀身大翻轉
        long drawElapsed = nowMs - drawStartMs;
        if (drawElapsed >= 0L && drawElapsed < DRAW_DURATION_MS && activeAnim == AnimKind.NONE) {
            float p = Mth.clamp(drawElapsed / (float) DRAW_DURATION_MS, 0.0f, 1.0f);
            float inv = 1.0f - WeaponTransformHelper.overshootSpring(p, 7.6f, 10.8f);
            pose.translate(side * (0.03f * inv), -0.22f * inv, 0.06f * inv);
            return;
        }

        // 3. 3 段輕擊連招與重擊（手與刀柄全程同體鎖定揮動）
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

    private static void applyInHandDrawSpin(PoseStack pose, float side, PgMeleeItem.Style style, Vector3f pivot) {
        if (activeAnim != AnimKind.NONE) return;
        long elapsed = System.currentTimeMillis() - drawStartMs;
        if (elapsed < 0L || elapsed >= DRAW_DURATION_MS) return;
        float p = Mth.clamp(elapsed / (float) DRAW_DURATION_MS, 0.0f, 1.0f);
        float spinFrac = 1.0f - WeaponTransformHelper.snappyStep(p / 0.80f);
        switch (style) {
            case KARAMBIT -> rotateAroundPivot(pose, pivot, 0.0f, 0.0f, side * (360.0f * spinFrac));
            case DAGGER -> rotateAroundPivot(pose, pivot, 360.0f * spinFrac, 0.0f, side * (-14.0f * spinFrac));
            case BASEBALL_BAT -> rotateAroundPivot(pose, pivot, 32.0f * spinFrac, 0.0f, side * (-24.0f * spinFrac));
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
                pose.translate(side * (-0.28f * strike * reach), -0.10f * strike, -0.20f * strike);
                rotateAroundPivot(pose, pivot, -58.0f * strike * reach, side * (28.0f * strike), side * (46.0f * strike));
            }
            case 1 -> {
                pose.translate(side * (0.18f * strike * reach - 0.12f), 0.10f * strike - 0.04f, -0.20f * strike);
                rotateAroundPivot(pose, pivot, -48.0f * strike, side * (-34.0f * strike), side * (-54.0f * strike));
            }
            default -> {
                if (style == PgMeleeItem.Style.BASEBALL_BAT) {
                    pose.translate(side * (-0.14f * strike), -0.18f * strike + 0.06f, -0.22f * strike);
                    rotateAroundPivot(pose, pivot, -82.0f * strike, 0.0f, side * (12.0f * strike));
                } else {
                    float thrust = WeaponTransformHelper.bell(p, 0.36f, 0.28f);
                    pose.translate(side * (-0.16f * thrust), 0.04f * thrust, -0.34f * thrust);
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
                pose.translate(side * (0.08f * windup - 0.18f * burst), 0.04f * windup - 0.03f * burst, 0.16f * windup - 0.40f * burst);
                rotateAroundPivot(pose, pivot, 22.0f * windup - 74.0f * burst, 0.0f, side * (-20.0f * windup + 16.0f * burst));
            }
            case KARAMBIT -> {
                pose.translate(side * (0.12f * windup - 0.32f * burst), 0.08f * windup - 0.10f * burst, 0.12f * windup - 0.26f * burst);
                rotateAroundPivot(pose, pivot, -56.0f * burst, side * (-28.0f * windup + 52.0f * burst), side * (-32.0f * windup + 72.0f * burst));
            }
            case BASEBALL_BAT -> {
                pose.translate(side * (0.16f * windup - 0.36f * burst), 0.12f * windup - 0.10f * burst, 0.12f * windup - 0.28f * burst);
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
