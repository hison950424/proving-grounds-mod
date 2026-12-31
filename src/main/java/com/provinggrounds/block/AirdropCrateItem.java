package com.provinggrounds.block;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * 檔案: AirdropCrateItem.java
 * 目的: 空投箱的物品（創造分頁手動放置用）。空投箱是 3×3×3（中心 {@link AirdropCrateBlock}＋26 格
 *       {@link AirdropPartBlock}），模型從中心往外各延伸 1 格，所以不能像一般方塊直接放在點到的那一格：
 *       這裡把整個 3×3×3 貼著點到的面放，中心格往外退一格，模型不再穿進地板，碰撞也是完整的 27 格。
 *       27 格都必須是可取代的空間（空氣、草花等），且不可壓到實體，否則不放並在動作列提示。
 */
public class AirdropCrateItem extends BlockItem {

    public AirdropCrateItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult place(BlockPlaceContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (!ctx.canPlace()) return InteractionResult.FAIL;
        if (level.isClientSide) return InteractionResult.SUCCESS; // 實際放置只在伺服器端，客戶端等方塊更新封包

        BlockPos center = centerFor(ctx.getClickedPos(), ctx.getClickedFace());
        String why = blocker(level, center);
        if (why != null) {
            if (player != null) player.displayClientMessage(Component.literal("放不下空投箱：" + why), true);
            return InteractionResult.FAIL;
        }

        BlockState part = PGBlocks.AIRDROP_PART.get().defaultBlockState();
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
            if (q.equals(center)) continue;
            level.setBlock(q.immutable(), part, Block.UPDATE_ALL); // 先填充，最後放中心
        }
        level.setBlock(center, getBlock().defaultBlockState(), Block.UPDATE_ALL);

        var sound = getBlock().defaultBlockState().getSoundType();
        level.playSound(null, center, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1f) / 2f, sound.getPitch() * 0.8f);
        if (player == null || !player.getAbilities().instabuild) ctx.getItemInHand().shrink(1);
        return InteractionResult.CONSUME;
    }

    /** 3×3×3 貼著點到的面放：base 是一般方塊會放的那格，中心再往點到的面外退一格。 */
    static BlockPos centerFor(BlockPos base, Direction face) {
        return base.relative(face);
    }

    /** 27 格中有放不下的原因就回傳說明，都能放回傳 null。 */
    private static String blocker(Level level, BlockPos center) {
        if (center.getY() - 1 < level.getMinBuildHeight() || center.getY() + 1 >= level.getMaxBuildHeight()) return "超出世界高度";
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
            if (!level.getBlockState(q).canBeReplaced()) return "需要 3×3×3 的空位";
        }
        AABB box = new AABB(center.offset(-1, -1, -1), center.offset(2, 2, 2));
        for (Entity e : level.getEntities(null, box)) {
            if (!e.isSpectator() && e.isAlive() && !(e instanceof net.minecraft.world.entity.item.ItemEntity)) return "範圍內有生物";
        }
        return null;
    }
}
