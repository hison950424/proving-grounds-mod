package com.provinggrounds.mixin;

import com.provinggrounds.core.SlabRampShapes;
import com.provinggrounds.core.StairRampShapes;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: BlockCollisionMixin.java
 * 目的: 雙端方塊碰撞箱調整：
 *   1. 無實體化（計畫書 9）：5 秒內可以直接穿過厚度 1 格的任何水平牆壁方塊（不穿地板、不穿基岩／屏障）。
 *   2. 正放樓梯（Half.BOTTOM）改為 45° 平滑斜坡碰撞箱（StairRampShapes），走樓梯時不抖動。
 *   3. 半磚（SlabBlock）與緊鄰下半磚的實心方塊對生物改為平滑斜坡過渡（SlabRampShapes），不影響子彈與掉落物判定。
 *   4. 柵欄、石牆與關閉中的柵欄門碰撞高度改為與一般方塊相同的 1 格（沿用外觀 VoxelShape），可直接跳上／跳過。
 *   6. 電梯平台（第 28 批）：平台所在的空格回傳平台板形狀（lift/Lifts）。
 *   5. 巨大化：腳底高度以上的方塊對巨人沒有碰撞。
 *   方法名稱同時寫開發環境名稱與 SRG 名稱（getCollisionShape = m_60742_），不需要 refmap。
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockCollisionMixin {

    /** 柵欄／石牆／關閉柵欄門的 1 格整齊高度碰撞箱快取（將外觀水平投影拉齊至 y = 0..1，避免矮牆 0.875 導致 1 格跳不上 2 格）。 */
    @Unique
    private static final Map<BlockState, VoxelShape> PROVINGGROUNDS_ONE_BLOCK_FENCE_WALL = new ConcurrentHashMap<>();

    @Unique
    private static VoxelShape provinggrounds$normalizeOneBlockHeight(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return PROVINGGROUNDS_ONE_BLOCK_FENCE_WALL.computeIfAbsent(state, st -> {
            VoxelShape visual = st.getShape(level, pos, ctx);
            if (visual.isEmpty()) return visual;
            VoxelShape out = Shapes.empty();
            for (AABB box : visual.toAabbs()) {
                out = Shapes.or(out, Shapes.box(box.minX, 0.0, box.minZ, box.maxX, 1.0, box.maxZ));
            }
            return out.optimize();
        });
    }

    @Inject(method = { "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
                       "m_60742_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$customCollision(BlockGetter level, BlockPos pos, CollisionContext ctx, CallbackInfoReturnable<VoxelShape> cir) {
        if (ctx instanceof EntityCollisionContext ecc) {
            Entity e = ecc.getEntity();
            // 第 28 批：電梯平台不是方塊，由井道裡的空格提供碰撞（真人在伺服器端除外，移動由他的客戶端算）
            if (e != null && com.provinggrounds.lift.Lifts.solidFor(e) && (((BlockBehaviour.BlockStateBase) (Object) this).isAir() || ((BlockBehaviour.BlockStateBase) (Object) this).canBeReplaced())) {
                VoxelShape slab = com.provinggrounds.lift.Lifts.slab(level, pos);
                if (!slab.isEmpty()) {
                    cir.setReturnValue(slab);
                    return;
                }
            }
            // 巨大化：只站得住腳底以下的方塊，身體高度以上的一律不擋（大逃殺裡會順便撞碎）
            if (e != null && SpecialHooks.isGiant(e) && pos.getY() >= net.minecraft.util.Mth.ceil(e.getY() - 0.01)) {
                cir.setReturnValue(Shapes.empty());
                return;
            }
            if (e != null && SpecialHooks.isEthereal(e)) {
                BlockBehaviour.BlockStateBase self = (BlockBehaviour.BlockStateBase) (Object) this;
                if (!self.is(Blocks.BEDROCK) && !self.is(Blocks.BARRIER)) {
                    int feetY = (int) Math.floor(e.getY());
                    if (pos.getY() >= feetY && pos.getY() <= feetY + 2) { // 不穿腳下地板，只穿身體高度的牆
                        BlockPos pPos = e.blockPosition();
                        int dx = pos.getX() - pPos.getX();
                        int dz = pos.getZ() - pPos.getZ();
                        if (dx == 0 && dz == 0) {
                            boolean ew = !level.getBlockState(pos.west()).blocksMotion() && !level.getBlockState(pos.east()).blocksMotion();
                            boolean ns = !level.getBlockState(pos.north()).blocksMotion() && !level.getBlockState(pos.south()).blocksMotion();
                            if (ew || ns) cir.setReturnValue(Shapes.empty());
                            return;
                        }
                        if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                            BlockPos beyond = pos.offset(Integer.signum(dx), 0, Integer.signum(dz));
                            if (!level.getBlockState(beyond).blocksMotion()) {
                                cir.setReturnValue(Shapes.empty());
                                return;
                            }
                        }
                    }
                }
            }
        }

        if (!((Object) this instanceof BlockState state)) return;

        // 投擲物（手榴彈、丟出類特殊道具、拋繩梯與它們的瞄準射線）穿過所有原版樹葉；迷宮樹葉不在樹葉標籤內，照樣擋
        if (state.is(BlockTags.LEAVES) && com.provinggrounds.core.GapShapes.passesLeaves(ctx)) {
            cir.setReturnValue(Shapes.empty());
            return;
        }

        // 0.89.4：投擲物與丟出類道具（含瞄準射線）穿過鏤空處，形狀同子彈
        if (com.provinggrounds.core.GapShapes.passes(ctx)) {
            VoxelShape gap = com.provinggrounds.core.BulletShapes.shape(state);
            if (gap != null) {
                cir.setReturnValue(gap);
                return;
            }
        }

        // 正放樓梯改為 45° 斜坡碰撞箱
        if (state.getBlock() instanceof StairBlock && state.hasProperty(StairBlock.HALF) && state.getValue(StairBlock.HALF) == Half.BOTTOM) {
            // 翻越階梯途中：路徑上的樓梯暫時不擋本人，避免側面被推擠、伺服器把位置拉回
            if (ctx instanceof EntityCollisionContext ecc
                    && com.provinggrounds.core.WallClimb.ignoresStairCollision(ecc.getEntity(), pos)) {
                cir.setReturnValue(Shapes.empty());
                return;
            }
            cir.setReturnValue(StairRampShapes.forState(state));
            return;
        }

        // 計畫書 31：原版樹葉對生物沒有碰撞（走得進去；緩速與緩降在 LeavesEvents）
        if (ctx instanceof EntityCollisionContext ecc && ecc.getEntity() instanceof LivingEntity && state.is(BlockTags.LEAVES)) {
            cir.setReturnValue(Shapes.empty());
            return;
        }

        // 半磚與相鄰高差方塊只針對生物提供平滑斜坡過渡（保留子彈與空查詢的方正碰撞邊界）
        if (ctx instanceof EntityCollisionContext ecc && ecc.getEntity() instanceof LivingEntity) {
            VoxelShape slabRamp = SlabRampShapes.getRampShape(level, pos, state);
            if (slabRamp != null) {
                cir.setReturnValue(slabRamp);
                return;
            }
        }

        // 柵欄、石牆與關閉的柵欄門碰撞高度統一為精確 1 格（單層或疊兩層皆為每格 1.0 高，可從 1 格牆順利跳上 2 格牆）
        if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
                || (state.is(BlockTags.FENCE_GATES) && state.hasProperty(FenceGateBlock.OPEN) && !state.getValue(FenceGateBlock.OPEN))) {
            // 0.89.4：改成完全照外觀（石牆柱 1.0、矮牆側臂 0.875、柵欄柱 1.0），不再拉齊成整格
            VoxelShape visual = state.getShape(level, pos, ctx);
            if (!visual.isEmpty()) {
                cir.setReturnValue(visual);
            }
        }
    }

    /** 樹葉的視覺形狀維持整格（原版預設等於碰撞形狀），AI 的視線射線（VISUAL 模式）才不會看穿樹葉。 */
    @Inject(method = { "getVisualShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
                       "m_60771_" }, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$leavesVisual(BlockGetter level, BlockPos pos, CollisionContext ctx, CallbackInfoReturnable<VoxelShape> cir) {
        if ((Object) this instanceof BlockState state && state.is(BlockTags.LEAVES)) cir.setReturnValue(Shapes.block());
    }

    /**
     * 緊鄰下半磚的實心方塊／雙層半磚已提供斜坡碰撞過渡（SlabRampShapes），必須如同原版樓梯回傳 isSuffocating = false；
     * 否則 LocalPlayer.moveTowardsClosestSpace() 會以整個方塊 X-Z 投影判定玩家腳部卡在實心方塊內，
     * 每 tick 施加 -0.1 反向推力把玩家推回半磚上而走不上去。
     */
    @Inject(method = { "isSuffocating(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z",
                       "m_60828_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$noSuffocateOnSlabRamp(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof BlockState state)) return;
        if (SlabRampShapes.isRampBlock(level, pos, state) || SlabRampShapes.isNearRamp(level, pos, state)) {
            cir.setReturnValue(false);
        }
    }
}
