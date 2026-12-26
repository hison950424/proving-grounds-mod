package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * 檔案: ParkourBlock.java
 * 目的: 跑酷起點、檢查點、返回、終點方塊（完整方塊，外觀與碰撞箱一致）。
 *   放置完全照原版流程，不在伺服器端取消（取消會讓客戶端殘留幽靈方塊）。
 *   踩踏與連結只在伺服器端處理，邏輯在 {@link ParkourCourse}。執行者：玩家。
 */
public class ParkourBlock extends Block {

    public enum Kind { START, CHECKPOINT, RETURN, END, STOP }

    private final Kind kind;

    public ParkourBlock(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (level.isClientSide) return;
        if (!(entity instanceof ServerPlayer serverPlayer)) return;
        ParkourCourse.stepped(serverPlayer, pos); // 只記下來，傳送與結算在伺服器 tick 處理
    }

    /** 拿著「終點方塊」右鍵起點 = 選取起點（兩端都回傳成功，客戶端不會預測放置方塊）。 */
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (kind != Kind.START) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        if (!(Block.byItem(held.getItem()) instanceof ParkourBlock other) || other.kind != Kind.END) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp) ParkourCourse.select(sp, pos);
        return InteractionResult.CONSUME;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        if (placer instanceof ServerPlayer sp) ParkourCourse.placed(sp, pos, kind);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!level.isClientSide && level instanceof ServerLevel server && !state.is(newState.getBlock())) {
            ParkourCourse.removed(server, pos, kind);
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
