package com.provinggrounds.mixin;

import com.provinggrounds.client.PgRenderStateKeys;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.Hitbox;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.ChuteSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemUseAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: HumanoidArmsMixin.java
 * 目的: 玩家四肢動畫覆寫（只在客戶端，priority = 1500 確保在原版與 原生槍械 第三人稱持槍之後執行）：
 *   1. 陸地趴下過渡與爬行動畫（swimAmount > 0 且不在水中）：取代原版在水裡的蛙式划水動作，
 *      直接套用 Hitbox.computeLimbPose() 算出的平滑姿勢（含趴下持槍瞄準、趴下低姿匍匐），
 *      讓畫面上的四肢、第二層皮膚（袖子／褲管）與伺服器／F3+B 的 Hitbox 100% 同步。
 *   2. 降落傘打開時雙手舉高抓住傘繩。
 */
@Mixin(value = HumanoidModel.class, priority = 1500)
public abstract class HumanoidArmsMixin<T extends HumanoidRenderState> {

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
    private void provinggrounds$customPose(T state, CallbackInfo ci) {
        if (!(PgRenderStateKeys.resolve(state) instanceof Player p)) return;
        HumanoidModel<?> m = (HumanoidModel<?>) (Object) this;
        boolean chuteOpen = ChuteSyncPacket.isOpen(p.getId()) && !p.onGround() && !p.isInWater();

        // 陸地趴下／站起過渡與爬行，或翻爬前方台階／牆面：直接使用與 Hitbox 相同的算式，徹底消除與 Hitbox 偏差
        float pt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
        float climb = (!p.isInWater() && !p.isFallFlying() && !p.isSleeping()) ? WallClimb.progress(p, pt) : 0.0f;
        if (!p.isInWater() && !p.isFallFlying() && !p.isSleeping() && (state.swimAmount > 0.0001f || climb > 0.0001f)) {
            boolean stowed = WallClimb.isHandsStowed(p, pt);
            boolean holdsGun = !stowed && GunCompat.holdsGun(p);
            float aim = holdsGun ? GunCompat.aimProgress(p) : 0.0f;
            ItemUseAnimation mainUse = (!stowed && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND)
                ? p.getUseItem().getUseAnimation() : ItemUseAnimation.NONE;
            ItemUseAnimation offUse = (!stowed && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.OFF_HAND)
                ? p.getUseItem().getUseAnimation() : ItemUseAnimation.NONE;

            Hitbox.PoseInput input = new Hitbox.PoseInput(
                state.isCrouching,
                false,
                state.swimAmount,
                state.yRot,
                state.xRot,
                state.walkAnimationPos,
                state.walkAnimationSpeed,
                state.swingAnimation,
                p.getMainArm() == HumanoidArm.RIGHT,
                holdsGun,
                aim,
                !stowed && !p.getMainHandItem().isEmpty(),
                !stowed && !p.getOffhandItem().isEmpty(),
                mainUse,
                offUse,
                chuteOpen,
                climb,
                WallClimb.kind(p)
            );
            Hitbox.LimbPose pose = Hitbox.computeLimbPose(input);
            copyToPart(pose.head, m.head);
            copyToPart(pose.body, m.body);
            copyToPart(pose.rightArm, m.rightArm);
            copyToPart(pose.leftArm, m.leftArm);
            copyToPart(pose.rightLeg, m.rightLeg);
            copyToPart(pose.leftLeg, m.leftLeg);
            applyBatteryArmPose(p, m);
            return;
        }

        // 開傘中：雙手舉高抓傘繩（帶輕微風吹晃動）
        if (chuteOpen) {
            float sway = (float) Math.sin(state.ageInTicks * 0.08f) * 0.05f;
            m.rightArm.xRot = (float) Math.PI + 0.15f + sway;
            m.leftArm.xRot = (float) Math.PI + 0.15f - sway;
            m.rightArm.yRot = 0f;
            m.leftArm.yRot = 0f;
            m.rightArm.zRot = 0.35f;
            m.leftArm.zRot = -0.35f;
            return;
        }

        // 站立／蹲下第三人稱戰術姿勢同步（持槍待機／疾跑／開鏡／投擲／治療／近戰揮砍）
        if (!WallClimb.isHandsStowed(p, pt)) {
            var snap = com.provinggrounds.client.ClientTacticalPoseSync.resolveForRender(p, pt);
            if (snap.kind() != com.provinggrounds.core.TacticalThirdPersonPose.PoseKind.NONE) {
                boolean right = p.getMainArm() == HumanoidArm.RIGHT;
                ModelPart mainArm = right ? m.rightArm : m.leftArm;
                ModelPart offArm = right ? m.leftArm : m.rightArm;
                float side = right ? 1.0f : -1.0f;

                var angles = com.provinggrounds.core.TacticalThirdPersonPose.solvePose(
                    snap.kind(), right, m.head.xRot, m.head.yRot,
                    state.walkAnimationPos, state.walkAnimationSpeed,
                    snap.aimProgress(), snap.actionProgress(), state.ageInTicks);

                m.head.xRot = angles.headXRot();
                m.head.yRot = angles.headYRot();
                m.head.zRot = angles.headZRot();
                if (angles.bodyYRot() != 0.0f) {
                    m.body.yRot = angles.bodyYRot();
                }

                mainArm.xRot = angles.mainArmXRot();
                mainArm.yRot = angles.mainArmYRot();
                mainArm.zRot = angles.mainArmZRot();
                offArm.xRot = angles.offArmXRot();
                offArm.yRot = angles.offArmYRot();
                offArm.zRot = angles.offArmZRot();

                var mainStack = p.getMainHandItem();
                if (GunCompat.holdsGun(p) && com.provinggrounds.gun.GunDataHelper.isReloading(mainStack)) {
                    int rem = com.provinggrounds.gun.GunDataHelper.getReloadRemainingTicks(mainStack);
                    int total = Math.max(1, com.provinggrounds.gun.GunDataHelper.getReloadTotalTicks(mainStack));
                    float rp = net.minecraft.util.Mth.clamp((total - rem + pt) / (float) total, 0.0f, 1.0f);
                    float env = net.minecraft.util.Mth.sin(rp * (float) Math.PI);
                    mainArm.zRot = side * (-0.36f * env);
                    mainArm.yRot = side * (0.28f * env) + m.head.yRot;
                    // 副手下沉抓彈匣再上托進彈
                    float dip = net.minecraft.util.Mth.sin(Math.min(1.0f, rp * 1.35f) * (float) Math.PI);
                    offArm.xRot = -0.85f + 0.55f * dip + m.head.xRot * 0.4f;
                    offArm.yRot = side * (0.55f - 0.25f * dip) + m.head.yRot;
                }
                return;
            }
        }
        applyBatteryArmPose(p, m);
    }

