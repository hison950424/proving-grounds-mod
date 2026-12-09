package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.core.ViewBobPolicy;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.special.ActionLock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: GameRendererBobMixin.java
 * 目的: 原版走路晃動分兩個呼叫點各自處理（只在客戶端；不改玩家的「畫面晃動」設定）：
 *   renderLevel＝鏡頭晃動（持槍時保留，開鏡時平滑收掉）；
 *   renderItemInHand＝手持模型晃動（本模組槍械關閉，由武器動畫控制）。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererBobMixin {

    @Shadow
    private void bobView(CameraRenderState cameraState, PoseStack poseStack) {
        throw new AssertionError();
    }

    @Redirect(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void provinggrounds$cameraBob(GameRenderer self, CameraRenderState cameraState, PoseStack poseStack) {
        var p = Minecraft.getInstance().player;
        float scale = p == null ? 1.0f : ViewBobPolicy.cameraScale(PgWeaponRuntime.adsProgress(p), ActionLock.lagged(p) || WallClimb.isClientClimbing(p.getId()));
        provinggrounds$scaledBob(cameraState, poseStack, scale);
    }

    @Redirect(method = "renderItemInHand", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void provinggrounds$handBob(GameRenderer self, CameraRenderState cameraState, PoseStack poseStack) {
        var p = Minecraft.getInstance().player;
        float scale = p == null ? 1.0f : ViewBobPolicy.handScale(GunDataHelper.isNativeGun(p.getMainHandItem()),
            PgWeaponRuntime.adsProgress(p), ActionLock.lagged(p));
        provinggrounds$scaledBob(cameraState, poseStack, scale);
    }

    private void provinggrounds$scaledBob(CameraRenderState cameraState, PoseStack poseStack, float scale) {
        if (scale <= 0.001f) return;
        float original = cameraState.entityRenderState.bob;
        cameraState.entityRenderState.bob = original * scale;
        this.bobView(cameraState, poseStack);
        cameraState.entityRenderState.bob = original;
    }
}
