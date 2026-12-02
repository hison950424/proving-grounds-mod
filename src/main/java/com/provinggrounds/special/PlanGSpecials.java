package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PlayerFlagsPacket;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: PlanGSpecials.java
 * 目的: v0.44.0 計畫書 G 第四章的特殊道具（伺服器端）。批次 2：大頭模式、你的鍵盤進水了、GO TO SLEEP、
 *   震盪聲波彈、盲狙大師、這把槍太重了、清空彈匣、換彈癌發作。
 *   狀態用自訂 MobEffect 表示（到期自動還原；死亡、回合清理時 SpecialWorld.cleanup 再清一次）。
 */
public final class PlanGSpecials {

    private static final int BIG_HEAD_TICKS = 160, KEY_TICKS = 120, SLEEP_TICKS = 140, NO_ADS_TICKS = 160, HEAVY_TICKS = 120;

    /** 外觀旗標（PlayerFlagsPacket）。 */
    public static final int FLAG_BIG_HEAD = 1;

    private static int lastFlagsHash;

    private PlanGSpecials() {}

    static java.util.List<MobEffect> effects() {
        return java.util.List.of(SpecialRegistry.BIG_HEAD.get(), SpecialRegistry.KEY_INVERT.get(), SpecialRegistry.SLEEPY.get(),
            SpecialRegistry.NO_ADS.get(), SpecialRegistry.HEAVY_GUN.get());
    }

    public static boolean use(ServerPlayer p, SpecialType type) {
        ServerLevel level = p.serverLevel();
        switch (type) {
            case BIG_HEAD -> {
                for (LivingEntity t : Targets.around(level, p.position(), 20)) Engines.effect(t, SpecialRegistry.BIG_HEAD.get(), BIG_HEAD_TICKS, 0);
                sound(p, SoundEvents.SLIME_BLOCK_PLACE, 1.2f, 0.6f);
            }
            case KEYBOARD_WET -> {
                LivingEntity t = Targets.nearestEnemy(p, 15); // 沒有敵人也能用，不提示
                if (t != null) {
                    Engines.effect(t, SpecialRegistry.KEY_INVERT.get(), KEY_TICKS, 0);
                    Targets.msg(t, "你的鍵盤進水了！方向全反了", ChatFormatting.YELLOW);
                }
                sound(p, SoundEvents.BUCKET_EMPTY, 1f, 1.4f);
            }
            case GO_TO_SLEEP -> {
                for (LivingEntity t : Targets.around(level, p.position(), 8)) {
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
                if (t != null) {
                    ItemStack gun = t.getMainHandItem();
                    if (GunCompat.gunId(gun) != null) {
                        TaczBot.setLoaded(gun, 0, false);
                        if (t instanceof ServerPlayer sp) sp.inventoryMenu.broadcastChanges();
                        Targets.msg(t, "你媽有告訴你你忘記換彈了嗎", ChatFormatting.RED);
                    }
                }
                sound(p, SoundEvents.DISPENSER_FAIL, 1f, 1.2f);
            }
            case FORCE_RELOAD -> {
                for (LivingEntity t : Targets.around(level, p.position(), 15)) forceReload(t);
                sound(p, SoundEvents.CROSSBOW_LOADING_END, 1.2f, 0.8f);
            }
            default -> { return false; }
        }
        return true;
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 換彈癌發作：手上有槍就強制進入換彈（彈匣滿的先少一發，才會真的播放換彈）。 */
    private static void forceReload(LivingEntity t) {
        ItemStack gun = t.getMainHandItem();
        if (GunCompat.gunId(gun) == null) return;
        int max = GunCompat.magazineSize(gun);
        if (max > 0 && TaczBot.loaded(gun) >= max) TaczBot.setLoaded(gun, max - 1, false);
        if (t instanceof ServerPlayer sp) sp.inventoryMenu.broadcastChanges();
        TaczBot.reload(t);
        Targets.msg(t, "換彈癌發作！", ChatFormatting.RED);
    }

    /** 震盪聲波彈落地：半徑 8 格內所有人耳鳴 5 秒（用閃光彈的耳鳴效果；AI 因此聽不到腳步與槍聲）。 */
    public static void sonicBurst(ServerLevel level, Vec3 at) {
        MobEffect deaf = ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation("lrtactical", "deafened"));
        for (LivingEntity t : Targets.around(level, at, 8)) {
            if (deaf != null) t.addEffect(new MobEffectInstance(deaf, 100, 0, false, false, true));
            else Engines.concuss(t, 100); // 沒有槍械模組：退而求其次用震盪
        }
        level.sendParticles(ParticleTypes.SONIC_BOOM, at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.3, at.z, 40, 3.5, 0.3, 3.5, 0.05);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.5f, 1.3f);
    }

    // ── 每 tick ──────────────────────────────────────────────────────────────

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % 2 == 0) { // 盲狙：把玩家身上殘留的開鏡狀態關掉（AI 在 TaczBot.aim 擋）
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!(p instanceof AiPlayer) && p.hasEffect(SpecialRegistry.NO_ADS.get())) TaczBot.aim(p, false);
            }
        }
        if (now % 5 != 0) return;
        Map<UUID, Integer> flags = new HashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            int f = p.hasEffect(SpecialRegistry.BIG_HEAD.get()) ? FLAG_BIG_HEAD : 0;
            if (f != 0) flags.put(p.getUUID(), f);
        }
        int hash = flags.hashCode();
        if (hash != lastFlagsHash || now % 100 == 0) {
            lastFlagsHash = hash;
            PGNetwork.sendToAll(new PlayerFlagsPacket(flags));
        }
    }

    static void cleanup(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) for (MobEffect e : effects()) p.removeEffect(e);
        lastFlagsHash = 0;
        PGNetwork.sendToAll(new PlayerFlagsPacket(Map.of()));
    }
}
