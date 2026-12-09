package com.provinggrounds.mixin;

import com.provinggrounds.core.VanillaAdvancements;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: PlayerAdvancementsMixin.java
 * 目的: 停用成就系統（伺服器端）：不掛觸發器、不能授予（含聊天公告與獎勵）、不傳給客戶端。
 *   既有存檔裡的舊進度檔不刪除。
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsMixin {

    @Inject(method = "award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
        at = @At("HEAD"), cancellable = true)
    private void provinggrounds$noAward(AdvancementHolder holder, String criterion, CallbackInfoReturnable<Boolean> cir) {
        if (VanillaAdvancements.isBlocked(holder)) cir.setReturnValue(false);
    }

    @Inject(method = "registerListeners(Lnet/minecraft/advancements/AdvancementHolder;)V",
        at = @At("HEAD"), cancellable = true)
    private void provinggrounds$noTriggers(AdvancementHolder holder, CallbackInfo ci) {
        if (VanillaAdvancements.isBlocked(holder)) ci.cancel();
    }

    @Inject(method = "markForVisibilityUpdate(Lnet/minecraft/advancements/AdvancementHolder;)V",
        at = @At("HEAD"), cancellable = true)
    private void provinggrounds$neverVisible(AdvancementHolder holder, CallbackInfo ci) {
        if (VanillaAdvancements.isBlocked(holder)) ci.cancel();
    }
}
