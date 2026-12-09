package com.provinggrounds.mixin;

import com.provinggrounds.core.StairStepAssist;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: StairStepSoundMixin.java
 * 目的: 下樓梯時補上原版漏掉的腳步聲（判定在 core/StairStepAssist）。
 *   聲音仍走 playStepSound，所以音量、材質、靜音靴、傳給其他玩家都與平地一致。
 */
@Mixin(Entity.class)
public abstract class StairStepSoundMixin {

    @Shadow
    public float moveDist;

    @Shadow
    private float nextStep;

    @Shadow
    protected abstract float nextStep();

    @Shadow
    protected abstract void playStepSound(BlockPos pos, BlockState state);

    @Unique
    private boolean provinggrounds$groundedBeforeMove;

    @Inject(method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"))
    private void provinggrounds$stairStepRemember(MoverType type, Vec3 delta, CallbackInfo ci) {
        this.provinggrounds$groundedBeforeMove = ((Entity) (Object) this).onGround();
    }

    @Inject(method = "applyMovementEmissionAndPlaySound", at = @At("TAIL"))
    private void provinggrounds$stairStepDown(Entity.MovementEmission emission, Vec3 clippedMovement,
                                              BlockPos effectPos, BlockState effectState, CallbackInfo ci) {
        if (!((Object) this instanceof Player p) || !emission.emitsSounds()) return;
        if (!StairStepAssist.isMissedDownStep(this.provinggrounds$groundedBeforeMove, p.onGround(),
                clippedMovement.y, this.moveDist, this.nextStep)) return;
        if (!StairStepAssist.canStep(p)) return;
        BlockPos stair = StairStepAssist.stairUnderFeet(p.level(), p.getBoundingBox());
        if (stair == null) return;
        this.nextStep = this.nextStep();
        this.playStepSound(stair, p.level().getBlockState(stair));
    }
}
