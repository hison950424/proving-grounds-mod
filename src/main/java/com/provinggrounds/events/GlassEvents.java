package com.provinggrounds.events;

import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.block.RopeLadderDamage;
import com.provinggrounds.data.BlockLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * 檔案: GlassEvents.java
 * 目的: 記錄被打破的玻璃（原版與模組，比賽外由 BlockLedger 記錄，每局開始時修回去；比賽中所有方塊由 LevelSetBlockMixin 記錄）。
 *   子彈打破：由槍械適配層（GunCompat）呼叫 onBulletHit（同一個入口也處理子彈打斷戰術拋繩梯）。
 *   爆炸波及：ExplosionEvent.Detonate 在方塊被炸掉之前觸發，這時記下受影響的玻璃。
 */
public class GlassEvents {

    /** 子彈打到方塊（伺服器端，在 TACZ 打破玻璃之前）。 */
    public static void onBulletHit(Level level, BlockPos pos, BlockState state, float damage) {
        if (level instanceof ServerLevel sl) {
            if (RopeLadderBlock.is(state)) { // 打中繩梯任何一節都扣頂端鉤爪的血量（扣顯示傷害）
                BlockPos anchor = RopeLadderBlock.findAnchor(sl, pos);
                if (anchor != null) RopeLadderBlock.damageAnchor(sl, anchor, RopeLadderDamage.toHpDamage(damage), null);
                return;
            }
            if (com.provinggrounds.special.DeployedStructures.damage(sl, pos, damage)) return; // 道具放的臨時地形（雪牆、水泥…）
            if (com.provinggrounds.core.BlockDurability.hit(sl, pos, state, damage)) return; // 木製方塊與鐵柵欄：累積傷害到硬度就破壞
            BlockLedger.get(sl.getServer()).recordGlass(sl, pos, state);
            if (BlockLedger.isGlass(state)) com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(sl, pos, state);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockLedger ledger = BlockLedger.get(level.getServer());
        // 道具放的臨時地形：改扣耐久，不被爆炸直接炸掉（傷害算完才移除，爆炸當下仍擋人）
        event.getAffectedBlocks().removeIf(p -> com.provinggrounds.special.DeployedStructures.damage(level, p,
            com.provinggrounds.special.DeployedStructures.EXPLOSION_DAMAGE));
        for (BlockPos pos : event.getAffectedBlocks()) {
            BlockState state = level.getBlockState(pos);
            if (BlockLedger.isGlass(state)) {
                ledger.recordGlass(level, pos, state);
                com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(level, pos, state);
            }
        }
    }
}
