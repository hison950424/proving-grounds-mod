package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PlayerFlagsPacket;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: PlanGSpecials.java
 * 目的: v0.44.0 計畫書 G 第四章的特殊道具（伺服器端）。批次 2：大頭模式、你的鍵盤進水了、GO TO SLEEP、
 *   震盪聲波彈、盲狙大師、這把槍太重了、清空彈匣、換彈癌發作。
 *   狀態用自訂 MobEffect 表示（到期自動還原；死亡、回合清理時 SpecialWorld.cleanup 再清一次）。
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PlanGSpecials {

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(net.minecraft.network.chat.Component.literal(text).withStyle(color), true);
    }

    private static final int BIG_HEAD_TICKS = 160, KEY_TICKS = 120, SLEEP_TICKS = 140, NO_ADS_TICKS = 160, HEAVY_TICKS = 120;

    /** 外觀旗標（PlayerFlagsPacket）。 */
    public static final int FLAG_BIG_HEAD = 1;

    private static int lastFlagsHash;

    private PlanGSpecials() {}

    static java.util.List<MobEffect> effects() {
        return java.util.List.of(SpecialRegistry.BIG_HEAD.get(), SpecialRegistry.KEY_INVERT.get(), SpecialRegistry.SLEEPY.get(),
            SpecialRegistry.NO_ADS.get(), SpecialRegistry.HEAVY_GUN.get(), SpecialRegistry.REFLECT_SHIELD.get(),
            SpecialRegistry.VIEW_SWAP.get(), SpecialRegistry.DRONE_CTRL.get());
    }

    public static boolean use(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.serverLevel();
        switch (type) {
            case BIG_HEAD -> {
                for (LivingEntity t : Targets.around(level, p.position(), 20)) Engines.effect(t, SpecialRegistry.BIG_HEAD.get(), BIG_HEAD_TICKS, 0);
                for (var melon : CHICKENS.keySet()) { // 阿拉花瓜（不是 Targets 的對象）也一起變大頭
                    if (melon.level() == level && melon.position().distanceTo(p.position()) <= 20) melon.addEffect(new MobEffectInstance(SpecialRegistry.BIG_HEAD.get(), BIG_HEAD_TICKS, 0, false, false, false));
                }
                sound(p, SoundEvents.SLIME_BLOCK_PLACE, 1.2f, 0.6f);
            }
            case KEYBOARD_WET -> {
                LivingEntity t = Targets.nearestEnemy(p, 15); // 沒有敵人也能用，不提示
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.KEY_INVERT.get(), KEY_TICKS, 0);
                    Targets.msg(t, "你的鍵盤進水了！方向全反了", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.BUCKET_EMPTY, 1f, 1.4f);
            }
            case GO_TO_SLEEP -> {
                for (LivingEntity t : Targets.around(level, p.position(), 8)) {
                    Engines.effect(t, SpecialRegistry.SLEEPY.get(), SLEEP_TICKS, 0);
                    Targets.msg(t, "GO TO SLEEP…", ChatFormatting.DARK_PURPLE);
                }
                sound(p, SoundEvents.VILLAGER_YES, 1f, 0.5f);
            }
            case BLIND_SNIPER -> {
                for (LivingEntity t : Targets.around(level, p.position(), 15)) {
                    Engines.effect(t, SpecialRegistry.NO_ADS.get(), NO_ADS_TICKS, 0);
                    Targets.msg(t, "盲狙大師！8 秒內不能開鏡", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.SPYGLASS_STOP_USING, 1.2f, 0.7f);
            }
            case HEAVY_GUN -> {
                LivingEntity t = Targets.nearestEnemy(p, 15);
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.HEAVY_GUN.get(), HEAVY_TICKS, 0);
                    Targets.msg(t, "這把槍太重了！開鏡變慢、移動變慢", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.ANVIL_LAND, 0.8f, 0.6f);
            }
            case EMPTY_MAG -> {
                LivingEntity t = Targets.nearestEnemy(p, 15);
                if (t != null) {
                    ItemStack gun = t.getMainHandItem();
                    if (GunCompat.gunId(gun) != null) {
                        PgGunOps.setLoaded(gun, 0, false);
                        if (t instanceof ServerPlayer sp) sp.inventoryMenu.broadcastChanges();
                        Targets.msg(t, "你媽有告訴你你忘記換彈了嗎", ChatFormatting.RED);
                    }
                }
                sound(p, SoundEvents.DISPENSER_FAIL, 1f, 1.2f);
            }
            case VIEW_SWAP -> {
                LivingEntity t = Targets.nearestEnemy(p, 25); // 沒有敵人也能用，不提示
                if (t != null) {
                    long end = p.server.getTickCount() + 120L;
                    SWAPS.add(new Swap(p.getUUID(), t.getUUID(), end));
                    swapView(p, t);
                    if (t instanceof ServerPlayer tp) swapView(tp, p);
                }
                sound(p, SoundEvents.ENDERMAN_STARE, 1f, 1.5f);
            }
            case DRONE -> { if (!launchDrone(p)) return false; }
            case FAKE_FLARE -> {
                var airdrops = BattleRoyaleMode.get().airdrops();
                if (airdrops == null || !BattleRoyaleMode.get().isInPlay()) { msg(p, "現在不能召喚空投", ChatFormatting.RED); return false; }
                airdrops.flareDrop(p, true);
                sound(p, SoundEvents.FIREWORK_ROCKET_LAUNCH, 2f, 0.8f);
            }
            case CHICKEN_STRIKE -> {
                Vec3 eye = p.getEyePosition(), look = Vec3.directionFromRotation(0, p.getYRot());
                Vec3 flat = look; // 水平投影最遠 25 格：沿準心往前找落點，再貼到地面
                var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(p.getLookAngle().scale(25)),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
                Vec3 mark = hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? p.position().add(flat.scale(25)) : hit.getLocation();
                BlockPos g = BlockPos.containing(mark.x, mark.y + 1, mark.z);
                for (int k = 0; k < 40 && level.getBlockState(g).isAir(); k++) g = g.below();
                Vec3 ground = Vec3.atBottomCenterOf(g.above());
                STRIKES.add(new Strike(level, p.getUUID(), ground, p.server.getTickCount()));
                ZoneFx.zone(level, ground, ZoneFx.CYLINDER, 0.4, 31, ZoneFx.ORANGE, 60);
                sound(p, SoundEvents.FIREWORK_ROCKET_LAUNCH, 1.5f, 0.7f);
            }
            case FIRE_WALL -> {
                Vec3 dir = Vec3.directionFromRotation(0, p.getYRot());
                WALLS.add(new Wall(level, p.getUUID(), p.position().add(dir.scale(1.0)), dir, p.server.getTickCount()));
                sound(p, SoundEvents.BLAZE_SHOOT, 1.4f, 0.6f);
            }
            case PHASE_TUNNEL -> { if (!tunnel(p)) return false; }
            case REFLECT_SHIELD -> {
                Engines.effect(p, SpecialRegistry.REFLECT_SHIELD.get(), 100, 0); // 5 秒
                sound(p, SoundEvents.BEACON_ACTIVATE, 1f, 1.8f);
            }
            case FAKE_CORPSE -> {
                BlockPos pos = p.blockPosition();
                if (!level.getBlockState(pos).isAir()) pos = pos.above();
                if (level.getBlockState(pos).isAir()) {
                    level.setBlockAndUpdate(pos, com.provinggrounds.registry.PGBlocks.TOMBSTONE.get().defaultBlockState());
                    if (level.getBlockEntity(pos) instanceof com.provinggrounds.block.TombstoneBlockEntity t) {
                        t.setOwner(p.getGameProfile().getName());
                        t.markFake(p.getUUID());
                        FAKE_TOMBS.add(new Fake(level, pos, p.getUUID()));
                    }
                }
                fakeKillFeed(p); // 偽造的陣亡播報：與大逃殺真的淘汰同一個擊殺資訊封包
                p.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, 100, 0, false, false, false));
                p.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 100, 1, false, false, false));
                CORPSE.put(p.getUUID(), p.server.getTickCount() + 100L);
                sound(p, SoundEvents.WITHER_DEATH, 0.6f, 1.6f);
            }
            case XRAY -> {
                XRAYS.put(p.getUUID(), p.server.getTickCount() + 400L); // 20 秒
                sound(p, SoundEvents.SPYGLASS_USE, 1.2f, 1.2f);
            }
            case FAKE_SOUND -> {
                ZONES.add(new Zone(level, type, p.position(), p.server.getTickCount() + 300L, p.getUUID(), Vec3.ZERO));
                sound(p, SoundEvents.NOTE_BLOCK_BIT.value(), 0.8f, 1.5f);
            }
            default -> { return false; }
        }
        return true;
    }

    // ── 落地後形成區域或部署物（升空風場、快乾水泥、彈簧跳板、液態氮冷凍彈、假聲） ──

    private record Zone(ServerLevel level, SpecialType kind, Vec3 c, long end, @Nullable UUID owner, Vec3 dir) {}
    private static final java.util.List<Zone> ZONES = new java.util.ArrayList<>();
    private static final Map<UUID, Long> PAD_COOL = new HashMap<>();

    /** 可反彈球落地（SpecialProjectile 呼叫）。flight = 從丟出點到落點的方向。 */
    public static void landed(ServerLevel level, SpecialType k, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        long now = level.getServer().getTickCount();
        UUID id = owner == null ? null : owner.getUUID();
        switch (k) {
            case UPDRAFT -> {
                ZONES.add(new Zone(level, k, at, now + 240, id, Vec3.ZERO));
                ZoneFx.zone(level, at, ZoneFx.CYLINDER, 1.5, 17, ZoneFx.CYAN, 240); // 青白色光柱：半徑 1.5、高 17 格
                level.playSound(null, at.x, at.y, at.z, SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 1.5f, 0.6f);
            }
            case SPRING_PAD -> {
                ZONES.add(new Zone(level, k, at, now + 300, id, Vec3.ZERO));
                ZoneFx.zone(level, at, ZoneFx.DISC, 0.9, 0, ZoneFx.GREEN, 300);
                level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1.2f, 1.4f);
            }
            case FREEZE_BOMB -> {
                ZONES.add(new Zone(level, k, at, now + 160, id, Vec3.ZERO));
                ZoneFx.zone(level, at, ZoneFx.DISC, 5.0, 0, ZoneFx.BLUE_ICE, 160); // 半徑 5 格冰霜層
                level.playSound(null, at.x, at.y, at.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5f, 0.5f);
            }
            case QUICK_CEMENT -> cement(level, at, owner, flight);
            case STATIC_COIL -> {
                if (owner != null) level.addFreshEntity(com.provinggrounds.special.entity.MineEntity.create(level, k, owner, at));
                level.playSound(null, at.x, at.y, at.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 1f, 1.6f);
            }
            default -> {}
        }
    }

    /** 寬 4 格、高 2 格的水泥矮牆，寬面對著飛來的方向；只放在空氣上。 */
    private static void cement(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        Vec3 f = new Vec3(flight.x, 0, flight.z);
        if (f.lengthSqr() < 0.01 && owner != null) f = Vec3.directionFromRotation(0, owner.getYRot());
        f = f.normalize();
        double px = -f.z, pz = f.x; // 垂直於飛行方向的牆面方向（任意水平角度）
        BlockPos base = BlockPos.containing(at.x, at.y + 0.2, at.z);
        long expire = level.getGameTime() + 240;
        // 以落點為中心左右各 2 格、總寬 4 格；沿牆面方向密集取樣、把斜向相接的方塊補成四向相連（不留縫），高 2 格
        java.util.LinkedHashSet<Long> cells = new java.util.LinkedHashSet<>();
        int lx = Integer.MIN_VALUE, lz = Integer.MIN_VALUE;
        for (double t = -2.0; t <= 2.0001; t += 0.125) {
            int cx = (int) Math.floor(at.x + px * t), cz = (int) Math.floor(at.z + pz * t);
            if (lx != Integer.MIN_VALUE && cx != lx && cz != lz) cells.add(((long) cx << 32) | ((long) lz & 0xFFFFFFFFL)); // 斜著跨格：補一格，兩格才相連
            cells.add(((long) cx << 32) | ((long) cz & 0xFFFFFFFFL));
            lx = cx; lz = cz;
        }
        for (long key : cells) {
            int cx = (int) (key >> 32), cz = (int) key;
            for (int y = 0; y <= 1; y++) SpecialWorld.placeCement(level, new BlockPos(cx, base.getY() + y, cz), expire);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.STONE_PLACE, SoundSource.PLAYERS, 1.5f, 0.7f);
    }

    // ── 火牆 ─────────────────────────────────────────────────────────────────

    private static final class Wall {
        final ServerLevel level;
        final UUID owner;
        final java.util.List<Vec3> points = new java.util.ArrayList<>();
        Vec3 head, dir;
        final long start;
        final int id;
        final Map<UUID, Long> burned = new HashMap<>();
        Wall(ServerLevel level, UUID owner, Vec3 head, Vec3 dir, long start) {
            this.level = level; this.owner = owner; this.head = head; this.dir = dir; this.start = start;
            this.id = (int) ((start * 31L + owner.hashCode()) & 0x7fffffff);
        }
    }
    private static final java.util.List<Wall> WALLS = new java.util.ArrayList<>();
    private static final java.util.Set<UUID> SLOWED = new java.util.HashSet<>();
    private static final net.minecraft.core.particles.DustParticleOptions BLUE =
        new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.3f, 0.5f, 1f), 1.2f);

    /** 這條視線有沒有穿過火牆（AI 的 canSee 用；整面牆高 4 格）。 */
    public static boolean wallBlocks(ServerLevel level, Vec3 from, Vec3 to) {
        if (WALLS.isEmpty()) return false;
        Vec3 d = to.subtract(from);
        int steps = Math.max(1, (int) Math.ceil(d.length() / 0.5));
        for (Wall w : WALLS) {
            if (w.level != level) continue;
            for (int i = 0; i <= steps; i++) {
                Vec3 p = from.add(d.scale(i / (double) steps));
                for (int k = 0; k < w.points.size(); k += 2) {
                    Vec3 q = w.points.get(k);
                    double dx = p.x - q.x, dz = p.z - q.z;
                    if (dx * dx + dz * dz < 0.5 * 0.5 && p.y >= q.y - 0.3 && p.y <= q.y + 4) return true;
                }
            }
        }
        return false;
    }

    private static final int WALL_FORM = 38;   // 15 格 ÷ 每 tick 0.4 格
    private static final int WALL_HOLD = 240;  // 整道牆成形後再維持 12 秒

    private static void tickWalls(MinecraftServer server, long now) {
        if (WALLS.isEmpty()) return;
        WALLS.removeIf(w -> now - w.start >= WALL_FORM + WALL_HOLD);
        for (Wall w : WALLS) {
            ServerPlayer owner = server.getPlayerList().getPlayer(w.owner);
            long age = now - w.start;
            if (age < WALL_FORM) { // 每 tick 延伸 0.4 格（每秒 8 格、共 15 格），成形期間跟著準心偏轉
                if (owner != null && owner.isAlive()) w.dir = Vec3.directionFromRotation(0, owner.getYRot());
                w.head = w.head.add(w.dir.scale(0.4));
                BlockPos below = BlockPos.containing(w.head.x, w.head.y, w.head.z);
                double y = w.head.y;
                for (int k = 0; k < 6; k++) { // 貼著地面長（地面高低變化時跟著）
                    if (!w.level.getBlockState(below.below(k)).getCollisionShape(w.level, below.below(k)).isEmpty()) { y = below.getY() - k + 1; break; }
                }
                w.head = new Vec3(w.head.x, y, w.head.z);
                w.points.add(w.head);
                PGNetwork.sendToAll(new com.provinggrounds.network.SpecialFxPacket(com.provinggrounds.network.SpecialFxPacket.WALL,
                    w.id, (int) (WALL_FORM + WALL_HOLD - age), w.head.x, w.head.y, w.head.z)); // 客戶端自己畫牆（不用粒子）
            }
            for (LivingEntity t : Targets.all(w.level)) { // 穿過或碰到的人（含自己）灼燒 3 秒、每秒 5 傷害
                Long last = w.burned.get(t.getUUID());
                if (last != null && now - last < 20) continue;
                for (int i = 0; i < w.points.size(); i += 2) {
                    Vec3 q = w.points.get(i);
                    double dx = t.getX() - q.x, dz = t.getZ() - q.z;
                    if (dx * dx + dz * dz < 0.8 * 0.8 && t.getY() < q.y + 4 && t.getY() + t.getBbHeight() > q.y) {
                        SpecialWorld.burn(t, owner == null || Engines.ally(owner, t) ? null : owner, 60, 5f);
                        w.burned.put(t.getUUID(), now);
                        break;
                    }
                }
            }
        }
    }

    // ── 穿牆術 ───────────────────────────────────────────────────────────────

    private record Opened(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState original, long end, Vec3 exit) {}
    private static final java.util.List<Opened> TUNNELS = new java.util.ArrayList<>();

    /** 沿準心 3D 視線（含水平斜角與上下斜角）穿厚度 12 格以下的牆：通道截面寬 2、高 2。回傳 false = 沒有牆或太厚。 */
    private static boolean tunnel(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition();
        Vec3 dir = p.getLookAngle().normalize();
        boolean alongX = Math.abs(dir.x) >= Math.abs(dir.z);
        int px = alongX ? 0 : 1, pz = alongX ? 1 : 0; // 截面水平方向（垂直於視線的主軸）
        double tStart = -1, tEnd = -1;
        for (double t = 0.3; t <= 17.0; t += 0.25) {
            BlockPos b = BlockPos.containing(eye.add(dir.scale(t)));
            boolean wall = solid(level, b) || solid(level, b.below());
            if (tStart < 0) {
                if (wall) { tStart = t; }
                else if (t > 3.5) break; // 牆要在 3.5 格內開始
            } else if (!wall) { tEnd = t; break; }
        }
        if (tStart < 0) { msg(p, "準心前方 3 格內沒有牆", ChatFormatting.RED); return false; }
        if (tEnd < 0 || tEnd - tStart > 12.0) { msg(p, "牆太厚了（要 12 格以下）", ChatFormatting.RED); return false; }
        java.util.Set<BlockPos> cells = new java.util.LinkedHashSet<>();
        for (double t = tStart; t < tEnd + 0.25; t += 0.25) {
            BlockPos b = BlockPos.containing(eye.add(dir.scale(t)));
            for (BlockPos c : new BlockPos[] { b, b.below(), b.offset(px, 0, pz), b.offset(px, -1, pz) }) {
                if (solid(level, c) && !isAttachment(level.getBlockState(c))) cells.add(c);
            }
        }
        for (BlockPos c : cells) {
            var st = level.getBlockState(c);
            if (st.hasBlockEntity() || st.is(net.minecraft.world.level.block.Blocks.BEDROCK) || st.is(net.minecraft.world.level.block.Blocks.BARRIER)) {
                msg(p, "這面牆打不穿", ChatFormatting.RED);
                return false;
            }
        }
        long end = p.server.getTickCount() + 160L;
        BlockPos exitBase = BlockPos.containing(eye.add(dir.scale(tEnd + 0.3))).below();
        Vec3 exitAt = Vec3.atBottomCenterOf(exitBase);
        for (BlockPos c : cells) {
            var st = level.getBlockState(c);
            if (st.isAir()) continue;
            TUNNELS.add(new Opened(level, c, st, end, exitAt));
            level.setBlock(c, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2); // 只通知客戶端（UPDATE_CLIENTS），不觸發鄰近方塊更新，上方附著物不掉落
        }
        ZoneFx.burst(level, eye.add(dir.scale(tStart)), 1.5, 0x84F, 12); // 穿牆術的入口與出口閃光
        ZoneFx.burst(level, exitAt.add(0, 1, 0), 1.5, 0x84F, 12);
        sound(p, SoundEvents.ENDERMAN_TELEPORT, 1f, 0.5f);
        return true;
    }

    /** 附著在方塊上的機能方塊（地毯、按鈕、壓力板、火把、紅石線、軌道、拉桿）：開通道時跳過、保留。 */
    private static boolean isAttachment(net.minecraft.world.level.block.state.BlockState st) {
        var b = st.getBlock();
        return b instanceof net.minecraft.world.level.block.CarpetBlock || b instanceof net.minecraft.world.level.block.ButtonBlock
            || b instanceof net.minecraft.world.level.block.BasePressurePlateBlock || b instanceof net.minecraft.world.level.block.TorchBlock
            || b instanceof net.minecraft.world.level.block.RedStoneWireBlock || b instanceof net.minecraft.world.level.block.BaseRailBlock
            || b instanceof net.minecraft.world.level.block.LeverBlock;
    }

    private static boolean solid(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static void tickTunnels(long now, boolean all) {
        if (TUNNELS.isEmpty()) return;
        for (java.util.Iterator<Opened> it = TUNNELS.iterator(); it.hasNext(); ) {
            Opened o = it.next();
            if (!all && o.end() > now) continue;
            it.remove();
            for (LivingEntity t : Targets.all(o.level())) { // 還在通道裡的人先送到出口，免得被牆卡住
                if (t.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(o.pos()))) Targets.teleport(t, o.exit(), t.getYRot(), t.getXRot());
            }
            if (o.level().getBlockState(o.pos()).isAir()) o.level().setBlock(o.pos(), o.original(), 2); // 精準復原
        }
    }

    /** 假空投被打開：沒有物資，噴出臭氣與閃光（臭臭彈區域＋立刻引爆的閃光），箱子消失。 */
    public static void fakeAirdropOpened(ServerLevel level, BlockPos pos, ServerPlayer opener, @Nullable UUID ownerId) {
        ServerPlayer owner = ownerId == null ? null : level.getServer().getPlayerList().getPlayer(ownerId);
        Vec3 c = Vec3.atCenterOf(pos);
        level.removeBlock(pos, false);
        Plan15Specials.stinkBurst(level, c.add(0, 0.5, 0), owner);
        for (int i = 0; i < 3; i++) FLASHES.add(new Flash(level, c.add((i - 1) * 0.8, 1.0, 0), level.getServer().getTickCount() + 2L + i * 3L));
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1.2f, 1.2f);
    }

    // ── 這不是我的視角 ───────────────────────────────────────────────────────

    private record Swap(UUID a, UUID b, long end) {}
    private static final java.util.List<Swap> SWAPS = new java.util.ArrayList<>();

    private static void swapView(ServerPlayer viewer, net.minecraft.world.entity.Entity target) {
        Engines.effect(viewer, SpecialRegistry.VIEW_SWAP.get(), 130, 0);
        if (!(viewer instanceof AiPlayer)) PGNetwork.sendTo(viewer, com.provinggrounds.network.SpecialFxPacket.of(com.provinggrounds.network.SpecialFxPacket.CAMERA, target.getId() + 1, 0));
    }

    private static void endSwapFor(@Nullable LivingEntity e) {
        if (!(e instanceof ServerPlayer sp)) return;
        sp.removeEffect(SpecialRegistry.VIEW_SWAP.get());
        if (!(sp instanceof AiPlayer)) PGNetwork.sendTo(sp, com.provinggrounds.network.SpecialFxPacket.of(com.provinggrounds.network.SpecialFxPacket.CAMERA, 0, 0));
    }

    private static void tickSwaps(MinecraftServer server, long now) {
        for (java.util.Iterator<Swap> it = SWAPS.iterator(); it.hasNext(); ) {
            Swap s = it.next();
            ServerPlayer a = server.getPlayerList().getPlayer(s.a());
            LivingEntity b = a == null ? null : Targets.find(a.serverLevel(), s.b());
            if (now >= s.end() || a == null || !a.isAlive() || b == null || !b.isAlive()) { // 時間到或任一方死亡：立刻還原
                endSwapFor(a);
                endSwapFor(b);
                it.remove();
            }
        }
    }

    // ── 無人機偵察機 ─────────────────────────────────────────────────────────

    private static final class Drone {
        final ServerLevel level;
        final net.minecraft.world.entity.Mob ent;
        final long end;
        final boolean ai;
        float yaw, pitch;
        int bits;
        Drone(ServerLevel level, net.minecraft.world.entity.Mob ent, long end, boolean ai) { this.level = level; this.ent = ent; this.end = end; this.ai = ai; }
    }
    private static final Map<UUID, Drone> DRONES = new HashMap<>();
    private record Boom(ServerLevel level, Vec3 pos, long end, @Nullable UUID owner) {}
    private static final java.util.List<Boom> BOOMS = new java.util.ArrayList<>();

    private static boolean launchDrone(ServerPlayer p) {
        if (DRONES.containsKey(p.getUUID())) { msg(p, "無人機還在飛", ChatFormatting.RED); return false; }
        ServerLevel level = p.serverLevel();
        var ent = net.minecraft.world.entity.EntityType.ALLAY.create(level);
        if (ent == null) return false;
        Vec3 at = p.getEyePosition().add(Vec3.directionFromRotation(p.getXRot(), p.getYRot()).scale(1.5));
        ent.moveTo(at.x, at.y, at.z, p.getYRot(), p.getXRot());
        ent.setNoAi(true);
        ent.setNoGravity(true);
        ent.setSilent(true);
        ent.setPersistenceRequired();
        ent.setCustomName(net.minecraft.network.chat.Component.literal("無人機").withStyle(ChatFormatting.GREEN));
        var hp = ent.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(75);
        ent.setHealth(75);
        level.addFreshEntity(ent);
        boolean ai = p instanceof AiPlayer;
        Drone d = new Drone(level, ent, p.server.getTickCount() + 200L, ai);
        d.yaw = p.getYRot();
        d.pitch = p.getXRot();
        DRONES.put(p.getUUID(), d);
        if (!ai) { // 本體進入遙控狀態：不能動，畫面換成無人機
            Engines.effect(p, SpecialRegistry.ROOTED.get(), 210, 0);
            Engines.effect(p, SpecialRegistry.DRONE_CTRL.get(), 210, 0);
            PGNetwork.sendTo(p, com.provinggrounds.network.SpecialFxPacket.of(com.provinggrounds.network.SpecialFxPacket.CAMERA, ent.getId() + 1, 0));
            msg(p, "遙控無人機：跳躍上升、蹲下下降、特殊道具鍵引爆", ChatFormatting.GREEN);
        }
        sound(p, SoundEvents.BEE_LOOP_AGGRESSIVE, 1f, 1.6f);
        return true;
    }

    /** 遙控中再按特殊道具鍵：走和被打爆一樣的流程（1 秒後閃光＋半徑 3 格爆炸），使用者回到本體。回傳 true = 這次按鍵已被無人機吃掉。 */
    public static boolean detonateDrone(ServerPlayer p) {
        Drone d = DRONES.get(p.getUUID());
        if (d == null || d.ai) return false;
        long now = p.server.getTickCount();
        if (!d.ent.isRemoved()) {
            Vec3 at = d.ent.position();
            FLASHES.add(new Flash(d.level, at, now + 20L));
            BOOMS.add(new Boom(d.level, at, now + 20L, p.getUUID()));
        }
        endDrone(p.getUUID(), d, p.server);
        return true;
    }

    public static void droneInput(ServerPlayer p, float yaw, float pitch, int bits) {
        Drone d = DRONES.get(p.getUUID());
        if (d != null && !d.ai) {
            d.yaw = yaw;
            d.pitch = Math.max(-90f, Math.min(90f, pitch));
            d.bits = bits;
        }
    }

    private static void endDrone(UUID owner, Drone d, MinecraftServer server) {
        DRONES.remove(owner);
        if (!d.ent.isRemoved()) d.ent.discard();
        ServerPlayer p = server.getPlayerList().getPlayer(owner);
        if (p != null && !d.ai) {
            p.removeEffect(SpecialRegistry.ROOTED.get());
            p.removeEffect(SpecialRegistry.DRONE_CTRL.get());
            PGNetwork.sendTo(p, com.provinggrounds.network.SpecialFxPacket.of(com.provinggrounds.network.SpecialFxPacket.CAMERA, 0, 0));
        }
    }

    private static void tickDrones(MinecraftServer server, long now) {
        for (java.util.Iterator<Map.Entry<UUID, Drone>> it = new HashMap<>(DRONES).entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Drone d = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null || !p.isAlive()) { endDrone(en.getKey(), d, server); continue; }
            if (d.ent.isRemoved() || !d.ent.isAlive()) { // 被打爆：1 秒後閃光＋爆炸
                Vec3 at = d.ent.position();
                FLASHES.add(new Flash(d.level, at, now + 20L));
                BOOMS.add(new Boom(d.level, at, now + 20L, en.getKey()));
                endDrone(en.getKey(), d, server);
                continue;
            }
            if (now >= d.end) { endDrone(en.getKey(), d, server); continue; } // 時間到（10 秒）；蹲下鍵現在是往下飛，不再退出
            Vec3 eye = d.ent.getEyePosition();
            if (d.ai) { // AI：自動飛向最近的敵人
                LivingEntity t = Targets.nearestEnemy(p, 40);
                if (t != null) {
                    Vec3 to = t.getEyePosition().subtract(eye);
                    d.yaw = (float) (Math.atan2(to.z, to.x) * 180 / Math.PI) - 90f;
                    d.pitch = (float) -(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * 180 / Math.PI);
                    d.bits = to.lengthSqr() > 36 ? 1 : 0;
                }
            }
            Vec3 look = Vec3.directionFromRotation(d.pitch, d.yaw), flat = Vec3.directionFromRotation(0, d.yaw);
            Vec3 right = new Vec3(-flat.z, 0, flat.x);
            Vec3 v = Vec3.ZERO;
            if ((d.bits & 1) != 0) v = v.add(look);
            if ((d.bits & 2) != 0) v = v.subtract(look);
            if ((d.bits & 4) != 0) v = v.subtract(right);
            if ((d.bits & 8) != 0) v = v.add(right);
            if ((d.bits & 16) != 0) v = v.add(0, 1, 0);
            if ((d.bits & 32) != 0) v = v.add(0, -1, 0); // 蹲下：垂直下降（與跳躍上升對稱）
            if (v.lengthSqr() > 1.0e-4) d.ent.move(net.minecraft.world.entity.MoverType.SELF, v.normalize().scale(0.35));
            d.ent.setYRot(d.yaw);
            d.ent.setXRot(d.pitch);
            d.ent.setYHeadRot(d.yaw);
            d.ent.setYBodyRot(d.yaw);
            if (now % 5 == 0) { // 鏡頭視線內（40 度、30 格、沒被擋住）的敵人：標記發光 1 秒
                for (LivingEntity t : Targets.all(d.level)) {
                    if (!Targets.enemy(p, t) || t.distanceToSqr(d.ent) > 900) continue;
                    Vec3 to = t.getEyePosition().subtract(eye);
                    if (to.normalize().dot(look) < Math.cos(Math.toRadians(40))) continue;
                    if (d.level.clip(new net.minecraft.world.level.ClipContext(eye, t.getEyePosition(), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, d.ent)).getType() != net.minecraft.world.phys.HitResult.Type.MISS) continue;
                    if (t instanceof ServerPlayer tp) GlowManager.add(tp, GlowManager.Audience.TEAM, p, false, 1.0, false);
                    else t.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.GLOWING, 22, 0, false, false));
                }
            }
        }
        for (java.util.Iterator<Boom> it = BOOMS.iterator(); it.hasNext(); ) {
            Boom b = it.next();
            if (b.end() > now) continue;
            it.remove();
            ServerPlayer owner = b.owner() == null ? null : server.getPlayerList().getPlayer(b.owner());
            Engines.shockwave(b.level(), b.pos(), 3, 20, 0, owner, true); // 半徑 3 格：衝擊波與傷害
            ZoneFx.burst(b.level(), b.pos().add(0, 0.5, 0), 3.0, ZoneFx.ORANGE, 12); // 炸彈包火球
            if (BattleRoyaleMode.get().isRunning()) com.provinggrounds.core.BlockProtection.mineBlast(b.level(), b.pos(), 3.0); // 只有大逃殺炸地形
        }
    }

    // ── 呼叫空炸雞 ───────────────────────────────────────────────────────────

    /** 一次空襲：每 3 tick 在標點上方 10 格放下一隻，共 5 隻（計畫書 AP-02）。 */
    private static final class Strike {
        final ServerLevel level;
        final UUID owner;
        final Vec3 ground;
        final long start;
        int spawned;
        Strike(ServerLevel level, UUID owner, Vec3 ground, long start) { this.level = level; this.owner = owner; this.ground = ground; this.start = start; }
    }
    private static final java.util.List<Strike> STRIKES = new java.util.ArrayList<>();
    private static final int STRIKE_COUNT = 5;
    private static final double STRIKE_HEIGHT = 10.0;
    /** 緊湊散佈陣列：中心一隻、四方各一隻。 */
    private static final double[][] STRIKE_OFFSETS = { { 0, 0 }, { 1.2, 0 }, { -1.2, 0 }, { 0, 1.2 }, { 0, -1.2 } };
    /** 爆炸雞（原版雞 30 HP）→ 放置者。 */
    private static final java.util.Set<com.provinggrounds.special.entity.BoomMelonEntity> MELON_LANDED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final Map<com.provinggrounds.special.entity.BoomMelonEntity, UUID> CHICKENS = new java.util.IdentityHashMap<>();

    private static void tickChickens(MinecraftServer server, long now) {
        for (java.util.Iterator<Strike> it = STRIKES.iterator(); it.hasNext(); ) {
            Strike s = it.next();
            if (now - s.start < 20 || (now - s.start) % 3 != 0) continue;
            if (s.spawned >= STRIKE_COUNT) { it.remove(); continue; }
            double[] off = STRIKE_OFFSETS[s.spawned];
            s.spawned++;
            var chicken = com.provinggrounds.special.entity.BoomMelonEntity.create(s.level); // 自訂實體，不走原版生成管線
            var r = s.level.getRandom();
            chicken.moveTo(s.ground.x + off[0], s.ground.y + STRIKE_HEIGHT, s.ground.z + off[1], r.nextFloat() * 360, 0);
            chicken.setCustomName(net.minecraft.network.chat.Component.literal("阿拉花瓜").withStyle(ChatFormatting.RED));
            chicken.setCustomNameVisible(true);
            chicken.setPersistenceRequired();
            var hp = chicken.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(30);
            chicken.setHealth(30);
            var sp = chicken.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            if (sp != null) sp.setBaseValue(0.1); // 與一般玩家走路速度相同
            s.level.addFreshEntity(chicken);
            CHICKENS.put(chicken, s.owner);
        }
        for (java.util.Iterator<Map.Entry<com.provinggrounds.special.entity.BoomMelonEntity, UUID>> it = CHICKENS.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            var c = en.getKey();
            if (c.isRemoved() || !c.isAlive() || !(c.level() instanceof ServerLevel level)) { it.remove(); MELON_LANDED.remove(c); continue; } // 被打死：直接消失，不爆炸
            if (c.onGround() || c.isInWater()) { MELON_LANDED.add(c); c.closeChute(); } // 第一次碰地之後，降落傘永久關閉
            if (!MELON_LANDED.contains(c) && !c.onGround() && !c.isInWater()) { // 降落傘階段：只有第一次降落才緩降
                Vec3 v = c.getDeltaMovement();
                c.setDeltaMovement(v.x * 0.9, Math.max(v.y, -0.15), v.z * 0.9); // 降落速度 +50%（原 -0.1）
                c.fallDistance = 0;
                                continue;
            }
            if ((now + c.getId()) % 5 != 0) continue;
            ServerPlayer owner = server.getPlayerList().getPlayer(en.getValue());
            LivingEntity target = null;
            double best = Double.MAX_VALUE;
            for (LivingEntity t : Targets.all(level)) {
                if (owner != null ? !Targets.enemy(owner, t) : t.getUUID().equals(en.getValue())) continue;
                double d = t.distanceToSqr(c);
                if (d < best) { best = d; target = t; }
            }
            if (target == null) continue;
            c.getNavigation().moveTo(target, 1.0); // 速度倍率 1.0 ＝ 玩家正常移動速度
            if (best <= 1.8 * 1.8) { // 貼身自爆：範圍擊飛與傷害；只有大逃殺才炸地形
                Vec3 at = c.position();
                Engines.shockwave(level, at, 4, 30, 20, owner, true);
                if (BattleRoyaleMode.get().isRunning()) com.provinggrounds.core.BlockProtection.mineBlast(level, at.add(0, 0.3, 0), 2.5);
                c.discard();
                it.remove();
            }
        }
    }

    // ── 閃光絆線 ─────────────────────────────────────────────────────────────

    private record NodeKey(UUID owner, SpecialType type) {}
    /** 每個人每種絆線各自等第二個節點（不同種類不會互相連線）。 */
    private static final Map<NodeKey, UUID> PENDING_NODE = new HashMap<>();
    /** 絆線兩個節點的最大距離（格）。 */
    private static final double TRIPWIRE_RANGE = 10.0;
    private record Flash(ServerLevel level, Vec3 pos, long end) {}
    private static final java.util.List<Flash> FLASHES = new java.util.ArrayList<>();

    /** 節點黏上方塊：第一個等第二個；第二個在 10 格內且中間沒方塊擋住就連成絆線。 */
    public static void nodeLanded(ServerLevel level, SpecialType type, Vec3 at, net.minecraft.core.Direction face, @Nullable ServerPlayer owner) {
        if (owner == null) return;
        Vec3 pos = at.add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.12)).subtract(0, face == net.minecraft.core.Direction.UP ? 0.12 : 0, 0);
        var node = com.provinggrounds.special.entity.MineEntity.create(level, type, owner, pos);
        level.addFreshEntity(node);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.TRIPWIRE_ATTACH, SoundSource.PLAYERS, 1f, 1.4f);
        NodeKey key = new NodeKey(owner.getUUID(), type);
        UUID prevId = PENDING_NODE.get(key);
        if (prevId != null && level.getEntity(prevId) instanceof com.provinggrounds.special.entity.MineEntity prev && !prev.isRemoved()) {
            Vec3 a = prev.position().add(0, 0.1, 0), b = node.position().add(0, 0.1, 0);
            boolean clear = level.clip(new net.minecraft.world.level.ClipContext(a, b, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, owner)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
            if (a.distanceTo(b) <= TRIPWIRE_RANGE && clear) {
                prev.setPartner(node.getUUID());
                node.setPartner(prev.getUUID());
                PENDING_NODE.remove(key);
                msg(owner, "絆線已連上", ChatFormatting.GREEN);
                return;
            }
            // 計畫書 H 二-17(1)：第二個節點失敗 → 清掉兩個節點、返還這條絆線用掉的 2 次
            //（第一條失敗＝回到全滿 4 次；第二條失敗＝回到一半 2 次）
            prev.discard();
            node.discard();
            PENDING_NODE.remove(key);
            refundTripwire(owner, type);
            msg(owner, "放置失敗（兩個節點要在 10 格內、中間不能有方塊），已清除節點並返還 2 次", ChatFormatting.YELLOW);
            return;
        }
        PENDING_NODE.put(key, node.getUUID());
    }

    /** 把一條失敗絆線的 2 次還回去：優先加回手上同一個道具，放不進去才另給一個剩 2 次的。 */
    private static void refundTripwire(ServerPlayer owner, SpecialType type) {
        if (DomGear.refundUses(owner, type, 2)) return; // 佔點的整場道具
        ItemStack held = SpecialSlot.get(owner);
        if (SpecialItem.typeOf(held) == type && !DomGear.isGearStack(held) && SpecialItem.usesLeft(held) + 2 <= type.maxUses()) {
            SpecialSlot.set(owner, withUses(held.copy(), SpecialItem.usesLeft(held) + 2));
            return;
        }
        ItemStack back = withUses(new ItemStack(SpecialRegistry.item(type)), 2);
        if (!SpecialSlot.tryInsert(owner, back)) com.provinggrounds.modes.br.HotbarRules.dropAtFeet(owner, back);
    }

    /** 設定剩餘次數（全滿時拿掉標籤，跟全新的一樣）。 */
    static ItemStack withUses(ItemStack stack, int uses) {
        SpecialType t = SpecialItem.typeOf(stack);
        if (t != null && uses < t.maxUses()) stack.getOrCreateTag().putInt(SpecialItem.USES_TAG, uses);
        else if (stack.getTag() != null) stack.getTag().remove(SpecialItem.USES_TAG);
        return stack;
    }

    /** 用 Forge 註冊表＋反射在指定位置生成 lrtactical 閃光彈實體（0.5 秒短引信、低拋）。失敗（版本不符）回傳 false，改用舊的模擬。 */
    private static boolean spawnLrFlash(ServerLevel level, Vec3 pos, @Nullable LivingEntity thrower, Vec3 motion) {
        return spawnLrGrenade(level, "stun_grenade", "flash_grenade", FLASH_TRAP_DELAY, pos, thrower, motion);
    }

    /** 在原地生成 lrtactical 的原版手雷實體（用 Forge 註冊表與反射；找不到就回傳 false 讓呼叫端用備用做法）。 */
    public static boolean spawnLrGrenade(ServerLevel level, String entityPath, String itemPath, int life, Vec3 pos, @Nullable LivingEntity thrower, Vec3 motion) {
        try {
            // lrtactical 沒有「lrtactical:smoke_grenade」這個物品：所有投擲物都是 lrtactical:throwable ＋ NBT ThrowableId
            // （舊版查 ITEMS.getValue("lrtactical:smoke_grenade") 會得到空氣 → 一律回傳 false → 退回自製圓柱煙霧，這就是煙霧不是 lrtactical 的根因）
            var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("lrtactical", "throwable"));
            if (item == null || item == net.minecraft.world.item.Items.AIR) return false;
            ItemStack stack = new ItemStack(item);
            stack.getOrCreateTag().putString("ThrowableId", "lrtactical:" + itemPath);
            net.minecraft.world.entity.Entity e = null;
            if (thrower != null) e = createViaIndex(stack, thrower); // 優先走 lrtactical 自己的 ThrowableIndex.createEntity（帶入引信、壽命、重力等資料）
            if (e == null) {
                var type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("lrtactical", entityPath));
                if (type == null) return false;
                e = type.create(level);
                if (e == null) return false;
                callIfPresent(e, "setItem", stack);
            }
            if (e instanceof net.minecraft.world.entity.projectile.Projectile pr && thrower != null) pr.setOwner(thrower);
            if (life > 0) callIfPresent(e, "setLife", life); // 0 = 沿用物品資料的壽命（煙霧彈要等引信 10 tick 才冒煙，不能縮短）
            callIfPresent(e, "setGravity", 0.07f);
            callIfPresent(e, "setShouldBounce", true);
            callIfPresent(e, "setBounceFactor", 0.7f);
            e.setPos(pos.x, pos.y, pos.z);
            e.setDeltaMovement(motion);
            level.addFreshEntity(e);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** 反射呼叫 IThrowable.of(stack).getThrowableIndex(stack).get().createEntity(stack, thrower)；任何一步失敗回傳 null。 */
    @Nullable
    private static net.minecraft.world.entity.Entity createViaIndex(ItemStack stack, LivingEntity thrower) {
        try {
            Object it = Class.forName("me.xjqsh.lrtactical.api.item.IThrowable").getMethod("of", ItemStack.class).invoke(null, stack);
            if (it == null) return null;
            Object opt = it.getClass().getMethod("getThrowableIndex", ItemStack.class).invoke(it, stack);
            if (!(opt instanceof java.util.Optional<?> o) || o.isEmpty()) return null;
            Object idx = o.get();
            Object ent = idx.getClass().getMethod("createEntity", ItemStack.class, LivingEntity.class).invoke(idx, stack, thrower);
            return ent instanceof net.minecraft.world.entity.Entity en ? en : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** 以名稱找單一參數的方法並呼叫（參數型別 int／float／boolean 會自動對應）；找不到就略過。 */
    private static void callIfPresent(Object target, String name, Object arg) {
        for (java.lang.reflect.Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != 1) continue;
            Class<?> t = m.getParameterTypes()[0];
            try {
                Object a = arg;
                if (arg instanceof Number n) {
                    if (t == int.class) a = n.intValue();
                    else if (t == float.class) a = n.floatValue();
                    else if (t == double.class) a = n.doubleValue();
                }
                m.invoke(target, a);
                return;
            } catch (ReflectiveOperationException | IllegalArgumentException ignored) {}
        }
    }

    /** 敵人碰到絆線：依絆線種類觸發。震盪／定身＝在他腳下往下丟出震盪聲波彈／定身球。 */
    public static void tripTrap(ServerLevel level, SpecialType type, LivingEntity victim, @Nullable ServerPlayer thrower) {
        if (type == SpecialType.FLASH_TRIPWIRE) {
            flashTrap(level, victim, thrower);
            return;
        }
        SpecialType ball = type == SpecialType.QUAKE_TRIPWIRE ? SpecialType.SONIC_BOMB : SpecialType.ROOT_ORB;
        Vec3 pos = victim.position().add(0, 0.5, 0);
        com.provinggrounds.special.entity.SpecialProjectile.dropDown(level, ball, pos, thrower);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 1f, 1.8f);
    }

    /** 絆線閃光彈引信（tick）＝0.5 秒。 */
    private static final int FLASH_TRAP_DELAY = 10;
    /** 絆線閃光彈在觸發者面前幾格投出。 */
    private static final double FLASH_TRAP_DISTANCE = 2.5;

    /** 敵人碰到絆線：在他面朝的方向 2.5 格處低拋出一顆 0.5 秒後引爆的閃光彈。 */
    public static void flashTrap(ServerLevel level, LivingEntity victim, @Nullable LivingEntity thrower) {
        Vec3 from = victim.position().add(0, 0.3, 0);
        Vec3 pos = from.add(Vec3.directionFromRotation(0, victim.getYRot()).scale(FLASH_TRAP_DISTANCE));
        var wall = level.clip(new net.minecraft.world.level.ClipContext(from, pos, net.minecraft.world.level.ClipContext.Block.COLLIDER,
            net.minecraft.world.level.ClipContext.Fluid.NONE, victim));
        if (wall.getType() != net.minecraft.world.phys.HitResult.Type.MISS) { // 面前有牆：停在牆前，不投到牆後面
            pos = wall.getLocation().subtract(pos.subtract(from).normalize().scale(0.2));
        }
        if (spawnLrFlash(level, pos, thrower, Vec3.directionFromRotation(0, victim.getYRot()).scale(0.25).add(0, 0.1, 0))) { // 計畫書 H 二-17(3)：原版 lrtactical 閃光彈
            level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 1f, 1.8f);
            return;
        }
        FLASHES.add(new Flash(level, pos, level.getServer().getTickCount() + FLASH_TRAP_DELAY));
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 1f, 1.8f);
    }

    private static void tickFlashes(long now) {
        for (java.util.Iterator<Flash> it = FLASHES.iterator(); it.hasNext(); ) {
            Flash f = it.next();
            if (f.end() > now) {
                continue;
            }
            it.remove();
            ServerLevel level = f.level();
            Vec3 c = f.pos();
            ZoneFx.burst(level, c, 3.0, ZoneFx.WHITE, 6); // 閃光（白色爆閃）
            for (LivingEntity t : Targets.around(level, c, 14)) { // 正面 80 刻、側面 45 刻、背對不受影響（跟 AI 的閃光規則一致）
                Vec3 eye = t.getEyePosition();
                if (level.clip(new net.minecraft.world.level.ClipContext(c, eye, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, t)).getType() != net.minecraft.world.phys.HitResult.Type.MISS) continue;
                Vec3 to = c.subtract(eye).normalize();
                double angle = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, to.dot(t.getLookAngle())))));
                int ticks = angle <= 75 ? 80 : angle <= 135 ? 45 : 0;
                if (ticks > 0) t.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.BLINDNESS, ticks, 0, false, false, true));
            }
            level.playSound(null, c.x, c.y, c.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 2f, 0.6f);
        }
    }

    // ── 死屍偽裝、X 光 ───────────────────────────────────────────────────────

    private record Fake(ServerLevel level, BlockPos pos, UUID owner) {}
    private static final java.util.List<Fake> FAKE_TOMBS = new java.util.ArrayList<>();
    private static final Map<UUID, Long> CORPSE = new HashMap<>();
    private static final Map<UUID, Long> XRAYS = new HashMap<>();
    private static boolean shootHooked;

    /** 死屍偽裝（計畫書 H 二-11）：用大逃殺標準的擊殺資訊封包（KillFeedPacket）播一則假陣亡，假擊殺者隨機取一位場上敵人。 */
    private static void fakeKillFeed(ServerPlayer victim) {
        java.util.List<ServerPlayer> foes = new java.util.ArrayList<>();
        for (ServerPlayer o : victim.server.getPlayerList().getPlayers()) {
            if (o == victim || !o.isAlive() || o.isSpectator()) continue;
            if (com.provinggrounds.core.TeamManager.get().isSameTeam(o, victim)) continue;
            foes.add(o);
        }
        ServerPlayer killer = foes.isEmpty() ? null : foes.get(victim.getRandom().nextInt(foes.size()));
        BattleRoyaleMode br = BattleRoyaleMode.get();
        int flags = killer == null ? 0 : com.provinggrounds.network.KillNoticePacket.flags(victim.getRandom().nextInt(4) == 0);
        PGNetwork.sendToAll(new com.provinggrounds.network.KillFeedPacket(
            killer != null ? killer.getGameProfile().getName() : "", killer != null ? br.colorOf(killer.getUUID()) : 0xFFFFFF,
            victim.getGameProfile().getName(), br.colorOf(victim.getUUID()), false, flags));
    }

    /** 敵人打開假墓碑：發光 3 秒、震盪 3 秒，假墓碑消失。 */
    public static void fakeCorpseOpened(ServerPlayer opener, BlockPos pos, @Nullable UUID owner) {
        ServerLevel level = opener.serverLevel();
        ServerPlayer o = owner == null ? null : level.getServer().getPlayerList().getPlayer(owner);
        if (o != null && Engines.ally(o, opener)) return;
        GlowManager.add(opener, GlowManager.Audience.ALL, null, false, 3.0);
        Engines.concuss(opener, 60);
        level.removeBlock(pos, false);
        FAKE_TOMBS.removeIf(f -> f.pos().equals(pos));
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1f, 1.5f);
    }

    /** 開槍、使用物品、打到人：隱身解除。 */
    private static void breakCorpseCloak(LivingEntity e) {
        if (CORPSE.remove(e.getUUID()) != null) {
            e.removeEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY);
            removeFakeTombs(e.getUUID());
        }
    }

    /** 偽裝結束（時間到、開槍、使用物品）：這個人留下的假墓碑一併消失。 */
    private static void removeFakeTombs(UUID owner) {
        FAKE_TOMBS.removeIf(f -> {
            if (!f.owner().equals(owner)) return false;
            if (f.level().getBlockEntity(f.pos()) instanceof com.provinggrounds.block.TombstoneBlockEntity t && t.isFake()) f.level().removeBlock(f.pos(), false);
            return true;
        });
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onUseItem(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Start event) {
        if (!event.getEntity().level().isClientSide) breakCorpseCloak(event.getEntity());
    }

    private static void tickCorpseAndXray(MinecraftServer server, long now) {
        if (!shootHooked) { // 開槍的通知（只註冊一次）
            shootHooked = true;
            GunCompat.onShoot(shooter -> { if (!shooter.level().isClientSide) breakCorpseCloak(shooter); });
        }
        CORPSE.entrySet().removeIf(e -> {
            if (e.getValue() > now) return false;
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) p.removeEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY);
            removeFakeTombs(e.getKey());
            return true;
        });
        if (XRAYS.isEmpty() || now % 4 != 0) return;
        XRAYS.values().removeIf(end -> end <= now);
        for (Map.Entry<UUID, Long> en : XRAYS.entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null || !p.isAlive()) continue;
            for (LivingEntity t : Targets.around(p.serverLevel(), p.position(), 20)) {
                if (t == p || t.getDeltaMovement().horizontalDistanceSqr() < 0.0004 && Math.abs(t.getY() - t.yOld) < 0.05) continue; // 不動的不顯示
                if (t instanceof AiPlayer) {
                    // AI 不會被「看」，但要讓它知道自己被透視也沒意義；照一般玩家處理
                }
                if (t instanceof ServerPlayer tp) GlowManager.add(tp, GlowManager.Audience.ONE, p, false, 0.4, false);
                else t.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.GLOWING, 8, 0, false, false));
                if (p instanceof AiPlayer ai && t instanceof ServerPlayer tp2 && !Engines.ally(p, tp2)) ai.xrayClue(tp2.getUUID(), tp2.position()); // AI：隔牆知道移動中的敵人在哪
            }
        }
    }

    // ── 反彈護盾 ─────────────────────────────────────────────────────────────

    private static boolean reflecting;

    /** 正面（±60 度）打來的傷害全部取消，原封不動丟回攻擊者身上。 */
    @net.minecraftforge.eventbus.api.SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        LivingEntity victim = event.getEntity();
        if (reflecting || event.getAmount() <= 0 || victim.level().isClientSide || !victim.hasEffect(SpecialRegistry.REFLECT_SHIELD.get())) return;
        var src = event.getSource();
        net.minecraft.world.entity.Entity origin = src.getDirectEntity() != null ? src.getDirectEntity() : src.getEntity();
        Vec3 from = origin != null ? origin.position() : src.getSourcePosition();
        if (from == null) return;
        Vec3 to = new Vec3(from.x - victim.getX(), 0, from.z - victim.getZ());
        if (to.lengthSqr() > 1.0e-4 && Vec3.directionFromRotation(0, victim.getYHeadRot()).dot(to.normalize()) < Math.cos(Math.toRadians(60))) return;
        event.setCanceled(true);
        net.minecraft.world.entity.Entity shooter = src.getEntity();
        if (shooter instanceof LivingEntity target && target != victim) {
            reflecting = true;
            try {
                target.hurt(victim instanceof Player pl ? victim.level().damageSources().playerAttack(pl) : src, event.getAmount());
            } finally {
                reflecting = false;
            }
        }
        if (victim.level() instanceof ServerLevel vl) ZoneFx.burst(vl, victim.position().add(0, 1.2, 0), 0.9, ZoneFx.BLUE, 6);
        victim.level().playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1f, 1.6f);
    }

    private static void tickShields(MinecraftServer server, long now) {
        if (now % 3 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.hasEffect(SpecialRegistry.REFLECT_SHIELD.get())) continue;
            Vec3 f = Vec3.directionFromRotation(0, p.getYHeadRot());
            Vec3 side = new Vec3(-f.z, 0, f.x);
        }
    }

    private static void tickZones(MinecraftServer server, long now) {
        tickFlashes(now);
        tickChickens(server, now);
        tickSwaps(server, now);
        tickDrones(server, now);
        tickCorpseAndXray(server, now);
        tickWalls(server, now);
        tickTunnels(now, false);
        tickShields(server, now);
        if (ZONES.isEmpty()) return;
        for (Zone z : ZONES) { // 升空風場結束：送停止音效封包，風聲立刻消失
            if (z.kind() == SpecialType.UPDRAFT && z.end() <= now) {
                var stop = new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(SoundEvents.ELYTRA_FLYING.getLocation(), SoundSource.PLAYERS);
                for (ServerPlayer sp : z.level().players()) if (sp.distanceToSqr(z.c().x, z.c().y, z.c().z) < 64 * 64) sp.connection.send(stop);
            }
        }
        ZONES.removeIf(z -> z.end() <= now);
        for (Zone z : new java.util.ArrayList<>(ZONES)) {
            ServerLevel level = z.level();
            Vec3 c = z.c();
            switch (z.kind()) {
                case UPDRAFT -> {
                    for (LivingEntity t : Targets.all(level)) {
                        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
                        if (dx * dx + dz * dz > 1.8 * 1.8 || t.getY() < c.y - 0.5 || t.getY() > c.y + 17) continue;
                        t.fallDistance = 0;
                        if (t instanceof ServerPlayer rp && !(rp instanceof AiPlayer)) continue; // 真人的升力由客戶端算（ClientZones.updraftLift），伺服器硬推會把水平速度洗掉
                        Vec3 v = t.getDeltaMovement();
                        com.provinggrounds.events.BulletHitEvents.allow(t);
                        t.setDeltaMovement(v.x, Math.min(0.45, v.y + 0.075), v.z); // 每 tick 往上 0.075（約 1.5 格／秒²）；水平完全自由、離柱就掉下去
                        t.hurtMarked = true;
                        t.fallDistance = 0;
                    }
                }
                case SPRING_PAD -> {
                    for (LivingEntity t : Targets.all(level)) {
                        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
                        if (dx * dx + dz * dz > 0.9 * 0.9 || t.getY() < c.y - 0.3 || t.getY() > c.y + 1.0) continue;
                        Long cool = PAD_COOL.get(t.getUUID());
                        if (cool != null && now < cool) continue;
                        PAD_COOL.put(t.getUUID(), now + 12);
                        com.provinggrounds.events.BulletHitEvents.allow(t);
                        Vec3 v = t.getDeltaMovement();
                        t.setDeltaMovement(v.x, 2.05, v.z); // 比以前多彈 7 格（約 16 格高）
                        t.hurtMarked = true;
                        t.fallDistance = 0;
                        if (t instanceof ServerPlayer sp) SpecialWorld.noFallFor(sp, 200);

                        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 1.2f, 0.8f);
                    }
                }
                case FREEZE_BOMB -> {
                    if (now % 5 != 0) continue;
                    for (LivingEntity t : Targets.all(level)) {
                        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
                        if (dx * dx + dz * dz > 5 * 5 || Math.abs(t.getY() - c.y) > 2.5 || !t.onGround()) continue;
                        // 計畫書 H 二-5：冰上套用跟溜冰鞋完全相同的滑行物理（短效果每 5 tick 續上，離開範圍約 0.35 秒內恢復）；腳下碎冰與踩冰聲
                        t.addEffect(new MobEffectInstance(SpecialRegistry.ICE_SKATES.get(), 7, 0, false, false, false));
                        if (t.getDeltaMovement().horizontalDistanceSqr() > 0.0004) {
                            level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.GLASS_STEP, SoundSource.PLAYERS, 0.6f, 1.6f);
                        }
                    }
                }
                case FAKE_SOUND -> {
                    if (now % 12 != 0 || level.getRandom().nextInt(2) != 0) continue;
                    var r = level.getRandom();
                    double a = r.nextDouble() * Math.PI * 2, d = 3 + r.nextDouble() * 12;
                    Vec3 at = c.add(Math.cos(a) * d, 0, Math.sin(a) * d);
                    var s = switch (r.nextInt(4)) {
                        case 0 -> SoundEvents.STONE_STEP;
                        case 1 -> SoundEvents.PLAYER_SMALL_FALL;
                        case 2 -> SoundEvents.CROSSBOW_LOADING_MIDDLE;
                        default -> SoundEvents.GENERIC_EAT;
                    };
                    level.playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, 1.1f, 0.9f + r.nextFloat() * 0.3f);
                    ServerPlayer owner = z.owner() == null ? null : server.getPlayerList().getPlayer(z.owner());
                    if (owner != null) com.provinggrounds.modes.br.ai.AISoundEventBus.noise(owner, at); // 讓 AI 以為那裡有人
                }
                default -> {}
            }
        }
    }

    /** 微型黑洞每 tick（SpecialProjectile 呼叫）：2 秒後開始吸半徑 7 格內的人與掉落物，10 秒後消失。 */
    public static void tickBlackHole(ServerLevel level, net.minecraft.world.entity.Entity core) {
        if (core.tickCount >= 200) { // 計畫書 H 二-8：坍縮銷毀瞬間，送停止音效封包給附近玩家，環境音立刻停掉
            var stop = new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(
                net.minecraft.sounds.SoundEvents.PORTAL_AMBIENT.getLocation(), SoundSource.PLAYERS);
            for (ServerPlayer sp : level.players()) if (sp.distanceToSqr(core) < 64 * 64) sp.connection.send(stop);
            core.discard();
            return;
        }
        Vec3 c = core.position();
        if (core.tickCount % 5 == 0) ZoneFx.zone(level, c, ZoneFx.SPHERE, 0.7, 0, ZoneFx.DARK, 7); // 黑色核心（客戶端畫）
        if (core.tickCount < 40) return;
        if (core.tickCount % 5 == 0) ZoneFx.zone(level, c, ZoneFx.SPHERE, 8.5, 0, ZoneFx.PURPLE, 7); // 牽引範圍
        java.util.List<net.minecraft.world.entity.Entity> pulled = new java.util.ArrayList<>(Targets.around(level, c, 8.5));
        pulled.addAll(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, core.getBoundingBox().inflate(8.5)));
        for (net.minecraft.world.entity.Entity e : pulled) {
            Vec3 to = c.subtract(e.position().add(0, e.getBbHeight() * 0.5, 0));
            double dist = to.length();
            if (dist < 0.5) continue;
            double pull = 2.0 * (0.05 + 0.1 * (1 - Math.min(1, dist / 8.5))); // 吸力 2 倍
            Vec3 v = e.getDeltaMovement().add(to.normalize().scale(pull));
            if (v.length() > 1.5) v = v.normalize().scale(1.5);
            com.provinggrounds.events.BulletHitEvents.allow(e);
            e.setDeltaMovement(v);
            e.hurtMarked = true;
            e.fallDistance = 0;
        }
        if (core.tickCount % 20 == 0) level.playSound(null, c.x, c.y, c.z, SoundEvents.PORTAL_AMBIENT, SoundSource.PLAYERS, 1.2f, 0.5f);
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 震盪聲波彈落地：半徑 8 格內所有人螢幕震盪 3 秒、耳鳴 10 秒（用閃光彈的耳鳴效果；AI 因此聽不到腳步與槍聲）。 */
    public static void sonicBurst(ServerLevel level, Vec3 at) {
        MobEffect deaf = ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation("lrtactical", "deafened"));
        for (LivingEntity t : Targets.around(level, at, 8)) {
            if (deaf != null) t.addEffect(new MobEffectInstance(deaf, 200, 0, false, false, true)); // 耳鳴 10 秒
            else Engines.concuss(t, 200); // 沒有槍械模組：退而求其次用震盪
            if (t instanceof ServerPlayer sp && !(sp instanceof AiPlayer)) PGNetwork.sendTo(sp, new com.provinggrounds.network.SpecialFxPacket(com.provinggrounds.network.SpecialFxPacket.SHAKE, 60, 0, 0, 0, 0)); // 螢幕震盪 3 秒
        }
        ZoneFx.zone(level, at, ZoneFx.DISC, 8.0, 0, ZoneFx.GRAY, 15);
        ZoneFx.ring(level, at, 8.0, ZoneFx.WHITE, 14);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.5f, 1.3f);
    }

    // ── 每 tick ──────────────────────────────────────────────────────────────

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % 2 == 0) { // 盲狙：把玩家身上殘留的開鏡狀態關掉（AI 在 PgGunOps.aim 擋）
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!(p instanceof AiPlayer) && p.hasEffect(SpecialRegistry.NO_ADS.get())) PgGunOps.aim(p, false);
            }
        }
        tickZones(server, now);
        if (now % 5 != 0) return;
        Map<UUID, Integer> flags = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            int f = p.hasEffect(SpecialRegistry.BIG_HEAD.get()) ? FLAG_BIG_HEAD : 0;
            if (f != 0) flags.put(p.getUUID(), f);
        }
        int hash = flags.hashCode();
        if (hash != lastFlagsHash || now % 100 == 0) {
            lastFlagsHash = hash;
            PGNetwork.sendToAll(new PlayerFlagsPacket(flags));
        }
    }

    static void cleanup(MinecraftServer server) {
        tickTunnels(0, true); // 通道一定要在清理時復原
        for (Swap s : new java.util.ArrayList<>(SWAPS)) {
            ServerPlayer a = server.getPlayerList().getPlayer(s.a());
            endSwapFor(a);
            if (a != null) endSwapFor(Targets.find(a.serverLevel(), s.b()));
        }
        SWAPS.clear();
        for (var en : new HashMap<>(DRONES).entrySet()) endDrone(en.getKey(), en.getValue(), server);
        BOOMS.clear();
        for (var c : CHICKENS.keySet()) c.discard();
        CHICKENS.clear();
        MELON_LANDED.clear();
        STRIKES.clear();
        PENDING_NODE.clear();
        FLASHES.clear();
        for (Fake f : FAKE_TOMBS) {
            if (f.level().getBlockEntity(f.pos()) instanceof com.provinggrounds.block.TombstoneBlockEntity t && t.isFake()) f.level().removeBlock(f.pos(), false);
        }
        FAKE_TOMBS.clear();
        CORPSE.clear();
        XRAYS.clear();
        WALLS.clear();
        SLOWED.clear();
        ZONES.clear();
        PAD_COOL.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) for (MobEffect e : effects()) p.removeEffect(e);
        lastFlagsHash = 0;
        PGNetwork.sendToAll(new PlayerFlagsPacket(Map.of()));
    }
}
