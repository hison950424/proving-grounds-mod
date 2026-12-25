package com.provinggrounds.mixin;

import com.provinggrounds.core.StairStepAssist;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: StairStepSoundMixin.java
 * 目的: 下樓梯時補上原版漏掉的腳步聲（判定在 core/StairStepAssist）。
 *   1.20.1 的腳步聲判定寫在 Entity.move（m_6478_）裡面，所以在 move 開頭記住狀態、結尾補判一次。
 *   聲音仍走 playStepSound，所以音量、材質、靜音靴、傳給其他玩家都與平地一致。
 */
@Mixin(Entity.class)
public abstract class StairStepSoundMixin {

    @Unique
    private boolean provinggrounds$groundedBeforeMove;
    @Unique
    private double provinggrounds$yBeforeMove;

    @Inject(method = {
        "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        "m_6478_(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"
    }, at = @At("HEAD"), remap = false)
    private void provinggrounds$stairStepRemember(MoverType type, Vec3 delta, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        this.provinggrounds$groundedBeforeMove = self.onGround();
        this.provinggrounds$yBeforeMove = self.getY();
    }

    @Inject(method = {
        "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        "m_6478_(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"
    }, at = @At("TAIL"), remap = false)
    private void provinggrounds$stairStepDown(MoverType type, Vec3 delta, CallbackInfo ci) {
        if (!((Object) this instanceof Player p)) return;
        StairStepAssist.afterMove(p, this.provinggrounds$groundedBeforeMove, p.getY() - this.provinggrounds$yBeforeMove);
    }
}