    private static void applyBatteryArmPose(Player p, HumanoidModel<?> m) {
        if (!p.isUsingItem() || !(p.getUseItem().getItem() instanceof com.provinggrounds.item.ArmorBatteryItem)) return;
        int elapsed = p.getUseItem().getUseDuration(p) - p.getUseItemRemainingTicks();
        float lift = Math.min(1.0f, Math.max(0.0f, elapsed / 10.0f));
        boolean right = (p.getUsedItemHand() == InteractionHand.MAIN_HAND)
            == (p.getMainArm() == HumanoidArm.RIGHT);
        ModelPart arm = right ? m.rightArm : m.leftArm;
        float wobble = elapsed >= 15 ? (float) Math.sin(elapsed * 0.6f) * 0.045f : 0f;
        float targetX = -1.92f + wobble;
        float targetY = m.head.yRot + (right ? -0.35f : 0.35f);
        float targetZ = right ? -0.52f : 0.52f;
        arm.xRot = arm.xRot + (targetX - arm.xRot) * lift;
        arm.yRot = arm.yRot + (targetY - arm.yRot) * lift;
        arm.zRot = arm.zRot + (targetZ - arm.zRot) * lift;
    }

    private static void copyToPart(Hitbox.PartTransform src, ModelPart dst) {
        dst.x = src.x;
        dst.y = src.y;
        dst.z = src.z;
        dst.xRot = src.xRot;
        dst.yRot = src.yRot;
        dst.zRot = src.zRot;
    }
}
