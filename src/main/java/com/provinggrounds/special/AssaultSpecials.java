package com.provinggrounds.special;

import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.events.BulletHitEvents;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.special.entity.BoomMelonEntity;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AssaultSpecials.java
 * 目的: 批 14：攻擊、控場類特殊道具的伺服器端邏輯（取自 0cbf2ed 的 Plan15Specials／PlanGSpecials）：
 *   炸彈包、龍息彈、臭臭彈、緩速球、冰凍彈、暴雪、硫酸雨、火牆、阿拉花瓜、微型黑洞、震盪聲波彈、快乾水泥；靜電線圈在 MineEntity，絆線在 Tripwires。
 *   球類由 SpecialProjectile 落地後呼叫 landed。區域外觀由客戶端畫（ZoneFx）；回合清理時全部清掉。
 */
public final class AssaultSpecials {

    private static final int SNOW_TICKS = 300, DRAGON_TICKS = 160, ACID_TICKS = 240, AREA_TICKS = 200, FREEZE_TICKS = 160, CEMENT_TICKS = 240;
    private static final double AREA_RADIUS = 5, SNOW_RADIUS = 50, ACID_RADIUS = 35, DRAGON_RADIUS = 3.5;
    private static final float DRAGON_DAMAGE = 6f, ACID_DAMAGE = 2f;
    static final double BOMB_RADIUS = 4, SONIC_RADIUS = 8, HOLE_RADIUS = 8.5;

    private AssaultSpecials() {}

