package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * 檔案: BlockProtection.java
 * 目的: 只有大逃殺會破壞方塊（伺服器端）。
 *   允許破壞：大逃殺進行中（準備、飛機、對戰、結算）而且位置在這場地圖的圓圈外加 64 格內。
 *   其他地方（大廳、迷你死鬥等場地、團隊死鬥／佔點／槍王之王）：
 *     1. 爆炸（RPG 等爆炸彈、手榴彈、TNT、苦力怕…）：ExplosionEvent.Detonate 時把要被炸掉的方塊清單清空，
 *        爆炸傷害與擊退照舊，只是不破壞方塊（爆炸產生的火也一起取消，因為火只會出現在被炸掉的位置）。
 *     2. 子彈打破玻璃（TACZ 的 DestroyGlassBlock）：子彈打到方塊的事件期間，LevelSetBlockMixin 擋掉那一格的改動。
 *     3. 放火（燃燒彈、打火石）：不能放火方塊，所以不會燒掉木頭。燃燒瓶是範圍效果雲，不是火方塊，照常有效。
 *   管理員在創造模式手動蓋、拆方塊不受影響。
 *   大逃殺範圍內的爆炸：大廳「炸毀方塊」開著時會炸掉方塊（TACZ、lrtactical 自己的設定是不破壞，這裡逐次改成破壞），
 *   但有方塊實體的方塊（祭壇、墓碑…）不炸（物資箱可以炸，裡面的東西照常掉出、比賽結束不修復）、被炸掉的方塊不掉落；比賽結束由 BlockLedger 還原。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class BlockProtection {

    /** 子彈打到方塊的事件期間，這一格不能被改（TACZ 打破玻璃）。只在伺服器主執行緒使用。 */
    @Nullable private static BlockPos guarded;

    private BlockProtection() {}

    /** 這個位置現在可不可以被爆炸、子彈、火破壞。 */
    public static boolean allowsDamage(Level level, BlockPos pos) {
        if (level.isClientSide) return true;
        if (level.dimension() != Level.OVERWORLD) return true; // 其他維度（地獄、終界）不管
        return BattleRoyaleMode.get().allowsBlockDamage(pos);
    }

    /** 玻璃類方塊是否可被子彈或近戰破壞（大逃殺範圍內，或團隊死鬥／佔點模式中）。 */
    public static boolean allowsGlassDamage(Level level, BlockPos pos) {
        if (allowsDamage(level, pos)) return true;
        return level.dimension() == Level.OVERWORLD
            && com.provinggrounds.modes.arena.ArenaManager.allowsGlassDamage(pos);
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
     * 這次爆炸算哪一種（計畫書 6 D3）：TACZ 的子彈實體（爆炸彈、火箭、榴彈）= 槍械；lrtactical 的手榴彈爆炸 = 投擲物；
     * 其他（TNT、苦力怕、特殊物品…）只有「全部」時才炸毀方塊。只看類別名稱，不 import 槍械模組（建置規則）。
     */
    private static boolean explosionAllowedByMode(net.minecraft.world.level.Explosion ex) {
        int mode = explosionMode();
        if (mode == BOOM_ALL) return true;
        if (mode == BOOM_OFF) return false;
        net.minecraft.world.entity.Entity src = ex.getDirectSourceEntity();
        String srcName = src != null ? src.getClass().getName() : "";
        boolean gun = srcName.startsWith("com.tacz.");
        boolean throwable = ex.getClass().getName().startsWith("me.xjqsh.lrtactical.") || srcName.startsWith("me.xjqsh.lrtactical.");
        return mode == BOOM_GUNS ? gun : throwable;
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
        mineBlast(level, center, radius, false);
    }

    /**
     * silent＝true（自製手榴彈）：範圍內方塊直接消失，沒有方塊破壞粒子與破壞音、沒有掉落物；
     * 附著在它們身上、少了支撐就站不住的方塊（火把、植物、告示牌、地毯、鐵軌等）也直接清掉，不掉落、不噴粒子。
     * 哪些方塊會被炸在爆炸當下就決定；實際拆除由中心往外分 4 批（第 1 批同一 tick，之後每 tick 一批）降低瞬間卡頓。
     * 每批拆完照常通知鄰居（沙子掉落、水流動、連接類方塊更新外觀）。
     * 有方塊實體的容器（箱子、桶等）不會被炸；例外是本模組物資箱（含空投箱），會被炸掉且內容物清空不掉落（0.89.1）；墓碑永遠不炸。
     */
    public static void mineBlast(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 center, double radius, boolean silent) {
        int mode = explosionMode();
        if (mode != BOOM_ALL && mode != BOOM_THROWABLES) return;
        double r2 = radius * radius;
        java.util.List<BlockPos> hit = new java.util.ArrayList<>();
        BlockPos base = BlockPos.containing(center);
        int n = (int) Math.ceil(radius);
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-n, -n, -n), base.offset(n, n, n))) {
            if (p.distToCenterSqr(center.x, center.y, center.z) > r2) continue;
            if (level.dimension() == Level.OVERWORLD && !allowsDamage(level, p)) continue;
            if (holdsTombstone(level, p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())) { knockAirdrop(level, p.immutable(), center); continue; } // 空投箱炸不壞，被衝擊飛走
            if (st.isAir() || !st.getFluidState().isEmpty() || (level.getBlockEntity(p) != null && !isCrate(level, p))) continue;
            if (st.getDestroySpeed(level, p) < 0f || st.getBlock().getExplosionResistance() >= MAX_DESTROY_RESISTANCE) continue;
            hit.add(p.immutable());
        }
        // 0.88.47：由中心往外、全場每 tick 額度（BlockBudget）內拆，拆不完的排到後面的 tick
        hit.sort(java.util.Comparator.comparingDouble(p -> p.distToCenterSqr(center.x, center.y, center.z)));
        boolean rec = com.provinggrounds.data.BlockLedger.recording();
        int now = com.provinggrounds.core.BlockBudget.take(hit.size());
        if (now > 0) runBatch(level, new java.util.ArrayList<>(hit.subList(0, now)), silent);
        if (now < hit.size()) PENDING.add(new Pending(level, hit, now, silent, rec));
    }

    private static final class Pending {
        final net.minecraft.server.level.ServerLevel level; final java.util.List<BlockPos> hit; int next; final boolean silent, recorded;
        Pending(net.minecraft.server.level.ServerLevel level, java.util.List<BlockPos> hit, int next, boolean silent, boolean recorded) {
            this.level = level; this.hit = hit; this.next = next; this.silent = silent; this.recorded = recorded;
        }
    }
    private static final java.util.List<Pending> PENDING = new java.util.ArrayList<>();

    @SubscribeEvent
    public static void onBlastBatchTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || PENDING.isEmpty()) return;
        for (java.util.Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
            Pending pj = it.next();
            // 對局已結束（帳本停止記錄、場地已還原）就不再拆，否則賽後會留下炸壞的洞
            if (pj.recorded && !com.provinggrounds.data.BlockLedger.recording()) { it.remove(); continue; }
            int n = com.provinggrounds.core.BlockBudget.take(pj.hit.size() - pj.next);
            if (n <= 0) return; // 這個 tick 額度用完
            runBatch(pj.level, new java.util.ArrayList<>(pj.hit.subList(pj.next, pj.next + n)), pj.silent);
            pj.next += n;
            if (pj.next >= pj.hit.size()) it.remove();
        }
    }

    /** 拆一批：先安靜清掉（不通知、不掉落、無粒子）、連同站不住的附著方塊，再通知鄰居讓沙子、水、連接類方塊更新。 */
    private static void runBatch(net.minecraft.server.level.ServerLevel level, java.util.List<BlockPos> batch, boolean silent) {
        if (!batch.isEmpty()) { // 這批的範圍加邊界：連鎖掉落物一律不掉
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (BlockPos q : batch) { x0 = Math.min(x0, q.getX()); y0 = Math.min(y0, q.getY()); z0 = Math.min(z0, q.getZ()); x1 = Math.max(x1, q.getX()); y1 = Math.max(y1, q.getY()); z1 = Math.max(z1, q.getZ()); }
            NoDropZones.mark(level, new net.minecraft.world.phys.AABB(x0 - 5, y0 - 8, z0 - 5, x1 + 6, y1 + 9, z1 + 6), 60);
        }
        if (!silent) { for (BlockPos p : batch) level.destroyBlock(p, false); return; }
        net.minecraft.world.level.block.state.BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        java.util.List<BlockPos> gone = new java.util.ArrayList<>();
        for (BlockPos p : batch) {
            BlockState st = level.getBlockState(p);
            if (st.isAir() || !st.getFluidState().isEmpty() || (level.getBlockEntity(p) != null && !isCrate(level, p))) continue; // 這幾 tick 內已經被別的東西改過
            level.setBlock(p, air, 2 | 16 | 32);
            gone.add(p);
        }
        clearUnsupported(level, gone);
        java.util.Set<BlockPos> goneSet = new java.util.HashSet<>(gone);
        for (BlockPos p : gone) {
            boolean boundary = false;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos nb = p.relative(d);
                if (goneSet.contains(nb)) continue;
                BlockState st = level.getBlockState(nb);
                if (st.isAir()) continue;
                boundary = true;
                BlockState updated = st.updateShape(d.getOpposite(), air, level, nb, p);
                if (updated != st && !updated.isAir()) level.setBlock(nb, updated, 2 | 32);
            }
            if (boundary) level.updateNeighborsAt(p, air.getBlock());
        }
    }

    /** 炸掉方塊後，鄰近站不住的附著方塊一併安靜清掉（連鎖往外，最多 400 格）；清掉的位置也加進 gone。 */
    private static void clearUnsupported(net.minecraft.server.level.ServerLevel level, java.util.List<BlockPos> gone) {
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>(gone);
        int removed = 0;
        while (!queue.isEmpty() && removed < 400) {
            BlockPos at = queue.poll();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos n = at.relative(d);
                BlockState st = level.getBlockState(n);
                if (st.isAir() || !st.getFluidState().isEmpty() || level.getBlockEntity(n) != null || st.canSurvive(level, n)) continue;
                if (level.dimension() == Level.OVERWORLD && !allowsDamage(level, n)) continue;
                if (holdsTombstone(level, n) || st.getDestroySpeed(level, n) < 0f) continue;
                level.setBlock(n, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
                gone.add(n);
                queue.add(n);
                removed++;
            }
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
    private static java.lang.reflect.Field destroyMultiplierField;
    private static java.lang.reflect.Field radiusField;
    /** 爆炸武器或投擲物可炸毀爆炸範圍內爆炸抗性低於此值的任何方塊（計畫書 10）。 */
    private static final float MAX_DESTROY_RESISTANCE = 1000.0f;
    /** 這個 tick 被爆炸炸掉的方塊（炸掉時掉出來的物品要取消，避免滿地方塊；每 tick 結束清空）。 */
    private static final java.util.Set<BlockPos> EXPLODED = new java.util.HashSet<>();

    private static boolean isWeaponOrThrowableExplosion(net.minecraft.world.level.Explosion ex) {
        net.minecraft.world.entity.Entity src = ex.getDirectSourceEntity();
        String srcName = src != null ? src.getClass().getName() : "";
        String exName = ex.getClass().getName();
        return srcName.startsWith("com.tacz.") || exName.startsWith("com.tacz.")
            || srcName.startsWith("me.xjqsh.lrtactical.") || exName.startsWith("me.xjqsh.lrtactical.");
    }

    private static float explosionRadius(net.minecraft.world.level.Explosion ex) {
        try {
            if (radiusField == null) {
                radiusField = net.minecraftforge.fml.util.ObfuscationReflectionHelper.findField(net.minecraft.world.level.Explosion.class, "f_46017_");
            }
            float r = radiusField.getFloat(ex);
            if (r > 0f) return r;
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
        return 4.0f;
    }

    /**
     * 爆炸開始：TACZ 爆炸彈與 lrtactical 手榴彈在它們自己的設定裡被設成「不破壞方塊」（KEEP），
     * 大逃殺範圍內而且大廳開關開著時，把這一次爆炸改成會破壞方塊（不改它們的設定檔，其他地方照舊不破壞）。
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosionStart(ExplosionEvent.Start event) {
        Level level = event.getLevel();
        if (level.isClientSide || interactionFailed) return;
        net.minecraft.world.level.Explosion ex = event.getExplosion();
        if (level.dimension() != Level.OVERWORLD || !allowsExplosion(level, BlockPos.containing(ex.getPosition()), ex)) return;
        try {
            if (interactionField == null) {
                interactionField = net.minecraftforge.fml.util.ObfuscationReflectionHelper.findField(net.minecraft.world.level.Explosion.class, "f_46010_");
            }
            if (interactionField.get(ex) == net.minecraft.world.level.Explosion.BlockInteraction.KEEP) {
                interactionField.set(ex, net.minecraft.world.level.Explosion.BlockInteraction.DESTROY);
            }
            // lrtactical 的手榴彈爆炸（CustomExplosion）有自己的「破壞方塊威力倍率」，M67 設成 0 → 就算允許也炸不壞方塊（計畫書 6 A8）
            if (ex.getClass().getName().equals("me.xjqsh.lrtactical.util.CustomExplosion")) {
                if (destroyMultiplierField == null) {
                    destroyMultiplierField = ex.getClass().getDeclaredField("destroyMultiplier");
                    destroyMultiplierField.setAccessible(true);
                }
                if (destroyMultiplierField.getFloat(ex) <= 0f) destroyMultiplierField.setFloat(ex, 1f);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            interactionFailed = true;
            ProvingGroundsMod.LOGGER.warn("Explosion block damage unavailable: {}", e.toString());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosion(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        int before = event.getAffectedBlocks().size();
        net.minecraft.world.level.Explosion ex = event.getExplosion();
        // 計畫書 10：爆炸武器或投擲物（且允許破壞方塊時）可炸掉爆炸範圍內爆炸抗性 < 1000 的任何方塊（祭壇、墓碑等非物資箱方塊實體除外）
        if (isWeaponOrThrowableExplosion(ex)) {
            net.minecraft.world.phys.Vec3 center = ex.getPosition();
            if (allowsExplosion(level, BlockPos.containing(center), ex)) {
                float r = Math.min(16f, explosionRadius(ex));
                double r2 = r * r;
                java.util.Set<BlockPos> existing = new java.util.HashSet<>(event.getAffectedBlocks());
                int minX = (int) Math.floor(center.x - r), maxX = (int) Math.ceil(center.x + r);
                int minY = Math.max(level.getMinBuildHeight(), (int) Math.floor(center.y - r));
                int maxY = Math.min(level.getMaxBuildHeight() - 1, (int) Math.ceil(center.y + r));
                int minZ = (int) Math.floor(center.z - r), maxZ = (int) Math.ceil(center.z + r);
                for (int x = minX; x <= maxX; x++) {
                    for (int y = minY; y <= maxY; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            double dx = x + 0.5 - center.x, dy = y + 0.5 - center.y, dz = z + 0.5 - center.z;
                            if (dx * dx + dy * dy + dz * dz > r2) continue;
                            BlockPos bp = new BlockPos(x, y, z);
                            if (existing.contains(bp) || !allowsExplosion(level, bp, ex)) continue;
                            BlockState st = level.getBlockState(bp);
                            if (st.is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())) continue; // 由下面統一處理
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
        if (level instanceof net.minecraft.server.level.ServerLevel sl) breakRopeLadders(sl, ex);
        // 不能炸的：大逃殺範圍外、大廳關掉；祭壇、墓碑等非物資箱方塊實體也不炸，避免祭壇或墓碑消失
        // 物資箱可以被炸掉，但箱子與內容物皆不掉落（比賽結束不修復物資箱）
        if (level instanceof net.minecraft.server.level.ServerLevel sl2) { // 空投箱：不炸掉，改成被衝擊飛走
            net.minecraft.world.phys.Vec3 c0 = ex.getPosition();
            double kr = Math.min(16f, Math.max(3f, explosionRadius(ex)));
            java.util.Set<BlockPos> seen = new java.util.HashSet<>();
            for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(c0.x - kr, c0.y - kr, c0.z - kr), BlockPos.containing(c0.x + kr, c0.y + kr, c0.z + kr))) {
                if (q.distToCenterSqr(c0) <= kr * kr && sl2.getBlockState(q).is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())) seen.add(q.immutable());
            }
            for (BlockPos q : event.getAffectedBlocks()) if (sl2.getBlockState(q).is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get())) seen.add(q.immutable());
            for (BlockPos q : seen) if (allowsExplosion(level, q, ex)) knockAirdrop(sl2, q, c0);
            event.getAffectedBlocks().removeIf(q -> sl2.getBlockState(q).is(com.provinggrounds.registry.PGBlocks.CRATE_AIRDROP.get()));
        }
        event.getAffectedBlocks().removeIf(pos -> !allowsExplosion(level, pos, ex) || holdsTombstone(level, pos)
            || (level.dimension() == Level.OVERWORLD && level.getBlockEntity(pos) != null && !isCrate(level, pos)));
        if (level.dimension() == Level.OVERWORLD) {
            for (BlockPos pos : event.getAffectedBlocks()) {
                if (!level.getBlockState(pos).isAir()) EXPLODED.add(pos.immutable());
            }
        }
        if (before > 0 && event.getAffectedBlocks().isEmpty()) ProvingGroundsMod.LOGGER.debug("Explosion block damage blocked ({} blocks).", before);
    }

    /** 空投箱被爆炸衝擊：交給大逃殺的空投管理員處理（沒有進行中的對局就不動）。 */
    private static void knockAirdrop(net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.world.phys.Vec3 center) {
        com.provinggrounds.modes.br.AirdropManager m = com.provinggrounds.modes.BattleRoyaleMode.get().airdrops();
        if (m != null) m.knock(pos, center);
    }

    /** 爆炸波及戰術拋繩梯的鉤爪：不管那裡能不能炸方塊，整條繩梯都收起。 */
    private static void breakRopeLadders(net.minecraft.server.level.ServerLevel level, net.minecraft.world.level.Explosion ex) {
        net.minecraft.world.phys.Vec3 c = ex.getPosition();
        double r = Math.min(8f, Math.max(2.5f, explosionRadius(ex)));
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(c.x - r, c.y - r, c.z - r), BlockPos.containing(c.x + r, c.y + r, c.z + r))) {
            if (p.distToCenterSqr(c) > r * r) continue;
            BlockState st = level.getBlockState(p);
            if (com.provinggrounds.block.RopeLadderBlock.is(st) && st.getValue(com.provinggrounds.block.RopeLadderBlock.ANCHOR)) {
                com.provinggrounds.block.RopeLadderBlock.damageAnchor(level, p.immutable(), com.provinggrounds.block.RopeLadderDamage.MAX_HP, null);
            }
        }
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
    public static void onItemJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (EXPLODED.isEmpty() || event.loadedFromDisk() || !(event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item)) return;
        if (EXPLODED.contains(BlockPos.containing(item.position()))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END && !EXPLODED.isEmpty()) EXPLODED.clear();
    }

    // ── 子彈（GunCompat 呼叫）──

    public static void beginBulletHit(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        boolean allowed = !com.provinggrounds.core.PgGlassHelper.isReinforcedGlass(state) && (allowsDamage(level, pos) || com.provinggrounds.block.RopeLadderBlock.is(state) // 繩梯到處都能打斷
            || (com.provinggrounds.data.BlockLedger.isGlass(state) && allowsGlassDamage(level, pos))
            || (level instanceof net.minecraft.server.level.ServerLevel sl && com.provinggrounds.special.DeployedStructures.isDeployed(sl, pos))); // 道具放的臨時方塊到處都能打壞（耐久由 DeployedStructures 管）；強化玻璃一律擋住 TACZ 自己的破壞，由 BlockDurability 處理
        guarded = allowed ? null : pos.immutable();
    }

    public static void endBulletHit() {
        guarded = null;
    }

    /** LevelSetBlockMixin：這次改方塊要不要擋掉。 */
    public static boolean blocks(Level level, BlockPos pos, BlockState newState) {
        if (level.isClientSide) return false;
        BlockPos g = guarded;
        if (g != null && g.equals(pos)) return true;
        return newState.getBlock() instanceof BaseFireBlock && !allowsDamage(level, pos);
    }
}
