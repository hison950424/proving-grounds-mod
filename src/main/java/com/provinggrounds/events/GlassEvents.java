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
            if (com.provinggrounds.core.PgGlassHelper.isReinforcedGlass(state)) return; // 強化玻璃：沒破就不記錄，破了由 BlockDurability 記錄
            BlockLedger.get(sl.getServer()).recordGlass(sl, pos, state);
            if (BlockLedger.isGlass(state)) com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(sl, pos, state);
        }
    }

    /**
     * 計劃書 01 D2：子彈射線碰到玻璃時（TaczBlockShapeMixin 呼叫，伺服器端）。
     * 回傳 true＝穿過並已打破（射線繼續飛，爆炸彈也不會在玻璃上引爆）；false＝維持原行為（不允許破壞的地方、非玻璃）。
     * TACZ 的 DestroyGlass 因為不再有命中事件不會執行，破壞、紀錄與團隊場地復原都在這裡做。
     */
    public static boolean pierceGlass(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof com.provinggrounds.block.PgPassGlassBlock || com.provinggrounds.core.PgGlassHelper.isReinforcedGlass(state) || !BlockLedger.isGlass(state)) return false;
        if (state.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock && state.getBlock().getClass() == net.minecraft.world.level.block.IronBarsBlock.class) return false; // 鐵柵欄不是玻璃
        if (!com.provinggrounds.core.BlockProtection.allowsGlassDamage(level, pos)) return false;
        BlockLedger.get(level.getServer()).recordGlass(level, pos, state);
        com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(level, pos, state);
        com.provinggrounds.core.BlockProtection.endBulletHit();
        com.provinggrounds.core.NoDropZones.mark(level, pos);
        level.destroyBlock(pos, false);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockLedger ledger = BlockLedger.get(level.getServer());
        // 道具放的臨時地形：改扣耐久，不被爆炸直接炸掉（傷害算完才移除，爆炸當下仍擋人）
        event.getAffectedBlocks().removeIf(p -> com.provinggrounds.special.DeployedStructures.explode(level, p));
        // 強化玻璃：爆炸不直接炸掉，改扣耐久（傷害已 ×2）
        event.getAffectedBlocks().removeIf(p -> {
            BlockState st = level.getBlockState(p);
            if (!com.provinggrounds.core.PgGlassHelper.isReinforcedGlass(st)) return false;
            com.provinggrounds.core.BlockDurability.hit(level, p, st, com.provinggrounds.core.BlockDurability.REINFORCED_BLAST_DAMAGE);
            return true;
        });
        for (BlockPos pos : event.getAffectedBlocks()) {
            BlockState state = level.getBlockState(pos);
            if (BlockLedger.isGlass(state)) {
                ledger.recordGlass(level, pos, state);
                com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(level, pos, state);
            }
        }
    }
}
