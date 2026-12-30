package com.provinggrounds.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * 檔案: TombstoneBlock.java
 * 目的: 墓碑。玩家在 BR 被淘汰時不噴裝，身上所有物品（含背包欄）收進死亡位置的墓碑。
 *   任何人右鍵都能打開查看並拿取（像箱子一樣，拿東西時一樣套用快捷欄規則）；拿空後墓碑自動消失。
 *   一局結束時（含強制停止、當機後的下一局）全部清除，見 modes/br/Tombstones。
 *   不會掉落物品，也不能被破壞（硬度 -1、爆炸抗性很高；任何爆炸都炸不掉墓碑，BlockProtection 也不讓爆炸
 *   炸掉墓碑正下方那一格，墓碑不會因為地板被炸掉而掉進洞裡）。
 *   受重力（使用者回饋）：下面沒有方塊時往下掉，掉到第一個能站的方塊上，裡面的物品跟著搬過去。
 */
public class TombstoneBlock extends BaseEntityBlock {

    private static final VoxelShape SHAPE = Shapes.or(
        Block.box(1, 0, 1, 15, 2, 15),   // 底座
        Block.box(3, 2, 6, 13, 14, 10)); // 碑身

    public TombstoneBlock(Properties props) {
        super(props);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        level.scheduleTick(pos, this, 2);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        if (from.equals(pos.below())) level.scheduleTick(pos, this, 2);
    }

    private static boolean canFallInto(Level level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.isAir() || s.canBeReplaced() || !s.getFluidState().isEmpty() && s.getCollisionShape(level, p).isEmpty();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        BlockPos to = pos;
        while (to.getY() > level.getMinBuildHeight() && canFallInto(level, to.below())) to = to.below();
        if (to.equals(pos)) return;
        BlockEntity be = level.getBlockEntity(pos);
        net.minecraft.nbt.CompoundTag data = be != null ? be.saveWithoutMetadata() : null;
        level.removeBlockEntity(pos);
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(to, state, Block.UPDATE_ALL);
        BlockEntity nbe = level.getBlockEntity(to);
        if (nbe != null && data != null) { nbe.load(data); nbe.setChanged(); }
        com.provinggrounds.modes.br.Tombstones.moved(level, pos, to);
    }

    /** 爆炸炸不掉墓碑：就算別的模組把它列進受害方塊，這裡也什麼都不做。 */
    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, net.minecraft.world.level.Explosion explosion) {}

    @Override
    public boolean canDropFromExplosion(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.world.level.Explosion explosion) {
        return false;
    }

    /** 生物（凋零、終界龍等）也破壞不了。 */
    @Override
    public boolean canEntityDestroy(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.world.entity.Entity entity) {
        return false;
    }

    /** 外觀由客戶端方塊實體渲染器 {@code ui/TombstoneRenderer} 畫（靠近或瞄準時要變半透明，區塊網格做不到）。 */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    /** 外框與右鍵瞄準判定用的形狀（子彈、投擲物也沿用，見 core/BulletShapes）。 */
    public static VoxelShape hitShape() {
        return SHAPE;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    /** 墓碑沒有碰撞箱（所有模式）：玩家、AI、生物都能直接穿過，不會卡住；仍可瞄準右鍵打開。 */
    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    /** 視線判定（AI 的 VISUAL 射線）維持原本的形狀：墓碑照舊擋視線，只是不擋人。 */
    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TombstoneBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof TombstoneBlockEntity t && !player.isSpectator()) {
            if (t.fakeOwner() == null) {
                if (!(player instanceof net.minecraft.server.level.ServerPlayer sp1 && com.provinggrounds.events.NearbyOpen.tryOpen(sp1))) player.openMenu(t);
            }
            else if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
                if (com.provinggrounds.special.ActionLock.blocksActions(sp)) return InteractionResult.FAIL;
                com.provinggrounds.special.ReconSpecials.fakeCorpseOpened(sp, pos, t.fakeOwner()); // 死屍偽裝的陷阱
            }
        }
        return InteractionResult.CONSUME;
    }
}
