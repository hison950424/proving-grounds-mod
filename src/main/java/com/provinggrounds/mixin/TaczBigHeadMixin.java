package com.provinggrounds.mixin;

import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.Hitbox;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: TaczBigHeadMixin.java
 * 目的: 大頭模式：放大的頭大多在原版碰撞箱外面，TACZ 不會去檢查。子彈路線穿過放大的頭就直接算爆頭，其餘照 TACZ 原本的判定。
 *   也在這裡濾掉「碰到碰撞箱但沒打到（縮細後的）人」的子彈，讓它繼續飛向後面的目標。
 *   沒裝 TACZ 或對不上時整個略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.util.EntityUtil", remap = false)
public abstract class TaczBigHeadMixin {

    @Inject(method = "getHitResult", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$bigHead(Projectile bullet, Entity target, Vec3 from, Vec3 to, CallbackInfoReturnable<Object> cir) {
        Vec3 at = Hitbox.bigHeadHit(target, bullet.getOwner(), from, to);
        Object result = at == null ? null : TaczBot.headshotResult(target, at);
        if (result != null) cir.setReturnValue(result);
    }

    @Inject(method = "getHitResult", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$missSlimBody(Projectile bullet, Entity target, Vec3 from, Vec3 to, CallbackInfoReturnable<Object> cir) {
        if (cir.getReturnValue() == null) return;
        // 只擦過碰撞箱、沒打到人：當作沒碰到，子彈繼續飛（TACZ 命中後才取消的話，子彈會在人旁邊憑空消失）
        Vec3 v = bullet.getDeltaMovement();
        if (!Hitbox.hitsModel(target, from.subtract(v), from.add(v))) cir.setReturnValue(null);
    }
}
