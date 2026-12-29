package com.provinggrounds.item;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.special.NewSpecials;
import com.provinggrounds.special.Targets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: IncendiaryZones.java（伺服器）
 * 目的: 燃燒彈留下的火場：半徑 4 格、持續 10 秒（200 tick）。每 10 tick 對場內（上下 -1.5～+2.5 格、中間沒有方塊擋住）的人造成 2 點傷害（每秒 4）並讓他著火
 *   （原版燒傷再約每秒 1），合計每秒約 5。外觀用 ZoneFx 的橘色圓盤（客戶端畫，不用伺服器粒子）；落水熄滅。
 *   傷害來源走 NewSpecials.sourceFor（有投擲者就算他擊殺；隊友與自己只受魔法傷害歸屬）。AI 用 inside() 判斷腳下是不是火場。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class IncendiaryZones {
    public static final double RADIUS = 4.0;
    public static final int DURATION = 200;
    public static final float DAMAGE = 4.0f; // 灼傷：每 10 tick 4 點＝每秒 8
    /** 離開火場後的灼燒：5 秒，傷害為場內的一半（場內約每秒 5＝2×2 加原版燒傷 1；灼燒＝原版燒傷 1 加每 10 tick 0.75×2＝1.5，合計約 2.5）。 */
    public static final int AFTERBURN_TICKS = 100;
    public static final float AFTERBURN_DAMAGE = 1.5f; // 燃燒：原版 1／秒＋每 10 tick 1.5（3／秒）＝每秒 4

    /** 灼傷中（在火場）burning＝false；離開後才點燃進入燃燒 5 秒，兩者不同時存在。 */
    private static final class After {
        final LivingEntity victim; @Nullable final UUID owner; boolean burning; long end;
        After(LivingEntity v, @Nullable UUID o) { victim = v; owner = o; }
    }
    private static final java.util.Map<UUID, After> AFTER = new java.util.HashMap<>();

    /** 火焰傷害來源：火燒類型（受擊聲是燙傷聲，不是護甲聲），有投擲者且不是隊友／自己時算他的擊殺。 */
    public static net.minecraft.world.damagesource.DamageSource fireSource(ServerLevel level, @Nullable ServerPlayer owner, LivingEntity victim) {
        if (owner == null || com.provinggrounds.special.Engines.ally(owner, victim)) return com.provinggrounds.achieve.AttackDamage.of(level.damageSources().inFire(), owner, com.provinggrounds.registry.PGBlocks.INCENDIARY_GRENADE.get());
        return com.provinggrounds.achieve.AttackDamage.of(new net.minecraft.world.damagesource.DamageSource(level.damageSources().inFire().typeHolder(), (net.minecraft.world.entity.Entity) null, owner), owner, com.provinggrounds.registry.PGBlocks.INCENDIARY_GRENADE.get());
    }

    private record Zone(ServerLevel level, Vec3 c, @Nullable UUID owner, long end, java.util.Map<Long, Double> reach) {}
    private static final List<Zone> ZONES = new ArrayList<>();

    private IncendiaryZones() {}

    public static void start(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        ZONES.add(new Zone(level, at, owner == null ? null : owner.getUUID(), level.getServer().getTickCount() + DURATION, FireSpread.compute(level, at, RADIUS)));
    }

    /** AI 用：腳下是不是（或快要踩進）火場。 */
    public static boolean inside(ServerPlayer p, double margin) {
        for (Zone z : ZONES) {
            if (z.level == p.serverLevel() && FireSpread.covers(z.reach, p)) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || ZONES.isEmpty()) return;
        long now = e.getServer().getTickCount();
        ZONES.removeIf(z -> z.end <= now || z.level.getBlockState(net.minecraft.core.BlockPos.containing(z.c.x, z.c.y + 0.3, z.c.z)).getFluidState().is(net.minecraft.tags.FluidTags.WATER));
        if (!AFTER.isEmpty() && now % 10 == 0) {
            java.util.Iterator<After> it = AFTER.values().iterator();
            while (it.hasNext()) {
                After a = it.next();
                LivingEntity v = a.victim;
                if (!v.isAlive() || !(v.level() instanceof ServerLevel vl)) { it.remove(); continue; }
                if (a.burning && (a.end <= now || !v.isOnFire())) { it.remove(); continue; } // 燃燒到期或泡水熄火
                boolean inZone = false;
                for (Zone z : ZONES) if (z.level == vl && FireSpread.covers(z.reach, v)) { inZone = true; break; }
                if (inZone) continue; // 還站在火場裡：灼傷由火場本身計
                if (!a.burning) { a.burning = true; a.end = now + AFTERBURN_TICKS; v.setSecondsOnFire(AFTERBURN_TICKS / 20); } // 灼傷結束才點燃
                ServerPlayer owner = a.owner == null ? null : e.getServer().getPlayerList().getPlayer(a.owner);
                v.invulnerableTime = 0;
                v.hurt(fireSource(vl, owner, v), AFTERBURN_DAMAGE);
            }
        }
        for (Zone z : new ArrayList<>(ZONES)) {
            long left = z.end - now;
            if (left % 10 != 0) continue;
            if (left % 20 == 0) z.level.playSound(null, z.c.x, z.c.y, z.c.z, net.minecraft.sounds.SoundEvents.FIRE_AMBIENT, net.minecraft.sounds.SoundSource.BLOCKS, 2.5f, 0.9f + z.level.random.nextFloat() * 0.2f); // 劈啪燃燒聲
            ServerPlayer owner = z.owner == null ? null : e.getServer().getPlayerList().getPlayer(z.owner);
            for (LivingEntity t : Targets.all(z.level)) {
                if (!FireSpread.covers(z.reach, t)) continue; // 只有火焰蔓延得到的地方（同高或低處、沒被牆擋）才燒
                t.invulnerableTime = 0;
                t.hurt(fireSource(z.level, owner, t), DAMAGE);
                t.clearFire(); // 灼傷期間不燃燒（原版燒傷與灼傷不同時出現）
                After af = AFTER.get(t.getUUID());
                if (af == null || af.victim != t) AFTER.put(t.getUUID(), af = new After(t, z.owner));
                af.burning = false; // 回到火場＝重新灼傷
            }
        }
    }

    /** 這個人現在是不是在燃燒彈的灼傷／燃燒狀態（BulletBurn 判斷要不要清掉 TACZ 點的火）。 */
    public static boolean burning(UUID id) { return AFTER.containsKey(id); }

    /** 一局結束／強制結束：火場與灼燒後的燃燒狀態全部清掉（外觀實體由 SpecialWorld.cleanup 移除）。 */
    public static void clearAll() { ZONES.clear(); AFTER.clear(); }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) { ZONES.clear(); AFTER.clear(); }
}
