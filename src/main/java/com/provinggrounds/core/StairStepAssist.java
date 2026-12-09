package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;

/**
 * 檔案: StairStepAssist.java
 * 目的: 下樓梯補腳步聲（兩端共用，由 StairStepSoundMixin 呼叫）。
 *   下樓時 move() 當下玩家短暫離地（貼地動作在 move() 之後），原版因此不出聲。
 *   這裡只決定「這一步要不要補、踩的是哪一階」；步伐節奏沿用原版的 moveDist／nextStep。
 */
public final class StairStepAssist {

    /** 腳底往下找階梯的最大深度（與 StairMovement 的貼地深度相同，涵蓋 0.5 格落差）。 */
    public static final double CONTACT_DEPTH = 0.62;

    private StairStepAssist() {}

    /**
     * @param wasOnGround 這次移動開始前是否踩在地上（排除跳躍、墜落途中）
     * @param onGround    移動後原版是否判定接地（接地時原版自己會出聲）
     * @param movedY      這次移動的垂直位移（上升不補）
     * @param moveDist    原版累計步距；大於 nextStep 代表該出聲而原版沒出
     */
    public static boolean isMissedDownStep(boolean wasOnGround, boolean onGround, double movedY,
                                           float moveDist, float nextStep) {
        return wasOnGround && !onGround && movedY <= 1.0e-4 && moveDist > nextStep;
    }

    /** 這些狀態本來就不該有腳步聲。 */
    public static boolean canStep(Player p) {
        return !p.isSpectator() && !p.isPassenger() && !p.getAbilities().flying && !p.isFallFlying()
            && !p.isInWater() && !p.isInLava() && !p.isSwimming() && !p.onClimbable();
    }

    /** 腳底碰撞箱下方 CONTACT_DEPTH 內，最高的那個樓梯方塊；沒有緊貼樓梯回傳 null。 */
    @Nullable
    public static BlockPos stairUnderFeet(Level level, AABB body) {
        AABB probe = new AABB(body.minX, body.minY - CONTACT_DEPTH, body.minZ, body.maxX, body.minY + 1.0e-3, body.maxZ);
        BlockPos best = null;
        double bestTop = Double.NEGATIVE_INFINITY;
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(probe.minX, probe.minY, probe.minZ),
                BlockPos.containing(probe.maxX, probe.maxY, probe.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof StairBlock)) continue;
            for (AABB part : state.getCollisionShape(level, pos).toAabbs()) {
                AABB box = part.move(pos);
                if (box.maxY > bestTop && box.intersects(probe)) {
                    bestTop = box.maxY;
                    best = pos.immutable();
                }
            }
        }
        return best;
    }
}
