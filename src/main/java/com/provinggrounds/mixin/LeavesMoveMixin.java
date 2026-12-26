package com.provinggrounds.mixin;

import com.provinggrounds.events.LeavesEvents;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: LeavesMoveMixin.java
 * 目的: 計畫書 49 §2：身體在原版樹葉裡時，水平移動量（含空中）變成 50%。
 *       只改這次的移動量，不改 deltaMovement（不會每 tick 疊乘）。
 *       只管自己移動的那一方（MoverType.SELF）：本機玩家（客戶端）、AI 與其他生物（伺服器）。
 *       伺服器驗證真人移動走 MoverType.PLAYER，不能動，否則會把人拉回去。
 */
@Mixin(Entity.class)
public abstract class LeavesMoveMixin {

    @ModifyVariable(method = {
        "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        "m_6478_(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"
    }, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private Vec3 provinggrounds$leavesSlow(Vec3 motion, MoverType type) {
        if (type != MoverType.SELF) return motion;
        Entity self = (Entity) (Object) this;
        if (!(self instanceof LivingEntity le) || le.isFallFlying()) return motion;
        if (self instanceof Player p) {
            if (p.getAbilities().flying) return motion;
            boolean mover = p.level().isClientSide ? p.isLocalPlayer() : p instanceof AiPlayer;
            if (!mover) return motion;
        } else if (self.level().isClientSide) {
            return motion;
        }
        if (Math.abs(motion.x) + Math.abs(motion.z) < 1e-6 || !LeavesEvents.inLeaves(self)) return motion;
        return new Vec3(motion.x * 0.5, motion.y, motion.z * 0.5);
    }
}
