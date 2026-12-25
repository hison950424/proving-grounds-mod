package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.core.ProneManager;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.modes.br.ai.AiRoute;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PlayerFlagsPacket;
import com.provinggrounds.network.SpecialFxPacket;
import com.provinggrounds.special.entity.BoomMelonEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: PrankSpecials.java
 * 目的: 批 16 干擾類特殊道具的伺服器端：大頭模式、你的鍵盤進水了、GO TO SLEEP、盲狙大師、這把槍太重了、忘記換彈、
 *   高敏手感好、看地板、欸伺服器卡了、褲子脫線、這不是我的視角。
 *   真人的畫面與按鍵在 client/ClientPrank（只看自己身上的效果）；AI 沒有客戶端，由 modes/br/ai/AiPranks 照做。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PrankSpecials {

    /** 大頭的效果時間；GO TO SLEEP 的總長（客戶端用它算眼皮進度）。 */
    private static final int BIG_HEAD_TICKS = 160, HYPER_TICKS = 200, FLOOR_TICKS = 20, KEY_TICKS = 120, NO_ADS_TICKS = 160,
        HEAVY_TICKS = 120, SWAP_TICKS = 120, TRACE_TICKS = 300, LAG_TICKS = 100;
    public static final int SLEEP_TICKS = 140;
    /** PlayerFlagsPacket 的位元。 */
    public static final int FLAG_BIG_HEAD = 1;
    private static final double MAX_DRIFT = 0.8;

    private PrankSpecials() {}

    private static void sound(LivingEntity e, SoundEvent s, float volume, float pitch) {
        e.level().playSound(null, e.getX(), e.getY(), e.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    private static List<MobEffect> effects() {
        return List.of(SpecialRegistry.HYPERSENSE.get(), SpecialRegistry.FLOOR_LOCK.get(), SpecialRegistry.SERVER_LAG.get(),
            SpecialRegistry.BIG_HEAD.get(), SpecialRegistry.KEY_INVERT.get(), SpecialRegistry.SLEEPY.get(), SpecialRegistry.NO_ADS.get(),
            SpecialRegistry.HEAVY_GUN.get(), SpecialRegistry.VIEW_SWAP.get());
    }

    /** 入口（SpecialUse 呼叫）。找最近敵人的道具在附近沒有敵人時也會用掉，而且不提示。 */
    static boolean use(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.serverLevel();
        long now = p.server.getTickCount();
        switch (type) {
            case BIG_HEAD -> {
                for (LivingEntity t : Targets.around(level, p.position(), 20)) bigHead(t);
                for (BoomMelonEntity m : level.getEntitiesOfClass(BoomMelonEntity.class, p.getBoundingBox().inflate(20))) {
                    if (m.distanceTo(p) <= 20) bigHead(m);
                }
                sound(p, SoundEvents.SLIME_BLOCK_PLACE, 1.2f, 0.6f);
            }
            case HIGH_SENSITIVITY -> {
                for (LivingEntity t : Targets.around(level, p.position(), 20)) {
                    Engines.effect(t, SpecialRegistry.HYPERSENSE.get(), HYPER_TICKS, 0);
                    Targets.msg(t, "高敏手感好！靈敏度拉到最高", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f, 2f);
            }
            case GO_TO_SLEEP -> {
                for (LivingEntity t : Targets.around(level, p.position(), 8)) {
                    if (t instanceof ServerPlayer sp) WallClimb.cancelServer(sp); // 掛在牆上的先掉下來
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
            case KEYBOARD_WET -> {
                LivingEntity t = Targets.nearestEnemy(p, 15);
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.KEY_INVERT.get(), KEY_TICKS, 0);
                    Targets.msg(t, "你的鍵盤進水了！方向全反了", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.BUCKET_EMPTY, 1f, 1.4f);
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
                if (t != null) emptyGun(t);
                sound(p, SoundEvents.DISPENSER_FAIL, 1f, 1.2f);
            }
            case FLOOR_LOOK -> {
                LivingEntity t = Targets.nearestEnemy(p, 20);
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.FLOOR_LOCK.get(), FLOOR_TICKS, 0);
                    t.setXRot(90f);
                    Targets.msg(t, "ㄟ你踩到...地板了", ChatFormatting.YELLOW);
                }
                sound(t != null ? t : p, SoundEvents.MUD_STEP, 1.2f, 0.8f);
            }
            case SHOELACE -> {
                LivingEntity t = Targets.nearestEnemy(p, 45);
                if (t != null) {
                    TRACES.put(p.getUUID(), new Trace(t.getUUID(), now + TRACE_TICKS));
                    Targets.msg(p, "線鉤到 " + t.getName().getString() + " 的鞋子了", ChatFormatting.GOLD);
                }
                sound(p, SoundEvents.TRIPWIRE_ATTACH, 1.2f, 1.2f);
            }
            case VIEW_SWAP -> {
                LivingEntity t = Targets.nearestEnemy(p, 25);
                if (t != null) swap(p, t, now + SWAP_TICKS);
                sound(p, SoundEvents.ENDERMAN_STARE, 1f, 1.5f);
            }
            case SERVER_LAG -> serverLag(p, now + LAG_TICKS);
            default -> { return false; }
        }
        return true;
    }

    // ── 大頭模式：別人身上的效果客戶端看不到，另外同步旗標 ─────────────────────

    /** 變大頭的村民與小村民（玩家每次掃名單就好）。 */
    private static final Map<UUID, LivingEntity> BIG_MOBS = new HashMap<>();
    private static Map<UUID, Integer> sentFlags = Map.of();

    private static void bigHead(LivingEntity t) {
        Engines.effect(t, SpecialRegistry.BIG_HEAD.get(), BIG_HEAD_TICKS, 0);
        if (!(t instanceof ServerPlayer)) BIG_MOBS.put(t.getUUID(), t);
    }

    private static void tickFlags(MinecraftServer server) {
        Map<UUID, Integer> flags = new HashMap<>();
        MobEffect big = SpecialRegistry.BIG_HEAD.get();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (p.hasEffect(big)) flags.put(p.getUUID(), FLAG_BIG_HEAD);
        BIG_MOBS.values().removeIf(e -> e.isRemoved() || !e.isAlive() || !e.hasEffect(big));
        for (UUID id : BIG_MOBS.keySet()) flags.put(id, FLAG_BIG_HEAD);
        if (flags.equals(sentFlags)) return;
        sentFlags = flags;
        PGNetwork.sendToAll(new PlayerFlagsPacket(flags));
    }

    // ── GO TO SLEEP：強制趴下（姿勢由 PoseOverride、名單由 ProneManager 同步） ──

    private static Set<UUID> sleepers = Set.of();

    public static Collection<UUID> sleepers() { return sleepers; }

    private static void tickSleepers(MinecraftServer server) {
        Set<UUID> now = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!ActionLock.sleepy(p) || !p.isAlive() || p.isSpectator() || p.isPassenger()) continue;
            now.add(p.getUUID());
            if (p.isSprinting()) p.setSprinting(false);
        }
        if (now.equals(sleepers)) return;
        sleepers = now;
        ProneManager.markDirty();
    }

    // ── 忘記換彈 ─────────────────────────────────────────────────────────────

    private static void emptyGun(LivingEntity t) {
        ItemStack gun = t.getMainHandItem();
        if (GunCompat.gunId(gun) == null) return;
        GunCompat.cancelGunAction(t); // 換到一半的也要重來，不然立刻又滿了
        TaczBot.setLoaded(gun, 0, false);
        if (t instanceof ServerPlayer sp) sp.inventoryMenu.broadcastChanges();
        Targets.msg(t, "你媽有告訴你你忘記換彈了嗎", ChatFormatting.RED);
    }

    // ── 褲子脫線 ─────────────────────────────────────────────────────────────

    private static final class Trace {
        final UUID target;
        final long end;
        List<Vec3> path = List.of();
        Trace(UUID target, long end) { this.target = target; this.end = end; }
    }

    private static final Map<UUID, Trace> TRACES = new HashMap<>();

    /** AI 用：目前被自己的線鉤住的敵人。 */
    @Nullable
    public static LivingEntity traced(ServerPlayer p) {
        Trace tr = TRACES.get(p.getUUID());
        LivingEntity t = tr == null ? null : Targets.find(p.serverLevel(), tr.target);
        return t != null && t.isAlive() && !t.isSpectator() && t.level() == p.level() ? t : null;
    }

    private static void tickTraces(MinecraftServer server, long now) {
        for (Iterator<Map.Entry<UUID, Trace>> it = TRACES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Trace> en = it.next();
            Trace tr = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            LivingEntity t = p == null || !p.isAlive() || p.isSpectator() ? null : traced(p);
            if (now >= tr.end || t == null) {
                it.remove();
                continue;
            }
            long left = tr.end - now;
            if (left % 5 != 0) continue;
            ServerLevel level = p.serverLevel();
            List<ServerPlayer> viewers = new ArrayList<>();
            for (ServerPlayer v : level.players()) if (!(v instanceof AiPlayer) && Engines.ally(p, v)) viewers.add(v);
            if (viewers.isEmpty()) continue; // AI 自己直接拿位置（traced），不用畫
            if (left % 20 == 0 || tr.path.isEmpty()) { // 每秒重算一次路線；走不到就畫直線投影到地面
                tr.path = AiRoute.walkable(level, p.position(), t.position());
                if (tr.path.isEmpty()) tr.path = groundLine(level, p.position(), t.position());
            }
            for (int i = 0; i + 1 < tr.path.size(); i++) {
                Vec3 a = tr.path.get(i).add(0, 0.15, 0), b = tr.path.get(i + 1).add(0, 0.15, 0);
                for (ServerPlayer v : viewers) ZoneFx.line(v, 0x600000 + p.getId() * 128 + (i & 127), a, b, 0xF4A, 8);
            }
        }
    }

    private static List<Vec3> groundLine(ServerLevel level, Vec3 from, Vec3 to) {
        int n = Math.max(1, (int) Math.ceil(Math.hypot(to.x - from.x, to.z - from.z)));
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            Vec3 at = from.lerp(to, i / (double) n);
            double y = at.y;
            BlockPos.MutableBlockPos m = BlockPos.containing(at.x, at.y + 2, at.z).mutable();
            for (int k = 0; k < 10; k++, m.move(0, -1, 0)) {
                VoxelShape shape = level.getBlockState(m).getCollisionShape(level, m);
                if (shape.isEmpty()) continue;
                y = m.getY() + shape.max(Direction.Axis.Y);
                break;
            }
            out.add(new Vec3(at.x, y, at.z));
        }
        return out;
    }

    // ── 這不是我的視角 ───────────────────────────────────────────────────────

    private record Swap(UUID a, UUID b, long end) {}
    private static final List<Swap> SWAPS = new ArrayList<>();

    private static void swap(ServerPlayer p, LivingEntity t, long end) {
        for (Swap s : List.copyOf(SWAPS)) { // 一個人同時只能跟一個人互換
            if (s.a.equals(p.getUUID()) || s.b.equals(p.getUUID()) || s.a.equals(t.getUUID()) || s.b.equals(t.getUUID())) endSwap(p.server, s);
        }
        SWAPS.add(new Swap(p.getUUID(), t.getUUID(), end));
        watch(p, t);
        if (t instanceof ServerPlayer tp) {
            watch(tp, p);
            Targets.msg(tp, "這不是我的視角？", ChatFormatting.LIGHT_PURPLE);
        }
    }

    private static void watch(ServerPlayer viewer, LivingEntity target) {
        Engines.effect(viewer, SpecialRegistry.VIEW_SWAP.get(), SWAP_TICKS + 10, 0);
        if (!(viewer instanceof AiPlayer)) PGNetwork.sendTo(viewer, SpecialFxPacket.of(SpecialFxPacket.VIEW_SWAP, target.getId() + 1, 0));
    }

    private static void endSwap(MinecraftServer server, Swap s) {
        SWAPS.remove(s);
        for (UUID id : List.of(s.a, s.b)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            p.removeEffect(SpecialRegistry.VIEW_SWAP.get());
            if (!(p instanceof AiPlayer)) PGNetwork.sendTo(p, SpecialFxPacket.of(SpecialFxPacket.VIEW_SWAP, 0, 0));
        }
    }

    private static boolean canWatch(@Nullable LivingEntity e) { return e != null && e.isAlive() && !e.isSpectator(); }

    private static void tickSwaps(MinecraftServer server, long now) {
        for (Swap s : List.copyOf(SWAPS)) {
            ServerPlayer a = server.getPlayerList().getPlayer(s.a);
            LivingEntity b = a == null ? null : Targets.find(a.serverLevel(), s.b);
            if (now >= s.end || !canWatch(a) || !canWatch(b) || a.level() != b.level()) endSwap(server, s); // 任一方死亡就立刻還原
        }
    }

    // ── 欸伺服器卡了 ─────────────────────────────────────────────────────────

    private record Lag(ServerLevel level, Vec3 pos, float yaw, float pitch, Vec3 drift, long end) {}
    private static final Map<UUID, Lag> LAGS = new HashMap<>();

    private static void serverLag(ServerPlayer p, long end) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        for (LivingEntity v : Targets.around(p.serverLevel(), p.position(), 128)) {
            if (v instanceof AbstractVillager) freeze(v, end);
        }
        boolean fighting = Engines.inCombat(p);
        for (ServerPlayer t : p.serverLevel().players()) {
            if (!t.isAlive() || t.isSpectator() || (t != p && !(fighting && Engines.inCombat(t)))) continue; // 大廳裡的人不受影響
            if (br.isOnPlane(t.getUUID()) || br.isAirborne(t.getUUID())) continue; // 飛機上、跳傘中不回溯
            freeze(t, end);
        }
        sound(p, SoundEvents.BEACON_DEACTIVATE, 1.5f, 0.5f);
    }

    private static void freeze(LivingEntity t, long end) {
        if (LAGS.containsKey(t.getUUID())) return;
        if (t instanceof ServerPlayer sp) {
            WallClimb.cancelServer(sp);
            BattleRoyaleMode.get().interruptProgress(sp);
            GunCompat.cancelGunAction(sp);
            sp.stopUsingItem();
            sp.closeContainer();
        }
        LAGS.put(t.getUUID(), new Lag((ServerLevel) t.level(), t.position(), t.getYRot(), t.getXRot(),
            drift(new Vec3(t.getX() - t.xOld, 0, t.getZ() - t.zOld)), end));
        Engines.effect(t, SpecialRegistry.SERVER_LAG.get(), LAG_TICKS + 10, 0);
    }

    /** 斷線前一刻的水平移動，每 tick 最多 0.8 格（兩端共用）。 */
    public static Vec3 drift(Vec3 step) {
        Vec3 flat = step.multiply(1, 0, 1);
        return flat.lengthSqr() > MAX_DRIFT * MAX_DRIFT ? flat.normalize().scale(MAX_DRIFT) : flat;
    }

    /** AI、村民：斷線期間照最後的方向滑行，視角固定。 */
    public static void coast(LivingEntity e) {
        Lag l = LAGS.get(e.getUUID());
        if (l == null) return;
        Vec3 d = ActionLock.rooted(e) ? Vec3.ZERO : l.drift;
        e.setDeltaMovement(d.x, e.getDeltaMovement().y, d.z);
        e.setYRot(l.yaw);
        e.setXRot(l.pitch);
        e.setYHeadRot(l.yaw);
        e.setYBodyRot(l.yaw);
    }

    private static void tickLag(MinecraftServer server, long now) {
        for (UUID id : List.copyOf(LAGS.keySet())) {
            Lag l = LAGS.get(id);
            LivingEntity e = Targets.find(l.level, id);
            // 效果中途不見（死亡重生、回合重置）就放棄回溯，不要把人傳回舊位置
            if (e == null || !e.isAlive() || e.isSpectator() || e.level() != l.level || !ActionLock.lagged(e)) {
                if (e != null) e.removeEffect(SpecialRegistry.SERVER_LAG.get());
                LAGS.remove(id);
                continue;
            }
            if (now < l.end) {
                if (e instanceof Mob mob) {
                    mob.getNavigation().stop();
                    coast(mob);
                }
                continue;
            }
            LAGS.remove(id);
            e.removeEffect(SpecialRegistry.SERVER_LAG.get());
            if (!(e instanceof ServerPlayer p && p.isPassenger() && BattleRoyaleMode.get().isDowned(id))) { // 坐姿倒地的人留在原地
                Vec3 at = l.pos;
                if (SpecialHooks.scaleOf(e) == 1f && !l.level.noCollision(e, e.getBoundingBox().move(at.subtract(e.position())).deflate(1e-4))) {
                    Vec3 free = EntityScaleManager.findSafeSpot(l.level, at); // 原位置剛好被方塊填掉
                    if (free != null) at = free;
                }
                Targets.teleport(e, at, l.yaw, l.pitch);
                e.setDeltaMovement(Vec3.ZERO);
            }
            if (!(e instanceof ServerPlayer p) || p instanceof AiPlayer) continue;
            Component title = Component.literal("剛剛伺服器延遲了5秒"), sub = Component.literal("請按下ALT+F4修復伺服器");
            p.connection.send(new ClientboundSetTitlesAnimationPacket(2, 60, 10));
            p.connection.send(new ClientboundSetSubtitleTextPacket(sub));
            p.connection.send(new ClientboundSetTitleTextPacket(title));
            p.sendSystemMessage(Component.literal("剛剛伺服器延遲了5秒，請按下ALT+F4修復伺服器"));
        }
    }

    // ── 每 tick、清場、登出入 ─────────────────────────────────────────────────

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        tickSleepers(server);
        tickSwaps(server, now);
        tickLag(server, now);
        tickTraces(server, now);
        if (now % 2 != 0) return;
        tickFlags(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) { // 盲狙：關掉殘留的開鏡狀態
            if (p.hasEffect(SpecialRegistry.NO_ADS.get())) TaczBot.aim(p, false);
        }
    }

    static void cleanup(MinecraftServer server) {
        for (Swap s : List.copyOf(SWAPS)) endSwap(server, s);
        LAGS.clear();
        TRACES.clear();
        for (LivingEntity e : BIG_MOBS.values()) e.removeEffect(SpecialRegistry.BIG_HEAD.get());
        BIG_MOBS.clear(); // 玩家的效果由 SpecialWorld 統一清掉，旗標下一次 tick 送出
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !(p instanceof AiPlayer)) PGNetwork.sendTo(p, new PlayerFlagsPacket(sentFlags));
    }

    /** 效果會存進玩家資料：登出就清掉，下次登入不會還卡著。 */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        UUID id = p.getUUID();
        for (Swap s : List.copyOf(SWAPS)) if (s.a.equals(id) || s.b.equals(id)) endSwap(p.server, s);
        LAGS.remove(id);
        TRACES.remove(id);
        for (MobEffect e : effects()) p.removeEffect(e);
    }
}
