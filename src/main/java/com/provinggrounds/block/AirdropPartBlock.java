package com.provinggrounds.block;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/**
 * 檔案: AirdropPartBlock.java
 * 目的: 空投箱（第 24 批，3×3×3）的填充方塊：中心格是 {@link AirdropCrateBlock}（有方塊實體、畫整個 3×3×3 外觀），
 *       周圍 26 格放這種方塊提供實心碰撞、擋子彈與視線。本身不畫東西；任一面右鍵都轉給中心箱；
 *       被破壞時整個空投箱一起消失（中心被破壞時也會清掉所有填充方塊）。
 *       兩個空投箱的中心至少相隔 3 格，所以任一填充方塊 ±1 格內只會有自己的那個中心。
 */
public class AirdropPartBlock extends Block {

    public AirdropPartBlock(Properties props) {
        super(props);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0f;
    }

    /** pos 本身是中心就回傳 pos；是填充方塊就找 ±1 格內的中心；都不是回傳 null。 */
    @Nullable
    public static BlockPos centerOf(BlockGetter level, BlockPos pos) {
        Block centerBlock = PGBlocks.CRATE_AIRDROP.get();
        BlockState here = level.getBlockState(pos);
        if (here.is(centerBlock)) return pos;
        if (!here.is(PGBlocks.AIRDROP_PART.get())) return null;
        return centerAround(level, pos);
    }

    /** 不看 pos 本身的狀態（被移除的當下已經是空氣）：找 ±1 格內的中心。 */
    @Nullable
    private static BlockPos centerAround(BlockGetter level, BlockPos pos) {
        Block centerBlock = PGBlocks.CRATE_AIRDROP.get();
        for (BlockPos q : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (level.getBlockState(q).is(centerBlock)) return q.immutable();
        }
        return null;
    }

    /** 清掉中心周圍 3×3×3 內所有填充方塊（不動中心本身）。 */
    public static void removeParts(Level level, BlockPos center) {
        Block part = PGBlocks.AIRDROP_PART.get();
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
            if (level.getBlockState(q).is(part)) level.removeBlock(q.immutable(), false);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        BlockPos center = centerOf(level, pos);
        if (center == null) { // 中心不見了：這格是殘留，直接清掉
            level.removeBlock(pos, false);
            return InteractionResult.PASS;
        }
        BlockState cs = level.getBlockState(center);
        return cs.use(level, player, hand, new BlockHitResult(hit.getLocation(), hit.getDirection(), center, hit.isInside()));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!level.isClientSide && !state.is(newState.getBlock())) {
            BlockPos center = centerAround(level, pos);
            if (center != null) level.removeBlock(center, false); // 中心的 onRemove 會清掉其餘填充方塊
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
        return new ItemStack(PGBlocks.CRATE_AIRDROP.get());
    }
}
