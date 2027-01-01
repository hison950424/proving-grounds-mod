package com.provinggrounds.core;

import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;

/**
 * 檔案: GapShapes.java（雙端，0.89.4）
 * 目的: 投擲物與丟出類道具、以及它們的瞄準射線／落點預覽，可以穿過方塊模型的鏤空處
 *   （柵欄橫桿之間、柵欄門、鐵柵欄、有窗洞的門與活板門），判定與子彈相同（{@link BulletShapes}）。
 *   做法：碰撞形狀查詢時（BlockCollisionMixin）若是投擲物實體、或呼叫端用 {@link #clip} 包住的射線，改用 BulletShapes 的真實形狀。
 *   投射物有碰撞箱（手榴彈 0.27 格），縫隙小於碰撞箱就過不去（柵欄橫桿間縫隙約 0.19 格，剛好吃得下）；射線以中心線判定。
 */
public final class GapShapes {
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> false);

    private GapShapes() {}

    /** 這次碰撞查詢要不要用鏤空形狀。 */
    public static boolean passes(CollisionContext ctx) {
        if (ACTIVE.get()) return true;
        if (!(ctx instanceof EntityCollisionContext ecc)) return false;
        var e = ecc.getEntity();
        return e instanceof com.provinggrounds.item.GrenadeEntity || e instanceof com.provinggrounds.special.entity.SpecialProjectile;
    }

    /**
     * 這次碰撞查詢要不要穿過原版樹葉（樹葉標籤內的方塊；迷宮樹葉不在標籤內，照樣擋）：
     * 手榴彈、特殊道具丟出物、拋繩梯與它們的瞄準射線都穿過。
     */
    public static boolean passesLeaves(CollisionContext ctx) {
        if (passes(ctx)) return true;
        return ctx instanceof EntityCollisionContext ecc && ecc.getEntity() instanceof com.provinggrounds.item.RopeLadderProjectile;
    }

    /** 瞄準用射線：穿過鏤空處。 */
    public static BlockHitResult clip(Level level, ClipContext ctx) {
        ACTIVE.set(true);
        try {
            return level.clip(ctx);
        } finally {
            ACTIVE.set(false);
        }
    }
}
