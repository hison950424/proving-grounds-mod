package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.client.anim.BedrockKeyframeAnimator;
import com.provinggrounds.core.MeleeReach;
import com.provinggrounds.gun.WeaponTransformHelper;
import com.provinggrounds.item.PgMeleeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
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

    private static final long DRAW_DURATION_MS = 420L;
    private static final long LIGHT_COMBO_WINDOW_MS = 1150L;
    private static final long HIT_FREEZE_MS = 44L;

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
    private static long hitFreezeUntilMs;
    private static long hitPauseAccumMs;
    private static boolean pendingHeavyHitCheck;
    private static BedrockKeyframeAnimator meleeBedrockAnimator;

    private static float walkPhase;
    private static float walkSpeedSmooth;
    private static long lastFrameNs;

    private ClientMeleeAnim() {}

    /** 丟棄近戰動畫播放器，下次取用時重新載入（F3+T）。 */
    public static void clearBedrockAnimator() {
        meleeBedrockAnimator = null;
    }

    /** 取得近戰通用 Bedrock 關鍵幀播放器（melee_base.animation.json）。 */
    @javax.annotation.Nullable
    public static BedrockKeyframeAnimator bedrockAnimator() {
        if (meleeBedrockAnimator == null) {
            meleeBedrockAnimator = BedrockKeyframeAnimator.loadFromResources("assets/provinggrounds/animations/melee_base.animation.json");
        }
        return meleeBedrockAnimator;
    }

    /** 回傳目前近戰揮砍動畫進度（0..1）；未揮砍時回傳 0。 */
    public static float currentSwingProgress() {
        if (activeAnim == AnimKind.NONE) return 0.0f;
        long elapsed = System.currentTimeMillis() - swingStartMs;
        if (elapsed < 0L || elapsed >= swingDurationMs) return 0.0f;
        return Mth.clamp(elapsed / (float) Math.max(1L, swingDurationMs), 0.0f, 1.0f);
    }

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
            com.provinggrounds.client.ClientSpatialAudio.playOwnWeaponSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.25f, pitch);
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
        hitFreezeUntilMs = 0L;
        hitPauseAccumMs = 0L;
        pendingHeavyHitCheck = false;
        swingDurationMs = switch (melee.style()) {
            case DAGGER -> 300L;
            case KARAMBIT -> 270L;
            case BASEBALL_BAT -> 430L;
        };
    }

    /** 觸發近戰命中瞬間的刀刃頓挫停格與鏡頭微前衝回饋。 */
    public static void triggerHitFeedback(boolean heavy) {
        long now = System.currentTimeMillis();
        hitFreezeUntilMs = now + HIT_FREEZE_MS;
        hitPauseAccumMs += HIT_FREEZE_MS;
        Minecraft mc = Minecraft.getInstance();
        float side = mc.player != null ? ClientGunAnim.mainHandSide(mc.player) : 1.0f;
        ClientGunHudAndAds.triggerForwardCameraPulse(heavy ? 2.5f : 1.4f);
        ClientGunInput.triggerCameraMicroShake(heavy ? -0.95f : -0.45f, 0.25f * side, (heavy ? 0.90f : 0.42f) * side);
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || !event.getEntity().level().isClientSide()) return;
        if (mc.player.getMainHandItem().getItem() instanceof PgMeleeItem) {
            triggerHitFeedback(false);
        }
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
        hitFreezeUntilMs = 0L;
        hitPauseAccumMs = 0L;
        pendingHeavyHitCheck = true;
        swingDurationMs = switch (melee.style()) {
            case DAGGER -> 480L;
            case KARAMBIT -> 450L;
            case BASEBALL_BAT -> 620L;
        };
    }

    /** 出鞘翻轉 Roll 曲線：手腕由 -65° 快速甩回 0° 並帶輕微過衝回彈（p in 0..1）。 */
    public static float computeEquipFlourishRollDeg(float p) {
        float spring = WeaponTransformHelper.overshootSpring(p, 7.2f, 12.2f);
        return -65.0f * (1.0f - spring);
    }

    /** VALORANT 三段輕擊曲線：快起手 → 高速橫越螢幕中央 → 尾段 Ease-Out 減速收刀。 */
    public static float computeLightSweepCurve(float p) {
        float c = Mth.clamp(p, 0.0f, 1.0f);
        if (c < 0.12f) {
            return -0.22f * WeaponTransformHelper.easeOutCubic(c / 0.12f);
        }
        if (c < 0.36f) {
            return Mth.lerp(WeaponTransformHelper.snappyStep((c - 0.12f) / 0.24f), -0.22f, 1.0f);
        }
        return 1.0f - WeaponTransformHelper.easeOutCubic((c - 0.36f) / 0.64f);
    }

    /** 重攻擊曲線：先反手向後蓄力約 0.18s，再爆發前刺，最後 Ease-Out 沉穩回收。 */
    public static float[] computeHeavyWindupAndBurst(float p, long durationMs) {
        float windupEnd = Mth.clamp(180.0f / Math.max(260L, durationMs), 0.28f, 0.42f);
        float hitEnd = windupEnd + 0.20f;
        float windup = WeaponTransformHelper.snappyStep(p / windupEnd)
            * (1.0f - WeaponTransformHelper.snappyStep((p - windupEnd) / 0.14f));
        float burst = p < windupEnd ? 0.0f
            : (p < hitEnd ? WeaponTransformHelper.snappyStep((p - windupEnd) / (hitEnd - windupEnd))
                          : 1.0f - WeaponTransformHelper.easeOutCubic((p - hitEnd) / Math.max(0.05f, 1.0f - hitEnd)));
        return new float[]{windup, burst};
    }

    /**
     * 依各近戰武器 3D 模型實際幾何邊界並遵循通用黃金握持法則（預扣 VANILLA_ARM_HALF_THICKNESS_M = 0.125m ＋
     * 適度穿模 0.020m 包覆刀柄）推算握持基準點，確保拳心緊包刀柄且手臂上表面嚴格低於刀刃與護手。
     */
    public static Vector3f mainHandGripFor(PgMeleeItem.Style style, float side) {
        float yComp = -ClientGunAnim.SLIM_ARM_HALF_THICKNESS_M + 0.020f;
        return switch (style) {
            case DAGGER -> new Vector3f(side * -0.088f, -0.008f + yComp * 0.45f, 0.020f);
            case KARAMBIT -> new Vector3f(side * -0.080f, 0.045f + yComp * 0.45f, 0.014f);
            case BASEBALL_BAT -> new Vector3f(side * -0.088f, -0.005f + yComp * 0.45f, 0.018f);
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

        BedrockKeyframeAnimator anim = bedrockAnimator();
        if (anim != null) {
            if (activeAnim == AnimKind.HEAVY) {
                anim.transitionTo(BedrockKeyframeAnimator.State.MELEE_HEAVY);
            } else if (activeAnim == AnimKind.LIGHT) {
                anim.transitionTo(switch (comboIndex) {
                    case 0 -> BedrockKeyframeAnimator.State.MELEE_COMBO_1;
                    case 1 -> BedrockKeyframeAnimator.State.MELEE_COMBO_2;
                    default -> BedrockKeyframeAnimator.State.MELEE_COMBO_3;
                });
            } else if ((System.currentTimeMillis() - drawStartMs) < DRAW_DURATION_MS) {
                anim.transitionTo(BedrockKeyframeAnimator.State.EQUIP);
            }
            anim.advance((float) dt);
        }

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

        // 2. VALORANT 風格出鞘翻轉（S 型弧線上挑 ＋ Roll -65° -> 0° 過衝甩回，爪刀另帶 360° 繞指環旋）
        long drawElapsed = nowMs - drawStartMs;
        if (drawElapsed >= 0L && drawElapsed < DRAW_DURATION_MS && activeAnim == AnimKind.NONE) {
            float p = Mth.clamp(drawElapsed / (float) DRAW_DURATION_MS, 0.0f, 1.0f);
            float spring = WeaponTransformHelper.overshootSpring(p, 7.2f, 12.2f);
            float inv = 1.0f - spring;
            float flick = WeaponTransformHelper.bell(p, 0.38f, 0.36f);
            float sCurveX = Mth.sin(p * Mth.PI * 1.35f) * 0.055f * (1.0f - p);
            float wristRoll = computeEquipFlourishRollDeg(p);
            pose.translate(side * (0.14f * inv - sCurveX), -0.35f * inv + 0.065f * flick, 0.12f * inv);
            switch (style) {
                case KARAMBIT -> {
                    float spin = (1.0f - WeaponTransformHelper.easeOutCubic(Math.min(1.0f, p / 0.72f))) * 360.0f;
                    rotateAroundPivot(pose, pivot, -28.0f * inv + 14.0f * flick, side * (-22.0f * inv), side * (spin * 0.45f + wristRoll));
                }
                case DAGGER -> rotateAroundPivot(pose, pivot, 34.0f * flick - 40.0f * inv, side * (-16.0f * inv), side * wristRoll);
                case BASEBALL_BAT -> rotateAroundPivot(pose, pivot, 44.0f * inv - 10.0f * flick, side * (-14.0f * inv), side * wristRoll);
            }
            return;
        }

        // 3. 3 段輕擊連招與重擊（含命中停格微頓挫）
        if (activeAnim == AnimKind.NONE) return;
        long effectiveElapsed;
        if (nowMs < hitFreezeUntilMs) {
            effectiveElapsed = Math.max(0L, (hitFreezeUntilMs - HIT_FREEZE_MS) - swingStartMs - Math.max(0L, hitPauseAccumMs - HIT_FREEZE_MS));
        } else {
            effectiveElapsed = nowMs - swingStartMs - hitPauseAccumMs;
        }
        if (effectiveElapsed >= swingDurationMs) {
            activeAnim = AnimKind.NONE;
            pendingHeavyHitCheck = false;
            return;
        }
        float p = Mth.clamp(effectiveElapsed / (float) Math.max(1L, swingDurationMs), 0.0f, 1.0f);

        if (activeAnim == AnimKind.LIGHT) {
            applyLightCombo(pose, side, style, comboIndex, p, pivot);
        } else {
            applyHeavyAttack(pose, side, style, p, pivot);
        }
    }

    private static void applyLightCombo(PoseStack pose, float side, PgMeleeItem.Style style, int combo, float p, Vector3f pivot) {
        // VALORANT 三段流暢弧線：極快起手 → 高速掠過準星中央 → 尾段 Ease-Out 減速收刀
        float strike = computeLightSweepCurve(p);
        if (!swingImpactShook && p >= 0.22f) {
            swingImpactShook = true;
            float yawKick = combo == 1 ? -0.44f : (combo == 2 ? 0.14f : 0.42f);
            float rollKick = combo == 1 ? -0.52f : (combo == 2 ? 0.20f : 0.54f);
            ClientGunInput.triggerCameraMicroShake(combo == 2 ? -0.62f : 0.52f, yawKick * side, rollKick * side);
            checkLookGlassHitFeedback(false);
        }

        float reach = style == PgMeleeItem.Style.BASEBALL_BAT ? 1.18f : 1.0f;
        switch (combo) {
            case 0 -> {
                // 第 1 刀：右上 → 左下強勁對角下斜劈（高速橫掠過中心，尾段柔停）
                pose.translate(side * (0.10f - 0.44f * strike * reach), 0.08f - 0.26f * strike, -0.30f * strike);
                rotateAroundPivot(pose, pivot, -68.0f * strike * reach, side * (40.0f * strike), side * (58.0f * strike));
            }
            case 1 -> {
                // 第 2 刀：順勢左下 → 右上高速反手挑斬
                pose.translate(side * (-0.28f + 0.52f * strike * reach), -0.14f + 0.28f * strike, -0.28f * strike);
                rotateAroundPivot(pose, pivot, -56.0f * strike, side * (-46.0f * strike), side * (-64.0f * strike));
            }
            default -> {
                // 第 3 刀：正手向前突刺（匕首/爪刀）或正中壓頂重砸（球棒）
                if (style == PgMeleeItem.Style.BASEBALL_BAT) {
                    pose.translate(side * (-0.16f * strike), 0.10f - 0.34f * strike, -0.28f * strike);
                    rotateAroundPivot(pose, pivot, -94.0f * strike, side * (8.0f * strike), side * (16.0f * strike));
                } else {
                    float pull = p < 0.12f ? WeaponTransformHelper.easeOutCubic(p / 0.12f) : 0.0f;
                    float thrust = Math.max(0.0f, strike);
                    pose.translate(side * (-0.20f * thrust + 0.05f * pull), 0.04f * thrust, 0.08f * pull - 0.48f * thrust);
                    rotateAroundPivot(pose, pivot, -78.0f * thrust, side * (6.0f * thrust), side * (26.0f * thrust));
                }
            }
        }
    }

    private static void applyHeavyAttack(PoseStack pose, float side, PgMeleeItem.Style style, float p, Vector3f pivot) {
        // VALORANT 右鍵重擊：約 0.18s 反手向後拉滿蓄力 → 高速前刺 → 尾段 Ease-Out 回收
        float[] wb = computeHeavyWindupAndBurst(p, swingDurationMs);
        float windup = wb[0];
        float burst = wb[1];

        if (!swingImpactShook && p >= 0.42f) {
            swingImpactShook = true;
            ClientGunInput.triggerCameraMicroShake(-1.18f, 0.85f * side, 1.38f * side);
            if (pendingHeavyHitCheck) {
                pendingHeavyHitCheck = false;
                checkHeavyTargetHitFeedback();
            }
        }

        switch (style) {
            case DAGGER -> {
                pose.translate(side * (0.14f * windup - 0.24f * burst), 0.08f * windup - 0.05f * burst, 0.24f * windup - 0.54f * burst);
                rotateAroundPivot(pose, pivot, 30.0f * windup - 86.0f * burst, side * (12.0f * burst), side * (-30.0f * windup + 24.0f * burst));
            }
            case KARAMBIT -> {
                pose.translate(side * (0.18f * windup - 0.38f * burst), 0.11f * windup - 0.12f * burst, 0.20f * windup - 0.42f * burst);
                rotateAroundPivot(pose, pivot, 18.0f * windup - 68.0f * burst, side * (-36.0f * windup + 60.0f * burst), side * (-42.0f * windup + 80.0f * burst));
            }
            case BASEBALL_BAT -> {
                pose.translate(side * (0.22f * windup - 0.44f * burst), 0.14f * windup - 0.14f * burst, 0.20f * windup - 0.40f * burst);
                rotateAroundPivot(pose, pivot, 26.0f * windup - 66.0f * burst, side * (-46.0f * windup + 76.0f * burst), side * (-54.0f * windup + 70.0f * burst));
            }
        }
    }

    private static void checkLookGlassHitFeedback(boolean heavy) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.hitResult == null) return;
        if (mc.hitResult.getType() == HitResult.Type.BLOCK
            && mc.hitResult.getLocation().distanceTo(mc.player.getEyePosition()) <= MeleeReach.REACH + 0.5) {
            if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr) {
                var st = mc.level.getBlockState(bhr.getBlockPos());
                if (com.provinggrounds.data.BlockLedger.isMeleeBreakable(st)) {
                    triggerHitFeedback(heavy);
                }
            }
        }
    }

    private static void checkHeavyTargetHitFeedback() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle();
        Vec3 end = eye.add(look.scale(MeleeReach.REACH + 0.5));
        AABB box = mc.player.getBoundingBox().expandTowards(look.scale(MeleeReach.REACH + 0.5)).inflate(0.5);
        EntityHitResult ehr = ProjectileUtil.getEntityHitResult(mc.player, eye, end, box,
            e -> !e.isSpectator() && e.isPickable() && e != mc.player && MeleeReach.within(mc.player, e, 0.1),
            MeleeReach.REACH * MeleeReach.REACH + 1.0);
        if (ehr != null) {
            triggerHitFeedback(true);
        } else {
            checkLookGlassHitFeedback(true);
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
