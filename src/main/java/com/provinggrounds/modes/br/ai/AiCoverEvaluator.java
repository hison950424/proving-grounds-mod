package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;

/**
 * 檔案: AiCoverEvaluator.java
 * 目的: 掩體安全性的共用判定（計畫書 01 與 03 共用同一套標準）：
 *   「這個位置對所有已知威脅，視線是不是都被實心方塊完全擋住」，以及「是不是在室內」。
 *   撤退補血（AiSupport）判斷能不能開補、救援（AiRescue）判斷倒地隊友能不能免煙扶起，都呼叫這裡。
 *   只吃情報給的威脅眼睛位置，不讀敵人真實座標。
 */
final class AiCoverEvaluator {

    /** 蹲在矮掩體後的身體取樣高度（腳底往上；打藥時一律蹲著，所以最高取到蹲姿眼高附近）。 */
    static final double[] STANDING = { 0.4, 0.9, 1.2 };
    /** 倒地身體的取樣高度。 */
    static final double[] DOWNED = { 0.3, 0.9 };

    private AiCoverEvaluator() {}

    /** 預設取樣高度的版本：站著或蹲著的人。 */
    static boolean isPositionShieldedFromThreats(ServerLevel level, Vec3 pos, List<Vec3> knownThreats) {
        return isPositionShieldedFromThreats(level, pos, knownThreats, STANDING);
    }

    /**
     * 每個威脅眼睛到身體每個取樣高度的視線都被實心方塊（碰撞箱）擋住才算被遮住。
     * 沒有任何已知威脅時回傳 true（沒有東西需要躲）。
     */
    static boolean isPositionShieldedFromThreats(ServerLevel level, Vec3 pos, List<Vec3> knownThreats, double[] heights) {
        for (Vec3 eye : knownThreats) {
            for (double h : heights) {
                Vec3 body = pos.add(0, h, 0);
                if (level.clip(new ClipContext(eye, body, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()))
                    .getType() == HitResult.Type.MISS) return false;
            }
        }
        return true;
    }

    /** 頭頂有遮蔽（看不到天空）就算室內。 */
    static boolean isIndoors(ServerLevel level, Vec3 pos) {
        return !level.canSeeSky(BlockPos.containing(pos.x, pos.y + 1.0, pos.z));
    }

    /** 已知威脅裡離這個位置最近的距離（沒有回傳 Double.MAX_VALUE）。 */
    static double nearestThreat(Vec3 pos, List<Vec3> knownThreats) {
        double best = Double.MAX_VALUE;
        for (Vec3 eye : knownThreats) best = Math.min(best, eye.distanceTo(pos));
        return best;
    }
}
