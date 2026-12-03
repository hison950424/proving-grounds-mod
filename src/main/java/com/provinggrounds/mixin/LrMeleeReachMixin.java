package com.provinggrounds.mixin;

import com.provinggrounds.core.MeleeReach;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: LrMeleeReachMixin.java
 * 目的: 計畫書 AP-03：拿近戰武器時，lrtactical 的射線／扇形／方框命中判定距離一律改成 2.25 格
 *       （只在這次判定期間改，結束還原，不影響同樣用這些判定的非近戰武器）。沒裝 lrtactical 時略過。
 */
@Pseudo
@Mixin(targets = { "me.xjqsh.lrtactical.api.collision.RayFilter", "me.xjqsh.lrtactical.api.collision.ConeFilter",
    "me.xjqsh.lrtactical.api.collision.OBBFilter" }, remap = false)
public abstract class LrMeleeReachMixin {

    @Shadow(remap = false)
    private double maxRange;

    @Unique
    private double provinggrounds$savedRange = Double.NaN;

    @Inject(method = "filterTargets", at = @At("HEAD"), remap = false, require = 0)
    private void provinggrounds$meleeReach(LivingEntity attacker, Vec3 from, Vec3 look, CallbackInfoReturnable<List<Entity>> cir) {
        if (!MeleeReach.holdingMelee(attacker)) return;
        provinggrounds$savedRange = maxRange;
        maxRange = MeleeReach.REACH;
    }

    @Inject(method = "filterTargets", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$restoreReach(LivingEntity attacker, Vec3 from, Vec3 look, CallbackInfoReturnable<List<Entity>> cir) {
        if (Double.isNaN(provinggrounds$savedRange)) return;
        maxRange = provinggrounds$savedRange;
        provinggrounds$savedRange = Double.NaN;
        List<Entity> out = new ArrayList<>(cir.getReturnValue());
        if (out.removeIf(t -> !MeleeReach.within(attacker, t, 0))) cir.setReturnValue(out);
    }
}
