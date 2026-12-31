package com.provinggrounds.mixin;

import com.provinggrounds.gun.SprintLockout;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: LivingSprintLockMixin.java
 * 目的: 開火後的禁跑期間與換彈匣期間，把 setSprinting(true)（m_6858_）改成 false（客戶端與伺服器端都生效）。
 */
@Mixin(LivingEntity.class)
public abstract class LivingSprintLockMixin {

    @ModifyVariable(method = { "setSprinting(Z)V", "m_6858_(Z)V" }, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private boolean provinggrounds$blockSprintAfterShot(boolean sprinting) {
        if (!sprinting) return false;
        LivingEntity self = (LivingEntity) (Object) this;
        if (com.provinggrounds.gun.ReloadSprintLock.locked(self)) return false; // 換彈匣期間不能跑
        return SprintLockout.of(self.level().isClientSide()).filterSprint(true, self.getUUID(), self.tickCount);
    }
}
