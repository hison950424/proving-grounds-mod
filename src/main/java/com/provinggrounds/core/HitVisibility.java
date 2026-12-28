package com.provinggrounds.core;

import com.provinggrounds.compat.SmokeTweaks;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: HitVisibility.java（客戶端用，TaczHitMarkMixin 呼叫）
 * 目的: 判斷「玩家看不看得到被他打中的目標」。看不到時不顯示擊中提示與擊中音效（擊殺提示照常）。
 *   看不到的條件（任一）：
 *   1. 玩家被自製閃光彈致盲（FLASH_BLIND 效果）。
 *   2. 從玩家眼睛到目標的六個點（頭、身體中心、左右手、左右腳）每一條視線都被擋住：被方塊擋（用視覺形狀，玻璃不擋）或穿過已展開的煙幕（煙半徑 85% 以內）。
 *   取樣點跟著目標實際姿勢（站、蹲、趴、倒地）：高度與寬度取自目前的碰撞箱，頭用目前的眼睛位置，左右用身體朝向（位置照縮細後的手腳，見 SlimBody）。只要有一點看得到就算看得到。
 */
public final class HitVisibility {
    private HitVisibility() {}

    public static boolean canSee(Level level, LivingEntity viewer, Entity target) {
        if (viewer.hasEffect(SpecialRegistry.FLASH_BLIND.get())) return false;
        Vec3 eye = viewer.getEyePosition();
        double h = target.getBbHeight();
        Vec3 base = target.position();
        double w = target.getBbWidth();
        float yaw = target instanceof LivingEntity le ? le.yBodyRot : target.getYRot();
        Vec3 right = new Vec3(-Math.cos(Math.toRadians(yaw)), 0, -Math.sin(Math.toRadians(yaw))); // 身體右側（水平）
        double side = w * 0.38, footY = Math.min(0.15, h * 0.2);
        Vec3[] points = {
            base.add(0, Math.min(target.getEyeHeight(), h), 0),            // 頭
            base.add(0, h * 0.5, 0),                                         // 身體中心
            base.add(right.scale(side)).add(0, h * 0.55, 0),                 // 右手
            base.add(right.scale(-side)).add(0, h * 0.55, 0),                // 左手
            base.add(right.scale(w * 0.12)).add(0, footY, 0),                // 右腳
            base.add(right.scale(-w * 0.12)).add(0, footY, 0) };             // 左腳
        for (Vec3 p : points) {
            if (level.clip(new ClipContext(eye, p, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer)).getType() != HitResult.Type.MISS) continue;
            if (smokeBetween(level, viewer, eye, p)) continue;
            return true;
        }
        return false;
    }

    private static boolean smokeBetween(Level level, Entity viewer, Vec3 a, Vec3 b) {
        AABB box = new AABB(a, b).inflate(SmokeTweaks.maxRadius() + 1);
        for (Entity s : level.getEntities(viewer, box, x -> SmokeTweaks.isSmoke(x) && x.tickCount >= SmokeTweaks.RELEASE_TICK)) {
            double radius = SmokeTweaks.radiusOf(s) * 0.85;
            Vec3 ab = b.subtract(a);
            double len = ab.lengthSqr();
            double t = len < 1e-6 ? 0 : Math.max(0, Math.min(1, s.position().subtract(a).dot(ab) / len));
            if (a.add(ab.scale(t)).distanceToSqr(s.position()) <= radius * radius) return true;
        }
        return false;
    }
}
