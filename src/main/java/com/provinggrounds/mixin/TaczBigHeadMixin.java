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
}
