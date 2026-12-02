package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * 檔案: VillagerEffects.java
 * 目的: 特殊道具對村民的行為效果（傷害、緩速、中毒這類原版會自己生效的不用處理）：
 *   定身／伺服器卡了＝走不動（卡了還會照最後方向滑行）、看地板／看天、高敏＝頭亂甩、
 *   暈眩／致盲／干擾類＝亂走、走火＝亂揮手、溜冰＝加速滑行撞牆受傷、過熱＝燙傷、重新跳傘＝丟上高空且不摔傷。
 *   走路速度用暫時性屬性歸零，效果結束就移除（不會寫進存檔）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class VillagerEffects {

    private static final UUID FREEZE = UUID.fromString("5b0e6b8e-9d1a-4b57-9f0b-1c7a3f2d9e03");

    private static final class State {
        long lookUpUntil;
        long skyUntilGround = -1;
        double slide;
        double slideX, slideZ;
        int hot;
    }

    private static final Map<AbstractVillager, State> ACTIVE = new HashMap<>();

    private VillagerEffects() {}

    private static State state(AbstractVillager v) { return ACTIVE.computeIfAbsent(v, k -> new State()); }

    /** 欸你看：抬頭 1.5 秒。 */
    static void lookUp(AbstractVillager v) { state(v).lookUpUntil = v.level().getGameTime() + 30; }

    /** 重新跳傘：丟到高空，落地前不受摔傷。 */
    static void skydive(AbstractVillager v, double x, double baseY, double z) {
        double y = Math.min(baseY + 300, v.level().getMaxBuildHeight() - 2);
        v.stopRiding();
        v.teleportTo(x, y, z);
        state(v).skyUntilGround = v.level().getGameTime() + 20;
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof AbstractVillager v && !v.level().isClientSide && !v.getActiveEffects().isEmpty()) state(v);
    }

    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        if (event.getEntity() instanceof AbstractVillager v) {
            State s = ACTIVE.get(v);
            if (s != null && s.skyUntilGround >= 0) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) return;
        for (AbstractVillager v : new ArrayList<>(ACTIVE.keySet())) {
            State s = ACTIVE.get(v);
            if (s == null) continue;
            if (v.isRemoved() || !v.isAlive() || !(v.level() instanceof ServerLevel level)) {
                ACTIVE.remove(v);
                continue;
            }
            long now = level.getGameTime();
            tick(v, level, s, now);
            if (v.getActiveEffects().isEmpty() && now >= s.lookUpUntil && s.skyUntilGround < 0) {
                freeze(v, false);
                ACTIVE.remove(v);
            }
        }
    }

    private static boolean has(AbstractVillager v, MobEffect e) { return v.hasEffect(e); }

    private static void tick(AbstractVillager v, ServerLevel level, State s, long now) {
        if (s.skyUntilGround >= 0 && now > s.skyUntilGround && (v.onGround() || v.isInWater())) s.skyUntilGround = -1;
        boolean lag = has(v, SpecialRegistry.SERVER_LAG.get());
        boolean floor = has(v, SpecialRegistry.FLOOR_LOCK.get());
        boolean up = now < s.lookUpUntil;
        boolean frozen = lag || floor || up || has(v, SpecialRegistry.ROOTED.get());
        freeze(v, frozen);
        if (frozen) {
            v.getNavigation().stop();
            Vec3 d = lag ? Plan15Specials.lagDrift(v) : Vec3.ZERO;
            v.setDeltaMovement(d.x, v.getDeltaMovement().y, d.z);
            v.hurtMarked = true;
        }
        if (floor) v.setXRot(90);
        else if (up) v.setXRot(-90);
        if (has(v, SpecialRegistry.HYPERSENSE.get())) turn(v, (v.getRandom().nextFloat() - 0.5f) * 140);
        boolean dizzy = has(v, MobEffects.CONFUSION) || has(v, MobEffects.BLINDNESS) || has(v, SpecialRegistry.CONCUSSION.get())
            || has(v, SpecialRegistry.GASSED.get()) || has(v, SpecialRegistry.BRAINWASH.get()) || has(v, SpecialRegistry.PARANOIA.get())
            || has(v, SpecialRegistry.FRIEND_OR_FOE.get()) || has(v, SpecialRegistry.HUD_JAM.get()) || has(v, SpecialRegistry.BLIZZARD.get())
            || has(v, SpecialRegistry.KEY_INVERT.get()) || has(v, SpecialRegistry.SLEEPY.get());
        if (dizzy && !frozen) {
            turn(v, (float) Math.sin(now * 0.5 + v.getId()) * 18);
            if ((now + v.getId()) % 20 == 0) {
                var r = v.getRandom();
                v.getNavigation().moveTo(v.getX() + r.nextInt(9) - 4, v.getY(), v.getZ() + r.nextInt(9) - 4, 0.6);
            }
        }
        if (has(v, SpecialRegistry.MISFIRE.get()) && now % 10 == 0) {
            v.swing(InteractionHand.MAIN_HAND, true);
            level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 0.8f, 1.3f);
        }
        skate(v, s, frozen);
        if (has(v, SpecialRegistry.OVERHEAT.get())) {
            if (++s.hot >= 60 && (s.hot - 60) % 20 == 0) {
                v.hurt(level.damageSources().onFire(), 6f);
                Engines.concuss(v, 40);
                level.sendParticles(ParticleTypes.FLAME, v.getX(), v.getY() + 1.1, v.getZ(), 10, 0.3, 0.3, 0.3, 0.02);
            }
        } else {
            s.hot = 0;
        }
    }

    private static void turn(AbstractVillager v, float degrees) {
        float yaw = v.getYRot() + degrees;
        v.setYRot(yaw);
        v.setYHeadRot(yaw);
        v.setYBodyRot(yaw);
    }

    /** 溜冰鞋：一動就沿著那個方向越滑越快，高速撞牆受傷。 */
    private static void skate(AbstractVillager v, State s, boolean frozen) {
        if (!has(v, SpecialRegistry.ICE_SKATES.get()) || frozen) {
            s.slide = 0;
            return;
        }
        Vec3 m = v.getDeltaMovement();
        if (s.slide > 0 && v.horizontalCollision) {
            if (s.slide >= 0.45) Plan9Specials.onIceSkateCrash(v, (float) s.slide);
            s.slide = 0;
            return;
        }
        if (s.slide == 0) {
            double h = Math.hypot(m.x, m.z);
            if (h < 0.02) return;
            s.slideX = m.x / h;
            s.slideZ = m.z / h;
            s.slide = 0.24;
        } else {
            s.slide = Math.min(1.45, s.slide + 0.014);
        }
        v.setDeltaMovement(s.slideX * s.slide, m.y, s.slideZ * s.slide);
        v.hurtMarked = true;
    }

    private static void freeze(AbstractVillager v, boolean on) {
        AttributeInstance a = v.getAttribute(Attributes.MOVEMENT_SPEED);
        if (a == null) return;
        boolean has = a.getModifier(FREEZE) != null;
        if (on && !has) a.addTransientModifier(new AttributeModifier(FREEZE, "provinggrounds_freeze", -1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
        else if (!on && has) a.removeModifier(FREEZE);
    }

    /** 回合清理（SpecialWorld.cleanup）：身上的特殊道具效果與行為狀態全部清掉。 */
    static void cleanup(AbstractVillager v) {
        for (MobEffect e : new ArrayList<>(v.getActiveEffectsMap().keySet())) {
            var key = net.minecraftforge.registries.ForgeRegistries.MOB_EFFECTS.getKey(e);
            if (key != null && key.getNamespace().equals(ProvingGroundsMod.MOD_ID)) v.removeEffect(e);
        }
        freeze(v, false);
        ACTIVE.remove(v);
    }

    static void reset() { ACTIVE.clear(); }
}
