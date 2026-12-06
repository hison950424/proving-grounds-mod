package com.provinggrounds.modes.br.ai;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.TeamManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * 檔案: BulletWatch.java
 * 目的: 追蹤 原生子彈（只看類別名稱）：沒打中但從非友軍 AI 身邊 2.5 格內掠過時通知那位 AI；
 *       同時記下誰剛開了沒裝消音器的槍（AI 看到槍口火光會立刻認出人）。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class BulletWatch {

    private static final class Flight {
        final ServerPlayer shooter;
        final boolean silenced;
        Vec3 last;
        final Set<UUID> told = new HashSet<>();
        Flight(ServerPlayer shooter, boolean silenced, Vec3 start) {
            this.shooter = shooter;
            this.silenced = silenced;
            this.last = start;
        }
    }

    private static final Map<Entity, Flight> FLYING = new HashMap<>();
    /** 沒裝消音器的最後開火時間。 */
    private static final Map<UUID, Integer> FLASH = new HashMap<>();

    private BulletWatch() {}

    /** 5 tick 內開過沒消音的槍。 */
    static boolean muzzleFlash(UUID shooter, long now) {
        Integer t = FLASH.get(shooter);
        return t != null && now - t <= 5;
    }

    /** 原生槍械開火時紀錄未消音槍口火光，供 AI 感知系統偵測射擊者位置。 */
    public static void onNativeShotFired(net.minecraft.world.entity.LivingEntity shooter, boolean silenced) {
        if (shooter == null || shooter.level().isClientSide() || AiManager.all().isEmpty()) return;
        var server = shooter.getServer();
        if (server != null && !silenced) {
            FLASH.put(shooter.getUUID(), server.getTickCount());
        }
    }

    @SubscribeEvent
    public static void onSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || AiManager.all().isEmpty()) return;
        Entity e = event.getEntity();
        if (!(e instanceof Projectile bullet) || !(bullet.getOwner() instanceof ServerPlayer shooter)) return;
        boolean silenced = GunCompat.isSilenced(shooter.getMainHandItem());
        if (!silenced) FLASH.put(shooter.getUUID(), shooter.server.getTickCount());
        FLYING.put(e, new Flight(shooter, silenced, e.position()));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || FLYING.isEmpty()) return;
        double radius = AiConfig.whizRadius();
        TeamManager teams = TeamManager.get();
        for (Iterator<Map.Entry<Entity, Flight>> it = FLYING.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, Flight> entry = it.next();
            Entity bullet = entry.getKey();
            Flight f = entry.getValue();
            Vec3 now = bullet.position(), step = now.subtract(f.last);
            double length = step.lengthSqr();
            if (length > 0.01) {
                for (AiPlayer ai : AiManager.all()) {
                    if (ai == f.shooter || f.told.contains(ai.getUUID()) || ai.level() != bullet.level()
                        || teams.isSameTeam(ai.getUUID(), f.shooter.getUUID())) continue;
                    for (Vec3 body : new Vec3[] { ai.position().add(0, ai.getBbHeight() * 0.5, 0), ai.getEyePosition() }) {
                        double t = Math.max(0, Math.min(1, body.subtract(f.last).dot(step) / length));
                        if (f.last.add(step.scale(t)).distanceToSqr(body) > radius * radius) continue;
                        f.told.add(ai.getUUID());
                        ai.bulletNear(f.shooter, f.silenced, step.normalize());
                        break;
                    }
                }
            }
            f.last = now;
            if (bullet.isRemoved()) it.remove();
        }
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        FLYING.clear();
        FLASH.clear();
    }
}
