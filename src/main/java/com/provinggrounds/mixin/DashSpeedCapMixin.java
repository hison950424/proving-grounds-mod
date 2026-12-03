package com.provinggrounds.mixin;

import com.provinggrounds.core.DiveLock;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 檔案: DashSpeedCapMixin.java
 * 目的: 計畫書 AP-11：飛撲與翻爬／窺探衝刺滯空期間，水平移動量封頂 0.175 格／tick（3.5 格／秒）。
 *       只管自己移動的那一方（MoverType.SELF）：本地玩家（客戶端）與 AI（伺服器）。
 *       伺服器驗證真人移動走 MoverType.PLAYER，不能動，否則會把人拉回去。
 */
@Mixin(Entity.class)
public abstract class DashSpeedCapMixin {

    @ModifyVariable(method = {
        "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        "m_6478_(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"
    }, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private Vec3 provinggrounds$capDashSpeed(Vec3 motion, MoverType type) {
        if (type != MoverType.SELF || !((Object) this instanceof Player p)) return motion;
        boolean mover = p.level().isClientSide ? p.isLocalPlayer() : p instanceof AiPlayer;
        if (!mover || !DiveLock.speedCapped(p)) return motion;
        p.setDeltaMovement(DiveLock.capHorizontal(p.getDeltaMovement())); // 不留超速的動量
        return DiveLock.capHorizontal(motion);
    }
}
