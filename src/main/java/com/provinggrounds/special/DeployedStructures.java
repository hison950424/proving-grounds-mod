package com.provinggrounds.special;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: DeployedStructures.java
 * 目的: 特殊道具生成的臨時地形（雪牆、水泥、掩體、空橋、鷹架…）共用的「可被打壞」規則（計畫書 19）。
 *   到期拆除與重開伺服器後清除沿用 SpecialWorld.Ledger（pos → 到期時間）；這裡只管耐久：
 *   子彈、近戰、爆炸都扣同一份耐久（單位＝顯示傷害），歸零就移除（不掉落），不回復。
 *   以「是不是道具放的」決定能不能打壞，不看方塊種類。耐久只存記憶體，重開伺服器後這些方塊靠 Ledger 清掉。
 *   新道具：把方塊加進 TYPES，用 place(level, owner, cells, expire) 放，Cell 帶這一格的耐久。
 *   坍塌組（Group）：某些格（例如鷹架支柱）被毀到門檻就整組移除；延遲工作用 later()。
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.provinggrounds.ProvingGroundsMod.MOD_ID)
public final class DeployedStructures {

    /** 雪塊每格耐久、水泥每格耐久。 */
    public static final float SNOW_HP = 60f, CEMENT_HP = 150f;
    /** 爆炸波及一格時扣的耐久。 */
    public static final float EXPLOSION_DAMAGE = 150f;
    public static final float COVER_BRICK_HP = 350f, COVER_SLAB_HP = 150f, FOAM_HP = 120f;
    /** 每人同時最多幾組結構、全場最多幾格（計畫書 19）。 */
    public static final int MAX_PER_PLAYER = 3, GLOBAL_CAP = 12000; // 0.88.46：鬼打牆放大後單組就可能上千格，原 4000 不夠

    /** 一格：方塊狀態、耐久（>0）、爆炸倍率（0＝不受爆炸傷害，1＝全額）。 */
    public record Cell(BlockState state, float hp, float blast) {
        public Cell(BlockState state, float hp) { this(state, hp, 1f); }
    }

    private static final Set<Block> TYPES = new HashSet<>(Set.of(Blocks.SNOW_BLOCK, Blocks.GRAY_CONCRETE,
        Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.LIGHT_GRAY_CONCRETE,
        // 空橋、鷹架、碉堡、違章建築、柱、路障、樓梯
        Blocks.IRON_TRAPDOOR, Blocks.IRON_BARS, Blocks.OAK_FENCE, Blocks.OAK_PLANKS, Blocks.OAK_SLAB, Blocks.LADDER,
        Blocks.SANDSTONE, Blocks.RED_SANDSTONE_STAIRS, Blocks.COBBLESTONE, Blocks.OAK_TRAPDOOR, Blocks.COBWEB,
        Blocks.DIRT, Blocks.ORANGE_CONCRETE, Blocks.WHITE_CONCRETE, Blocks.GRAVEL,
        Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB));
    private static final Map<UUID, List<List<Long>>> OWNED = new HashMap<>();
    private static final Map<Long, Float> HP = new HashMap<>();
    private static final Map<Long, Float> MAX = new HashMap<>();
    private static final Map<Long, Float> BLAST = new HashMap<>();
    private static final Map<Long, Group> GROUPS = new HashMap<>();
    private static final List<Task> TASKS = new ArrayList<>();
    /** 0.65.0：每格放下的時間（裂痕隨存活時間加深）與最後送出的裂痕階段。 */
    private record Life(ServerLevel level, long start) {}
    private static final Map<Long, Life> LIFE = new HashMap<>();
    private static final Map<Long, long[]> SHOWN = new HashMap<>(); // [階段, 送出的 tick]
    private static final int CRACK_EVERY = 10, CRACK_RESEND = 200;

    private DeployedStructures() {}

    /** 一組會連動坍塌的支柱：每根柱是一串格；斷掉的柱子數達 threshold，1 秒後整組移除。 */
    public static final class Group {
        final ServerLevel level;
        final List<List<Long>> pillars;
        final List<Long> all = new ArrayList<>();
        final int threshold;
        boolean collapsing;
        /** 0.88.48：還在分批放置中：整組不做坍塌判定，放完才判定一次（放置期間被打壞的柱子照樣算）。 */
        boolean placing;

        Group(ServerLevel level, List<List<Long>> pillars, int threshold, List<Long> extra) {
            this.level = level;
            this.pillars = pillars;
            this.threshold = threshold;
            for (List<Long> p : pillars) all.addAll(p);
            all.addAll(extra);
        }
    }

