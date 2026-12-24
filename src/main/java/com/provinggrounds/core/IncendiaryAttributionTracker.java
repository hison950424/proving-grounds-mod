package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: IncendiaryAttributionTracker.java
 * 目的: 燃燒彈擊殺歸屬。lrtactical 的燃燒瓶是在地上留一團帶 owner 的效果雲（SpEffectCloudEntity，
 *   繼承 AreaEffectCloud）把人點著，之後的灼傷是原版 onFire／inFire，沒有攻擊者，所以死亡時被當成「環境燒死」。
 *   這裡每 5 tick 掃一次：站在燃燒效果雲範圍內而且正在著火的生物，記下「投擲者 + 100 tick（5 秒）到期」。
 *   死亡時若死因是沒有攻擊者的火傷、記錄沒過期、投擲者還在線上而且不是本人也不是同隊，就取消這次死亡事件，
 *   改用帶投擲者的傷害來源重新 die()，之後各模式（計分、經濟、排行榜、擊殺播報、gd656killicon）看到的就是一般擊殺。
 *   直接被其他攻擊者打死（補刀）的死亡事件本來就帶攻擊者，不會被覆蓋。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class IncendiaryAttributionTracker {

    /** 餘火歸因時間窗：5 秒。 */
    public static final int WINDOW_TICKS = 100;
    private static final int SCAN_EVERY = 5;

    private record Record(UUID attacker, long expireTick) {}

    /** 被害者 → 最後一位燃燒彈投擲者。死亡、登出、對局結束、過期都會清掉。 */
    private static final Map<UUID, Record> RECORDS = new ConcurrentHashMap<>();
    private static boolean reentry;
    private static Method igniteGetter;
    private static boolean igniteLookedUp;

    private IncendiaryAttributionTracker() {}

    /** 對局結束或重置：整張表清空，不跨局污染。 */
    public static void clear() { RECORDS.clear(); }

    private static boolean isLrCloud(Entity e) {
        return e instanceof AreaEffectCloud && e.getClass().getName().equals("me.xjqsh.lrtactical.entity.sp.SpEffectCloudEntity");
    }

    /** 這團雲是不是會點火的（燃燒瓶）。讀不到欄位時當作會。 */
    private static boolean ignites(Entity cloud) {
        if (!igniteLookedUp) {
            igniteLookedUp = true;
            try {
                igniteGetter = cloud.getClass().getMethod("isIgnite");
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                igniteGetter = null;
            }
        }
        if (igniteGetter == null) return true;
        try {
            return Boolean.TRUE.equals(igniteGetter.invoke(cloud));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (now % SCAN_EVERY != 0) return;
        if (!RECORDS.isEmpty() && now % 100 == 0) RECORDS.values().removeIf(r -> now > r.expireTick());
        for (ServerLevel level : server.getAllLevels()) {
            List<? extends AreaEffectCloud> clouds = level.getEntities(EntityTypeTest.forClass(AreaEffectCloud.class),
                c -> c.isAlive() && isLrCloud(c) && c.getOwner() != null && ignites(c));
            for (AreaEffectCloud cloud : clouds) {
                LivingEntity owner = cloud.getOwner();
                if (owner == null) continue;
                double r = Math.max(0.5, cloud.getRadius());
                for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, cloud.getBoundingBox().inflate(0.5, 1.5, 0.5))) {
                    if (!victim.isAlive() || !victim.isOnFire()) continue;
                    double dx = victim.getX() - cloud.getX(), dz = victim.getZ() - cloud.getZ();
                    if (dx * dx + dz * dz > (r + 0.5) * (r + 0.5)) continue;
                    RECORDS.put(victim.getUUID(), new Record(owner.getUUID(), now + WINDOW_TICKS)); // 每次接觸都刷新
                }
            }
        }
    }

    /** 站進岩漿燒死不算燃燒瓶的。 */
    private static boolean isEnvironmentalFire(DamageSource src) {
        return src.is(DamageTypeTags.IS_FIRE) && !src.is(DamageTypes.LAVA);
    }

    /** 這次死亡要不要算給投擲者：沒有直接攻擊者（補刀照原本）、死於火傷、記錄沒過期。 */
    static boolean credits(boolean hasAttacker, boolean fire, long now, long expireTick) {
        return !hasAttacker && fire && now <= expireTick;
    }

    /**
     * 比各模式的死亡處理（大逃殺 HIGH、團隊模式倒地 HIGH）都早。
     * 還原得出投擲者就取消這次死亡、用帶攻擊者的火傷來源重新死一次；還原不出來就原樣放行。
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || reentry) return;
        Record r = RECORDS.remove(victim.getUUID()); // 每條記錄只用一次，死亡後一定清掉
        if (r == null || victim.getServer() == null) return;
        DamageSource src = event.getSource();
        if (!credits(src.getEntity() != null, isEnvironmentalFire(src), victim.getServer().getTickCount(), r.expireTick())) return;
        ServerPlayer attacker = victim.getServer().getPlayerList().getPlayer(r.attacker());
        if (attacker == null || attacker.isRemoved()) return;
        // 自己燒死自己、隊友誤傷：維持環境死亡，不算擊殺
        if (victim instanceof Player && TeamManager.get().isSameTeam(attacker.getUUID(), victim.getUUID())) return;
        DamageSource credited = new DamageSource(src.typeHolder(), (Entity) null, attacker);
        event.setCanceled(true);
        reentry = true;
        try {
            victim.die(credited);
        } finally {
            reentry = false;
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        RECORDS.remove(event.getEntity().getUUID());
        RECORDS.values().removeIf(r -> r.attacker().equals(event.getEntity().getUUID()));
    }
}
