package com.provinggrounds.mixin;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.Hitbox;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.network.ChuteSyncPacket;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.UseAnim;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: HumanoidArmsMixin.java
 * 目的: 玩家四肢動畫覆寫（只在客戶端，priority = 1500 確保在原版與 TACZ 第三人稱持槍之後執行）：
 *   1. 陸地趴下過渡與爬行動畫（swimAmount > 0 且不在水中）：取代原版在水裡的蛙式划水動作，
 *      直接套用 Hitbox.computeLimbPose() 算出的平滑姿勢（含趴下持槍瞄準、趴下低姿匍匐），
 *      讓畫面上的四肢、第二層皮膚（袖子／褲管）與伺服器／F3+B 的 Hitbox 100% 同步。
 *   2. 降落傘打開時雙手舉高抓住傘繩。
 */
@Mixin(value = HumanoidModel.class, priority = 1500)
public abstract class HumanoidArmsMixin {

    @Inject(method = {
        "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
        "m_6973_(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V"
    }, at = @At("TAIL"), remap = false)
    private void provinggrounds$customPose(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                           float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player p)) return;
        HumanoidModel<?> m = (HumanoidModel<?>) (Object) this;
        boolean chuteOpen = (ChuteSyncPacket.isOpen(p.getId()) && !p.onGround() && !p.isInWater()) || com.provinggrounds.core.Zipline.visualRiding(p); // 滑索：同樣雙手舉過頭（第 26 批）

        // 陸地趴下／站起過渡與爬行，或翻爬前方台階／牆面：直接使用與 Hitbox 相同的算式，徹底消除與 Hitbox 偏差
        float pt = net.minecraft.client.Minecraft.getInstance().getFrameTime();
        float climb = (!p.isInWater() && !p.isFallFlying() && !p.isSleeping()) ? WallClimb.progress(p, pt) : 0.0f;
        if (!p.isInWater() && !p.isFallFlying() && !p.isSleeping() && (m.swimAmount > 0.0001f || climb > 0.0001f)) {
            boolean stowed = Hitbox.handsStowedForManeuver(p, pt);
            boolean holdsGun = !stowed && GunCompat.holdsGun(p);
            float aim = holdsGun ? GunCompat.aimProgress(p) : 0.0f;
            UseAnim mainUse = (!stowed && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND)
                ? p.getUseItem().getUseAnimation() : UseAnim.NONE;
            UseAnim offUse = (!stowed && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.OFF_HAND)
                ? p.getUseItem().getUseAnimation() : UseAnim.NONE;

            Hitbox.PoseInput input = new Hitbox.PoseInput(
                m.crouching,
                false,
                m.swimAmount,
                netHeadYaw,
                headPitch,
                limbSwing,
                limbSwingAmount,
                m.attackTime,
                p.getMainArm() == HumanoidArm.RIGHT,
                holdsGun,
                aim,
                !stowed && !p.getMainHandItem().isEmpty(),
                !stowed && !p.getOffhandItem().isEmpty(),
                mainUse,
                offUse,
                chuteOpen,
                climb,
                WallClimb.kind(p),
                Hitbox.isTacticalDiving(p),
                WallClimb.maneuverBlend(p, pt)
            );
            Hitbox.LimbPose pose = Hitbox.computeLimbPose(input);
            copyToPart(pose.head, m.head);
            m.hat.copyFrom(m.head); // 皮膚外層（帽子層）跟著頭走，否則趴下與攀爬時會看到兩顆頭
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
            float sway = (float) Math.sin(ageInTicks * 0.08f) * 0.05f;
            m.rightArm.xRot = (float) Math.PI + 0.15f + sway;
            m.leftArm.xRot = (float) Math.PI + 0.15f - sway;
            m.rightArm.yRot = 0f;
            m.leftArm.yRot = 0f;
            m.rightArm.zRot = 0.35f;
            m.leftArm.zRot = -0.35f;
        }
        applyBatteryArmPose(p, m);
    }

    /** 胸口插能量核心：雙手往前收到胸口前方合握，讀條中隨進度逐漸往胸口收攏。 */
    private static void applyBatteryArmPose(Player p, HumanoidModel<?> m) {
        if (p.isUsingItem() && p.getUseItem().getItem() instanceof com.provinggrounds.item.MedicalItem med) {
            // 治療用品：左前臂橫舉在身前，右手在前臂上繞圈（繃帶）或貼近前臂（針頭），不做胸口壓入
            int el = p.getUseItem().getUseDuration() - p.getUseItemRemainingTicks();
            float lf = Math.min(1.0f, Math.max(0.0f, el / 6.0f));
            float prog = Math.min(1f, el / (float) p.getUseItem().getUseDuration());
            float wob = med.isLarge() ? 0.04f * (float) Math.sin(el * 0.5f) : 0.18f * (float) Math.sin(prog * 6.2832f * 3f);
            m.leftArm.xRot += (-1.25f - m.leftArm.xRot) * lf;
            m.leftArm.yRot += (-0.45f - m.leftArm.yRot) * lf;
            m.leftArm.zRot *= (1f - lf);
            m.rightArm.xRot += (-1.25f + wob - m.rightArm.xRot) * lf;
            m.rightArm.yRot += (0.55f - m.rightArm.yRot) * lf;
            m.rightArm.zRot *= (1f - lf);
            m.head.xRot += (0.3f - m.head.xRot) * 0.5f * lf;
            m.hat.copyFrom(m.head);
            return;
        }
        if (!p.isUsingItem() || !(p.getUseItem().getItem() instanceof com.provinggrounds.item.ArmorBatteryItem || p.getUseItem().getItem() instanceof com.provinggrounds.item.EvolutionCoreItem)) return;
        int elapsed = p.getUseItem().getUseDuration() - p.getUseItemRemainingTicks();
        float lift = Math.min(1.0f, Math.max(0.0f, elapsed / 8.0f));
        float progress = Math.min(1f, elapsed / (float) p.getUseItem().getUseDuration());
        // 0.88.21：改成進度驅動（與第一人稱一致）：雙手隨進度一路往胸口收攏，沒有來回震動；物品縮進胸口在 ItemInHandLayerMixin
        float targetX = -1.15f + 0.22f * progress;
        boolean core = p.getUseItem().getItem() instanceof com.provinggrounds.item.EvolutionCoreItem;
        if (core) targetX -= 0.25f * lift; // 核心舉得更高
        for (int i = 0; i < 2; i++) {
            ModelPart arm = i == 0 ? m.rightArm : m.leftArm;
            float yaw = (i == 0 ? -1f : 1f) * (0.34f + 0.22f * progress); // 肩膀內收（SlimBody）前是 0.55＋0.4，少轉一點雙手才會剛好合握
            arm.xRot = arm.xRot + (targetX - arm.xRot) * lift;
            arm.yRot = arm.yRot + (yaw - arm.yRot) * lift;
            arm.zRot = arm.zRot * (1f - lift);
        }
        // 身體略前傾、頭看向胸口
        m.body.xRot = 0.15f * lift;
        m.head.xRot = m.head.xRot + (0.35f - m.head.xRot) * 0.5f * lift;
        m.hat.copyFrom(m.head);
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