    private record Task(ServerLevel level, long runAt, Runnable run) {}

    /** 這種方塊是不是道具會放的臨時方塊。 */
    public static boolean isTempBlock(BlockState state) {
        return TYPES.contains(state.getBlock()) || state.getBlock() == com.provinggrounds.registry.PGBlocks.MAZE_LEAVES.get();
    }

    static float defaultHp(BlockState state) {
        if (state.is(Blocks.GRAY_CONCRETE)) return CEMENT_HP;
        if (state.is(Blocks.DEEPSLATE_BRICKS)) return COVER_BRICK_HP;
        if (state.is(Blocks.DEEPSLATE_BRICK_SLAB)) return COVER_SLAB_HP;
        if (state.is(Blocks.LIGHT_GRAY_CONCRETE)) return FOAM_HP;
        return SNOW_HP;
    }

    /** 爆炸扣的耐久（掩體 5 折；碉堡的倍率記在格子上）。 */
    static float explosionDamage(ServerLevel level, BlockPos pos, BlockState state) {
        Float b = BLAST.get(pos.asLong());
        if (b != null) return EXPLOSION_DAMAGE * b;
        return state.is(Blocks.DEEPSLATE_BRICKS) || state.is(Blocks.DEEPSLATE_BRICK_SLAB) ? EXPLOSION_DAMAGE * 0.5f : EXPLOSION_DAMAGE;
    }

