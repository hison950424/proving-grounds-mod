package com.provinggrounds.mixin;

import com.provinggrounds.special.SpecialHooks;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: LivingSpecialMixin.java
 * 目的: 靜音靴：有靜音效果的玩家落地時不播落地聲；其他玩家改由 Footsteps 播放（playBlockFallSound = m_21229_）。
 */
@Mixin(LivingEntity.class)
public abstract class LivingSpecialMixin {

    // 子彈不吃原版護甲、耐久只扣被打中的那一件：改由 ArmorAbsorbMixin ＋ ArmorEvents 處理（以前這裡會扣全身四件的耐久）

    @Inject(method = { "playBlockFallSound", "m_21229_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$silentFall(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (SpecialHooks.silent(self)) {
            ci.cancel();
        } else if (self instanceof net.minecraft.world.entity.player.Player p) {
            com.provinggrounds.core.Footsteps.playLandingFromVanillaFall(p);
            ci.cancel();
        }
    }
}
