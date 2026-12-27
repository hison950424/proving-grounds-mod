package com.provinggrounds.modes.arena;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.BlockLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.provinggrounds.ProvingGroundsMod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * 檔案: GlassRestore.java
 * 目的: 團隊死鬥與槍王之王的破碎玻璃復原佇列：打破後隔一段時間（[gun_game] glass_restore_seconds）還原，
 *   那一格有人站著就晚 1 秒再試；比賽結束全部立刻還原。手榴彈等爆炸也能炸破附近玻璃。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class GlassRestore {

    private static final double BLAST_RADIUS = 4.0;

    private static final class Broken {
        final BlockState state;
        int at;
        Broken(BlockState state, int at) {
            this.state = state;
            this.at = at;
        }
    }

    private final Map<BlockPos, Broken> queue = new LinkedHashMap<>();

    private static int delayTicks() {
        try {
            return PGConfig.SERVER.glassRestoreSeconds.get() * 20;
        } catch (IllegalStateException e) {
            return 300;
        }
    }

    /** 記下原本的方塊（同一格只記第一次）。 */
    void add(BlockPos pos, BlockState original, int now) {
        queue.putIfAbsent(pos.immutable(), new Broken(original, now + delayTicks()));
    }

    void tick(ServerLevel level, int now, BiConsumer<BlockPos, BlockState> restore) {
        for (Iterator<Map.Entry<BlockPos, Broken>> it = queue.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Broken> e = it.next();
            if (now < e.getValue().at) continue;
            if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(e.getKey()),
                    entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) {
                e.getValue().at = now + 20; // 有活體（玩家、AI 或生物）站在這格：晚 1 秒
                continue;
            }
            restore.accept(e.getKey(), e.getValue().state);
            it.remove();
        }
    }

    void restoreAll(BiConsumer<BlockPos, BlockState> restore) {
        queue.forEach((pos, b) -> restore.accept(pos, b.state));
        queue.clear();
    }

    /** 對戰中的爆炸：炸破附近的玻璃（其他方塊照舊不破壞）。 */
    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ArenaMode mode = ArenaManager.current();
        if (mode == null || mode.isEnding()) return;
        Vec3 center = event.getExplosion().getPosition();
        BlockPos base = BlockPos.containing(center);
        int n = (int) Math.ceil(BLAST_RADIUS);
        List<BlockPos> hit = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-n, -n, -n), base.offset(n, n, n))) {
            if (p.distToCenterSqr(center.x, center.y, center.z) <= BLAST_RADIUS * BLAST_RADIUS
                && ArenaManager.allowsGlassDamage(p) && BlockLedger.isMeleeBreakable(level.getBlockState(p))) {
                hit.add(p.immutable());
            }
        }
        for (BlockPos p : hit) {
            BlockState state = level.getBlockState(p);
            BlockLedger.get(level.getServer()).recordGlass(level, p, state);
            ArenaManager.onGlassBroken(level, p, state);
            com.provinggrounds.core.NoDropZones.mark(level, p);
            level.destroyBlock(p, false);
        }
    }
}
