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
import net.minecraft.resources.Identifier;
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
 * 目的: 計畫書 v0.52.5 專屬近戰武器第一人稱動態系統：
 *   1. 切刀/切棒專屬戰術拔刀動畫（戰術匕首翻轉鎖握、爪刀指環轉圈、棒球棍扛肩落手）。
 *   2. 3 段輕擊連招獨立軌跡（右斜劈 -> 左上挑反手斬 -> 突刺／重砸），具備清晰起手與收刀頓挫。
 *   3. 右鍵蓄力重擊專屬大動作動畫（含前搖蓄力、爆發揮擊、鏡頭頓挫）。
 *   4. 共用 ClientGunAnim 玩家皮膚手臂＋袖口渲染，確保手腕穩穩握住握把隨動。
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
        // 輕擊中不覆蓋尚未過半的舊揮擊，保留清脆連招節奏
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

    /** 接管近戰武器主手渲染（停用原版千篇一律的揮刀扭曲，改為 3 段輕擊連招／重擊／切刀／手臂同步）。 */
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

        event.setCanceled(true);
        pose.pushPose();
        applyMotionTransform(pose, player, side, style);

        // 基準第一人稱手臂原點（與 Vanilla applyItemArmTransform 一致）
        pose.translate(side * WeaponTransformHelper.ARM_ANCHOR_X, WeaponTransformHelper.ARM_ANCHOR_Y, WeaponTransformHelper.ARM_ANCHOR_Z);

        // 先繪製緊握刀柄／球棒握把的手臂，再於同一座標系繪製 3D 近戰武器模型
        Vector3f palmAnchor = switch (style) {
            case DAGGER -> new Vector3f(side * -0.055f, -0.025f, 0.035f);
            case KARAMBIT -> new Vector3f(side * -0.050f, -0.020f, 0.040f);
            case BASEBALL_BAT -> new Vector3f(side * -0.060f, -0.045f, 0.035f);
        };
        ClientGunAnim.renderMeleeGripArm(player, pose, event.getSubmitNodeCollector(), event.getPackedLight(),
            side, palmAnchor, new WeaponDefinition.Vec3f(-14.0f, 0.0f, 6.0f));

        ItemDisplayContext ctx = side >= 0 ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        PgClientCompat.submitLivingItem(stack, ctx, player, pose, event.getSubmitNodeCollector(), event.getPackedLight());
        pose.popPose();
    }

    private static void applyMotionTransform(PoseStack pose, LocalPlayer player, float side, PgMeleeItem.Style style) {
        long nowMs = System.currentTimeMillis();

        // 1. 步行／衝刺待機擺動
        float sprintMix = player.isSprinting() ? 1.0f : 0.0f;
        if (walkSpeedSmooth > 0.01f) {
            float sx = Mth.sin(walkPhase) * 0.015f * walkSpeedSmooth;
            float sy = (Math.abs(Mth.cos(walkPhase)) - 0.5f) * 0.016f * walkSpeedSmooth;
            pose.translate(side * sx, sy, 0.0f);
            pose.rotate(Axis.ZP.rotationDegrees(side * Mth.sin(walkPhase) * 2.2f * walkSpeedSmooth));
        }
        if (sprintMix > 0.01f) {
            float drop = style == PgMeleeItem.Style.BASEBALL_BAT ? -0.06f : -0.04f;
            pose.translate(side * -0.06f * sprintMix, drop * sprintMix, 0.03f * sprintMix);
            pose.rotate(Axis.XP.rotationDegrees(style == PgMeleeItem.Style.BASEBALL_BAT ? 22.0f : -14.0f));
            pose.rotate(Axis.YP.rotationDegrees(side * 24.0f));
        }

        // 2. 切槍／切刀戰術拔出動畫
        long drawElapsed = nowMs - drawStartMs;
        if (drawElapsed >= 0L && drawElapsed < DRAW_DURATION_MS && activeAnim == AnimKind.NONE) {
            float p = Mth.clamp(drawElapsed / (float) DRAW_DURATION_MS, 0.0f, 1.0f);
            float inv = 1.0f - WeaponTransformHelper.overshootSpring(p, 7.2f, 10.5f);
            switch (style) {
                case KARAMBIT -> {
                    // 指環高速旋轉甩出並鎖定握持
                    float spin = (1.0f - WeaponTransformHelper.snappyStep(p / 0.78f)) * 405.0f;
                    pose.translate(side * (0.10f * inv), -0.34f * inv, 0.12f * inv);
                    pose.rotate(Axis.ZP.rotationDegrees(side * (spin - 18.0f * inv)));
                    pose.rotate(Axis.XP.rotationDegrees(-32.0f * inv));
                }
                case DAGGER -> {
                    // 戰術匕首垂直翻轉鎖刃
                    float flip = (1.0f - WeaponTransformHelper.snappyStep(p / 0.75f)) * 360.0f;
                    pose.translate(side * (0.08f * inv), -0.38f * inv, 0.10f * inv);
                    pose.rotate(Axis.XP.rotationDegrees(flip - 25.0f * inv));
                    pose.rotate(Axis.ZP.rotationDegrees(side * -22.0f * inv));
                }
                case BASEBALL_BAT -> {
                    // 球棒由肩上沉穩下擺至戰術低警戒握持
                    pose.translate(side * (0.14f * inv), 0.28f * inv - 0.14f * WeaponTransformHelper.bell(p, 0.45f, 0.35f), 0.12f * inv);
                    pose.rotate(Axis.XP.rotationDegrees(52.0f * inv));
                    pose.rotate(Axis.ZP.rotationDegrees(side * -42.0f * inv));
                }
            }
            return;
        }

        // 3. 3 段輕擊連招 ＋ 1 段重擊專屬軌跡
        if (activeAnim == AnimKind.NONE) return;
        long elapsed = nowMs - swingStartMs;
        if (elapsed >= swingDurationMs) {
            activeAnim = AnimKind.NONE;
            return;
        }
        float p = Mth.clamp(elapsed / (float) swingDurationMs, 0.0f, 1.0f);

        if (activeAnim == AnimKind.LIGHT) {
            applyLightCombo(pose, side, style, comboIndex, p);
        } else {
            applyHeavyAttack(pose, side, style, p);
        }
    }

    private static void applyLightCombo(PoseStack pose, float side, PgMeleeItem.Style style, int combo, float p) {
        // 前搖快速蓄勢 (0..0.20) -> 高速揮砍弧線 (0.20..0.48) -> 停頓回正 (0.48..1.00)
        float strike;
        if (p < 0.20f) {
            strike = -0.26f * WeaponTransformHelper.snappyStep(p / 0.20f);
        } else if (p < 0.48f) {
            strike = Mth.lerp(WeaponTransformHelper.snappyStep((p - 0.20f) / 0.28f), -0.26f, 1.0f);
        } else {
            strike = 1.0f - WeaponTransformHelper.smooth((p - 0.48f) / 0.52f);
        }
        if (!swingImpactShook && p >= 0.32f) {
            swingImpactShook = true;
            ClientGunInput.triggerCameraMicroShake(0.45f, 0.25f * side * (combo == 1 ? -1.0f : 1.0f), 0.35f * side);
        }

        float heavyScale = style == PgMeleeItem.Style.BASEBALL_BAT ? 1.25f : 1.0f;
        switch (combo) {
            case 0 -> {
                // 第一段：右上至左下斜劈（Diagonal Forehand Slash）
                pose.translate(side * (-0.36f * strike * heavyScale), -0.18f * strike, -0.24f * strike);
                pose.rotate(Axis.YP.rotationDegrees(side * (36.0f * strike)));
                pose.rotate(Axis.ZP.rotationDegrees(side * (56.0f * strike)));
                pose.rotate(Axis.XP.rotationDegrees(-68.0f * strike * heavyScale));
            }
            case 1 -> {
                // 第二段：左至右上挑反手斬（Reverse Backhand Slash）
                pose.translate(side * (0.26f * strike * heavyScale - 0.14f), 0.14f * strike - 0.06f, -0.25f * strike);
                pose.rotate(Axis.YP.rotationDegrees(side * (-44.0f * strike)));
                pose.rotate(Axis.ZP.rotationDegrees(side * (-68.0f * strike)));
                pose.rotate(Axis.XP.rotationDegrees(-54.0f * strike));
            }
            default -> {
                if (style == PgMeleeItem.Style.BASEBALL_BAT) {
                    // 棒球棍第三段：高舉雙手迎頭重砸（Overhead Smash）
                    pose.translate(side * (-0.16f * strike), -0.28f * strike + 0.08f, -0.28f * strike);
                    pose.rotate(Axis.XP.rotationDegrees(-96.0f * strike));
                    pose.rotate(Axis.ZP.rotationDegrees(side * (16.0f * strike)));
                } else {
                    // 匕首／爪刀第三段：極速直刺（Snap Thrust）
                    float thrust = WeaponTransformHelper.bell(p, 0.36f, 0.28f);
                    pose.translate(side * (-0.18f * thrust), 0.05f * thrust, -0.44f * thrust);
                    pose.rotate(Axis.XP.rotationDegrees(-74.0f * thrust));
                    pose.rotate(Axis.ZP.rotationDegrees(side * (18.0f * thrust)));
                }
            }
        }
    }

    private static void applyHeavyAttack(PoseStack pose, float side, PgMeleeItem.Style style, float p) {
        // 重擊兩段張力：蓄力拉弓感 (0..0.34) -> 爆發突進 (0.34..0.56) -> 慣性回位 (0.56..1.00)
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
                // 戰術匕首重擊：向後拉肩蓄力 -> 致命橫貫深刺
                pose.translate(
                    side * (0.12f * windup - 0.22f * burst),
                    0.06f * windup - 0.04f * burst,
                    0.22f * windup - 0.54f * burst
                );
                pose.rotate(Axis.XP.rotationDegrees(26.0f * windup - 82.0f * burst));
                pose.rotate(Axis.ZP.rotationDegrees(side * (-28.0f * windup + 22.0f * burst)));
            }
            case KARAMBIT -> {
                // 爪刀重擊：反手甩環大弧度鉤割
                pose.translate(
                    side * (0.18f * windup - 0.44f * burst),
                    0.12f * windup - 0.16f * burst,
                    0.16f * windup - 0.34f * burst
                );
                pose.rotate(Axis.YP.rotationDegrees(side * (-36.0f * windup + 68.0f * burst)));
                pose.rotate(Axis.ZP.rotationDegrees(side * (-42.0f * windup + 92.0f * burst)));
                pose.rotate(Axis.XP.rotationDegrees(-62.0f * burst));
            }
            case BASEBALL_BAT -> {
                // 棒球棍重擊：高舉拉滿右肩強打 -> 全力橫掃全壘打重擊
                pose.translate(
                    side * (0.24f * windup - 0.52f * burst),
                    0.18f * windup - 0.14f * burst,
                    0.18f * windup - 0.36f * burst
                );
                pose.rotate(Axis.YP.rotationDegrees(side * (-52.0f * windup + 88.0f * burst)));
                pose.rotate(Axis.ZP.rotationDegrees(side * (-62.0f * windup + 78.0f * burst)));
                pose.rotate(Axis.XP.rotationDegrees(22.0f * windup - 58.0f * burst));
            }
        }
    }
}
