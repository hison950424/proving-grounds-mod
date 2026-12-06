package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.client.PgRenderStateKeys;
import com.provinggrounds.core.Hitbox;
import com.provinggrounds.core.WallClimb;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ProneAnimMixin.java
 * 目的: 重製陸地趴下／站起的人物身體旋轉動畫（只在客戶端）。
 *   - 這裡在「不在水中、未滑翔、未激流、未睡覺、且 swimAmount > 0」時接管旋轉：
 *     把貼地平移（Hitbox.PRONE_Y / PRONE_Z）放在 RX(-90°) 之前並套用平滑曲線（Hitbox.proneEase），
 *     讓人物以腳底為基準平順地趴到地面與起身，任何一幀都不會插進地板，且與 Hitbox 矩陣 100% 一致。
 */
@Mixin(AvatarRenderer.class)
public abstract class ProneAnimMixin {

    @Inject(method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;FF)V",
            at = @At("HEAD"), cancellable = true)
    private void provinggrounds$smoothProneRotations(AvatarRenderState state, PoseStack poseStack,
                                                     float bodyRot, float entityScale,
                                                     CallbackInfo ci) {
        if (!(PgRenderStateKeys.resolve(state) instanceof Player player)) return;
        if (player.isInWater() || player.isFallFlying() || player.isAutoSpinAttack() || player.isSleeping()) return;
        float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
        float swim = state.swimAmount;
        float climb = swim <= 0.0001f ? WallClimb.progress(player, partialTicks) : 0.0f;
        if (swim <= 0.0001f && climb <= 0.0001f) return;

        // 1. 與原版 LivingEntityRenderer.setupRotations 一致的水平朝向與死亡傾倒
        poseStack.rotateDegrees(Axis.YP, 180.0f - bodyRot);
        if (state.deathTime > 0.0f) {
            float f = (state.deathTime - 1.0f) / 20.0f * 1.6f;
            f = Mth.sqrt(f);
            if (f > 1.0f) f = 1.0f;
            poseStack.rotateDegrees(Axis.ZP, f * 90.0f);
        }

        // 2. 貼地平滑趴下／站起，或翻爬前方台階／牆面前傾（與 Hitbox.computeParts 完全同步）
        if (swim > 0.0001f) {
            float e = Hitbox.proneEase(swim);
            poseStack.translate(0.0f, Hitbox.PRONE_Y * e, Hitbox.PRONE_Z * e);
            poseStack.rotateDegrees(Axis.XP, -90.0f * e);
        } else {
            float w = Mth.sin(climb * (float) Math.PI);
            poseStack.translate(0.0f, Hitbox.CLIMB_Y * w, Hitbox.CLIMB_Z * w);
            poseStack.rotateDegrees(Axis.XP, -Hitbox.climbLeanDeg(WallClimb.kind(player)) * w);
        }
        ci.cancel();
    }
}
