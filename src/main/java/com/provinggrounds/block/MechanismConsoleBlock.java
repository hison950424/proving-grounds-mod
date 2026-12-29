package com.provinggrounds.block;

import com.provinggrounds.modes.br.CastleMechanisms;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 檔案: MechanismConsoleBlock.java
 * 目的: 山吹城的機關台（石座＋拉桿＋狀態燈）：綠燈＝通行中可以關、紅燈＝關閉、黃燈＝冷卻中。
 *   互動（F 或空手右鍵）交給 modes/br/CastleMechanisms。
 */
public class MechanismConsoleBlock extends Block {

    public enum State implements StringRepresentable {
        OPEN, CLOSED, COOLDOWN;

        @Override
        public String getSerializedName() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    public static final EnumProperty<State> STATE = EnumProperty.create("state", State.class);

    private static final VoxelShape SHAPE = Shapes.or(Block.box(2, 0, 2, 14, 10, 14), Block.box(1, 10, 1, 15, 13, 15));

    public MechanismConsoleBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(STATE, State.OPEN));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(STATE); }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) { return SHAPE; }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) CastleMechanisms.use(sp, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
