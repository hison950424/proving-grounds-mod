package com.provinggrounds.block;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * 檔案: RopeLadderBlock.java
 * 目的: 戰術可拋繩梯（Tactical Deployable Rope Ladder）：
 *   - 頂部鉤爪節點（anchor=true，整條共用 50 點血量 hp=1..50）與下方垂掛繩梯節點（anchor=false，最多向下展開 15 格至實心地面）。
 *   - 用 climbable 標籤當梯子（AI 尋路也認得），攀爬速度 1.4 倍（RopeLadderEvents）。
 *   - 新版身法不把繩梯當牆：抓牆、窺探、滑牆只看後面的牆（WallClimb）。
 *   - 子彈與近戰打中任何一節，都扣頂部鉤爪同一條血量（扣的量＝武器顯示傷害，見 RopeLadderDamage.toHpDamage），歸零整條崩落；爆炸直接整條炸斷；打斷、爆炸摧毀或失依時，下方所有繩梯節點連鎖收起消失。
 */
public class RopeLadderBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty ANCHOR = BooleanProperty.create("anchor");
    public static final IntegerProperty HP = IntegerProperty.create("hp", 1, RopeLadderDamage.MAX_HP);

    /** 0.88.39 起不限制架設距離（保留常數供舊程式參考，不再使用）。 */
    public static final double MAX_THROW_RANGE_BLOCKS = Double.MAX_VALUE;
    public static final int MAX_LADDER_DROP_BLOCKS = 15; // 0.88.41：從落點往下最多 15 格，先碰到方塊就停

    private static final VoxelShape SHAPE_NORTH = Block.box(0.0, 0.0, 12.5, 16.0, 16.0, 16.0);
    private static final VoxelShape SHAPE_SOUTH = Block.box(0.0, 0.0, 0.0, 16.0, 16.0, 3.5);
    private static final VoxelShape SHAPE_WEST = Block.box(12.5, 0.0, 0.0, 16.0, 16.0, 16.0);
    private static final VoxelShape SHAPE_EAST = Block.box(0.0, 0.0, 0.0, 3.5, 16.0, 16.0);

    public RopeLadderBlock(BlockBehaviour.Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any()
            .setValue(FACING, Direction.NORTH)
            .setValue(ANCHOR, false)
            .setValue(HP, RopeLadderDamage.MAX_HP));
    }

    public static boolean is(BlockState state) {
        return state.getBlock() instanceof RopeLadderBlock;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ANCHOR, HP);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    private static VoxelShape shapeFor(BlockState state) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SHAPE_SOUTH;
            case WEST -> SHAPE_WEST;
            case EAST -> SHAPE_EAST;
            default -> SHAPE_NORTH;
        };
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeFor(state);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeFor(state);
    }

    @Override
    public boolean isLadder(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
        return true;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level,
                                  BlockPos pos, BlockPos neighborPos) {
        if (!state.getValue(ANCHOR)) {
            if (dir == Direction.UP && !neighbor.is(this)) {
                return Blocks.AIR.defaultBlockState();
            }
        } else {
            Direction facing = state.getValue(FACING);
            if (!hasAnchorSupport(level, pos, facing)) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        return super.updateShape(state, dir, neighbor, level, pos, neighborPos);
    }

    @Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && state.getValue(ANCHOR)) {
            collapseDownward(level, pos.below());
        }
        super.playerWillDestroy(level, pos, state, player);
    }

    /** 檢查頂端鉤爪後方（同層牆壁或窗沿／屋簷下緣）是否具實心支撐。 */
    public static boolean hasAnchorSupport(LevelReader level, BlockPos anchorPos, Direction facing) {
        BlockPos back = anchorPos.relative(facing.getOpposite());
        if (isSolidAnchorSurface(level, back)) return true;
        if (isSolidAnchorSurface(level, back.below())) return true;
        if (isSolidAnchorSurface(level, anchorPos.above())) return true; // 天花板、屋簷底：掛在正上方的方塊下面
        // 0.88.39：凸塊邊緣：鉤爪左右任一側（同層）有實心方塊也可以鉤住
        return isSolidAnchorSurface(level, anchorPos.relative(facing.getClockWise())) || isSolidAnchorSurface(level, anchorPos.relative(facing.getCounterClockWise()));
    }

    /** 沿牆往上找：只要上一格是空的而且背後還有支撐，鉤爪就往上提，丟在牆的任何高度都得到整面的梯子。 */
    private static BlockPos raiseAnchor(ServerLevel level, BlockPos start, Direction facing) {
        BlockPos anchor = start;
        for (int i = 0; i < 64; i++) {
            BlockPos next = anchor.above();
            if (next.getY() >= level.getMaxBuildHeight() - 1) break;
            if (!level.getBlockState(next).canBeReplaced()) break;
            // 往上提的時候只認「同一層背後有牆」或「正上方有天花板」：
            // 不能因為背後下一格有牆就再提一格，否則鉤爪會比牆頂多出一格（0.72.6）
            BlockPos back = next.relative(facing.getOpposite());
            if (!isSolidAnchorSurface(level, back) && !isSolidAnchorSurface(level, next.above())) break;
            anchor = next;
        }
        return anchor;
    }

    private static boolean isSolidAnchorSurface(LevelReader level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof RopeLadderBlock) return false;
        return !s.isAir() && !s.getCollisionShape(level, pos).isEmpty();
    }

    /** 命中牆面／窗沿／屋簷時，在頂端錨定鋼爪並向下最多展開 15 格（遇實心方塊提前停止）。 */
    public static boolean deployFromImpact(ServerLevel level, BlockHitResult hit, Vec3 origin) {
        return deployReason(level, hit, origin) == null;
    }

    /** 一個可能的架設位置：梯子朝向、起點格、要不要沿牆往上提鉤爪。 */
    private record Candidate(Direction facing, BlockPos start, boolean raise) {}

    /**
     * 架設；成功回 null，失敗回原因（給投擲者看的提示，退回繩梯）。
     * 0.88.36：不再只看命中面那一個方向。凹凸不平的牆打到的常是凸塊的側面、頂面或底面，原本只試一種就放棄；
     * 現在依序試「命中面」「命中方塊朝向投擲者的那幾面」，第一個放得下的就用（只會更容易成功，不改距離與長度規則）。
     */
    @Nullable
    public static String deployReason(ServerLevel level, BlockHitResult hit, Vec3 origin) {

        Direction hitDir = hit.getDirection();
        BlockPos hitBlock = hit.getBlockPos();
        Vec3 toward = origin.subtract(hit.getLocation());
        Direction preferred = Direction.getNearest(toward.x, 0.0, toward.z);
        if (!preferred.getAxis().isHorizontal()) preferred = Direction.NORTH;
        Direction[] order = new Direction[] { preferred, preferred.getClockWise(), preferred.getCounterClockWise(), preferred.getOpposite() };

        java.util.List<Candidate> list = new java.util.ArrayList<>();
        if (hitDir.getAxis().isHorizontal()) {
            list.add(new Candidate(hitDir, hitBlock.relative(hitDir), true));
        } else if (hitDir == Direction.DOWN) {
            // 打在天花板、屋簷底：鉤爪掛在該方塊下方，梯子朝向丟的人
            list.add(new Candidate(preferred, hitBlock.below(), false));
        } else {
            // 擊中平台／窗台頂面：優先沿拋擲來源方向尋找可懸垂的外側邊緣
            for (Direction d : order) {
                BlockPos side = hitBlock.relative(d);
                if (level.getBlockState(side).canBeReplaced() && level.getBlockState(side.below()).canBeReplaced()) list.add(new Candidate(d, side, true));
            }
            list.add(new Candidate(order[0], hitBlock.relative(order[0]), true));
            // 平地：在命中點水平 3 格內找最近的直立牆面，找到就照打牆處理
            BlockPos ground = hitBlock.above();
            for (int r = 1; r <= 3; r++) {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos cell = ground.relative(d, r);
                    if (level.getBlockState(cell).canBeReplaced() && isSolidAnchorSurface(level, cell.relative(d))) list.add(new Candidate(d.getOpposite(), cell, true));
                }
            }
        }
        // 備援：命中方塊自己朝向投擲者的各個側面（凹凸牆打到凸塊側面、頂面、底面時用）
        for (Direction d : order) list.add(new Candidate(d, hitBlock.relative(d), true));

        boolean blocked = false;
        for (Candidate c : list) {
            BlockPos anchorPos = c.start(); // 0.88.39：不再往上提，落點就是梯子最上端
            if (!level.getBlockState(anchorPos).canBeReplaced()) { blocked = true; continue; }
            // 0.89.6：朝向一律由掛載的牆面決定（背貼牆、正面朝外），不再跟著投擲方向轉
            Direction face = wallFacing(level, anchorPos, c.facing());
            if (!hasAnchorSupport(level, anchorPos, face)) continue;
            place(level, face, anchorPos);
            return null;
        }
        return blocked ? "鉤爪的位置被擋住，繩梯收回" : "找不到可以鉤住的牆面或屋簷，繩梯收回";
    }

    /**
     * 依實際可掛的牆決定朝向：先看偏好方向的背後（同層、再看下一格）有沒有實心；沒有就換其他水平方向；
     * 都沒有（只剩左右凸塊邊緣）就背對那側的實心方塊；全都沒有才用偏好方向（例如只靠天花板）。
     */
    private static Direction wallFacing(LevelReader level, BlockPos anchorPos, Direction pref) {
        Direction[] order = { pref, pref.getClockWise(), pref.getCounterClockWise(), pref.getOpposite() };
        for (Direction f : order) if (isSolidAnchorSurface(level, anchorPos.relative(f.getOpposite()))) return f;
        for (Direction f : order) if (isSolidAnchorSurface(level, anchorPos.relative(f.getOpposite()).below())) return f;
        for (Direction f : order) if (isSolidAnchorSurface(level, anchorPos.relative(f))) return f.getOpposite();
        return pref;
    }

    private static void place(ServerLevel level, Direction facing, BlockPos anchorPos) {
        BlockState anchorState = PGBlocks.ROPE_LADDER_BLOCK.get().defaultBlockState()
            .setValue(FACING, facing)
            .setValue(ANCHOR, true)
            .setValue(HP, RopeLadderDamage.MAX_HP);
        level.setBlock(anchorPos, anchorState, Block.UPDATE_ALL);

        BlockState rungState = PGBlocks.ROPE_LADDER_BLOCK.get().defaultBlockState()
            .setValue(FACING, facing)
            .setValue(ANCHOR, false)
            .setValue(HP, RopeLadderDamage.MAX_HP);

        for (int dy = 1; dy <= MAX_LADDER_DROP_BLOCKS; dy++) {
            BlockPos p = anchorPos.below(dy);
            if (p.getY() <= level.getMinBuildHeight()) break;
            BlockState existing = level.getBlockState(p);
            if (!existing.canBeReplaced()) break; // 遇到實心地面或阻擋方塊立即停止展開
            level.setBlock(p, rungState, Block.UPDATE_ALL);
        }

        level.playSound(null, anchorPos, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1.05f, 1.15f);
        level.sendParticles(ParticleTypes.CRIT, anchorPos.getX() + 0.5, anchorPos.getY() + 0.7, anchorPos.getZ() + 0.5, 6, 0.15, 0.15, 0.15, 0.02);
    }

    /** 找出這一節繩梯所屬的頂端鉤爪；這格不是繩梯或沒有鉤爪時回傳 null。 */
    @Nullable
    public static BlockPos findAnchor(BlockGetter level, BlockPos pos) {
        int dy = RopeLadderDamage.anchorOffset(
            n -> level.getBlockState(pos.above(n)).getBlock() instanceof RopeLadderBlock,
            n -> level.getBlockState(pos.above(n)).getValue(ANCHOR),
            MAX_LADDER_DROP_BLOCKS);
        return dy < 0 ? null : pos.above(dy).immutable();
    }

    /** 子彈或攻擊命中頂部鉤爪血量（damage 為整數血量點數）：扣血至 0 時擊碎鉤爪並使整條繩梯崩落。 */
    public static void damageAnchor(ServerLevel level, BlockPos pos, int damage, @Nullable LivingEntity attacker) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof RopeLadderBlock) || !state.getValue(ANCHOR)) return;
        int curHp = state.getValue(HP);
        int nextHp = RopeLadderDamage.remainingHp(curHp, damage);
        if (nextHp <= 0) {
            level.playSound(null, pos, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1.1f, 0.85f);
            level.destroyBlock(pos, false, attacker);
            collapseDownward(level, pos.below());
        } else {
            level.setBlock(pos, state.setValue(HP, nextHp), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.ANVIL_HIT, SoundSource.BLOCKS, 0.65f, 1.6f);
            level.sendParticles(ParticleTypes.CRIT, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4, 0.12, 0.12, 0.12, 0.04);
        }
    }

    /** 從 startPos 起向下收起整串懸掛繩梯。 */
    public static void collapseDownward(Level level, BlockPos startPos) {
        for (int dy = 0; dy <= MAX_LADDER_DROP_BLOCKS + 1; dy++) {
            BlockPos p = startPos.below(dy);
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof RopeLadderBlock)) break;
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
        }
    }
}
