package com.provinggrounds.block;

import com.provinggrounds.events.InteractEvents;
import com.provinggrounds.lift.LiftDoor;
import com.provinggrounds.lift.Lifts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * 檔案: ElevatorDoorBlock.java（第 32 批）
 * 目的: 電梯每一層的滑門。放在井道旁邊那一格（跟停靠高度同高，往上疊幾格就多高、左右相連就是同一道門），
 *   FACING＝朝外（走道那一側），門板貼著井道那一側。什麼時候開關由 lift/Lifts 決定（規則在 LiftDoor）；
 *   全關時由方塊模型畫，動的時候由 ui/LiftRenderer 畫（方塊本身隱形）。
 */
public class ElevatorDoorBlock extends HorizontalDirectionalBlock {

    /** 從走道看這一格是左門板、右門板，還是左右各半片。 */
    public enum Leaf implements StringRepresentable {
        LEFT("left"), RIGHT("right"), BOTH("both");

        private final String id;

        Leaf(String id) { this.id = id; }

        @Override
        public String getSerializedName() { return id; }
    }

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<LiftDoor.Phase> PHASE = EnumProperty.create("phase", LiftDoor.Phase.class);
    public static final EnumProperty<Leaf> LEAF = EnumProperty.create("leaf", Leaf.class);

    /**
     * 門板往牆內縮 2 像素（模型 z 11.2～13.6，碰撞與子彈擋 11～14）：門面比兩旁的牆面低，開關時門板被牆面邊緣蓋住，
     * 看起來是滑進牆裡；車廂側多出的 2 像素是淺凹槽（碰撞箱不在那裡，人可以站進去，防夾範圍 Lifts.doorway 涵蓋它）。
     * 模型在 tools/make_elevator_assets.py，改這裡要一起改。
     */
    private static final VoxelShape NORTH = Block.box(0, 0, 11, 16, 16, 14), SOUTH = Block.box(0, 0, 2, 16, 16, 5),
        WEST = Block.box(11, 0, 0, 14, 16, 16), EAST = Block.box(2, 0, 0, 5, 16, 16);

