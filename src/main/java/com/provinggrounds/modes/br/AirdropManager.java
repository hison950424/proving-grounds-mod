package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.AirdropLedger;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: AirdropManager.java
 * 目的: BR 空投（Phase 1c）。每局一個實例，由 BattleRoyaleMode 在 ACTIVE 階段每 tick 呼叫。
 *
 * 規則：
 *   時機：從第 1 階段縮圈結束起，每個階段結束時抽一次（phase1_end_airdrop_chance，之後每階段加 phase_chance_step），
 *         決賽圈不投；同一時間只會有一個在掉落。
 *   落點：當前圈內（圈半徑 × radius_factor 以內）的開闊位置。
 *   落下：從 spawn_height 緩降、發光，落地變成空投箱（br:crates/airdrop），全服廣播座標。
 *
 * 掉落中的箱子是原版方塊展示實體（block_display，只有外觀、沒有物理），伺服器每 tick 移動它。
 * 掉落期間強制載入該區塊，避免附近沒人時區塊卸載。落點記在 AirdropLedger，結束時清除。
 */
public class AirdropManager {

    /** 掉落中展示實體的標籤（清理用）。 */
    public static final String ENTITY_TAG = "pg_airdrop";

    private static final class Drop {
        final int x, z;
        double y;
        BlockPos target;
        @Nullable Entity display;
        /** 假信號槍的使用者：落地變成假箱（null = 真空投）。 */
        @Nullable java.util.UUID fakeOwner;

        Drop(int x, double y, int z, BlockPos target) {
            this.x = x; this.y = y; this.z = z; this.target = target;
        }
    }

    private final ServerLevel level;
    private final RandomSource random;
    @Nullable private Drop falling;
    /** 落地空投箱 → 煙霧持續到的時間。 */
    private final java.util.Map<BlockPos, Long> smoke = new java.util.HashMap<>();
    /** 鐵灣港城貨輪卸下的物資貨櫃（空投箱方塊的另一種外觀，第 29 批）。 */
    private final java.util.Set<BlockPos> cargo = new java.util.HashSet<>();
    /** 信號槍召喚的空投（不計入每場空投上限，可以和一般空投同時掉）。 */
    private final List<Drop> flares = new ArrayList<>();

    /** 排隊中的空投（等間隔到了才開始掉）。 */
    private static final class Pending {
        final long at;
        final boolean stage; // true＝階段／管理員空投（落點在開始時才抽）；false＝信號槍（座標是發射當下的）
        final double cx, cz, radius;
        final int x, z;
        @Nullable final java.util.UUID fakeOwner;

        Pending(long at, double cx, double cz, double radius) {
            this.at = at; this.stage = true; this.cx = cx; this.cz = cz; this.radius = radius; this.x = 0; this.z = 0; this.fakeOwner = null;
        }

        Pending(long at, int x, int z, @Nullable java.util.UUID fakeOwner) {
            this.at = at; this.stage = false; this.x = x; this.z = z; this.fakeOwner = fakeOwner; this.cx = 0; this.cz = 0; this.radius = 0;
        }
    }

    private final List<Pending> pending = new ArrayList<>();
    /** 下一個空投最早能開始掉的遊戲時間（所有來源共用，間隔放設定 min_interval_seconds）。 */
    private long nextFree = 0;

    /** 預約一個開始時間：不早於現在，也不早於上一個空投開始後的最短間隔。 */
    private long reserve() {
        long now = level.getGameTime();
        long at = Math.max(now, nextFree);
        nextFree = at + PGConfig.SERVER.brAirdropMinGapSeconds.get() * 20L;
        return at;
    }

    public AirdropManager(ServerLevel level) {
        this.level = level;
        this.random = level.getRandom();
    }

    public boolean isFalling() { return falling != null; }

    /** 地圖標記用：已落地的空投箱位置（falling = false）與正在掉的空投落點（falling = true）。 */
    public record MapPoint(int x, int z, boolean falling, boolean cargo) {}

