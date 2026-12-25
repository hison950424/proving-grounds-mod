package com.provinggrounds.mixin;

import com.provinggrounds.gun.SprintLockout;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: LivingSprintLockMixin.java
 * 目的: 開火後的禁跑期間，把 setSprinting(true)（m_6858_）改成 false（客戶端與伺服器端都生效）。
 */
@Mixin(LivingEntity.class)
public abstract class LivingSprintLockMixin {

    @ModifyVariable(method = { "setSprinting(Z)V", "m_6858_(Z)V" }, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private boolean provinggrounds$blockSprintAfterShot(boolean sprinting) {
        if (!sprinting) return false;
        LivingEntity self = (LivingEntity) (Object) this;
        return SprintLockout.of(self.level().isClientSide()).filterSprint(true, self.getUUID(), self.tickCount);
    }
}
