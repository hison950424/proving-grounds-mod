package com.provinggrounds.modes.br.ai;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.Footsteps;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.events.ActionSounds;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AISoundEventBus.java
 * 目的: 大逃殺 AI 的聽覺（伺服器端）。敵人（真人或 AI）發出聲音時，通知聽得到的 AI。
 *   只給「聲音種類」與「大概的位置（水平誤差 ±1.5 格）」，不給是誰、也不建立敵人鎖定（反透視）。同隊的聲音不通知。
 *   半徑：槍聲／爆炸 64（消音器 32）、擊倒 64、補血與投擲預備用 [battle_royale.action_sounds] 的設定（12／16）、
 *   破窗／開門／翻爬 24、奔跑腳步 20、一般走路 10；蹲走、趴行、靜走、靜音靴 = 聽不到。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AISoundEventBus {

    public enum Kind { GUNFIRE, EXPLOSION, DOWNED, HEAL, THROW, RELOAD, BREAK, SPRINT, WALK }

    private static final double GUN = 64, BREAK = 24, SPRINT = 20, WALK = 10, RELOAD = 10;
    private static final double ERROR = 1.5;

    /** 上次檢查腳步時的位置。 */
    private static final Map<UUID, Vec3> LAST_POS = new HashMap<>();
    /** 每位聲源上次發出槍聲的時間（連射不用每發都通知）。 */
    private static final Map<UUID, Long> LAST_SHOT = new HashMap<>();

    private AISoundEventBus() {}

    private static boolean listening() {
        return AiMatch.isInPlay() && !AiManager.all().isEmpty();
    }

    private static boolean audible(ServerPlayer source) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        return !source.isSpectator() && AiMatch.isAliveParticipant(source.getUUID()) && !AiMatch.isOnPlane(source.getUUID());
    }

    private static void emit(@Nullable UUID owner, Kind kind, Vec3 pos, double radius) { emit(owner, kind, pos, radius, false); }

    /** 廣播一個聲音。owner = 發出聲音的人（可以是 null）；同隊與自己聽到也不處理。quiet = 裝了消音器的槍聲。 */
    private static void emit(@Nullable UUID owner, Kind kind, Vec3 pos, double radius, boolean quiet) {
        if (radius <= 0) return;
        TeamManager teams = TeamManager.get();
        BattleRoyaleMode br = BattleRoyaleMode.get();
        for (AiPlayer ai : AiManager.all()) {
            if (!AiMatch.isAliveParticipant(ai.getUUID()) || ai.position().distanceToSqr(pos) > radius * radius) continue;
            if (owner != null && (owner.equals(ai.getUUID()) || teams.isSameTeam(owner, ai.getUUID()))) continue;
            var random = ai.getRandom();
            Vec3 heard = pos.add((random.nextDouble() * 2 - 1) * ERROR, (random.nextDouble() - 0.5), (random.nextDouble() * 2 - 1) * ERROR);
            ai.hear(kind, heard);
            if (kind == Kind.GUNFIRE) ai.noteGunfire(heard, quiet);
        }
    }

    /** 開槍（GunCompat 的開槍通知）。 */
    public static void gunshot(LivingEntity shooter) {
        if (!(shooter instanceof ServerPlayer p) || !listening() || !audible(p)) return;
        long now = p.server.getTickCount();
        Long last = LAST_SHOT.get(p.getUUID());
        if (last != null && now - last >= 0 && now - last < 5) return;
        LAST_SHOT.put(p.getUUID(), now);
        boolean silenced = GunCompat.isSilenced(p.getMainHandItem());
        emit(p.getUUID(), Kind.GUNFIRE, p.position(), silenced ? AiConfig.silencedRange() : GUN, silenced);
    }

    /** 打破玻璃、開門、翻爬。 */
    public static void noise(ServerPlayer p, Vec3 at) {
        if (listening() && audible(p)) emit(p.getUUID(), Kind.BREAK, at, BREAK);
    }

    /** 丟棄物品的聲響（DropSound 呼叫；AI 當成腳步等級的聲音，半徑同玩家聽到的距離）。 */
    public static void dropped(ServerPlayer p, double range) {
        if (listening() && audible(p)) emit(p.getUUID(), Kind.WALK, p.position(), range);
    }

    /** 有人被擊倒（擊倒提示）。 */
    public static void downed(ServerPlayer victim) {
        if (listening()) emit(victim.getUUID(), Kind.DOWNED, victim.position(), GUN);
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (event.getLevel().isClientSide || !listening()) return;
        LivingEntity owner = event.getExplosion().getIndirectSourceEntity();
        emit(owner != null ? owner.getUUID() : null, Kind.EXPLOSION, event.getExplosion().getPosition(), GUN);
    }

    @SubscribeEvent
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !listening()) return;
        BlockState s = p.serverLevel().getBlockState(event.getPos());
        if (s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock) noise(p, Vec3.atCenterOf(event.getPos()));
    }

    /** 腳步聲與補血／投擲預備聲：每 8 tick 檢查一次每位參賽者。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = event.getServer();
        if (event.phase != TickEvent.Phase.END || server.getTickCount() % 8 != 0) return;
        if (!listening()) {
            LAST_POS.clear();
            LAST_SHOT.clear();
            return;
        }
        double medical, throwable;
        try {
            medical = PGConfig.SERVER.medicalSoundRange.get();
            throwable = PGConfig.SERVER.throwableSoundRange.get();
        } catch (IllegalStateException e) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!audible(p)) continue;
            if (p.isUsingItem()) {
                if (ActionSounds.isMedical(p.getUseItem())) emit(p.getUUID(), Kind.HEAL, p.position(), medical);
                else if (ActionSounds.isThrowable(p.getUseItem())) emit(p.getUUID(), Kind.THROW, p.position(), throwable);
            }
            if (com.provinggrounds.compat.TaczBot.isReloading(p)) emit(p.getUUID(), Kind.RELOAD, p.position(), RELOAD);
            Vec3 before = LAST_POS.put(p.getUUID(), p.position());
            if (before == null) continue;
            double dx = p.getX() - before.x, dz = p.getZ() - before.z, moved = dx * dx + dz * dz;
            if (moved < 0.35 * 0.35 || moved > 12 * 12 || !p.onGround()) continue; // 沒在走、被傳送、在空中
            if (p.isCrouching() || p.getPose() == Pose.SWIMMING || SpecialHooks.silent(p)) continue;
            if (p.isSprinting()) emit(p.getUUID(), Kind.SPRINT, p.position(), SPRINT);
            else if (!Footsteps.quiet(p)) emit(p.getUUID(), Kind.WALK, p.position(), WALK);
        }
    }
}
