package com.provinggrounds.special;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 檔案: DeployedStructures.java
 * 目的: 特殊道具生成的臨時地形（雪牆、水泥，之後的掩體、空橋等）共用的「可被打壞」規則（計畫書 19）。
 *   到期拆除與重開伺服器後清除沿用 SpecialWorld.Ledger（pos → 到期時間）；這裡只管耐久：
 *   子彈、近戰、爆炸都扣同一份耐久（單位＝顯示傷害），歸零就移除（不掉落），不回復。
 *   以「是不是道具放的」決定能不能打壞，不看方塊種類。耐久只存記憶體，重開伺服器後該格回到預設耐久。
 *   新道具：在 TYPES 加方塊、預設耐久加進 defaultHp，放置後呼叫 register。
 */
public final class DeployedStructures {

    /** 雪塊每格耐久、水泥每格耐久（起始值，實測調整）。 */
    public static final float SNOW_HP = 60f, CEMENT_HP = 150f;
    /** 爆炸波及一格時扣的耐久。 */
    public static final float EXPLOSION_DAMAGE = 150f;

    private static final Set<Block> TYPES = new HashSet<>(Set.of(Blocks.SNOW_BLOCK, Blocks.GRAY_CONCRETE));
    private static final Map<Long, Float> HP = new HashMap<>();

    private DeployedStructures() {}

    /** 這種方塊是不是道具會放的臨時方塊。 */
    public static boolean isTempBlock(BlockState state) {
        return TYPES.contains(state.getBlock());
    }

    static float defaultHp(BlockState state) {
        return state.is(Blocks.GRAY_CONCRETE) ? CEMENT_HP : SNOW_HP;
    }

    /** 放好一格之後登記耐久（到期時間另外記在 SpecialWorld.Ledger）。 */
    public static void register(ServerLevel level, BlockPos pos, float hp) {
        if (HP.size() > 6000) HP.clear(); // 保險：異常累積時重來（耐久回到預設值）
        HP.put(pos.asLong(), hp);
    }

    /** 這格現在是不是道具放的臨時方塊（有登記到期時間、而且方塊種類對得上）。 */
    public static boolean isDeployed(ServerLevel level, BlockPos pos) {
        SpecialWorld.Ledger l = SpecialWorld.Ledger.getIfLoaded(level);
        return l != null && l.snow.containsKey(pos.asLong()) && isTempBlock(level.getBlockState(pos));
    }

    /** 扣耐久；是臨時方塊就回傳 true（呼叫端不用再做別的處理），歸零時移除。 */
    public static boolean damage(ServerLevel level, BlockPos pos, float amount) {
        if (amount <= 0 || !isDeployed(level, pos)) return false;
        BlockState state = level.getBlockState(pos);
        long key = pos.asLong();
        float left = HP.getOrDefault(key, defaultHp(state)) - amount;
        if (left <= 0f) {
            HP.remove(key);
            SpecialWorld.Ledger l = SpecialWorld.Ledger.getIfLoaded(level);
            if (l != null && l.snow.remove(key) != null) l.setDirty();
            level.destroyBlockProgress(-1 - (int) key, pos, -1);
            level.destroyBlock(pos, false);
        } else {
            HP.put(key, left);
            level.destroyBlockProgress(-1 - (int) key, pos, Math.min(9, (int) ((1f - left / defaultHp(state)) * 10)));
        }
        return true;
    }

    /** 到期、清場、換局時清掉耐久紀錄。 */
    public static void forget(BlockPos pos) {
        HP.remove(pos.asLong());
    }

    public static void clearAll() {
        HP.clear();
    }
}
