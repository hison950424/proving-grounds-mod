package com.provinggrounds.venue;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: VenueCombat.java
 * 目的: 大廳子區域的戰鬥規則（伺服器端，只管沒在大逃殺／團隊模式裡的玩家）。
 *   - 訓練場（ID training 或旗標 practice）：打得中（音效、命中回饋），但傷害歸零、不扣耐久、不吃負面效果。
 *   - 迷你死鬥（旗標 pvp）：照常扣血；死亡不掉東西與經驗、馬上重生，重生後拿回死前的配裝。
 *   - 其他安全區：照舊打不到（VenueManager.onAttack）。
 *   玩家走路換區時，依最近的場地座標（30 格內）更新所在場地。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class VenueCombat {

    private static final double AREA_RADIUS = 30;

    /** 已經叫客戶端「死亡立刻重生」的玩家。 */
    private static final Set<UUID> IMMEDIATE = new HashSet<>();
    /** 迷你死鬥死亡時的背包，重生後還原。 */
    private static final Map<UUID, List<ItemStack>> LOADOUT = new HashMap<>();

    private VenueCombat() {}

    /** 不在任何對局裡（場地規則只管這些人）。 */
    private static boolean free(ServerPlayer p) {
        return !BattleRoyaleMode.get().isParticipant(p.getUUID()) && !ArenaManager.isParticipant(p.getUUID());
    }

    public static boolean inTraining(ServerPlayer p) {
        if (!free(p)) return false;
        Venue v = VenueManager.current(p);
        return v != null && ("training".equals(v.id()) || v.has("practice"));
    }

    /** [AY-08] 大廳／訓練場／跑酷等非 PvP 安全練習場維持摔落無傷，PvP 迷你死鬥與正式對戰模式啟用減半摔傷。 */
    public static boolean isSafePracticeFall(ServerPlayer p) {
        if (!free(p)) return false;
        Venue v = VenueManager.current(p);
        return v == null || !v.has("pvp");
    }

    public static boolean inDeathmatch(ServerPlayer p) {
        if (!free(p)) return false;
        Venue v = VenueManager.current(p);
        return v != null && v.has("pvp");
    }

    /** 兩人在同一個可以互打的區域（訓練場或迷你死鬥）：不看隊伍的友軍誤傷開關。 */
    public static boolean openFire(ServerPlayer a, ServerPlayer b) {
        return (inTraining(a) && inTraining(b)) || (inDeathmatch(a) && inDeathmatch(b));
    }

    private static boolean harmless(DamageSource source) {
        return !source.is(DamageTypes.FELL_OUT_OF_WORLD) && !source.is(DamageTypes.GENERIC_KILL);
    }

    // ── 訓練場：傷害歸零（最先跑，防彈與耐久才不會扣） ──

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHurt(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inTraining(p) && harmless(event.getSource())) event.setAmount(0f);
    }

    /** 保險：有別的處理把傷害加回來時，扣血前再歸零。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer p && inTraining(p) && harmless(event.getSource())) event.setNewDamage(0f);
    }

    private static boolean negative(Holder<MobEffect> effect) {
        return effect.value().getCategory() == MobEffectCategory.HARMFUL;
    }

    /** 訓練場裡不吃閃光、耳鳴、減速、中毒等負面效果。 */
    @SubscribeEvent
    public static void onEffect(MobEffectEvent.Applicable event) {
        if (event.getEntity() instanceof ServerPlayer p && inTraining(p) && negative(event.getEffectInstance().getEffect())) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    // ── 迷你死鬥：不掉落、還原配裝 ──

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || !inDeathmatch(p)) return;
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) items.add(p.getInventory().getItem(i).copy());
        LOADOUT.put(p.getUUID(), items);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inDeathmatch(p)) {
            event.getDrops().clear();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onExperience(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inDeathmatch(p)) event.setCanceled(true);
    }

    /** 要比 VenueManager.onRespawn 晚跑：先傳回場內、給彈藥箱，再還原配裝。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        List<ItemStack> items = LOADOUT.remove(p.getUUID());
        if (items == null || event.isEndConquered() || !inDeathmatch(p)) return;
        for (int i = 0; i < items.size() && i < p.getInventory().getContainerSize(); i++) p.getInventory().setItem(i, items.get(i));
        p.clearFire();
        p.inventoryMenu.broadcastChanges();
    }

    // ── 所在區域與立刻重生 ──

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 10 != 0) return;
        if (!p.isAlive()) return;
        if (free(p) && !p.isSpectator() && p.level() == p.level().getServer().overworld()) {
            Venue near = nearest(p.position());
            if (near != null) VenueManager.setCurrent(p, near);
        }
        if (inTraining(p)) {
            p.clearFire();
            for (MobEffectInstance e : new ArrayList<>(p.getActiveEffects())) {
                if (negative(e.getEffect())) p.removeEffect(e.getEffect());
            }
        }
        boolean want = inDeathmatch(p);
        if (want && IMMEDIATE.add(p.getUUID())) {
            p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, 1f));
        } else if (!want && IMMEDIATE.remove(p.getUUID())) { // 離開：改回伺服器的遊戲規則
            boolean rule = p.level().getGameRules().get(GameRules.IMMEDIATE_RESPAWN);
            p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, rule ? 1f : 0f));
        }
    }

    @Nullable
    private static Venue nearest(Vec3 at) {
        Venue best = null;
        double bestDist = AREA_RADIUS * AREA_RADIUS;
        for (Venue v : VenueManager.venues()) {
            for (Vec3 point : v.points()) {
                double d = at.distanceToSqr(point);
                if (d < bestDist) {
                    bestDist = d;
                    best = v;
                }
            }
        }
        return best;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        IMMEDIATE.remove(event.getEntity().getUUID());
        LOADOUT.remove(event.getEntity().getUUID());
    }
}
