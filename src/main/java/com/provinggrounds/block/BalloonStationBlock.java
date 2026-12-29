package com.provinggrounds.block;

import com.provinggrounds.modes.br.ReconBalloons;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 檔案: BalloonStationBlock.java
 * 目的: 萬象大陸的偵查氣球站（第 29 批）：可用時台上繫著一顆小氣球、亮綠燈，升空中與冷卻中只剩底座、亮紅燈。
 *   互動（F 或空手右鍵）交給 modes/br/ReconBalloons。
 */
public class BalloonStationBlock extends Block {

    public static final BooleanProperty READY = BooleanProperty.create("ready");
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 12, 15);

    public BalloonStationBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(READY, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(READY); }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) { return SHAPE; }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) ReconBalloons.use(sp, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
