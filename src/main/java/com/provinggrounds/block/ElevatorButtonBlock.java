package com.provinggrounds.block;

import com.provinggrounds.events.InteractEvents;
import com.provinggrounds.lift.Lifts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 檔案: ElevatorButtonBlock.java（第 28 批）
 * 目的: 電梯呼叫按鈕：貼在電梯旁（水平 2 格內）的牆上、地板往上第 2 格；一顆按鈕＝一層，平台停靠時跟這層地板齊平。
 *   空手按右鍵或互動鍵、拿著東西只能按互動鍵。FACING＝按鈕面朝的方向（背後是牆）。
 */
public class ElevatorButtonBlock extends BaseEntityBlock {

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private static final VoxelShape NORTH = Block.box(4, 3, 14, 12, 14, 16), SOUTH = Block.box(4, 3, 0, 12, 14, 2),
        WEST = Block.box(14, 3, 4, 16, 14, 12), EAST = Block.box(0, 3, 4, 2, 14, 12);

    public ElevatorButtonBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING); }

    @javax.annotation.Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        if (Lifts.atStopLimit(ctx.getLevel(), ctx.getClickedPos())) { // 一部電梯最多 15 層
            if (ctx.getPlayer() != null && !ctx.getLevel().isClientSide)
                ctx.getPlayer().displayClientMessage(net.minecraft.network.chat.Component.literal("這部電梯已經有 15 層，不能再多放呼叫按鈕").withStyle(net.minecraft.ChatFormatting.RED), true);
            return null;
        }
        Direction face = ctx.getClickedFace();
        return defaultBlockState().setValue(FACING, face.getAxis().isHorizontal() ? face : ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation r) { return state.setValue(FACING, r.rotate(state.getValue(FACING))); }

    @Override
    public BlockState mirror(BlockState state, Mirror m) { return state.rotate(m.getRotation(state.getValue(FACING))); }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            default -> NORTH;
        };
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) { return Shapes.empty(); }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!player.getMainHandItem().isEmpty() && !InteractEvents.byKey(player)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) Lifts.call(sp, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new ElevatorButtonBlockEntity(pos, state); }
}