    /** 從爆點到目標之間有沒有被道具放的臨時方塊（碉堡、掩體、雪牆…）擋住：爆炸類傷害與推力用來判斷遮擋。 */
    public static boolean shielded(ServerLevel level, net.minecraft.world.phys.Vec3 from, net.minecraft.world.entity.LivingEntity target) {
        if (HP.isEmpty()) return false;
        net.minecraft.world.phys.Vec3 to = target.getBoundingBox().getCenter();
        for (int i = 0; i < 2; i++) { // 打中心與眼睛兩條線，任何一條沒被擋就算有暴露
            net.minecraft.world.phys.Vec3 end = i == 0 ? to : target.getEyePosition();
            net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, target));
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || !HP.containsKey(hit.getBlockPos().asLong())) return false;
        }
        return true;
    }

    public static boolean explode(ServerLevel level, BlockPos pos) {
        return damage(level, pos, explosionDamage(level, pos, level.getBlockState(pos)));
    }

    /** 放好一格之後登記耐久（到期時間另外記在 SpecialWorld.Ledger）。 */
    public static void register(ServerLevel level, BlockPos pos, float hp) {
        long k = pos.asLong();
        HP.put(k, hp);
        MAX.put(k, hp);
        LIFE.put(k, new Life(level, level.getGameTime()));
    }

    /** 裂痕進度（0～1以上）：已存活時間佔總存活時間的比例＋已受傷害佔耐久的比例，兩者相加；≥1 就是壞了。 */
    private static double progress(ServerLevel level, long key, double[] parts) {
        Life life = LIFE.get(key);
        SpecialWorld.Ledger l = SpecialWorld.Ledger.getIfLoaded(level);
        Long expire = l == null ? null : l.snow.get(key);
        double time = 0;
        if (life != null && expire != null && expire > life.start) {
            time = Math.max(0, Math.min(1, (level.getGameTime() - life.start) / (double) (expire - life.start)));
        }
        Float max = MAX.get(key), hp = HP.get(key);
        double dmg = max != null && hp != null && max > 0 ? Math.max(0, Math.min(1, 1.0 - hp / max)) : 0;
        if (parts != null) { parts[0] = time; parts[1] = dmg; }
        return time + dmg;
    }

    /** 把裂痕畫出來（階段沒變就不重送，但每 CRACK_RESEND tick 補送一次，避免客戶端 400 tick 後丟掉）。 */
    private static void showCrack(ServerLevel level, BlockPos pos, double total) {
        long key = pos.asLong();
        int stage = Math.min(9, (int) (total * 10));
        long now = level.getGameTime();
        long[] last = SHOWN.get(key);
        if (stage <= 0 && last == null) return;
        if (last != null && last[0] == stage && now - last[1] < CRACK_RESEND) return;
        level.destroyBlockProgress(-1 - (int) key, pos, stage <= 0 ? -1 : stage);
        SHOWN.put(key, new long[] { stage, now });
    }

    /** 每 CRACK_EVERY tick：所有臨時方塊的裂痕跟著存活時間加深；時間＋傷害加到滿就提早壞。 */
    private static void tickCracks(net.minecraft.server.MinecraftServer server) {
        if (LIFE.isEmpty() || server.getTickCount() % CRACK_EVERY != 0) return;
        double[] parts = new double[2];
        for (Map.Entry<Long, Life> en : new ArrayList<>(LIFE.entrySet())) {
            long key = en.getKey();
            ServerLevel level = en.getValue().level;
            BlockPos pos = BlockPos.of(key);
            if (!level.isLoaded(pos)) continue;
            if (!isDeployed(level, pos)) { LIFE.remove(key); SHOWN.remove(key); continue; } // 到期、被拆走：交給原本的清場
            double total = progress(level, key, parts);
            if (total >= 1.0 && parts[0] < 0.98) { // 時間加傷害滿了：提早壞（時間本身快到期就交給原本的到期清除）
                destroy(level, pos);
                Group g = GROUPS.get(key);
                if (g != null) groupLost(g);
                continue;
            }
            showCrack(level, pos, total);
        }
    }

    /** 這格現在是不是道具放的臨時方塊（有登記到期時間、而且方塊種類對得上）。 */
    public static boolean isDeployed(ServerLevel level, BlockPos pos) {
        SpecialWorld.Ledger l = SpecialWorld.Ledger.getIfLoaded(level);
        return l != null && l.snow.containsKey(pos.asLong()) && isTempBlock(level.getBlockState(pos));
    }

    /** 扣耐久；是臨時方塊就回傳 true（呼叫端不用再做別的處理），歸零時移除。amount 為 0 也算「是臨時方塊」。 */
    public static boolean damage(ServerLevel level, BlockPos pos, float amount) {
        if (!isDeployed(level, pos)) return false;
        if (amount <= 0) return true;
        BlockState state = level.getBlockState(pos);
        long key = pos.asLong();
        float max = MAX.getOrDefault(key, defaultHp(state));
        float left = HP.getOrDefault(key, max) - amount;
        if (left <= 0f) {
            destroy(level, pos);
            Group g = GROUPS.get(key);
            if (g != null) groupLost(g);
        } else {
            HP.put(key, left);
            showCrack(level, pos, progress(level, key, null));
        }
        return true;
    }

    private static void destroy(ServerLevel level, BlockPos pos) {
        long key = pos.asLong();
        // 子彈命中當下，非大逃殺範圍的方塊會被 BlockProtection 護住（setBlock 被取消）：道具方塊要自己能被拆，
        // 否則紀錄清掉了、方塊還在，變成永遠打不壞也不會到期消失的殘留（0.65.1 修）
        com.provinggrounds.core.BlockProtection.endBulletHit();
        com.provinggrounds.core.NoDropZones.mark(level, pos);
        level.destroyBlockProgress(-1 - (int) key, pos, -1);
        level.destroyBlock(pos, false);
        if (isTempBlock(level.getBlockState(pos))) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3); // 保險：還在就強制拆
        forget(pos);
        SpecialWorld.Ledger l = SpecialWorld.Ledger.getIfLoaded(level);
        if (l != null && l.snow.remove(key) != null) l.setDirty();
        SHOWN.remove(key);
    }

    /** 道具放的方塊被拆掉（到期、打壞、坍塌）時，旁邊梯子等依附方塊被連帶弄掉不該掉落物品：在這份方塊位置生出的掉落物一律取消。 */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onItemJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel sl)
            || !(event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item)) return;
        if (LIFE.isEmpty()) return;
        BlockPos at = BlockPos.containing(item.position());
        if (LIFE.containsKey(at.asLong())) event.setCanceled(true);
    }

    private static void groupLost(Group g) {
        if (g.collapsing || g.placing) return;
        int broken = 0;
        for (List<Long> pillar : g.pillars) {
            for (long k : pillar) {
                if (!HP.containsKey(k)) { broken++; break; }
            }
        }
        if (broken < g.threshold) return;
        g.collapsing = true;
        later(g.level, 20, () -> { for (long k : g.all) { BlockPos p = BlockPos.of(k); if (isDeployed(g.level, p)) destroy(g.level, p); } });
    }

    /** 到期、清場、換局時清掉耐久紀錄。 */
    public static void forget(BlockPos pos) {
        long k = pos.asLong();
        HP.remove(k);
        MAX.remove(k);
        BLAST.remove(k);
        GROUPS.remove(k);
        LIFE.remove(k);
        SHOWN.remove(k);
    }

    public static void clearAll() {
        HP.clear();
        MAX.clear();
        BLAST.clear();
        GROUPS.clear();
        LIFE.clear();
        SHOWN.clear();
        TASKS.clear();
        PLACE_QUEUE.clear();
        OWNED.clear();
    }

    private static final java.util.Set<Long> BURNING = new java.util.HashSet<>();

    /** 計劃書 27：火焰類道具命中範圍時呼叫。範圍內的迷宮樹葉開始燒，相鄰格每 0.3 秒（6 tick）擴散，只燒迷宮自己的格，燒掉即移除（不用原版火）。 */
    public static void ignite(ServerLevel level, Vec3 center, double radius) {
        if (HP.isEmpty()) return;
        int r = (int) Math.ceil(radius);
        BlockPos c = BlockPos.containing(center);
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) continue;
                    igniteBlock(level, c.offset(dx, dy, dz));
                }
            }
        }
    }

    private static void igniteBlock(ServerLevel level, BlockPos pos) {
        long key = pos.asLong();
        if (BURNING.contains(key) || !HP.containsKey(key) || !level.getBlockState(pos).is(com.provinggrounds.registry.PGBlocks.MAZE_LEAVES.get())) return;
        BURNING.add(key);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.02);
        later(level, 6, () -> {
            BURNING.remove(key);
            if (!level.getBlockState(pos).is(com.provinggrounds.registry.PGBlocks.MAZE_LEAVES.get())) return;
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.01);
            destroy(level, pos);
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) igniteBlock(level, pos.relative(d));
        });
    }

    /** 過幾 tick 後在伺服器執行緒做某件事（清場時全部取消）。 */
    public static void later(ServerLevel level, int ticks, Runnable r) {
        TASKS.add(new Task(level, level.getServer().getTickCount() + ticks, r));
    }

    /** 每 tick 由 SpecialWorld.tick 呼叫。 */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        tickPlaceQueue();
        tickCracks(server);
        if (TASKS.isEmpty()) return;
        long now = server.getTickCount();
        List<Task> due = new ArrayList<>();
        for (Iterator<Task> it = TASKS.iterator(); it.hasNext(); ) {
            Task t = it.next();
            if (t.runAt <= now) { due.add(t); it.remove(); }
        }
        for (Task t : due) t.run.run();
    }

    /** 能不能開始部署：只在對戰中（創造模式可測試）、離團隊場地重生點 5 格以上、這人的結構組數未滿、全場格數未滿。回傳原因，null＝可以。 */
    @Nullable
    public static String blocked(ServerPlayer p, Vec3 at) {
        if (!Engines.inCombat(p) && !p.isCreative()) return "只能在對戰中使用";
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

    /** 這格能不能放：空氣或可取代、沒有方塊實體與任何實體（投擲物本身與 ignore 除外）、已載入。 */
    public static boolean canFill(Level level, BlockPos pos) { return canFill(level, pos, null); }

    public static boolean canFill(Level level, BlockPos pos, @Nullable Entity ignore) { return canFill(level, pos, ignore, false); }

    /** livingOnly＝只有活著的生物擋格（掉落物、箭等不擋；快乾水泥沿用原本規則）。 */
    static boolean canFill(Level level, BlockPos pos, @Nullable Entity ignore, boolean livingOnly) {
        if (!fillableBlock(level, pos)) return false;
        for (Entity e : level.getEntities((Entity) null, new AABB(pos), x -> !x.isSpectator() && x != ignore)) {
            if (livingOnly) { if (e instanceof LivingEntity le && le.isAlive()) return false; continue; }
            if (!(e instanceof com.provinggrounds.special.entity.SpecialProjectile)) return false;
        }
        return true;
    }

    /** 以預設耐久放一組（掩體、泡沫）。 */
    public static int place(ServerLevel level, @Nullable ServerPlayer owner, Map<BlockPos, BlockState> cells, long expireGameTime) {
        Map<BlockPos, Cell> m = new java.util.LinkedHashMap<>();
        cells.forEach((p, s) -> m.put(p, new Cell(s, defaultHp(s))));
        return placeCells(level, owner, m, expireGameTime, null);
    }

    /**
     * 放置方式（0.89.x，所有會生成方塊的道具共用，取代只有鬼打牆靠全場額度才有的「由中間往外長」）：
     * 格子依離起點由近到遠排好，在 8～30 tick 內平均放完（再受全場每 tick 方塊額度限制）。
     *   from＝擴散起點（預設＝這組格子的重心）；bottomUp＝自下而上逐層長（柱、塔、樓梯）；
     *   livingOnly＝只有活的生物擋格（水泥用，掉落物不擋）；onDone＝全部放完（或放不下）後在伺服器執行緒呼叫一次。
     */
    public static final class Spread {
        static final Spread DEFAULT = new Spread(null, false, false, null);
        @Nullable final net.minecraft.world.phys.Vec3 from;
        final boolean bottomUp, livingOnly;
        @Nullable final Runnable onDone;
        private Spread(@Nullable net.minecraft.world.phys.Vec3 from, boolean bottomUp, boolean livingOnly, @Nullable Runnable onDone) {
            this.from = from; this.bottomUp = bottomUp; this.livingOnly = livingOnly; this.onDone = onDone;
        }
        public static Spread center() { return DEFAULT; }
        public static Spread from(net.minecraft.world.phys.Vec3 at) { return new Spread(at, false, false, null); }
        public static Spread bottomUp() { return new Spread(null, true, false, null); }
        public Spread living() { return new Spread(from, bottomUp, true, onDone); }
        public Spread then(Runnable r) { return new Spread(from, bottomUp, livingOnly, r); }
    }

    /** 擴散速度：每 tick 往外約 0.6 格，至少 8 tick、最多 30 tick 放完。 */
    static int spreadTicks(double extent) { return Math.max(8, Math.min(30, (int) Math.ceil(extent / 0.6))); }

    /** 排隊中的放置工作：還沒放的格（已照離起點由近到遠排好）。 */
    private static final class PlaceJob {
        final List<Group> groups = new ArrayList<>();
        final ServerLevel level; final List<Map.Entry<BlockPos, Cell>> rest; int next; final long expire; @Nullable final Entity ignore; final List<Long> group;
        final int perTick; final boolean livingOnly; @Nullable final Runnable onDone;
        PlaceJob(ServerLevel level, List<Map.Entry<BlockPos, Cell>> rest, long expire, @Nullable Entity ignore, List<Long> group,
                 int perTick, boolean livingOnly, @Nullable Runnable onDone) {
            this.level = level; this.rest = rest; this.expire = expire; this.ignore = ignore; this.group = group;
            this.perTick = perTick; this.livingOnly = livingOnly; this.onDone = onDone;
        }
    }
    private static final List<PlaceJob> PLACE_QUEUE = new ArrayList<>();
    /** 最近一次 placeCells 排進佇列的工作（沒排隊就是 null）；緊接著呼叫的 groupPillars 靠它知道這組還在放。 */
    private static PlaceJob lastJob;

    /** 這格的方塊本身放不放得下（不看實體）：預先過濾用，省掉對上千格做實體掃描。 */
    public static boolean fillableBlock(Level level, BlockPos pos) {
        if (!level.isLoaded(pos) || level.isOutsideBuildHeight(pos)) return false;
        BlockState st = level.getBlockState(pos);
        if (!st.isAir() && !st.canBeReplaced()) return false;
        return !com.provinggrounds.block.RopeLadderBlock.is(st) && level.getBlockEntity(pos) == null;
    }

    public static int placeCells(ServerLevel level, @Nullable ServerPlayer owner, Map<BlockPos, Cell> cells, long expireGameTime,
                                 @Nullable Entity ignore) {
        return placeCells(level, owner, cells, expireGameTime, ignore, Spread.DEFAULT);
    }

    /** 由近到遠擴散放下一組（第一批當場放，其餘每 tick 一批）；回傳放了加排隊中的格數，0＝一格都放不下（呼叫端據此返還道具）。 */
    public static int placeCells(ServerLevel level, @Nullable ServerPlayer owner, Map<BlockPos, Cell> cells, long expireGameTime,
                                 @Nullable Entity ignore, Spread spread) {
        lastJob = null;
        List<Map.Entry<BlockPos, Cell>> order = new ArrayList<>();
        for (Map.Entry<BlockPos, Cell> e : cells.entrySet()) if (fillableBlock(level, e.getKey())) order.add(e);
        if (order.isEmpty()) return 0;
        double cx = 0, cy = 0, cz = 0;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (Map.Entry<BlockPos, Cell> e : order) {
            BlockPos k = e.getKey();
            cx += k.getX(); cy += k.getY(); cz += k.getZ();
            minY = Math.min(minY, k.getY()); maxY = Math.max(maxY, k.getY());
        }
        final double mx = spread.from != null ? spread.from.x : cx / order.size() + 0.5;
        final double my = spread.from != null ? spread.from.y : cy / order.size() + 0.5;
        final double mz = spread.from != null ? spread.from.z : cz / order.size() + 0.5;
        if (spread.bottomUp) {
            order.sort(java.util.Comparator.<Map.Entry<BlockPos, Cell>>comparingInt(e -> e.getKey().getY())
                .thenComparingDouble(e -> e.getKey().distToCenterSqr(mx, e.getKey().getY() + 0.5, mz)));
        } else {
            order.sort(java.util.Comparator.comparingDouble(e -> e.getKey().distToCenterSqr(mx, my, mz)));
        }
        double extent;
        if (spread.bottomUp) extent = maxY - minY + 1;
        else { // 最遠的格離起點多遠
            double far = 0;
            BlockPos last = order.get(order.size() - 1).getKey();
            far = Math.sqrt(last.distToCenterSqr(mx, my, mz));
            extent = far;
        }
        int perTick = Math.max(1, (int) Math.ceil(order.size() / (double) spreadTicks(extent)));
        List<Long> group = new ArrayList<>();
        int want = Math.min(order.size(), perTick);
        int now = com.provinggrounds.core.BlockBudget.take(want);
        int placed = placeRange(level, order, 0, now, expireGameTime, ignore, group, spread.livingOnly);
        int left = order.size() - now;
        if (placed == 0 && left == 0) { if (spread.onDone != null) spread.onDone.run(); return 0; }
        if (owner != null) OWNED.computeIfAbsent(owner.getUUID(), k -> new ArrayList<>()).add(group);
        if (left > 0) {
            PlaceJob job = new PlaceJob(level, order, expireGameTime, ignore, group, perTick, spread.livingOnly, spread.onDone);
            job.next = now;
            PLACE_QUEUE.add(job);
            lastJob = job;
        } else if (spread.onDone != null) spread.onDone.run();
        return placed + left;
    }

    private static int placeRange(ServerLevel level, List<Map.Entry<BlockPos, Cell>> order, int from, int count, long expireGameTime,
                                  @Nullable Entity ignore, List<Long> placed, boolean livingOnly) {
        SpecialWorld.Ledger l = SpecialWorld.Ledger.get(level);
        int n = 0;
        for (int i = from; i < from + count && i < order.size(); i++) {
            BlockPos pos = order.get(i).getKey();
            Cell c = order.get(i).getValue();
            if (HP.size() >= GLOBAL_CAP || !canFill(level, pos, ignore, livingOnly)) continue;
            level.setBlockAndUpdate(pos, c.state);
            l.snow.put(pos.asLong(), expireGameTime);
            register(level, pos, c.hp);
            if (c.blast != 1f) BLAST.put(pos.asLong(), c.blast);
            placed.add(pos.asLong());
            n++;
        }
        if (n > 0) l.setDirty();
        return n;
    }

    private static void tickPlaceQueue() {
        for (Iterator<PlaceJob> it = PLACE_QUEUE.iterator(); it.hasNext(); ) {
            PlaceJob j = it.next();
            int n = com.provinggrounds.core.BlockBudget.take(Math.min(j.perTick, j.rest.size() - j.next));
            if (n <= 0) return; // 這個 tick 額度用完
            placeRange(j.level, j.rest, j.next, n, j.expire, j.ignore, j.group, j.livingOnly);
            j.next += n;
            if (j.next >= j.rest.size()) {
                it.remove();
                for (Group g : j.groups) { g.placing = false; groupLost(g); } // 放完才判定一次
                if (j.onDone != null) j.onDone.run();
            }
        }
    }

    /** 把已放下的幾根支柱登記成一組坍塌組（只算真的放下的格；沒放成的柱子視為已斷）。 */
    public static void groupPillars(ServerLevel level, List<List<BlockPos>> pillars, int threshold, List<BlockPos> extra) {
        List<List<Long>> ps = new ArrayList<>();
        for (List<BlockPos> p : pillars) {
            List<Long> l = new ArrayList<>();
            for (BlockPos b : p) l.add(b.asLong());
            ps.add(l);
        }
        List<Long> ex = new ArrayList<>();
        for (BlockPos b : extra) ex.add(b.asLong());
        Group g = new Group(level, ps, threshold, ex);
        PlaceJob job = lastJob;
        if (job != null && PLACE_QUEUE.contains(job)) { g.placing = true; job.groups.add(g); }
        for (long k : g.all) if (g.placing || HP.containsKey(k)) GROUPS.put(k, g); // 放置中的格還沒進 HP，先全部登記
    }
}
