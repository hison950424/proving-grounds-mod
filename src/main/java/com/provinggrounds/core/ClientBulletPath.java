package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * 檔案: ClientBulletPath.java（客戶端用，TaczClientBulletStopMixin 呼叫）
 * 目的: TACZ 的子彈實體在客戶端只是直線移動、不做方塊碰撞（只有伺服器做），子彈被擋下後客戶端要等「移除實體」封包，
 *   那一小段時間（含子彈一個 tick 的飛行距離）灰色軌跡粒子仍會往牆後噴，牆後的人就看到穿牆的軌跡。
 *   這裡在客戶端自己找「伺服器會擋下子彈」的第一個方塊，讓軌跡停在那裡。
 *   規則對齊伺服器：穿過的有 bullet_ignore 標籤、樹葉、迷宮樹葉、一般（可打破）戰術玻璃；
 *   柵欄／鐵柵欄用 BulletShapes 形狀；強化戰術玻璃與其他實心方塊會擋；碰撞箱是空的（草、花）不擋。
 */
public final class ClientBulletPath {
    private static final TagKey<Block> IGNORE = TagKey.create(Registries.BLOCK, new ResourceLocation("tacz", "bullet_ignore"));

    /** 伺服器告知：玩家目前所在位置，一般玻璃能被子彈打破穿過嗎（GlassZonePacket）。預設 true（與舊行為一致）。 */
    public static volatile boolean glassBreakable = true;

    private ClientBulletPath() {}

    /** from→to 之間第一個會擋子彈的位置；沒有回傳 null。 */
    @Nullable
    public static Vec3 firstBlock(Level level, Vec3 from, Vec3 to) {
        if (from.distanceToSqr(to) < 1e-8) return null;
        return BlockGetter.traverseBlocks(from, to, level, (lv, pos) -> hitAt(lv, pos, from, to), lv -> null);
    }

    @Nullable
    private static Vec3 hitAt(Level level, BlockPos pos, Vec3 from, Vec3 to) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.canBeReplaced()) { // 電梯平台（第 28 批）
            VoxelShape slab = com.provinggrounds.lift.Lifts.slab(level, pos);
            var onSlab = slab.isEmpty() ? null : slab.clip(from, to, pos);
            if (onSlab != null) return onSlab.getLocation();
        }
        if (state.isAir() || !state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty()) return null;
        if (passes(state)) return null;
        VoxelShape shape = BulletShapes.shape(state);
        if (shape == null) shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) return null;
        var hit = shape.clip(from, to, pos);
        return hit == null ? null : hit.getLocation();
    }

    /** 伺服器端會讓子彈穿過的方塊（強化玻璃不算：它要累積傷害才破，客戶端不知道還剩多少，一律當擋）。 */
    private static boolean passes(BlockState state) {
        if (state.is(IGNORE) || state.is(BlockTags.LEAVES)) return true;
        if (state.getBlock() instanceof com.provinggrounds.block.MazeLeavesBlock) return true;
        if (state.getBlock() instanceof com.provinggrounds.block.PgReinforcedGlassBlock
            || state.getBlock() instanceof com.provinggrounds.block.PgReinforcedGlassPaneBlock) return false;
        // 純鐵柵欄伺服器一律擋（GlassEvents.pierceGlass）
        if (state.getBlock().getClass() == net.minecraft.world.level.block.IronBarsBlock.class) return false;
        // 其他玻璃：只有在能破壞玻璃的區域（大逃殺範圍、團隊死鬥／佔點）才穿過，其他地方玻璃會擋子彈
        return glassBreakable && com.provinggrounds.data.BlockLedger.isGlass(state);
    }
}
