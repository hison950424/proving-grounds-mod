package com.provinggrounds.item;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.special.NewSpecials;
import com.provinggrounds.special.Targets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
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
    public static final float DAMAGE = 2.0f;
    /** 腳比落點高超過這個高度（格）＝站在高處，火不往高處燒；比落點低最多算到 -3 格（往低處燒）。 */
    public static final double MAX_RISE = 0.6, MAX_DROP = 3.0;

    private record Zone(ServerLevel level, Vec3 c, @Nullable UUID owner, long end) {}
    private static final List<Zone> ZONES = new ArrayList<>();

    private IncendiaryZones() {}

    public static void start(ServerLevel level, Vec3 at, @Nullable ServerPlayer owner) {
        ZONES.add(new Zone(level, at, owner == null ? null : owner.getUUID(), level.getServer().getTickCount() + DURATION));
    }

    /** AI 用：腳下是不是（或快要踩進）火場。 */
    public static boolean inside(ServerPlayer p, double margin) {
        for (Zone z : ZONES) {
            if (z.level == p.serverLevel() && p.getY() <= z.c.y + MAX_RISE && p.getY() >= z.c.y - MAX_DROP
                && Math.hypot(p.getX() - z.c.x, p.getZ() - z.c.z) <= RADIUS + margin) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || ZONES.isEmpty()) return;
        long now = e.getServer().getTickCount();
        ZONES.removeIf(z -> z.end <= now || z.level.getBlockState(net.minecraft.core.BlockPos.containing(z.c.x, z.c.y + 0.3, z.c.z)).getFluidState().is(net.minecraft.tags.FluidTags.WATER));
        for (Zone z : new ArrayList<>(ZONES)) {
            long left = z.end - now;
            if (left % 10 != 0) continue;
            if (left % 20 == 0) z.level.playSound(null, z.c.x, z.c.y, z.c.z, net.minecraft.sounds.SoundEvents.FIRE_AMBIENT, net.minecraft.sounds.SoundSource.BLOCKS, 2.5f, 0.9f + z.level.random.nextFloat() * 0.2f); // 劈啪燃燒聲
            ServerPlayer owner = z.owner == null ? null : e.getServer().getPlayerList().getPlayer(z.owner);
            for (LivingEntity t : Targets.all(z.level)) {
                if (Math.hypot(t.getX() - z.c.x, t.getZ() - z.c.z) > RADIUS || t.getY() < z.c.y - MAX_DROP || t.getY() > z.c.y + MAX_RISE) continue;
                Vec3 mid = t.position().add(0, t.getBbHeight() * 0.5, 0);
                var hit = z.level.clip(new ClipContext(z.c.add(0, 0.4, 0), mid, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, t));
                if (hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceToSqr(mid) > 0.8) continue; // 隔牆不燒
                t.invulnerableTime = 0;
                t.hurt(NewSpecials.sourceFor(z.level, owner, t), DAMAGE);
                t.setSecondsOnFire(2);
            }
        }
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) { ZONES.clear(); }
}
