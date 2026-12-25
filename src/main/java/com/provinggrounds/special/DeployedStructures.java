package com.provinggrounds.special;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import com.provinggrounds.core.BlockProtection;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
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

    /** 掩體：磚、半磚（計畫書 20）；泡沫（計畫書 22）。 */
    public static final float COVER_BRICK_HP = 350f, COVER_SLAB_HP = 150f, FOAM_HP = 120f;
    /** 每人同時最多幾組結構、全場最多幾格（計畫書 19）。 */
    public static final int MAX_PER_PLAYER = 3, GLOBAL_CAP = 4000;

    private static final Set<Block> TYPES = new HashSet<>(Set.of(Blocks.SNOW_BLOCK, Blocks.GRAY_CONCRETE,
        Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.LIGHT_GRAY_CONCRETE));
    private static final Map<UUID, List<List<Long>>> OWNED = new HashMap<>();
    private static final Map<Long, Float> HP = new HashMap<>();

    private DeployedStructures() {}

    /** 這種方塊是不是道具會放的臨時方塊。 */
    public static boolean isTempBlock(BlockState state) {
        return TYPES.contains(state.getBlock());
    }

    static float defaultHp(BlockState state) {
        if (state.is(Blocks.GRAY_CONCRETE)) return CEMENT_HP;
        if (state.is(Blocks.DEEPSLATE_BRICKS)) return COVER_BRICK_HP;
        if (state.is(Blocks.DEEPSLATE_BRICK_SLAB)) return COVER_SLAB_HP;
        if (state.is(Blocks.LIGHT_GRAY_CONCRETE)) return FOAM_HP;
        return SNOW_HP;
    }

    /** 爆炸扣的耐久：掩體比其他臨時方塊耐炸（5 折）。 */
    static float explosionDamage(BlockState state) {
        return state.is(Blocks.DEEPSLATE_BRICKS) || state.is(Blocks.DEEPSLATE_BRICK_SLAB) ? EXPLOSION_DAMAGE * 0.5f : EXPLOSION_DAMAGE;
    }

    public static boolean explode(ServerLevel level, BlockPos pos) {
        return damage(level, pos, explosionDamage(level.getBlockState(pos)));
    }

    /** 能不能開始部署：只在對戰中（創造模式可測試）、離團隊場地重生點 5 格以上、這人的結構組數未滿、全場格數未滿。回傳原因，null＝可以。 */
    @javax.annotation.Nullable
    public static String blocked(ServerPlayer p, Vec3 at) {
        if (!com.provinggrounds.special.Engines.inCombat(p) && !p.isCreative()) return "只能在對戰中使用";
        if (Tripwires.nearSpawn(at)) return "重生點附近不能使用";
        if (HP.size() >= GLOBAL_CAP) return "場上的臨時結構太多了";
        ServerLevel level = p.serverLevel();
        List<List<Long>> mine = OWNED.get(p.getUUID());
        if (mine != null) {
            mine.removeIf(g -> g.stream().noneMatch(k -> isDeployed(level, BlockPos.of(k))));
            if (mine.size() >= MAX_PER_PLAYER) return "同時最多只能有 " + MAX_PER_PLAYER + " 組臨時結構";
        }
        return null;
    }

    /** 這格能不能放：空氣或可取代、沒有方塊實體與任何實體（投擲物本身除外）、已載入。 */
    public static boolean canFill(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || level.isOutsideBuildHeight(pos)) return false;
        BlockState st = level.getBlockState(pos);
        if (!st.isAir() && !st.canBeReplaced()) return false;
        if (com.provinggrounds.block.RopeLadderBlock.is(st) || level.getBlockEntity(pos) != null) return false;
        for (Entity e : level.getEntities((Entity) null, new AABB(pos), x -> !x.isSpectator())) {
            if (!(e instanceof com.provinggrounds.special.entity.SpecialProjectile)) return false;
        }
        return true;
    }

    /** 一次放下一組（記在這位玩家名下）；回傳實際放了幾格。呼叫端自行檢查 blocked()。 */
    public static int place(ServerLevel level, @javax.annotation.Nullable ServerPlayer owner, Map<BlockPos, BlockState> cells, long expireGameTime) {
        SpecialWorld.Ledger l = SpecialWorld.Ledger.get(level);
        List<Long> placed = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> e : cells.entrySet()) {
            BlockPos pos = e.getKey();
            if (HP.size() >= GLOBAL_CAP || !canFill(level, pos)) continue;
            level.setBlockAndUpdate(pos, e.getValue());
            l.snow.put(pos.asLong(), expireGameTime);
            register(level, pos, defaultHp(e.getValue()));
            placed.add(pos.asLong());
        }
        if (!placed.isEmpty()) {
            l.setDirty();
            if (owner != null) OWNED.computeIfAbsent(owner.getUUID(), k -> new ArrayList<>()).add(placed);
        }
        return placed.size();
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
        OWNED.clear();
    }
}
