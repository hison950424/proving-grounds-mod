package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.provinggrounds.ui.ClientSlimBody;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: PlayerModelMixin.java
 * 目的: 第三人稱身體縮細（只在客戶端，規則見 core/SlimBody、ui/ClientSlimBody）：
 *   姿勢算完後縮細身體與四肢、手上的東西（槍）還原成原本大小、披風跟著變窄。護甲層會複製這些數值，不用另外處理。
 *   priority 1500：排在 TaCZ 與 lrtactical 的同名注入之後。第一人稱手臂不受影響（ClientSlimBody 只在畫第三人稱時生效）。
 */
@Mixin(value = PlayerModel.class, priority = 1500)
public abstract class PlayerModelMixin {

    @Inject(method = {
        "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
        "m_6973_(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V"
    }, at = @At("TAIL"), remap = false)
    private void provinggrounds$slimBody(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                         float netHeadYaw, float headPitch, CallbackInfo ci) {
        ClientSlimBody.apply((PlayerModel<?>) (Object) this);
    }

    @Inject(method = {
        "translateToHand(Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
        "m_6002_(Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V"
    }, at = @At("TAIL"), remap = false)
    private void provinggrounds$keepItemSize(HumanoidArm arm, PoseStack poseStack, CallbackInfo ci) {
        ClientSlimBody.unsquashHand((PlayerModel<?>) (Object) this, arm, poseStack);
    }

    @Inject(method = {
        "renderCloak(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V",
        "m_103411_(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"
    }, at = @At("HEAD"), remap = false)
    private void provinggrounds$slimCloak(PoseStack poseStack, VertexConsumer consumer, int light, int overlay, CallbackInfo ci) {
        ClientSlimBody.cloak((PlayerModel<?>) (Object) this, poseStack);
    }
}
