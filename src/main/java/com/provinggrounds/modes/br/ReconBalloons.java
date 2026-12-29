package com.provinggrounds.modes.br;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.BalloonStationBlock;
import com.provinggrounds.block.PortBlocks;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.ai.AISoundEventBus;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.GlowManager;
import com.provinggrounds.special.entity.ReconBalloonEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: ReconBalloons.java
 * 目的: 萬象大陸的地圖機制「無人偵查熱氣球」（第 29 批）。開局在幾處平地放氣球站（經過方塊帳本，對局結束或當機後還原）。
 *   啟動後小氣球沿繩索上升（預設 10 秒），到頂後每秒讓半徑內的敵人對啟動者整隊發光，時間到自行落幕；
 *   氣球可以被敵人打下來，打下來就立刻停止。結束後該站進入冷卻。所有站在大地圖上對全體標記。
 *   數值在 [battle_royale.map_hazards] balloon_*。
 * 執行者：伺服器。
 */
public final class ReconBalloons {

    private ReconBalloons() {}

    private static final class Station {
        final BlockPos pos;
        long readyAt;
        @Nullable ReconBalloonEntity balloon;
        @Nullable UUID owner;
        int age;
        /** 這次升空已經提示過的敵人。 */
        final Set<UUID> told = new HashSet<>();

        Station(BlockPos pos) { this.pos = pos; }

        boolean ready() { return balloon == null && ticks >= readyAt; }
    }

    private static final List<Station> STATIONS = new ArrayList<>();
    @Nullable private static ServerLevel level;
    private static long ticks;

    // ═════════════════════════════════════════════════════════════════════════
    // 生命週期
    // ═════════════════════════════════════════════════════════════════════════

    /** 開局呼叫；一定要在 BlockLedger.beginMatch 之後（結束與當機才會還原）。找不到合適地點就少放。 */
    public static void begin(ServerLevel in, MapRegistry.BRMap map) {
        stop();
        if (MapHazards.kind() != MapHazards.Kind.BALLOON) return;
        level = in;
        int want = PGConfig.SERVER.balloonStations.get();
        RandomSource r = in.getRandom();
        double gap = map.radius * 0.35;
        for (int n = 0; n < want; n++) {
            for (int tries = 0; tries < 40; tries++) {
                double a = r.nextDouble() * Math.PI * 2, d = map.radius * (0.10 + r.nextDouble() * 0.65);
                int x = Mth.floor(map.centerX + Math.cos(a) * d), z = Mth.floor(map.centerZ + Math.sin(a) * d);
                if (STATIONS.stream().anyMatch(o -> Math.hypot(o.pos.getX() - x, o.pos.getZ() - z) < gap)) continue;
                int base = MapBells.flatBase(in, x, z);
                if (base == Integer.MIN_VALUE) continue;
                build(in, new BlockPos(x, base, z));
                break;
            }
        }
        ProvingGroundsMod.LOGGER.info("[ReconBalloons] 氣球站 {} 座：{}", STATIONS.size(), STATIONS.stream().map(o -> o.pos.toShortString()).toList());
    }

