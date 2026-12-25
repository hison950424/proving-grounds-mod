package com.provinggrounds.events;

import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.TombstoneBlock;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 檔案: NearbyOpen.java　目的: 按背包鍵時伺服器找附近的物資箱或墓碑並直接開啟（計劃書 34 階段 2），沿用方塊本身的 use（假箱、準備階段限制都照舊）。 */
public final class NearbyOpen {

    private NearbyOpen() {}

    /** 回傳 true＝找到並已處理（開箱或觸發）；false＝附近沒有，客戶端要開物品欄。 */
    public static boolean tryOpen(ServerPlayer p) {
        if (!HotbarRules.activeBr(p) || !(p.level() instanceof ServerLevel level)) return false;
        double reach = Math.min(4.5, p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()) + 0.5);
        Vec3 eye = p.getEyePosition();
        BlockPos target = null;
        // 準心指著的優先
        BlockHitResult aim = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (aim.getType() == HitResult.Type.BLOCK && openable(level.getBlockState(aim.getBlockPos()))) target = aim.getBlockPos();
        if (target == null) {
            double best = reach * reach;
            int r = (int) Math.ceil(reach);
            BlockPos c = BlockPos.containing(eye);
            for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
                BlockPos pos = c.offset(dx, dy, dz);
                if (!openable(level.getBlockState(pos))) continue;
                Vec3 mid = Vec3.atCenterOf(pos);
                double d = mid.distanceToSqr(eye);
                if (d > best) continue;
                BlockHitResult seen = level.clip(new ClipContext(eye, mid, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
                if (seen.getType() == HitResult.Type.BLOCK && !seen.getBlockPos().equals(pos)) continue; // 被擋住
                best = d;
                target = pos;
            }
        }
        if (target == null) return false;
        BlockState st = level.getBlockState(target);
        st.use(level, p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(target), p.getDirection().getOpposite(), target, false));
        return true;
    }

    private static boolean openable(BlockState s) {
        return s.getBlock() instanceof CrateBlock || s.getBlock() instanceof TombstoneBlock;
    }
}
