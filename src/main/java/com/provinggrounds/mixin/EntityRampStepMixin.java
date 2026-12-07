package com.provinggrounds.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * 檔案: EntityRampStepMixin.java
 * 目的: 修復走上 16 階微斜坡樓梯／半磚（StairRampShapes / SlabRampShapes）時極慢的卡頓問題：
 *   原版 Entity.collide() 在找到第一個 horizontalDistanceSqr > movementStep 的低階高度（如 0.0625 格）後就會提前 return，
 *   導致玩家每 tick 只能往前走 0.0625 格且反覆觸發 horizontalCollision 強制中斷疾跑！
 *   本修正於上階且水平距離尚未滿足請求位移時，繼續測試後續 candidateStepUpHeights 直到完整通過或達 maxUpStep() 最大位移。
 */
@Mixin(Entity.class)
public abstract class EntityRampStepMixin {

    @Shadow
    public abstract AABB getBoundingBox();

    @Shadow
    public abstract Level level();

    @Shadow
    public abstract float maxUpStep();

    @Shadow
    public abstract boolean onGround();

    @Shadow
    private static List<VoxelShape> collectCollidersIgnoringWorldBorder(Entity source, Level level, List<VoxelShape> entityColliders, AABB boundingBox) {
        throw new AssertionError();
    }

    @Shadow
    private static float[] collectCandidateStepUpHeights(AABB boundingBox, List<VoxelShape> colliders, float maxStepHeight, float stepHeightToSkip) {
        throw new AssertionError();
    }

    @Shadow
    private static Vec3 collideWithShapes(Vec3 movement, AABB boundingBox, List<VoxelShape> colliders) {
        throw new AssertionError();
    }

    @Inject(method = "collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
        at = @At("RETURN"), cancellable = true)
    private void provinggrounds$completeMultiSliceRampStep(Vec3 movement, CallbackInfoReturnable<Vec3> cir) {
        if (!((Object) this instanceof Player p)) return;
        float maxStep = this.maxUpStep();
        if (maxStep <= 0.0f) return;
        double targetHSq = movement.horizontalDistanceSqr();
        if (targetHSq <= 1.0e-7) return;

        Vec3 best = cir.getReturnValue();
        double bestHSq = best.horizontalDistanceSqr();
        // 僅當已經跨上小台階 (best.y > 0) 且被後續微階截斷水平位移時才重搜更高台階
        if (best.y <= 1.0e-4 || bestHSq >= targetHSq - 1.0e-6) return;

        AABB aabb = this.getBoundingBox();
        Level lvl = this.level();
        List<VoxelShape> entityColliders = lvl.getEntityCollisions(p, aabb.expandTowards(movement).expandTowards(0.0, maxStep, 0.0));
        Vec3 movementStep = Entity.collideBoundingBox(p, movement, aabb, lvl, entityColliders);
        boolean onGroundAfterCollision = movement.y != movementStep.y && movement.y < 0.0;
        if (!onGroundAfterCollision && !this.onGround()) return;

        AABB groundedAABB = onGroundAfterCollision ? aabb.move(0.0, movementStep.y, 0.0) : aabb;
        AABB stepUpAABB = groundedAABB.expandTowards(movement.x, maxStep, movement.z);
        if (!onGroundAfterCollision) {
            stepUpAABB = stepUpAABB.expandTowards(0.0, -1.0E-5F, 0.0);
        }
        List<VoxelShape> colliders = collectCollidersIgnoringWorldBorder(p, lvl, entityColliders, stepUpAABB);
        float[] candidates = collectCandidateStepUpHeights(groundedAABB, colliders, maxStep, (float) movementStep.y);

        double distanceToGround = aabb.minY - groundedAABB.minY;
        boolean improved = false;
        for (float h : candidates) {
            Vec3 stepFromGround = collideWithShapes(new Vec3(movement.x, h, movement.z), groundedAABB, colliders);
            double hSq = stepFromGround.horizontalDistanceSqr();
            if (hSq > bestHSq + 1.0e-6) {
                bestHSq = hSq;
                best = stepFromGround.subtract(0.0, distanceToGround, 0.0);
                improved = true;
                if (bestHSq >= targetHSq - 1.0e-6) {
                    break;
                }
            }
        }
        if (improved) {
            cir.setReturnValue(best);
        }
    }
}
