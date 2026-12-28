package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: BulletBurn.java
 * 目的: 燃燒彈匣（ammo_mod_i）命中後的燃燒（第 8 批）：5 秒、每秒 3 點，傷害走火燒類型來源所以先扣護盾；
 *   連續命中只把計時重設為 5 秒，不疊加、不加速。著火外觀保留（客戶端邊緣橘紅），原版燒傷（每秒 1）在 onAttack 擋掉避免重複計算；
 *   燃燒彈手榴彈的火場與灼燒（item/IncendiaryZones）自己管自己的火，不受影響。
 *   傷害歸屬給射擊者（隊友與自己除外，走 IncendiaryZones.fireSource）。
 * 執行者: 伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class BulletBurn {

    public static final int TICKS = 100;
    public static final int PERIOD = 20;
    public static final float DAMAGE = 3.0f;

    private static final class Burn {
        final LivingEntity victim; @Nullable final UUID owner; long end; long next;
        Burn(LivingEntity v, @Nullable UUID o, long end, long next) { victim = v; owner = o; this.end = end; this.next = next; }
    }
    private static final Map<UUID, Burn> BURNS = new HashMap<>();

    private BulletBurn() {}

    /** 命中：開始或重設燃燒（已經在燒就只把結束時間延到 5 秒後，下一次扣血的時間不變）。 */
    public static void hit(LivingEntity victim, @Nullable ServerPlayer shooter) {
        if (!(victim.level() instanceof ServerLevel level) || !(victim instanceof ServerPlayer)) return;
        long now = level.getServer().getTickCount();
        Burn b = BURNS.get(victim.getUUID());
        if (b == null || b.victim != victim) {
            BURNS.put(victim.getUUID(), new Burn(victim, shooter == null ? null : shooter.getUUID(), now + TICKS, now + PERIOD));
        } else {
            b.end = now + TICKS;
        }
    }

    public static boolean burning(UUID id) { return BURNS.containsKey(id); }

    public static void clearAll() { BURNS.clear(); }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || BURNS.isEmpty()) return;
        long now = e.getServer().getTickCount();
        Iterator<Burn> it = BURNS.values().iterator();
        while (it.hasNext()) {
            Burn b = it.next();
            LivingEntity v = b.victim;
            if (!v.isAlive() || v.isSpectator() || !(v.level() instanceof ServerLevel vl) || b.end <= now
                    || v.isInWater()) { // 死亡、旁觀、到期、泡水熄滅
                it.remove();
                if (v.isAlive() && !com.provinggrounds.item.IncendiaryZones.burning(v.getUUID())) v.clearFire();
                continue;
            }
            // 保持著火外觀（客戶端 ClientFireVignette 畫橘紅邊框），但原版燒傷傷害在 onAttack 擋掉，只算這裡的每秒 3 點
            if (!com.provinggrounds.item.IncendiaryZones.burning(v.getUUID())) v.setSecondsOnFire(2);
            if (now < b.next) continue;
            b.next += PERIOD;
            ServerPlayer owner = b.owner == null ? null : e.getServer().getPlayerList().getPlayer(b.owner);
            v.invulnerableTime = 0;
            v.hurt(com.provinggrounds.item.IncendiaryZones.fireSource(vl, owner, v), DAMAGE);
        }
    }

    /** 燃燒期間擋掉原版燒傷（每秒 1 點），避免跟每秒 3 點重複；站在燃燒彈火場裡時照舊。 */
    @SubscribeEvent
    public static void onAttack(net.minecraftforge.event.entity.living.LivingAttackEvent e) {
        if (BURNS.isEmpty() || !e.getSource().is(net.minecraft.world.damagesource.DamageTypes.ON_FIRE)) return;
        UUID id = e.getEntity().getUUID();
        if (BURNS.containsKey(id) && !com.provinggrounds.item.IncendiaryZones.burning(id)) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) { BURNS.clear(); }
}