    private static void build(ServerLevel lv, BlockPos c) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            lv.setBlock(c.offset(dx, -1, dz), PortBlocks.Part.CONCRETE.state(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            for (int y = 0; y <= 2; y++) { // 清掉草與矮樹葉
                BlockPos p = c.offset(dx, y, dz);
                if (!lv.getBlockState(p).isAir()) lv.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
        lv.setBlock(c, PGBlocks.BALLOON_STATION.get().defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        STATIONS.add(new Station(c.immutable()));
    }

    /** 對局結束或強制停止。站台方塊由 BlockLedger 還原。可重複呼叫。 */
    public static void stop() {
        for (Station s : STATIONS) if (s.balloon != null) s.balloon.discard();
        STATIONS.clear();
        level = null;
        ticks = 0;
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 啟動
    // ═════════════════════════════════════════════════════════════════════════

    @Nullable
    private static Station at(BlockPos pos) {
        for (Station s : STATIONS) if (s.pos.equals(pos)) return s;
        return null;
    }

    /** 玩家或 AI 啟動氣球站。 */
    public static void use(ServerPlayer p, BlockPos pos) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        Station s = p.level() == level ? at(pos) : null;
        if (s == null || !br.isInPlay()) {
            say(p, "偵查氣球只有在這張地圖的大逃殺進行中才能啟動", ChatFormatting.GRAY);
            return;
        }
        if (p.isSpectator() || !br.isAliveParticipant(p.getUUID()) || br.isDowned(p.getUUID())) return;
        if (s.balloon != null) {
            say(p, "偵查氣球已經升空了", ChatFormatting.YELLOW);
            return;
        }
        if (!s.ready()) {
            say(p, "氣球補充氣體中，還要 " + (s.readyAt - ticks + 19) / 20 + " 秒", ChatFormatting.YELLOW);
            return;
        }
        PGConfig c = PGConfig.SERVER;
        ReconBalloonEntity e = ReconBalloonEntity.create(level, p.getUUID(), pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, c.balloonHealth.get().floatValue());
        s.balloon = e; // 先登記再加入世界（實體第一個 tick 會檢查有沒有人管）
        s.owner = p.getUUID();
        s.age = 0;
        s.told.clear();
        keepLoaded(s);
        if (!level.addFreshEntity(e)) {
            s.balloon = null;
            return;
        }
        setReady(s, false);
        level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 2f, 0.6f);
        AISoundEventBus.noise(p, Vec3.atCenterOf(pos));
        int rise = c.balloonRiseSeconds.get(), range = c.balloonRange.get(), secs = c.balloonExposeSeconds.get();
        for (ServerPlayer o : team(p.getUUID())) {
            say(o, "🎈 " + (o == p ? "" : "隊友啟動了") + "偵查氣球升空中：" + rise + " 秒後開始偵查 " + range + " 格內的敵人（持續 " + secs + " 秒）", ChatFormatting.GREEN);
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // 每 tick
    // ═════════════════════════════════════════════════════════════════════════

    public static void tick() {
        ServerLevel lv = level;
        if (lv == null) return;
        ticks++;
        PGConfig c = PGConfig.SERVER;
        int rise = c.balloonRiseSeconds.get() * 20, expose = c.balloonExposeSeconds.get() * 20;
        for (Station s : STATIONS) {
            ReconBalloonEntity e = s.balloon;
            if (e == null) {
                if (ticks == s.readyAt) setReady(s, true);
                continue;
            }
            if (e.isRemoved()) { // 被指令等其他方式移除
                end(s);
                continue;
            }
            s.age++;
            if (s.age % 200 == 0) keepLoaded(s);
            double k = Math.min(1.0, s.age / (double) Math.max(1, rise));
            e.setPos(e.getX(), e.baseY() + c.balloonHeight.get() * k + (k >= 1 ? Math.sin((s.age - rise) * 0.06) * 0.35 : 0), e.getZ());
            if (s.age < rise) {
                if (s.age % 10 == 0) lv.sendParticles(ParticleTypes.SMALL_FLAME, e.getX(), e.getY() + 0.9, e.getZ(), 3, 0.05, 0.05, 0.05, 0.01);
                continue;
            }
            if (s.age == rise) lv.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 4f, 1.4f);
            if ((s.age - rise) % 20 == 0 && s.age < rise + expose) scan(s, lv);
            if (s.age >= rise + expose) {
                lv.sendParticles(ParticleTypes.CLOUD, e.getX(), e.getY() + 1.8, e.getZ(), 20, 0.6, 0.6, 0.6, 0.02);
                e.discard();
                end(s);
            }
        }
    }

    /** 半徑內（水平距離）的存活敵人對啟動者整隊發光一小段；每秒重算，走出範圍就會熄滅。 */
    private static void scan(Station s, ServerLevel lv) {
        ServerPlayer p = s.owner == null ? null : lv.getServer().getPlayerList().getPlayer(s.owner);
        if (p == null) return; // 啟動者離線：不偵查
        double range = PGConfig.SERVER.balloonRange.get();
        int found = 0;
        for (ServerPlayer o : GlowManager.enemies(p)) {
            if (o.level() != lv || !o.isAlive() || Math.hypot(o.getX() - s.pos.getX() - 0.5, o.getZ() - s.pos.getZ() - 0.5) > range) continue;
            GlowManager.add(o, GlowManager.Audience.TEAM, p, false, 1.3, false);
            found++;
            if (s.told.add(o.getUUID())) say(o, "🎈 你被敵方偵查氣球發現了！對方整隊看得到你的外框，打下氣球或離開範圍就會停止", ChatFormatting.GOLD);
        }
        if (s.age == PGConfig.SERVER.balloonRiseSeconds.get() * 20) {
            for (ServerPlayer o : team(s.owner)) say(o, found > 0 ? "🎈 偵查氣球發現 " + found + " 名敵人" : "🎈 偵查氣球就位，範圍內目前沒有敵人", ChatFormatting.GREEN);
        }
    }

    private static void end(Station s) {
        s.balloon = null;
        s.owner = null;
        s.readyAt = ticks + Math.max(1, PGConfig.SERVER.balloonCooldownSeconds.get() * 20L);
    }

    private static void setReady(Station s, boolean ready) {
        if (level != null && level.getBlockState(s.pos).getBlock() instanceof BalloonStationBlock) {
            level.setBlock(s.pos, PGBlocks.BALLOON_STATION.get().defaultBlockState().setValue(BalloonStationBlock.READY, ready), Block.UPDATE_ALL);
        }
    }

    private static void keepLoaded(Station s) {
        if (level != null) level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(s.pos), 2, s.pos); // 15 秒自動失效
    }

    // ── 被攻擊 ──────────────────────────────────────────────────────────────

    public static boolean owns(ReconBalloonEntity e) {
        for (Station s : STATIONS) if (s.balloon == e) return true;
        return false;
    }

    /** 這個人打不打得到：啟動者與隊友打不到；不明來源（爆炸、環境）可以。 */
    public static boolean canHit(ReconBalloonEntity e, @Nullable ServerPlayer by) {
        return by == null || e.owner() == null || !by.getUUID().equals(e.owner()) && !TeamManager.get().isSameTeam(by.getUUID(), e.owner());
    }

    public static void shotDown(ReconBalloonEntity e, @Nullable ServerPlayer by) {
        for (Station s : STATIONS) {
            if (s.balloon != e) continue;
            if (level != null) {
                level.sendParticles(ParticleTypes.EXPLOSION, e.getX(), e.getY() + 1.8, e.getZ(), 3, 0.5, 0.5, 0.5, 0);
                level.sendParticles(ParticleTypes.FLAME, e.getX(), e.getY() + 1.5, e.getZ(), 30, 0.5, 0.6, 0.5, 0.04);
                level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.BLOCKS, 4f, 0.7f);
            }
            for (ServerPlayer o : team(s.owner)) say(o, "🎈 你們的偵查氣球被打下來了", ChatFormatting.RED);
            if (by != null) say(by, "🎈 你打下了敵方的偵查氣球", ChatFormatting.GREEN);
            e.discard();
            end(s);
            return;
        }
        e.discard();
    }

    // ── 查詢 ────────────────────────────────────────────────────────────────

    /** 大地圖標記：位置與能不能用。 */
    public record Point(int x, int z, boolean ready) {}

    public static List<Point> mapPoints() {
        List<Point> out = new ArrayList<>(STATIONS.size());
        for (Station s : STATIONS) out.add(new Point(s.pos.getX(), s.pos.getZ(), s.ready()));
        return out;
    }

    /** 離 from 最近、可以用的氣球站（AI 用；位置本來就標在所有人的地圖上）。 */
    @Nullable
    public static BlockPos nearestReady(Vec3 from, double max) {
        BlockPos best = null;
        double bd = max * max;
        for (Station s : STATIONS) {
            double d = s.pos.distToCenterSqr(from);
            if (s.ready() && d < bd) {
                bd = d;
                best = s.pos;
            }
        }
        return best;
    }

    public static boolean ready(BlockPos pos) {
        Station s = at(pos);
        return s != null && s.ready();
    }

    /** 目前在天上、這個人的敵方氣球（AI 用；還要自己確認看不看得到）。 */
    public static List<ReconBalloonEntity> hostileTo(ServerPlayer p) {
        List<ReconBalloonEntity> out = new ArrayList<>(2);
        for (Station s : STATIONS) if (s.balloon != null && !s.balloon.isRemoved() && s.balloon.level() == p.level() && canHit(s.balloon, p)) out.add(s.balloon);
        return out;
    }

    private static List<ServerPlayer> team(@Nullable UUID owner) {
        List<ServerPlayer> out = new ArrayList<>();
        if (owner == null || level == null) return out;
        for (ServerPlayer o : level.getServer().getPlayerList().getPlayers()) {
            if (o.getUUID().equals(owner) || TeamManager.get().isSameTeam(o.getUUID(), owner)) out.add(o);
        }
        return out;
    }

    private static void say(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }
}
