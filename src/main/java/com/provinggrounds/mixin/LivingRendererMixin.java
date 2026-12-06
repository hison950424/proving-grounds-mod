package com.provinggrounds.mixin;

import com.provinggrounds.client.PgRenderStateKeys;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: LivingRendererMixin.java
 * 目的: 無實體化（計畫書 9，只在客戶端）：讓進入無實體化的玩家以半透明幽靈狀態繪製，
 *   並於 extractRenderState 記錄實體 ID 供相關 RenderLayer/Model Mixin 使用。
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingRendererMixin<T extends LivingEntity, S extends LivingEntityRenderState> {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void provinggrounds$captureEntityId(T entity, S state, float partialTicks, CallbackInfo ci) {
        PgRenderStateKeys.attach(entity, state);
    }

    @Inject(method = "isBodyVisible", at = @At("HEAD"), cancellable = true)
    private void provinggrounds$etherealGhost(S state, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity entity = PgRenderStateKeys.resolve(state);
        if (entity != null && SpecialHooks.isEthereal(entity)) cir.setReturnValue(false);
    }
}
