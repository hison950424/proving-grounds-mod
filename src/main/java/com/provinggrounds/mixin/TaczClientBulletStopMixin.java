package com.provinggrounds.mixin;

import com.provinggrounds.core.ClientBulletPath;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: TaczClientBulletStopMixin.java（客戶端）
 * 目的: 子彈打在會擋子彈的方塊上時，客戶端的軌跡粒子不要穿過方塊。TACZ 的子彈在客戶端只直線移動（不做碰撞），
 *   所以每個 tick 開頭先找出這一步路上第一個擋子彈的方塊：把這一步縮短到撞擊點，下一 tick 就地移除，軌跡到撞擊點為止。
 *   只在客戶端；沒裝 TACZ 或方法對不上時略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczClientBulletStopMixin {

    @Inject(method = "onBulletTick", at = @At("HEAD"), remap = false, require = 0)
    private void provinggrounds$stopTrailAtBlock(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide()) return;
        Vec3 from = self.position(), v = self.getDeltaMovement();
        Vec3 hit = ClientBulletPath.firstBlock(self.level(), from, from.add(v));
        if (hit == null) return;
        if (hit.distanceToSqr(from) < 1.0e-4) self.discard();
        else self.setDeltaMovement(hit.subtract(from));
    }
}
