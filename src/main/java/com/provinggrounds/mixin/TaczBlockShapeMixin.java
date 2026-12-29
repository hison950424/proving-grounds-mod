package com.provinggrounds.mixin;

import com.provinggrounds.core.BulletShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: TaczBlockShapeMixin.java
 * 目的: 子彈射線碰到柵欄、柵欄門、鐵柵欄時，改用 BulletShapes 的形狀判定（打在橫桿或立柱才算打中，縫隙穿過去）。
 *   搭配 data/tacz/tags/blocks/bullet_ignore.json（不再整格忽略這些方塊）。
 *   沒有自訂形狀的方塊一律維持 TACZ 原本的結果。沒裝 TACZ 或方法對不上時略過（@Pseudo、require = 0）。
 *   不用取消 AmmoHitBlockEvent 的方式穿透：那樣該 tick 方塊後方不會再找實體，會漏判。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.util.block.BlockRayTrace", remap = false)
public abstract class TaczBlockShapeMixin {

    @Inject(method = "getBlockHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/ClipContext;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/phys/BlockHitResult;",
        at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$bulletShape(Level level, ClipContext context, BlockPos pos, BlockState state,
                                                   CallbackInfoReturnable<BlockHitResult> cir) {
        if (state.isAir() || state.canBeReplaced()) { // 第 28 批：電梯平台會擋子彈
            VoxelShape slab = com.provinggrounds.lift.Lifts.slab(level, pos);
            BlockHitResult hit = slab.isEmpty() ? null : slab.clip(context.getFrom(), context.getTo(), pos);
            if (hit != null) {
                cir.setReturnValue(hit);
                return;
            }
        }
        if (state.is(net.minecraft.tags.BlockTags.LEAVES)) { // 計畫書 31：子彈穿過樹葉並扣耐久（伺服器端；客戶端只讓曳光穿過）
            if (level instanceof net.minecraft.server.level.ServerLevel sl) com.provinggrounds.core.BlockDurability.bulletThroughLeaves(sl, pos, state);
            cir.setReturnValue(null);
            return;
        }
        if (state.getBlock() instanceof com.provinggrounds.block.MazeLeavesBlock) { // 計畫書 27：迷宮樹葉也穿過並扣耐久
            if (level instanceof net.minecraft.server.level.ServerLevel sl) {
                if (com.provinggrounds.core.BlockDurability.mazeSeen(sl, pos)) com.provinggrounds.special.DeployedStructures.damage(sl, pos, com.provinggrounds.core.BlockDurability.LEAF_BULLET_DAMAGE);
            }
            cir.setReturnValue(null);
            return;
        }
        if (state.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock && !(state.getBlock().getClass() == net.minecraft.world.level.block.IronBarsBlock.class)
            || state.getBlock() instanceof net.minecraft.world.level.block.AbstractGlassBlock) { // 計劃書 01 D2：玻璃與玻璃片穿過並打破
            if (level instanceof net.minecraft.server.level.ServerLevel sl && !(state.getBlock() instanceof com.provinggrounds.block.PgPassGlassBlock) && !com.provinggrounds.core.PgGlassHelper.isReinforcedGlass(state)
                && com.provinggrounds.data.BlockLedger.isGlass(state)) {
                if (state.getBlock() instanceof net.minecraft.world.level.block.AbstractGlassBlock
                    || state.getCollisionShape(level, pos).clip(context.getFrom(), context.getTo(), pos) != null) { // 玻璃片只在打到板子本身時才破
                    if (com.provinggrounds.events.GlassEvents.pierceGlass(sl, pos, state)) { cir.setReturnValue(null); return; }
                }
            }
        }
        VoxelShape shape = BulletShapes.shape(state);
        if (shape == null) return;
        cir.setReturnValue(shape.clip(context.getFrom(), context.getTo(), pos)); // 沒打到形狀就回 null，射線繼續往後飛
    }
}