    private static void sound(ServerLevel level, Vec3 at, SoundEvent s, float volume, float pitch) {
        level.playSound(null, at.x, at.y, at.z, s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 入口（SpecialUse 呼叫；投擲類直接丟，落地走 landed）。回傳 false = 沒有用掉。 */
    static boolean use(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.serverLevel();
        long now = p.server.getTickCount();
        switch (type) {
            case SNOW_STORM -> {
                addZone(level, type, p.position(), SNOW_TICKS, p);
                sound(level, p.position(), SoundEvents.POWDER_SNOW_BREAK, 2f, 0.5f);
            }
            case ACID_RAIN -> {
                addZone(level, type, p.position(), ACID_TICKS, p);
                sound(level, p.position(), SoundEvents.LIGHTNING_BOLT_THUNDER, 1.5f, 1.4f);
            }
            case FIRE_WALL -> {
                Vec3 dir = Vec3.directionFromRotation(0, p.getYRot());
                WALLS.add(new Wall(level, p.getUUID(), p.position().add(dir), dir, now));
                sound(level, p.position(), SoundEvents.BLAZE_SHOOT, 1.4f, 0.6f);
            }
            case CHICKEN_STRIKE -> {
                Vec3 ground = strikeGround(level, p, p.getEyePosition(), p.getLookAngle());
                STRIKES.add(new Strike(level, p.getUUID(), ground, now));
                ZoneFx.zone(level, ground, ZoneFx.CYLINDER, 0.4, 31, ZoneFx.ORANGE, 60);
                sound(level, p.position(), SoundEvents.FIREWORK_ROCKET_LAUNCH, 1.5f, 0.7f);
            }
            case BOMB_PACK -> bomb(p);
            default -> { return false; }
        }
        return true;
    }

    /** 投擲物觸發（SpecialProjectile 呼叫）。flight = 從丟出點到落點的方向。 */
    public static void landed(ServerLevel level, SpecialType k, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        switch (k) {
            case STINK_BOMB -> {
                addZone(level, k, at, AREA_TICKS, owner);
                sound(level, at, SoundEvents.SLIME_SQUISH, 1.5f, 0.5f);
            }
            case SLOW_BALL -> {
                addZone(level, k, at, AREA_TICKS, owner);
                sound(level, at, SoundEvents.HONEY_BLOCK_BREAK, 1.5f, 0.8f);
            }
            case DRAGON_BOMB -> dragonBurst(level, at, owner);
            case FREEZE_BOMB -> {
                addZone(level, k, at, FREEZE_TICKS, owner);
                sound(level, at, SoundEvents.GLASS_BREAK, 1.5f, 0.5f);
            }
            case SONIC_BOMB -> sonicBurst(level, at);
            case QUICK_CEMENT -> cement(level, at, owner, flight);
            case STRUCTURAL_FOAM, BLAST_BUNKER, ILLEGAL_SHACK, GROUND_PILLAR, ROADWORKS, HOGWARTS_STAIRS, HEDGE_MAZE -> StructureSpecials.landed(level, k, at, owner, flight);
            case STATIC_COIL -> {
                if (owner == null) return;
                if (Tripwires.nearSpawn(at)) {
                    Tripwires.refund(owner, k, 1);
                    Targets.msg(owner, "重生點附近不能放靜電線圈，已返還", ChatFormatting.YELLOW);
                    return;
                }
                level.addFreshEntity(MineEntity.create(level, k, owner, at));
                sound(level, at, SoundEvents.IRON_TRAPDOOR_CLOSE, 1f, 1.6f);
            }
            default -> {}
        }
    }

    // ── 區域：臭臭彈、緩速球、龍息彈、冰凍彈、暴雪、硫酸雨 ───────────────────────

    private record Zone(ServerLevel level, SpecialType kind, Vec3 c, long end, @Nullable UUID owner) {
        boolean inside(Vec3 pos, double radius) {
            double dx = pos.x - c.x, dz = pos.z - c.z;
            return dx * dx + dz * dz <= radius * radius;
        }
    }
    private static final List<Zone> ZONES = new ArrayList<>();
    /** 龍息彈的原版龍息雲（只是外觀）。 */
    private static final List<AreaEffectCloud> BREATHS = new ArrayList<>();

    private static void addZone(ServerLevel level, SpecialType kind, Vec3 at, int ticks, @Nullable ServerPlayer owner) {
        ZONES.add(new Zone(level, kind, at, level.getServer().getTickCount() + (long) ticks, owner == null ? null : owner.getUUID()));
    }

    private static void dragonBurst(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        addZone(level, SpecialType.DRAGON_BOMB, at, DRAGON_TICKS, owner);
        DeployedStructures.ignite(level, at, DRAGON_RADIUS);
        AreaEffectCloud breath = new AreaEffectCloud(level, at.x, at.y, at.z); // 沒有藥水效果，傷害由上面的區域算
        breath.setRadius((float) DRAGON_RADIUS);
        breath.setDuration(DRAGON_TICKS);
        breath.setWaitTime(0);
        breath.setRadiusPerTick(0f);
        breath.setParticle(ParticleTypes.DRAGON_BREATH);
        level.addFreshEntity(breath);
        BREATHS.add(breath);
        sound(level, at, SoundEvents.DRAGON_FIREBALL_EXPLODE, 1.5f, 1f);
        for (ServerPlayer t : level.players()) { // 附近的 AI 聽到爆開就繞開火場
            if (t instanceof AiPlayer ai && t.distanceToSqr(at) < 16 * 16) ai.avoidTrap(at, DRAGON_TICKS);
        }
    }

    /** AI 用：腳下是不是（或快要踩進）龍息火場。 */
    public static boolean inDragonFire(ServerPlayer p, double margin) {
        for (Zone z : ZONES) {
            if (z.kind == SpecialType.DRAGON_BOMB && z.level == p.serverLevel() && z.inside(p.position(), DRAGON_RADIUS + margin)
                && Math.abs(p.getY() - z.c.y) < 3) return true;
        }
        return false;
    }

    /** AI 用：在不在硫酸雨範圍內（不管有沒有屋頂）。 */
    public static boolean inAcidZone(ServerPlayer p) {
        for (Zone z : ZONES) {
            if (z.kind == SpecialType.ACID_RAIN && z.level == p.serverLevel() && z.inside(p.position(), ACID_RADIUS)) return true;
        }
        return false;
    }

    private static void tickZones(MinecraftServer server, long now) {
        BREATHS.removeIf(Entity::isRemoved);
        if (ZONES.isEmpty()) return;
        ZONES.removeIf(z -> z.end <= now);
        for (Zone z : new ArrayList<>(ZONES)) { // 傷害可能讓對局結束並清掉區域
            long left = z.end - now;
            if (left % 10 == 0) draw(z);
            if (left % 5 != 0) continue;
            ServerPlayer owner = z.owner == null ? null : server.getPlayerList().getPlayer(z.owner);
            for (LivingEntity t : Targets.all(z.level)) affect(z, t, owner, left);
        }
    }

    private static void draw(Zone z) {
        switch (z.kind) {
            case STINK_BOMB -> ZoneFx.zone(z.level, z.c, ZoneFx.DISC, AREA_RADIUS, 0, ZoneFx.OLIVE, 12);
            case SLOW_BALL -> ZoneFx.zone(z.level, z.c, ZoneFx.DISC, AREA_RADIUS, 0, ZoneFx.BLUE, 12);
            case FREEZE_BOMB -> ZoneFx.zone(z.level, z.c, ZoneFx.DISC, AREA_RADIUS, 0, ZoneFx.BLUE_ICE, 12);
            case DRAGON_BOMB -> ZoneFx.zone(z.level, z.c, ZoneFx.DISC, DRAGON_RADIUS, 0, ZoneFx.ORANGE, 12);
            case SNOW_STORM -> ZoneFx.zone(z.level, z.c, ZoneFx.CYLINDER, SNOW_RADIUS, 12, ZoneFx.WHITE, 12); // 範圍外的人也看得到那一團雪
            case ACID_RAIN -> { // ClientZones.onAcidRain 靠這組顏色與半徑畫雨
                ZoneFx.zone(z.level, z.c, ZoneFx.CYLINDER, ACID_RADIUS, 16, ZoneFx.GREEN, 12);
                if ((z.end - z.level.getServer().getTickCount()) % 40 == 0) {
                    z.level.playSound(null, z.c.x, z.c.y, z.c.z, SoundEvents.WEATHER_RAIN, SoundSource.WEATHER, 2f, 0.8f);
                }
            }
            default -> {}
        }
    }

    private static void affect(Zone z, LivingEntity t, @Nullable ServerPlayer owner, long left) {
        switch (z.kind) {
            case STINK_BOMB, SLOW_BALL -> {
                if (t.position().distanceTo(z.c) > AREA_RADIUS) return;
                // 緩速 IV 1 秒（走出去 1 秒內解除）；反胃要夠長畫面才看得出來
                t.addEffect(z.kind == SpecialType.STINK_BOMB ? new MobEffectInstance(MobEffects.CONFUSION, 100, 9, false, false, true)
                    : new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 3, false, false, true));
            }
            case FREEZE_BOMB -> { // 跟溜冰鞋相同的滑行；短效果一直續上，離開後約 0.35 秒解除
                if (!t.onGround() || !z.inside(t.position(), AREA_RADIUS) || Math.abs(t.getY() - z.c.y) > 2.5) return;
                t.addEffect(new MobEffectInstance(SpecialRegistry.ICE_SKATES.get(), 7, 0, false, false, false));
                if (t.getDeltaMovement().horizontalDistanceSqr() > 0.0004) sound(z.level, t.position(), SoundEvents.GLASS_STEP, 0.6f, 1.6f);
            }
            case DRAGON_BOMB -> {
                if (left % 10 != 0 || !z.inside(t.position(), DRAGON_RADIUS) || t.getY() < z.c.y - 1.5 || t.getY() > z.c.y + 2.5) return;
                t.hurt(NewSpecials.sourceFor(z.level, owner, t, SpecialType.DRAGON_BOMB), DRAGON_DAMAGE);
            }
            case SNOW_STORM -> {
                if (z.inside(t.position(), SNOW_RADIUS)) Engines.effect(t, SpecialRegistry.BLIZZARD.get(), 12, 0);
            }
            case ACID_RAIN -> {
                if (left % 10 == 0 && z.inside(t.position(), ACID_RADIUS) && z.level.canSeeSky(t.blockPosition().above())) {
                    t.hurt(NewSpecials.sourceFor(z.level, owner, t, SpecialType.ACID_RAIN), ACID_DAMAGE);
                }
            }
            default -> {}
        }
    }

    // ── 炸彈包：第一次丟出，第二次引爆 ───────────────────────────────────────────

    private static final Map<UUID, SpecialProjectile> BOMBS = new HashMap<>();

    private static void bomb(ServerPlayer p) {
        SpecialProjectile out = bombOf(p);
        if (out != null) {
            detonate(p.serverLevel(), out.position());
            out.discard();
            forgetBomb(p);
            return;
        }
        BOMBS.put(p.getUUID(), SpecialProjectile.throwFrom(p, SpecialType.BOMB_PACK, SpecialPreviewSpec.throwSpeed(SpecialType.BOMB_PACK)));
        PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.BOMB, 1, 0));
        p.displayClientMessage(Component.literal("再按一次特殊道具鍵引爆").withStyle(ChatFormatting.GOLD), true);
    }

    /** 場上自己的炸彈包（沒有回傳 null）。 */
    @Nullable
    public static SpecialProjectile bombOf(ServerPlayer p) {
        SpecialProjectile b = BOMBS.get(p.getUUID());
        return b == null || b.isRemoved() || b.level() != p.level() ? null : b;
    }

    private static void forgetBomb(ServerPlayer p) {
        BOMBS.remove(p.getUUID());
        PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.BOMB, 0, 0));
    }

    /** 純擊退：把範圍內的人往外彈飛，不傷害、不震盪、不破壞方塊。 */
    private static void detonate(ServerLevel level, Vec3 at) {
        for (LivingEntity t : Targets.all(level)) {
            Vec3 center = t.getBoundingBox().getCenter();
            if (center.distanceTo(at) > BOMB_RADIUS && t.position().distanceTo(at) > BOMB_RADIUS) continue;
            if (DeployedStructures.shielded(level, at.add(0, 0.3, 0), t)) continue; // 被碉堡、掩體擋住的不被推
            if (t instanceof ServerPlayer sp) WallClimb.cancelServer(sp); // 掛在牆上的人也要被炸下來
            Vec3 flat = new Vec3(center.x - at.x, 0, center.z - at.z);
            flat = flat.lengthSqr() < 1.0e-4 ? Vec3.ZERO : flat.normalize();
            BulletHitEvents.allow(t);
            t.setDeltaMovement(flat.x * 2.0, 1.0, flat.z * 2.0);
            t.hurtMarked = true;
        }
        ZoneFx.burst(level, at, BOMB_RADIUS, ZoneFx.GRAY, 10);
        sound(level, at, SoundEvents.GENERIC_EXPLODE, 1f, 1.5f);
    }

    private static void tickBombs(MinecraftServer server) {
        if (BOMBS.isEmpty()) return;
        for (UUID id : new ArrayList<>(BOMBS.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) BOMBS.remove(id).discard();
            else if (bombOf(p) == null) { // 逾時、主人死亡：炸彈消失，重丟不扣次數（見 SpecialUse.usesAfter）
                BOMBS.get(id).discard();
                forgetBomb(p);
            }
        }
    }

    // ── 震盪聲波彈、快乾水泥 ─────────────────────────────────────────────────────

    /** 半徑 8 格內所有人螢幕震盪 3 秒、耳鳴 10 秒（用閃光彈的耳鳴效果，AI 也因此聽不到聲音）。 */
    private static void sonicBurst(ServerLevel level, Vec3 at) {
        MobEffect deaf = ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation("lrtactical", "deafened"));
        for (LivingEntity t : Targets.around(level, at, SONIC_RADIUS)) {
            if (deaf != null) t.addEffect(new MobEffectInstance(deaf, 200, 0, false, false, true));
            else Engines.concuss(t, 200); // 沒有 LR Tactical：用震盪代替
            if (t instanceof ServerPlayer sp) PGNetwork.sendTo(sp, SpecialFxPacket.of(SpecialFxPacket.SHAKE, 60, 0));
        }
        ZoneFx.zone(level, at, ZoneFx.DISC, SONIC_RADIUS, 0, ZoneFx.GRAY, 15);
        ZoneFx.ring(level, at, SONIC_RADIUS, ZoneFx.WHITE, 14);
        sound(level, at, SoundEvents.WARDEN_SONIC_BOOM, 1.5f, 1.3f);
    }

    /** 水泥牆的格子（x、z）：以 (cx, cz) 為中心、垂直於飛行方向、總寬 4 格；斜著跨格時補一格，才不會留縫。 */
    static Set<Long> cementCells(double cx, double cz, double dirX, double dirZ) {
        Set<Long> cells = new LinkedHashSet<>();
        int lastX = 0, lastZ = 0;
        for (int i = -15; i <= 15; i++) { // 每 0.125 格取樣一次，不含兩端點，免得多跨一格
            int x = (int) Math.floor(cx - dirZ * i * 0.125), z = (int) Math.floor(cz + dirX * i * 0.125);
            if (i > -15 && x != lastX && z != lastZ) cells.add(BlockPos.asLong(x, 0, lastZ));
            cells.add(BlockPos.asLong(x, 0, z));
            lastX = x;
            lastZ = z;
        }
        return cells;
    }

    /** 寬 4 格、高 2 格的水泥矮牆，寬面對著飛來的方向；只放在空氣上，有人站著的格子跳過（不把人封進牆裡）。 */
    private static void cement(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner, Vec3 flight) {
        long expire = level.getGameTime() + SpecialConfig.ticks(SpecialConfig.get().cementSeconds);
        StructureSpecials.Built b = planCement(level, at, flight, owner == null ? 0f : owner.getYRot());
        // 由牆的中間往兩側長；只有活的生物擋格（不把人封進牆裡），放不下的格子略過（與原本相同）
        DeployedStructures.placeCells(level, null, b.cells, expire, null, DeployedStructures.Spread.center().living());
        sound(level, at, SoundEvents.STONE_PLACE, 1.5f, 0.7f);
    }

    /** 水泥牆會放哪些格子（伺服器放置與客戶端預覽共用）。ownerYaw＝飛行方向太短時用的面向。 */
    static StructureSpecials.Built planCement(net.minecraft.world.level.Level level, Vec3 at, Vec3 flight, float ownerYaw) {
        StructureSpecials.Built out = new StructureSpecials.Built();
        Vec3 f = new Vec3(flight.x, 0, flight.z);
        if (f.lengthSqr() < 0.01) f = Vec3.directionFromRotation(0, ownerYaw);
        f = f.normalize();
        int y = BlockPos.containing(at.x, at.y + 0.2, at.z).getY();
        BlockState cement = Blocks.GRAY_CONCRETE.defaultBlockState();
        for (long key : cementCells(at.x, at.z, f.x, f.z)) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos pos = new BlockPos(BlockPos.getX(key), y + dy, BlockPos.getZ(key));
                if (level.getBlockState(pos).isAir()) out.cells.put(pos, new DeployedStructures.Cell(cement, DeployedStructures.CEMENT_HP));
            }
        }
        return out;
    }

    // ── 火牆 ─────────────────────────────────────────────────────────────────

    /** 15 格 ÷ 每 tick 0.4 格；整道成形後再維持 12 秒。 */
    private static final int WALL_FORM = 38, WALL_HOLD = 240;
    private static final double WALL_STEP = 0.4, WALL_HEIGHT = 4;

    private static final class Wall {
        final ServerLevel level;
        final UUID owner;
        final long start;
        final int id;
        final List<Vec3> points = new ArrayList<>();
        final Map<UUID, Long> burned = new HashMap<>();
        Vec3 head, dir;
        Wall(ServerLevel level, UUID owner, Vec3 head, Vec3 dir, long start) {
            this.level = level; this.owner = owner; this.head = head; this.dir = dir; this.start = start;
            this.id = nextWallId++ & 0x7fffffff;
        }
    }
    private static int nextWallId;
    private static final List<Wall> WALLS = new ArrayList<>();

    /** 這條視線有沒有穿過火牆（AI 的視線判定用）。 */
    static boolean wallBlocks(ServerLevel level, Vec3 from, Vec3 to) {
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
                    if (dx * dx + dz * dz < 0.5 * 0.5 && p.y >= q.y - 0.3 && p.y <= q.y + WALL_HEIGHT) return true;
                }
            }
        }
        return false;
    }

    private static void tickWalls(MinecraftServer server, long now) {
        if (WALLS.isEmpty()) return;
        WALLS.removeIf(w -> now - w.start >= WALL_FORM + WALL_HOLD);
        for (Wall w : WALLS) {
            ServerPlayer owner = server.getPlayerList().getPlayer(w.owner);
            long age = now - w.start;
            if (age < WALL_FORM) extend(w, owner, (int) (WALL_FORM + WALL_HOLD - age));
            if (age % 10 == 0) for (int i = 0; i < w.points.size(); i += 2) DeployedStructures.ignite(w.level, w.points.get(i).add(0, 1, 0), 1.2); // 火牆燒迷宮
            for (LivingEntity t : Targets.all(w.level)) { // 穿過或碰到的人（含自己）灼燒 3 秒、每秒 5 傷害
                Long last = w.burned.get(t.getUUID());
                if ((last != null && now - last < 20) || !touches(w, t)) continue;
                SpecialWorld.burn(t, owner == null || Engines.ally(owner, t) ? null : owner, 60, 5f, SpecialType.FIRE_WALL);
                w.burned.put(t.getUUID(), now);
            }
        }
    }

    private static boolean touches(Wall w, LivingEntity t) {
        for (int i = 0; i < w.points.size(); i += 2) {
            Vec3 q = w.points.get(i);
            double dx = t.getX() - q.x, dz = t.getZ() - q.z;
            if (dx * dx + dz * dz < 0.8 * 0.8 && t.getY() < q.y + WALL_HEIGHT && t.getY() + t.getBbHeight() > q.y) return true;
        }
        return false;
    }

    /** 每 tick 延伸一段，貼著地面；成形期間跟著主人的準心偏轉。 */
    private static void extend(Wall w, @Nullable ServerPlayer owner, int remaining) {
        if (owner != null && owner.isAlive()) w.dir = Vec3.directionFromRotation(0, owner.getYRot());
        Vec3 next = w.head.add(w.dir.scale(WALL_STEP));
        BlockPos at = BlockPos.containing(next);
        double y = next.y;
        for (int k = 0; k < 6; k++) {
            BlockPos below = at.below(k);
            if (!w.level.getBlockState(below).getCollisionShape(w.level, below).isEmpty()) { y = below.getY() + 1; break; }
        }
        w.head = new Vec3(next.x, y, next.z);
        w.points.add(w.head);
        SpecialFxPacket point = new SpecialFxPacket(SpecialFxPacket.WALL, w.id, remaining, w.head.x, w.head.y, w.head.z);
        for (ServerPlayer p : w.level.players()) PGNetwork.sendTo(p, point); // 客戶端自己畫牆
    }

    // ── 阿拉花瓜：標點上方用降落傘放下 5 隻，落地後追最近的敵人，貼身自爆 ─────────────

    private static final class Strike {
        final ServerLevel level;
        final UUID owner;
        final Vec3 ground;
        final long start;
        int spawned;
        Strike(ServerLevel level, UUID owner, Vec3 ground, long start) { this.level = level; this.owner = owner; this.ground = ground; this.start = start; }
    }
    private static final List<Strike> STRIKES = new ArrayList<>();
    private static final double STRIKE_RANGE = 25, STRIKE_HEIGHT = 10;
    /** 中心一隻、四方各一隻。 */
    private static final double[][] STRIKE_OFFSETS = { { 0, 0 }, { 1.2, 0 }, { -1.2, 0 }, { 0, 1.2 }, { 0, -1.2 } };
    /** 找不到敵人時最多留在場上多久。 */
    private static final int MELON_LIFE = 1200;
    /** 爆炸小村民 → 放置者。 */
    private static final Map<BoomMelonEntity, UUID> MELONS = new HashMap<>();

    /** 標點：沿準心最遠 25 格，再貼到下方地面（客戶端預覽也用）。 */
    public static Vec3 strikeGround(Level level, Entity p, Vec3 eye, Vec3 look) {
        BlockHitResult hit = clip(level, p, eye, eye.add(look.scale(STRIKE_RANGE)));
        Vec3 mark = hit.getType() == HitResult.Type.MISS ? hit.getLocation()
            : hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.3)); // 打到牆面：退到牆外再往下找
        BlockHitResult down = clip(level, p, mark, mark.subtract(0, 40, 0));
        return down.getType() == HitResult.Type.MISS ? mark : down.getLocation();
    }

    private static BlockHitResult clip(Level level, Entity p, Vec3 from, Vec3 to) {
        return com.provinggrounds.core.GapShapes.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
    }

    private static void tickStrikes(long now) {
        for (Iterator<Strike> it = STRIKES.iterator(); it.hasNext(); ) {
            Strike s = it.next();
            if (now - s.start < 20 || (now - s.start) % 3 != 0) continue; // 1 秒後開始，每 3 tick 一隻
            BoomMelonEntity melon = BoomMelonEntity.create(s.level);
            BlockHitResult roof = clip(s.level, melon, s.ground.add(0, 0.1, 0), s.ground.add(0, STRIKE_HEIGHT + 2, 0));
            double y = roof.getType() == HitResult.Type.MISS ? s.ground.y + STRIKE_HEIGHT
                : Math.max(s.ground.y, roof.getLocation().y - 2.1); // 室內：從天花板下面放，不會落到屋頂上
            double[] off = STRIKE_OFFSETS[s.spawned++];
            melon.moveTo(s.ground.x + off[0], y, s.ground.z + off[1], s.level.getRandom().nextFloat() * 360, 0);
            if (!s.level.noCollision(melon)) melon.moveTo(s.ground.x, y, s.ground.z, melon.getYRot(), 0); // 旁邊是牆：改放中間
            melon.setCustomName(Component.literal(SpecialType.CHICKEN_STRIKE.zh).withStyle(ChatFormatting.RED));
            melon.setCustomNameVisible(true);
            s.level.addFreshEntity(melon);
            MELONS.put(melon, s.owner);
            if (s.spawned >= STRIKE_OFFSETS.length) it.remove();
        }
    }

    private static void tickMelons(MinecraftServer server, long now) {
        if (MELONS.isEmpty()) return;
        for (Map.Entry<BoomMelonEntity, UUID> en : new ArrayList<>(MELONS.entrySet())) { // 爆炸可能讓對局結束並清掉
            BoomMelonEntity c = en.getKey();
            if (c.isRemoved() || !c.isAlive() || c.tickCount > MELON_LIFE || !(c.level() instanceof ServerLevel level)) {
                MELONS.remove(c); // 被打死：不爆炸，照一般死亡動畫消失
                if (c.isAlive()) c.discard();
                continue;
            }
            if (c.onGround() || c.isInWater()) c.closeChute(); // 第一次碰地之後，降落傘永久關閉
            if (c.chuteOpen()) {
                Vec3 v = c.getDeltaMovement();
                c.setDeltaMovement(v.x * 0.9, Math.max(v.y, -0.15), v.z * 0.9);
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
            c.getNavigation().moveTo(target, 1.0);
            if (best > 1.8 * 1.8) continue;
            Vec3 at = c.position();
            MELONS.remove(c);
            c.discard();
            Engines.shockwave(level, at, 4, 30, 20, owner, true, SpecialType.CHICKEN_STRIKE);
            if (BattleRoyaleMode.get().isRunning()) BlockProtection.mineBlast(level, at.add(0, 0.3, 0), 2.5); // 只有大逃殺才炸地形
        }
    }

    // ── 微型黑洞 ─────────────────────────────────────────────────────────────

    /** 每 tick（SpecialProjectile 呼叫）：2 秒後開始吸附近的人與掉落物，10 秒後消失。 */
    public static void tickBlackHole(ServerLevel level, SpecialProjectile core) {
        Vec3 c = core.position();
        if (core.tickCount >= 200) {
            core.discard();
            stopHoleSound(level, c);
            return;
        }
        if (core.tickCount % 5 == 0) ZoneFx.zone(level, c, ZoneFx.SPHERE, 0.7, 0, ZoneFx.DARK, 7);
        if (core.tickCount < 40) return;
        if (core.tickCount % 5 == 0) ZoneFx.zone(level, c, ZoneFx.SPHERE, HOLE_RADIUS, 0, ZoneFx.PURPLE, 7); // 牽引範圍
        if (core.tickCount % 20 == 0) sound(level, c, SoundEvents.PORTAL_AMBIENT, 1.2f, 0.5f);
        List<Entity> pulled = new ArrayList<>(Targets.around(level, c, HOLE_RADIUS));
        pulled.addAll(level.getEntitiesOfClass(ItemEntity.class, core.getBoundingBox().inflate(HOLE_RADIUS)));
        for (Entity e : pulled) {
            if (WallClimb.isClimbing(e)) continue; // 攀牆中的位置由身法決定（抓著牆不會被吸走）
            Vec3 to = c.subtract(e.position().add(0, e.getBbHeight() * 0.5, 0));
            double dist = to.length();
            if (dist < 0.5) continue;
            double pull = 0.1 + 0.2 * (1 - Math.min(1, dist / HOLE_RADIUS));
            Vec3 v = e.getDeltaMovement().add(to.normalize().scale(pull));
            if (v.length() > 1.5) v = v.normalize().scale(1.5);
            BulletHitEvents.allow(e);
            e.setDeltaMovement(v);
            e.hurtMarked = true;
            e.fallDistance = 0;
        }
    }

    /** 黑洞消失：環境音很長，要主動停掉。 */
    private static void stopHoleSound(ServerLevel level, Vec3 c) {
        var stop = new ClientboundStopSoundPacket(SoundEvents.PORTAL_AMBIENT.getLocation(), SoundSource.PLAYERS);
        for (ServerPlayer sp : level.players()) if (sp.distanceToSqr(c) < 64 * 64) sp.connection.send(stop);
    }

    // ── 每 tick、清理 ─────────────────────────────────────────────────────────

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        tickZones(server, now);
        tickBombs(server);
        tickWalls(server, now);
        tickStrikes(now);
        tickMelons(server, now);
        Tripwires.tick(now);
    }

    static void cleanup(MinecraftServer server) {
        ZONES.clear();
        BREATHS.forEach(Entity::discard);
        BREATHS.clear();
        for (UUID id : new ArrayList<>(BOMBS.keySet())) {
            BOMBS.get(id).discard();
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) forgetBomb(p);
        }
        BOMBS.clear();
        WALLS.clear();
        STRIKES.clear();
        MELONS.keySet().forEach(Entity::discard);
        MELONS.clear();
        Tripwires.cleanup();
        PGNetwork.sendToAll(SpecialFxPacket.of(SpecialFxPacket.WALL, 0, 0)); // 客戶端還在畫的火牆與區域一起清掉
    }
}
