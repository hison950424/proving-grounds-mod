package com.provinggrounds.mixin;

import net.minecraft.client.GameNarrator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: GameNarratorMixin.java（客戶端）
 * 目的: 移除原版朗讀（旁白）：GameNarrator 所有朗讀方法直接略過，isActive 固定回傳 false。
 *   isActive 為 false 時，Ctrl+B 熱鍵不會動作、首次啟動畫面的旁白鈕自動停用；選項值另由 ui/ClientNarratorOff 固定為關。
 *   SRG 名與開發名各寫一份（無 refmap，remap=false）：isActive m_93316_、sayChat m_263194_、say m_263195_、
 *   sayNow(Component) m_168785_、sayNow(String) m_93319_、updateNarratorStatus m_93317_、checkStatus m_288189_。
 *   純客戶端類別，只列在 mixins.json 的 client 區；require = 0：對不上就維持原樣。
 */
@Mixin(value = GameNarrator.class, remap = false)
public abstract class GameNarratorMixin {

    @Inject(method = {"isActive", "m_93316_"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$inactive(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }

    @Inject(method = {"sayChat(Lnet/minecraft/network/chat/Component;)V", "m_263194_(Lnet/minecraft/network/chat/Component;)V"},
            at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$noSayChat(CallbackInfo ci) { ci.cancel(); }

    @Inject(method = {"say(Lnet/minecraft/network/chat/Component;)V", "m_263195_(Lnet/minecraft/network/chat/Component;)V"},
            at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$noSay(CallbackInfo ci) { ci.cancel(); }

    @Inject(method = {"sayNow(Lnet/minecraft/network/chat/Component;)V", "m_168785_(Lnet/minecraft/network/chat/Component;)V"},
            at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$noSayNowComponent(CallbackInfo ci) { ci.cancel(); }

    @Inject(method = {"sayNow(Ljava/lang/String;)V", "m_93319_(Ljava/lang/String;)V"},
            at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$noSayNowString(CallbackInfo ci) { ci.cancel(); }

    @Inject(method = {"updateNarratorStatus(Lnet/minecraft/client/NarratorStatus;)V", "m_93317_(Lnet/minecraft/client/NarratorStatus;)V"},
            at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$noStatusUpdate(CallbackInfo ci) { ci.cancel(); }

    @Inject(method = {"checkStatus(Z)V", "m_288189_(Z)V"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void provinggrounds$noCheckStatus(CallbackInfo ci) { ci.cancel(); }
}
