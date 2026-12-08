package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;

/**
 * 檔案: BlockProtection.java
 * 目的: 只有大逃殺會破壞方塊（伺服器端）。
 *   允許破壞：大逃殺進行中（準備、飛機、對戰、結算）而且位置在這場地圖的圓圈外加 64 格內。
 *   其他地方（大廳、迷你死鬥等場地、團隊死鬥／佔點／槍王之王）：
 *     1. 爆炸（RPG 等爆炸彈、手榴彈、TNT、苦力怕…）：ExplosionEvent.Detonate 時把要被炸掉的方塊清單清空，
 *        爆炸傷害與擊退照舊，只是不破壞方塊（爆炸產生的火也一起取消，因為火只會出現在被炸掉的位置）。
 *     2. 子彈打破玻璃（原生槍械的 DestroyGlassBlock）：子彈打到方塊的事件期間，LevelSetBlockMixin 擋掉那一格的改動。
 *     3. 放火（燃燒彈、打火石）：不能放火方塊，所以不會燒掉木頭。燃燒瓶是範圍效果雲，不是火方塊，照常有效。
 *   管理員在創造模式手動蓋、拆方塊不受影響。
 *   大逃殺範圍內的爆炸：大廳「炸毀方塊」開著時會炸掉方塊（爆炸彈與手榴彈原本設成不破壞，這裡依規則改寫）。
 *   但有方塊實體的方塊（祭壇、墓碑…）不炸（物資箱可以炸，裡面的東西照常掉出、比賽結束不修復）、被炸掉的方塊不掉落；比賽結束由 BlockLedger 還原。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class BlockProtection {

    /** 子彈打到方塊的事件期間，這一格不能被改（原生槍械 打破玻璃）。只在伺服器主執行緒使用。 */
    @Nullable private static BlockPos guarded;

    private BlockProtection() {}

    /** 這個位置現在可不可以被爆炸、子彈、火破壞（大廳階段全面禁止）。 */
    public static boolean allowsDamage(Level level, BlockPos pos) {
        if (level.isClientSide()) return true;
        if (GameManager.get().isInLobby()) return false;
        if (level.dimension() != Level.OVERWORLD) return true; // 其他維度（地獄、終界）不管
        return BattleRoyaleMode.get().allowsBlockDamage(pos);
    }

    /** 玻璃類方塊是否可被子彈或近戰破壞（大廳全面禁止；僅大逃殺範圍內，或團隊死鬥／佔點模式中）。 */
    public static boolean allowsGlassDamage(Level level, BlockPos pos) {
        if (!level.isClientSide() && GameManager.get().isInLobby()) return false;
        if (allowsDamage(level, pos)) return true;
        return level.dimension() == Level.OVERWORLD
            && com.provinggrounds.modes.arena.ArenaManager.allowsGlassDamage(pos);
    }

    /** 大廳保護：嚴禁非創造模式玩家以槍械／投擲物／近戰破壞任何方塊、玻璃或展示框／畫框／盔甲座。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLobbyBlockBreak(net.neoforged.neoforge.event.level.block.BreakBlockEvent event) {
        if (event.getLevel() instanceof Level lvl && !lvl.isClientSide() && GameManager.get().isInLobby()) {
            var p = event.getPlayer();
            if (p != null && !p.isCreative()
                    && (com.provinggrounds.gun.GunDataHelper.isNativeGun(p.getMainHandItem())
                        || p.getMainHandItem().is(com.provinggrounds.compat.GunCompat.MELEE)
                        || p.getMainHandItem().getItem() instanceof com.provinggrounds.item.PgThrowableItem)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLobbyHangingAttack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) {
        if (event.getEntity().level().isClientSide() || !GameManager.get().isInLobby()) return;
        var p = event.getEntity();
        var target = event.getTarget();
        boolean sceneProp = target instanceof net.minecraft.world.entity.decoration.HangingEntity
            || target instanceof net.minecraft.world.entity.decoration.ArmorStand;
        if (sceneProp && !p.isCreative()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLobbyHangingDamage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event) {
        if (event.getEntity().level().isClientSide() || !GameManager.get().isInLobby()) return;
        if (event.getEntity() instanceof net.minecraft.world.entity.decoration.ArmorStand) {
            var att = event.getSource().getEntity();
            if (!(att instanceof net.minecraft.world.entity.player.Player p && p.isCreative())) {
                event.setCanceled(true);
            }
        }
    }

    // ── 爆炸 ──

    public static final int BOOM_OFF = 0, BOOM_ALL = 1, BOOM_GUNS = 2, BOOM_THROWABLES = 3;

    /** 大廳設定「炸毀方塊」（伺服器設定 explosion_block_damage_mode_v1）：0 關、1 全部、2 只有槍械、3 只有投擲物；競技模式固定全部破壞。 */
    public static int explosionMode() {
        if (BattleRoyaleMode.get().isCompetitiveActive()) return BOOM_ALL;
        try { return com.provinggrounds.config.PGConfig.SERVER.brExplosionBlockDamage.get(); }
        catch (IllegalStateException e) { return BOOM_ALL; }
    }

    /**
     * 這次爆炸算哪一種（計畫書 6 D3）：原生投擲物（PgThrowableEntity）= 投擲物；
     * 其他（TNT、苦力怕、特殊物品…）只有「全部」時才炸毀方塊。
     */
    private static boolean explosionAllowedByMode(net.minecraft.world.level.Explosion ex) {
        int mode = explosionMode();
        if (mode == BOOM_ALL) return true;
        if (mode == BOOM_OFF) return false;
        net.minecraft.world.entity.Entity src = ex.getDirectSourceEntity();
        boolean throwable = com.provinggrounds.item.PgThrowableEntity.isThrowingProjectile(src);
        return mode == BOOM_THROWABLES && throwable;
    }

    /** 爆炸可不可以炸掉這一格：大逃殺範圍內、大廳設定允許這種爆炸。其他維度照原版。 */
    private static boolean allowsExplosion(Level level, BlockPos pos, net.minecraft.world.level.Explosion ex) {
        if (level.dimension() != Level.OVERWORLD) return true;
        return explosionAllowedByMode(ex) && allowsDamage(level, pos);
    }

    /**
     * 地雷爆炸炸方塊：跟手榴彈一樣受大廳「炸毀方塊」控制（全部或只有投擲物）。
     * 物資箱、祭壇、墓碑等有資料的方塊與基岩不會被炸；炸掉的方塊不掉落物品，賽後由方塊帳本復原。
     */
    public static void mineBlast(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 center, double radius) {
        int mode = explosionMode();
        if (mode != BOOM_ALL && mode != BOOM_THROWABLES) return;
        double r2 = radius * radius;
        BlockPos base = BlockPos.containing(center);
        int n = (int) Math.ceil(radius);
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-n, -n, -n), base.offset(n, n, n))) {
            if (p.distToCenterSqr(center.x, center.y, center.z) > r2) continue;
            if (level.dimension() == Level.OVERWORLD && !allowsDamage(level, p)) continue;
            if (holdsTombstone(level, p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.isAir() || !st.getFluidState().isEmpty() || level.getBlockEntity(p) != null) continue;
            if (st.getDestroySpeed(level, p) < 0f || st.getBlock().getExplosionResistance() >= MAX_DESTROY_RESISTANCE) continue;
            level.destroyBlock(p.immutable(), false);
        }
    }

    /** 巨大化可不可以破壞方塊：只有大逃殺進行中，而且大廳的「炸毀方塊」沒有關掉。 */
    public static boolean giantMayBreak() {
        return BattleRoyaleMode.get().isInPlay() && explosionMode() != BOOM_OFF;
    }

    /** 巨大化清掉一格（跟地雷炸方塊同樣的保護：範圍外、墓碑、有資料的方塊、基岩不動；賽後由方塊帳本復原）。 */
    public static void clearForGiant(net.minecraft.server.level.ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        if (st.isAir() || !st.getFluidState().isEmpty()) return;
        if (level.dimension() != Level.OVERWORLD || !allowsDamage(level, p) || holdsTombstone(level, p)) return;
        if (st.hasBlockEntity() || st.getDestroySpeed(level, p) < 0f || st.getBlock().getExplosionResistance() >= MAX_DESTROY_RESISTANCE) return;
        level.setBlock(p.immutable(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
    }

    private static java.lang.reflect.Field interactionField;
    private static boolean interactionFailed;
    /** 爆炸武器或投擲物可炸毀爆炸範圍內爆炸抗性低於此值的任何方塊（計畫書 10）。 */
    private static final float MAX_DESTROY_RESISTANCE = 1000.0f;
    /** 這個 tick 被爆炸炸掉的方塊（炸掉時掉出來的物品要取消，避免滿地方塊；每 tick 結束清空）。 */
    private static final java.util.Set<BlockPos> EXPLODED = new java.util.HashSet<>();

    private static boolean isWeaponOrThrowableExplosion(net.minecraft.world.level.Explosion ex) {
        return com.provinggrounds.item.PgThrowableEntity.isThrowingProjectile(ex.getDirectSourceEntity());
    }

    private static float explosionRadius(net.minecraft.world.level.Explosion ex) {
        float r = ex.radius();
        return r > 0f ? r : 4.0f;
    }

    /**
     * 爆炸開始：原生爆炸彈與手榴彈預設不破壞方塊（KEEP），
     * 大逃殺範圍內且大廳開關開著時，把這一次爆炸改成會破壞方塊。
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosionStart(ExplosionEvent.Start event) {
        Level level = event.getLevel();
        if (level.isClientSide() || interactionFailed) return;
        net.minecraft.world.level.Explosion ex = event.getExplosion();
        if (level.dimension() != Level.OVERWORLD || !allowsExplosion(level, BlockPos.containing(ex.center()), ex)) return;
        try {
            if (interactionField == null) {
                interactionField = net.minecraft.world.level.ServerExplosion.class.getDeclaredField("blockInteraction");
                interactionField.setAccessible(true);
            }
            if (interactionField.get(ex) == net.minecraft.world.level.Explosion.BlockInteraction.KEEP) {
                interactionField.set(ex, net.minecraft.world.level.Explosion.BlockInteraction.DESTROY);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            interactionFailed = true;
            ProvingGroundsMod.LOGGER.warn("Explosion block damage unavailable: {}", e.toString());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosion(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide()) return;
        int before = event.getAffectedBlocks().size();
        net.minecraft.world.level.Explosion ex = event.getExplosion();
        // 計畫書 10：爆炸武器或投擲物（且允許破壞方塊時）可炸掉爆炸範圍內爆炸抗性 < 1000 的任何方塊（祭壇、墓碑等非物資箱方塊實體除外）
        if (isWeaponOrThrowableExplosion(ex)) {
            net.minecraft.world.phys.Vec3 center = ex.center();
            if (allowsExplosion(level, BlockPos.containing(center), ex)) {
                float r = Math.min(16f, explosionRadius(ex));
                double r2 = r * r;
                java.util.Set<BlockPos> existing = new java.util.HashSet<>(event.getAffectedBlocks());
                int minX = (int) Math.floor(center.x - r), maxX = (int) Math.ceil(center.x + r);
                int minY = Math.max(level.getMinY(), (int) Math.floor(center.y - r));
                int maxY = Math.min(level.getMaxY() - 1, (int) Math.ceil(center.y + r));
                int minZ = (int) Math.floor(center.z - r), maxZ = (int) Math.ceil(center.z + r);
                for (int x = minX; x <= maxX; x++) {
                    for (int y = minY; y <= maxY; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            double dx = x + 0.5 - center.x, dy = y + 0.5 - center.y, dz = z + 0.5 - center.z;
                            if (dx * dx + dy * dy + dz * dz > r2) continue;
                            BlockPos bp = new BlockPos(x, y, z);
                            if (existing.contains(bp) || !allowsExplosion(level, bp, ex)) continue;
                            BlockState st = level.getBlockState(bp);
                            if (st.isAir() || !st.getFluidState().isEmpty()) continue;
                            if (st.getDestroySpeed(level, bp) < 0f) continue; // 基岩等不可破壞方塊
                            if (level.getBlockEntity(bp) != null && !isCrate(level, bp)) continue;
                            if (st.getExplosionResistance(level, bp, ex) < MAX_DESTROY_RESISTANCE) {
                                event.getAffectedBlocks().add(bp);
                                existing.add(bp);
                            }
                        }
                    }
                }
            }
        }
        // v0.52.14：爆炸擊中戰術拋繩梯頂部鉤爪時一律破壞鉤爪並連鎖收起整條繩梯
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            net.minecraft.world.phys.Vec3 exCenter = ex.center();
            float exR = Math.min(8f, Math.max(2.5f, explosionRadius(ex)));
            double exR2 = exR * exR;
            int exMinX = (int) Math.floor(exCenter.x - exR), exMaxX = (int) Math.ceil(exCenter.x + exR);
            int exMinY = Math.max(level.getMinY(), (int) Math.floor(exCenter.y - exR));
            int exMaxY = Math.min(level.getMaxY() - 1, (int) Math.ceil(exCenter.y + exR));
            int exMinZ = (int) Math.floor(exCenter.z - exR), exMaxZ = (int) Math.ceil(exCenter.z + exR);
            for (int x = exMinX; x <= exMaxX; x++) {
                for (int y = exMinY; y <= exMaxY; y++) {
                    for (int z = exMinZ; z <= exMaxZ; z++) {
                        double dx = x + 0.5 - exCenter.x, dy = y + 0.5 - exCenter.y, dz = z + 0.5 - exCenter.z;
                        if (dx * dx + dy * dy + dz * dz > exR2) continue;
                        BlockPos lp = new BlockPos(x, y, z);
                        BlockState ls = sl.getBlockState(lp);
                        if (ls.getBlock() instanceof com.provinggrounds.block.RopeLadderBlock
                            && ls.getValue(com.provinggrounds.block.RopeLadderBlock.ANCHOR)) {
                            com.provinggrounds.block.RopeLadderBlock.damageAnchor(sl, lp, 4, null);
                        }
                    }
                }
            }
        }
        // 不能炸的：大逃殺範圍外、大廳關掉；祭壇、墓碑等非物資箱方塊實體也不炸，避免祭壇或墓碑消失
        // 物資箱可以被炸掉，但箱子與內容物皆不掉落（比賽結束不修復物資箱）
        event.getAffectedBlocks().removeIf(pos -> !allowsExplosion(level, pos, ex) || holdsTombstone(level, pos)
            || (level.dimension() == Level.OVERWORLD && level.getBlockEntity(pos) != null && !isCrate(level, pos)));
        if (level.dimension() == Level.OVERWORLD) {
            for (BlockPos pos : event.getAffectedBlocks()) {
                if (!level.getBlockState(pos).isAir()) EXPLODED.add(pos.immutable());
            }
        }
        if (before > 0 && event.getAffectedBlocks().isEmpty()) ProvingGroundsMod.LOGGER.debug("Explosion block damage blocked ({} blocks).", before);
    }

    /** 這一格是墓碑，或是撐著墓碑的那一格（任何爆炸都不能動）。 */
    private static boolean holdsTombstone(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof com.provinggrounds.block.TombstoneBlock
            || level.getBlockState(pos.above()).getBlock() instanceof com.provinggrounds.block.TombstoneBlock;
    }

    private static boolean isCrate(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof com.provinggrounds.block.CrateBlock;
    }

    /** 被炸掉的方塊不掉落（地圖比賽結束會由 BlockLedger 自動還原，掉一地方塊只會亂）。 */
    @SubscribeEvent
    public static void onItemJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (EXPLODED.isEmpty() || event.loadedFromDisk() || !(event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item)) return;
        if (EXPLODED.contains(BlockPos.containing(item.position()))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (!EXPLODED.isEmpty()) EXPLODED.clear();
    }

    // ── 子彈（GunCompat 呼叫）──

    public static void beginBulletHit(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        boolean allowed = allowsDamage(level, pos)
            || (com.provinggrounds.data.BlockLedger.isGlass(state) && allowsGlassDamage(level, pos));
        guarded = allowed ? null : pos.immutable();
    }

    public static void endBulletHit() {
        guarded = null;
    }

    /** LevelSetBlockMixin：這次改方塊要不要擋掉。 */
    public static boolean blocks(Level level, BlockPos pos, BlockState newState) {
        if (level.isClientSide()) return false;
        BlockPos g = guarded;
        if (g != null && g.equals(pos)) return true;
        return newState.getBlock() instanceof BaseFireBlock && !allowsDamage(level, pos);
    }
}
