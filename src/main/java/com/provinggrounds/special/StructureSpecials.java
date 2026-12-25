package com.provinggrounds.special;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 檔案: StructureSpecials.java
 * 目的: 「蓋東西」類新道具（計畫書 20～29）：摺疊防彈掩體、結構修補泡沫…。
 *   生成一律走 {@link DeployedStructures}（耐久、到期、數量上限、不覆蓋實體與箱子都在那裡）。
 */
public final class StructureSpecials {
    public static final long COVER_TICKS = 60 * 20L, FOAM_TICKS = 40 * 20L;
    public static final double FOAM_RADIUS = 2.5;
    private static final int FOAM_MAX_CELLS = 65;

    private StructureSpecials() {}

    private static void msg(ServerPlayer p, String text) { Targets.msg(p, text, net.minecraft.ChatFormatting.YELLOW); }

    /** 按下使用（SpecialUse 呼叫）；回傳 false＝沒用掉。 */
    static boolean use(ServerPlayer p, SpecialType type) {
        if (type == SpecialType.FOLD_COVER) return foldCover(p);
        return false;
    }

    /** 落地（SpecialProjectile 碰到方塊）。放不出任何一格就把次數還給玩家。 */
    static void landed(ServerLevel level, SpecialType k, Vec3 at, @Nullable ServerPlayer owner) {
        if (k == SpecialType.STRUCTURAL_FOAM) foam(level, at, owner);
    }

    // ── 22 結構修補泡沫 ───────────────────────────────────────────────────────

    private static void foam(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        if (owner != null) {
            String why = DeployedStructures.blocked(owner, at);
            if (why != null) { Tripwires.refund(owner, SpecialType.STRUCTURAL_FOAM, 1); msg(owner, why + "，已返還"); return; }
        }
        BlockPos c = BlockPos.containing(at);
        Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
        int r = (int) Math.ceil(FOAM_RADIUS);
        BlockState foam = Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
        // 由近到遠填，超過上限時先保住靠近落點的格子
        java.util.List<BlockPos> list = new java.util.ArrayList<>();
        for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d <= FOAM_RADIUS) list.add(c.offset(dx, dy, dz));
        }
        list.sort(java.util.Comparator.comparingDouble(b -> b.distToCenterSqr(at.x, at.y, at.z)));
        for (BlockPos b : list) {
            if (cells.size() >= FOAM_MAX_CELLS) break;
            if (DeployedStructures.canFill(level, b)) cells.put(b, foam);
        }
        int n = DeployedStructures.place(level, owner, cells, level.getGameTime() + FOAM_TICKS);
        if (n == 0 && owner != null) {
            Tripwires.refund(owner, SpecialType.STRUCTURAL_FOAM, 1);
            msg(owner, "這裡放不下泡沫，已返還");
            return;
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1.5f, 0.6f);
    }

    // ── 20 摺疊防彈掩體 ───────────────────────────────────────────────────────

    /** 面向前方 2 格、寬 4 的淺弧（兩端往自己縮 1 格）：每欄深板岩磚＋深板岩磚下半磚。 */
    private static boolean foldCover(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 f = Vec3.directionFromRotation(0, p.getYRot());
        Vec3 s = f.yRot((float) (Math.PI / 2));
        Vec3 center = p.position().add(f.scale(2));
        String why = DeployedStructures.blocked(p, center);
        if (why != null) { msg(p, why); return false; }
        Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
        BlockState brick = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState slab = Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        int baseY = p.blockPosition().getY();
        for (double off : new double[]{-1.5, -0.5, 0.5, 1.5}) {
            Vec3 col = center.add(s.scale(off)).subtract(Math.abs(off) > 1 ? f : Vec3.ZERO);
            int x = (int) Math.floor(col.x), z = (int) Math.floor(col.z);
            // 地面落差不超過 1 格：從腳下往上 1、往下 1 找第一格「下面是實心、這格可放」
            for (int y = baseY + 1; y >= baseY - 1; y--) {
                BlockPos at = new BlockPos(x, y, z);
                if (!level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) continue;
                if (!DeployedStructures.canFill(level, at)) continue;
                cells.put(at, brick);
                BlockPos top = at.above();
                if (DeployedStructures.canFill(level, top)) cells.put(top, slab);
                break;
            }
        }
        if (cells.isEmpty()) { msg(p, "前方放不下掩體"); return false; }
        int n = DeployedStructures.place(level, p, cells, level.getGameTime() + COVER_TICKS);
        if (n == 0) { msg(p, "前方放不下掩體"); return false; }
        level.playSound(null, center.x, center.y, center.z, SoundEvents.DEEPSLATE_BRICKS_PLACE, SoundSource.PLAYERS, 1.5f, 0.8f);
        return true;
    }
}