    public ElevatorDoorBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PHASE, LiftDoor.Phase.SHUT).setValue(LEAF, Leaf.BOTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, PHASE, LEAF); }

    private static VoxelShape panel(BlockState s) {
        return switch (s.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            default -> NORTH;
        };
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return s.getValue(PHASE).solid() || ctx.isHoldingItem(asItem()) ? panel(s) : Shapes.empty(); // 拿著門的人要選得到開著的門才拆得掉
    }

    @Override
    public VoxelShape getCollisionShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (!s.getValue(PHASE).solid()) return Shapes.empty();
        // 門剛關上：真人的位置封包比伺服器慢，這時擋住會把人拉回去
        if (ctx instanceof EntityCollisionContext e && e.getEntity() instanceof ServerPlayer p && !Lifts.solidFor(p) && Lifts.justShut(level, pos)) return Shapes.empty();
        return panel(s);
    }

    @Override
    public VoxelShape getVisualShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return s.getValue(PHASE).solid() ? panel(s) : Shapes.empty();
    }

    @Override
    public RenderShape getRenderShape(BlockState s) { return s.getValue(PHASE) == LiftDoor.Phase.SHUT ? RenderShape.MODEL : RenderShape.INVISIBLE; }

    // ── 放置與連接 ──────────────────────────────────────────────────────────

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockPos pos = ctx.getClickedPos();
        Direction face = null;
        for (Direction d : ctx.getNearestLookingDirections()) { // 井道在哪一側就背對那一側，好幾側時取看的方向
            if (d.getAxis().isHorizontal() && face == null && Lifts.inShaft(ctx.getLevel(), pos.relative(d))) face = d.getOpposite();
        }
        if (face == null) face = ctx.getHorizontalDirection().getOpposite();
        return joined(defaultBlockState().setValue(FACING, face), ctx.getLevel(), pos);
    }

    /** 一次放兩格高。 */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState s, @Nullable LivingEntity by, ItemStack stack) {
        BlockPos up = pos.above();
        if (!level.isClientSide && !level.getBlockState(pos.below()).is(this) && level.isInWorldBounds(up) && level.getBlockState(up).canBeReplaced())
            level.setBlock(up, joined(s, level, up), Block.UPDATE_ALL);
    }

    @Override
    public BlockState updateShape(BlockState s, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        return side.getAxis().isHorizontal() ? joined(s, level, pos) : s;
    }

    private BlockState joined(BlockState s, BlockGetter level, BlockPos pos) {
        Direction cw = s.getValue(FACING).getClockWise(); // 從走道看門，順時針那一側是左手邊
        boolean left = mate(s, level.getBlockState(pos.relative(cw))), right = mate(s, level.getBlockState(pos.relative(cw.getOpposite())));
        return s.setValue(LEAF, left == right ? Leaf.BOTH : right ? Leaf.LEFT : Leaf.RIGHT);
    }

    private boolean mate(BlockState s, BlockState o) { return o.is(this) && o.getValue(FACING) == s.getValue(FACING); }

    @Override
    public BlockState rotate(BlockState s, Rotation r) { return s.setValue(FACING, r.rotate(s.getValue(FACING))); }

    @Override
    public BlockState mirror(BlockState s, Mirror m) {
        BlockState out = s.rotate(m.getRotation(s.getValue(FACING)));
        return m == Mirror.NONE || s.getValue(LEAF) == Leaf.BOTH ? out : out.setValue(LEAF, s.getValue(LEAF) == Leaf.LEFT ? Leaf.RIGHT : Leaf.LEFT);
    }

    // ── 整扇一起拆（像原版的門）──────────────────────────────────────────────

    /** 整扇門的格子數上限（同朝向、在同一個平面上左右上下相連；實際一道門最多約 寬×4）。 */
    private static final int GROUP_CAP = 64;

    /** 跟 start 同朝向、同平面上相連的所有門格（含 start）。 */
    private java.util.List<BlockPos> group(BlockGetter level, BlockPos start, BlockState s) {
        Direction along = s.getValue(FACING).getClockWise();
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        java.util.ArrayDeque<BlockPos> todo = new java.util.ArrayDeque<>();
        out.add(start);
        todo.add(start);
        while (!todo.isEmpty() && out.size() < GROUP_CAP) {
            BlockPos p = todo.poll();
            for (BlockPos n : new BlockPos[] { p.relative(along), p.relative(along.getOpposite()), p.above(), p.below() }) {
                if (out.size() >= GROUP_CAP || out.contains(n) || !mate(s, level.getBlockState(n))) continue;
                out.add(n);
                todo.add(n);
            }
        }
        return out;
    }

    /**
     * 玩家拆任何一格，整扇一起拆（只有玩家親手拆會連動；子彈、近戰、爆炸本來就打不壞）。
     * 這格照一般戰利品表掉 1 個；其餘格不各掉一個：放的時候 1 個物品放兩格高，所以多出來的格子換算成每 2 格 1 個補給生存模式的玩家。
     */
    @Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState s, Player player) {
        if (!level.isClientSide) {
            java.util.List<BlockPos> cells = group(level, pos, s);
            for (BlockPos p : cells) if (!p.equals(pos)) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
            if (!player.isCreative()) for (int i = 0, extra = (cells.size() + 1) / 2 - 1; i < extra; i++) Block.popResource(level, pos, new ItemStack(this));
        }
        super.playerWillDestroy(level, pos, s, player);
    }

    @Override
    public void onPlace(BlockState s, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(s, level, pos, old, moving);
        if (!old.is(this)) Lifts.doorsChanged(level);
    }

    @Override
    public void onRemove(BlockState s, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(s, level, pos, now, moving);
        if (!now.is(this)) Lifts.doorsChanged(level);
    }

    /** 人在井道裡才能從內側開門（走道這側要按呼叫按鈕）。 */
    @Override
    public InteractionResult use(BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND || !Lifts.canOpenFromInside(player, pos, s)) return InteractionResult.PASS;
        if (!player.getMainHandItem().isEmpty() && !InteractEvents.byKey(player)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) Lifts.openFromInside(sp, pos, s);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