    public List<MapPoint> mapPoints() {
        List<MapPoint> list = new ArrayList<>();
        for (BlockPos pos : AirdropLedger.get(level.getServer()).entries()) {
            if (falling != null && pos.equals(falling.target)) continue;
            if (flares.stream().anyMatch(f -> pos.equals(f.target))) continue;
            list.add(new MapPoint(pos.getX(), pos.getZ(), false, cargo.contains(pos)));
        }
        if (falling != null) list.add(new MapPoint(falling.x, falling.z, true, false));
        for (Drop f : flares) list.add(new MapPoint(f.x, f.z, true, false));
        return list;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 時間窗
    // ═════════════════════════════════════════════════════════════════════════

    /** 一個縮圈階段剛結束：依機率投下空投（第 1 階段用設定機率，之後遞增）；決賽圈不投。 */
    public void onStageEnd(Circle circle) {
        int stage = circle.completedStages();
        if (stage < 1 || circle.inFinal() || circle.finished()) return;
        PGConfig c = PGConfig.SERVER;
        double chance = Math.min(1, c.brAirdropPhaseChance.get() + c.brAirdropPhaseStep.get() * (stage - 1));
        boolean drop = random.nextDouble() < chance;
        ProvingGroundsMod.LOGGER.info("Airdrop roll after stage {}: chance={} drop={}", stage, chance, drop);
        if (drop) {
            long at = reserve();
            if (at <= level.getGameTime()) spawn(circle.centerX(), circle.centerZ(), circle.radius());
            else pending.add(new Pending(at, circle.centerX(), circle.centerZ(), circle.radius())); // 太近：延後投下，不取消
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每 tick
    // ═════════════════════════════════════════════════════════════════════════

    public void tick(Circle circle) {
        long now = level.getGameTime();
        for (java.util.Iterator<Pending> it = pending.iterator(); it.hasNext(); ) {
            Pending q = it.next();
            if (q.at > now) continue;
            if (q.stage && falling != null) continue; // 前一個還沒落地：再等
            it.remove();
            if (!q.stage) startFlare(q.x, q.z, q.fakeOwner);
            else if (!circle.inFinal() && !circle.finished()) spawn(q.cx, q.cz, q.radius); // 決賽圈不投排定空投
        }
        if (falling != null) tickFalling();
        tickFlares();
        tickSmoke();
    }

    /** 落地的空投箱持續冒信標煙霧一分鐘。 */
    private void tickSmoke() {
        if (level.getGameTime() % 10 != 0) return;
        long now = level.getGameTime();
        smoke.values().removeIf(until -> until < now);
        for (BlockPos p : smoke.keySet()) {
            if (level.getBlockState(p).is(PGBlocks.CRATE_AIRDROP.get())) {
                level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, p.getX() + 0.5, p.getY() + 2.2, p.getZ() + 0.5, 0, 0, 1, 0, 0.07);
            }
        }
    }

    /** 管理員測試用：立刻投下一個（不影響排定的空投）。已有空投在掉落時回傳 false。 */
    public boolean forceDrop(Circle circle) {
        if (falling != null) return false;
        long at = reserve();
        if (at <= level.getGameTime()) spawn(circle.centerX(), circle.centerZ(), circle.radius());
        else pending.add(new Pending(at, circle.centerX(), circle.centerZ(), circle.radius()));
        return true;
    }

    /** 距離下一個空投能開始掉還要幾秒（0＝現在就能）。 */
    public int secondsUntilFree() {
        return (int) Math.max(0, Math.ceil((nextFree - level.getGameTime()) / 20.0));
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 投下 → 掉落 → 落地
    // ═════════════════════════════════════════════════════════════════════════

    private void spawn(double cx, double cz, double radius) {
        PGConfig c = PGConfig.SERVER;
        double maxDist = Math.max(0, radius * c.brAirdropRadiusFactor.get());
        // 圓內均勻抽幾次，挑開闊（周圍高度差小、不是水面）的位置
        int x = Mth.floor(cx), z = Mth.floor(cz);
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = Math.sqrt(random.nextDouble()) * maxDist;
            x = Mth.floor(cx + Math.cos(angle) * dist);
            z = Mth.floor(cz + Math.sin(angle) * dist);
            if (open(x, z)) break;
        }

        BlockPos target = spotFor(x, z); // 3×3×3 的落點（中心格）
        x = target.getX(); z = target.getZ();
        level.setChunkForced(x >> 4, z >> 4, true); // 掉落期間保持區塊載入
        int startY = Math.max(target.getY() + 1, Math.min(c.brAirdropHeight.get(), level.getMaxBuildHeight() - 2));
        AirdropLedger.get(level.getServer()).add(target);

        Drop d = new Drop(x, startY, z, target);
        d.display = createDisplay(x, startY, z);
        falling = d;

        broadcast(Component.literal("[空投] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal(String.format("空投投下！座標：X=%d  Z=%d", x, z)).withStyle(ChatFormatting.YELLOW))
            .append(Component.literal("  正在掉落中...").withStyle(ChatFormatting.GRAY)));
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            p.playNotifySound(SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.MASTER, 1f, 1.5f);
        }
        ProvingGroundsMod.LOGGER.info("Airdrop spawned at {} {} {} (target y={})", x, startY, z, target.getY());
    }

    /**
     * 信號槍（計畫書 4 的 18 號）：在玩家的 x、z 召喚一個空投，不計入每場空投上限，並通知全體玩家。
     * 空投位置照常顯示在地圖上。fake = 假信號槍：廣播、外觀、地圖標記都一樣，落地的是假箱。
     */
    public void flareDrop(net.minecraft.server.level.ServerPlayer p, boolean fake) {
        int x = Mth.floor(p.getX()), z = Mth.floor(p.getZ());
        long at = reserve();
        long now = level.getGameTime();
        // 真假信號槍的訊息一模一樣；太近的先排隊，道具照常消耗、座標用發射當下的位置
        java.util.UUID owner = fake ? p.getUUID() : null;
        if (at <= now) {
            startFlare(x, z, owner);
            broadcast(Component.literal("[空投] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(String.format("有人發射了信號槍，正在召喚空投！座標：X=%d  Z=%d", x, z)).withStyle(ChatFormatting.YELLOW)));
        } else {
            pending.add(new Pending(at, x, z, owner));
            int secs = (int) Math.ceil((at - now) / 20.0);
            broadcast(Component.literal("[空投] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(String.format("有人發射了信號槍，空投將在 %d 秒後投下！座標：X=%d  Z=%d", secs, x, z)).withStyle(ChatFormatting.YELLOW)));
        }
        for (net.minecraft.server.level.ServerPlayer o : level.getServer().getPlayerList().getPlayers()) {
            o.playNotifySound(SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.MASTER, 1f, 1.2f);
        }
        level.sendParticles(ParticleTypes.FIREWORK, p.getX(), p.getY() + 2, p.getZ(), 40, 0.2, 3, 0.2, 0.05);
    }

    /** 信號槍空投真正開始掉落。 */
    private void startFlare(int x, int z, @Nullable java.util.UUID fakeOwner) {
        PGConfig c = PGConfig.SERVER;
        BlockPos target = spotFor(x, z);
        x = target.getX(); z = target.getZ();
        level.setChunkForced(x >> 4, z >> 4, true);
        int startY = Math.max(target.getY() + 1, Math.min(c.brAirdropHeight.get(), level.getMaxBuildHeight() - 2));
        AirdropLedger.get(level.getServer()).add(target);
        Drop d = new Drop(x, startY, z, target);
        d.display = createDisplay(x, startY, z);
        d.fakeOwner = fakeOwner;
        flares.add(d);
    }

    private void tickFlares() {
        for (java.util.Iterator<Drop> it = flares.iterator(); it.hasNext(); ) {
            Drop d = it.next();
            d.y -= PGConfig.SERVER.brAirdropFallSpeed.get() / 20.0;
            if (d.y <= d.target.getY()) {
                it.remove();
                land(d);
                continue;
            }
            if (d.display != null && d.display.isAlive()) d.display.moveTo(d.x, d.y, d.z, 0, 0);
            if (level.getGameTime() % 2 == 0) level.sendParticles(ParticleTypes.CLOUD, d.x + 0.5, d.y + 1.1, d.z + 0.5, 1, 0.15, 0.05, 0.15, 0.0);
        }
    }

    private void tickFalling() {
        Drop d = falling;
        if (d == null) return;
        d.y -= PGConfig.SERVER.brAirdropFallSpeed.get() / 20.0;
        if (d.y <= d.target.getY()) {
            land(d);
            return;
        }
        if (d.display != null && d.display.isAlive()) {
            d.display.moveTo(d.x, d.y, d.z, 0, 0);
        }
        if (level.getGameTime() % 2 == 0) {
            level.sendParticles(ParticleTypes.CLOUD, d.x + 0.5, d.y + 1.1, d.z + 0.5, 1, 0.15, 0.05, 0.15, 0.0);
        }
    }

    private void land(Drop d) {
        if (falling == d) falling = null;
        if (d.display != null) d.display.discard();

        // 掉落期間地形可能改變：以公布的座標為準重新找一次（最多平移 4 格，不行就往上）
        BlockPos pos = spotFor(d.x, d.z);
        AirdropLedger ledger = AirdropLedger.get(level.getServer());
        ledger.remove(d.target);
        ledger.add(pos);

        placeCrate(pos, false);
        if (level.getBlockEntity(pos) instanceof CrateBlockEntity crate) {
            if (d.fakeOwner != null) crate.makeFake(d.fakeOwner);
            else crate.setLootTable(LootSpawner.TABLE_AIRDROP, random.nextLong());
        }
        level.setChunkForced(d.x >> 4, d.z >> 4, false);
        smoke.put(pos, level.getGameTime() + 1200);

        // 落地特效（沿用舊版：爆炸粒子 + 狼煙 + 爆炸音效）
        double px = pos.getX() + 0.5, py = pos.getY() + 0.5, pz = pos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, px, py, pz, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, px, py, pz, 30, 1.0, 1, 1.0, 0.01);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE, SoundSource.MASTER, 0.5f, 1.2f);

        broadcast(Component.literal("[空投] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal(String.format("空投已落地！座標：X=%d  Z=%d", pos.getX(), pos.getZ()))
                .withStyle(ChatFormatting.YELLOW)));
        ProvingGroundsMod.LOGGER.info("Airdrop landed at {}", pos.toShortString());
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 清理（遊戲開始、結束、強制停止時）
    // ═════════════════════════════════════════════════════════════════════════

    /** 照 AirdropLedger 清掉所有空投箱與掉落中的展示實體，並解除強制載入。 */
    public static void cleanupAll(ServerLevel level) {
        AirdropLedger ledger = AirdropLedger.get(level.getServer());
        int count = 0;
        for (BlockPos pos : new ArrayList<>(ledger.entries())) {
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            if (level.getBlockState(pos).is(PGBlocks.CRATE_AIRDROP.get())) {
                if (level.getBlockEntity(pos) instanceof CrateBlockEntity crate) crate.wipe();
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL); // 中心的 onRemove 會一併清掉填充方塊
            }
            removeOrphanParts(level, pos); // 中心不見了還殘留的填充方塊
            AABB column = new AABB(pos.getX() - 2, level.getMinBuildHeight(), pos.getZ() - 2,
                                   pos.getX() + 3, level.getMaxBuildHeight(), pos.getZ() + 3);
            for (Entity e : level.getEntities((Entity) null, column, e -> e.getTags().contains(ENTITY_TAG))) {
                e.discard();
            }
            level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false);
            count++;
        }
        ledger.clear();
        if (count > 0) ProvingGroundsMod.LOGGER.info("Airdrop cleanup: {} removed.", count);
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 小工具
    // ═════════════════════════════════════════════════════════════════════════

    private boolean open(int x, int z) {
        BlockPos at = groundAt(x, z);
        if (probe.bad(x, at.getY(), z)) return false;
        for (int[] d : new int[][] { { 3, 0 }, { -3, 0 }, { 0, 3 }, { 0, -3 } }) {
            if (Math.abs(groundAt(x + d[0], z + d[1]).getY() - at.getY()) > 2) return false;
        }
        return true;
    }

    /** 找 (x, z) 的落點：地表最高的實心方塊上方第一個可取代的位置（樹葉上也算）。 */
    private BlockPos groundAt(int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, Math.max(y, level.getMinBuildHeight()), z);
        while (!level.getBlockState(p).canBeReplaced() && p.getY() < level.getMaxBuildHeight() - 2) p.move(0, 1, 0);
        return p.immutable();
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 3×3×3 空投箱（第 24 批）：中心格＝CRATE_AIRDROP，其餘 26 格＝AIRDROP_PART
    // ═════════════════════════════════════════════════════════════════════════

    /** 這個方塊是空投箱的一部分（中心或填充）。 */
    public static boolean isAirdropBlock(net.minecraft.world.level.block.state.BlockState s) {
        return s.is(PGBlocks.CRATE_AIRDROP.get()) || s.is(PGBlocks.AIRDROP_PART.get());
    }

    /** 3×3×3 內每一格（含中心）。 */
    private static Iterable<BlockPos> cube(BlockPos center) {
        return BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1));
    }

    /** 落點避讓的世界查詢（規則在 {@link AirdropSpot}）。 */
    private final AirdropSpot.Probe probe = new AirdropSpot.Probe() {
        @Override public int ground(int x, int z) { return groundAt(x, z).getY(); }

        @Override public boolean bad(int x, int groundY, int z) {
            net.minecraft.world.level.block.state.BlockState below = level.getBlockState(new BlockPos(x, groundY - 1, z));
            return !below.getFluidState().isEmpty() || isAirdropBlock(below) || CargoShip.isPort(below) || below.is(PGBlocks.GORGE_BRIDGE_DECK.get()); // 山吹城的橋面會收起來
        }

        @Override public boolean free(int x, int y, int z) { return level.getBlockState(new BlockPos(x, y, z)).canBeReplaced(); }

        @Override public int maxCenterY() { return level.getMaxBuildHeight() - 3; }
    };

    /**
     * 找能放下完整 3×3×3 的落點（回傳中心格）：原地放不下先水平平移（最多 4 格，由近到遠），
     * 再不行就從原地往上找。只用可取代的空間，不會卡進建築、崖壁或樹。
     */
    private BlockPos spotFor(int x, int z) {
        int[] c = AirdropSpot.find(x, z, probe);
        return c != null ? new BlockPos(c[0], c[1], c[2]) : groundAt(x, z).above();
    }

    /** 放下空投箱：先填 26 格填充方塊（只填可取代的格子），最後放中心。 */
    private void placeCrate(BlockPos center, boolean isCargo) {
        net.minecraft.world.level.block.state.BlockState part = PGBlocks.AIRDROP_PART.get().defaultBlockState();
        for (BlockPos q : cube(center)) {
            if (q.equals(center)) continue;
            if (level.getBlockState(q).canBeReplaced()) level.setBlock(q.immutable(), part, Block.UPDATE_ALL);
        }
        level.setBlock(center, PGBlocks.CRATE_AIRDROP.get().defaultBlockState()
            .setValue(com.provinggrounds.block.AirdropCrateBlock.CARGO, isCargo), Block.UPDATE_ALL);
    }

    /** 貨輪吊臂放下一個物資貨櫃（第 29 批）：開箱、AI 爭奪、爆炸搬移、清理都跟空投一樣，只有外觀與戰利品表不同。 */
    public void placeCargo(BlockPos center) {
        AirdropLedger.get(level.getServer()).add(center);
        cargo.add(center.immutable());
        placeCrate(center, true);
        if (level.getBlockEntity(center) instanceof CrateBlockEntity crate) crate.setLootTable(LootSpawner.TABLE_CARGO, random.nextLong());
        smoke.put(center.immutable(), level.getGameTime() + 1200);
    }

    /** 收走之前卸下的所有物資貨櫃（下一趟貨輪要用同一批卸貨位置）。 */
    public void removeCargo() {
        AirdropLedger ledger = AirdropLedger.get(level.getServer());
        for (BlockPos pos : cargo) {
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
            if (level.getBlockState(pos).is(PGBlocks.CRATE_AIRDROP.get())) {
                if (level.getBlockEntity(pos) instanceof CrateBlockEntity crate) crate.wipe();
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            removeOrphanParts(level, pos);
            ledger.remove(pos);
            smoke.remove(pos);
        }
        cargo.clear();
    }

    /** 清掉中心周圍殘留的填充方塊（中心已經不在時）。 */
    private static void removeOrphanParts(ServerLevel level, BlockPos center) {
        for (BlockPos q : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
            if (level.getBlockState(q).is(PGBlocks.AIRDROP_PART.get())) level.setBlock(q.immutable(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /**
     * 空投箱被爆炸衝擊（0.89.3）：炸不壞，而是立刻往爆炸反方向飛 6～10 格，內容物保留。
     * 落點不限制（可能飛出毒圈）；那一欄沒有地面（虛空）就掉下去消失。回傳新位置（消失回 null）。
     */
    @Nullable
    public BlockPos knock(BlockPos pos, net.minecraft.world.phys.Vec3 center) {
        BlockPos resolved = com.provinggrounds.block.AirdropPartBlock.centerOf(level, pos); // 打到填充方塊也算
        if (resolved == null) return null;
        pos = resolved;
        double dx = pos.getX() + 0.5 - center.x, dz = pos.getZ() + 0.5 - center.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.3) { double a = random.nextDouble() * Math.PI * 2; dx = Math.cos(a); dz = Math.sin(a); len = 1; }
        double dist = 6 + random.nextDouble() * 4;
        int tx = Mth.floor(pos.getX() + 0.5 + dx / len * dist), tz = Mth.floor(pos.getZ() + 0.5 + dz / len * dist);
        level.getChunk(tx >> 4, tz >> 4);
        int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
        CompoundTag data = level.getBlockEntity(pos) instanceof CrateBlockEntity be ? be.saveWithoutMetadata() : null;
        AirdropLedger ledger = AirdropLedger.get(level.getServer());
        ledger.remove(pos);
        boolean isCargo = cargo.remove(pos);
        smoke.remove(pos);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL); // CrateBlock.onRemove 會清空舊的，資料已先存起來
        if (h <= level.getMinBuildHeight() || data == null) return null; // 掉進虛空
        BlockPos np = spotFor(tx, tz);
        placeCrate(np, isCargo);
        if (isCargo) cargo.add(np);
        if (level.getBlockEntity(np) instanceof CrateBlockEntity nb) { nb.load(data); nb.setChanged(); }
        ledger.add(np);
        smoke.put(np, level.getGameTime() + 1200);
        level.sendParticles(ParticleTypes.CLOUD, np.getX() + 0.5, np.getY() + 0.8, np.getZ() + 0.5, 16, 1.0, 0.8, 1.0, 0.02);
        level.playSound(null, np, SoundEvents.GENERIC_EXPLODE, SoundSource.MASTER, 0.4f, 1.4f);
        return np;
    }

    /** 建立發光的空投箱展示實體（和 /summon block_display 相同的方式）。 */
    @Nullable
    private Entity createDisplay(int x, double y, int z) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:block_display");
        tag.put("block_state", NbtUtils.writeBlockState(PGBlocks.CRATE_AIRDROP.get().defaultBlockState()));
        tag.putBoolean("Glowing", true);
        tag.putFloat("width", 6f);  // 展示實體的裁切範圍放大（模型是 3×3×3，比原本一格大）
        tag.putFloat("height", 6f);
        tag.putInt("glow_color_override", 0xFFD040);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(ENTITY_TAG));
        tag.put("Tags", tags);
        Entity e = EntityType.loadEntityRecursive(tag, level, ent -> {
            ent.moveTo(x, y, z, 0, 0);
            return ent;
        });
        if (e == null || !level.addFreshEntity(e)) {
            ProvingGroundsMod.LOGGER.warn("Airdrop display entity could not be created.");
            return null;
        }
        return e;
    }

    private void broadcast(Component msg) {
        level.getServer().getPlayerList().broadcastSystemMessage(msg, false);
    }
}
