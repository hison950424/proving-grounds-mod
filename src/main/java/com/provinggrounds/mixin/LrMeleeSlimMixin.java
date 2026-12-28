package com.provinggrounds.mixin;

import com.provinggrounds.core.SlimBody;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * 檔案: LrMeleeSlimMixin.java
 * 目的: 身體縮細（SlimBody）：lrtactical 近戰（都是射線判定，在出手的人的客戶端算）改用縮窄的方框。
 *   lrtactical 先用原本的碰撞箱找目標，這裡再把沒對準縮細後身體的剔除。
 *   攻擊距離不變：距離仍由原本的碰撞箱決定，這裡只看方向對不對（射線往前多延伸縮進去的那一段）。
 */
@Pseudo
@Mixin(targets = "me.xjqsh.lrtactical.api.collision.RayFilter", remap = false)
public abstract class LrMeleeSlimMixin {

    @Inject(method = "findEntitiesOnPath", at = @At("RETURN"), remap = false, require = 0)
    private void provinggrounds$slimTargets(LivingEntity attacker, Vec3 start, Vec3 end, CallbackInfoReturnable<List<?>> cir) {
        cir.getReturnValue().removeIf(r -> r instanceof EntityHitResult hit && !SlimBody.rayHits(hit.getEntity(), start, end));
    }
}
