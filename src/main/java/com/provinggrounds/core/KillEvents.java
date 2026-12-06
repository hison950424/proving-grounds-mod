package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.modes.arena.ArenaMode;
import com.provinggrounds.network.KillNoticePacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.venue.Venue;
import com.provinggrounds.venue.VenueManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: KillEvents.java
 * 目的: 擊殺提示與連殺（計畫書 5 的 D1、E3；伺服器端）。
 *   - 團隊死鬥／佔點／槍王之王：ArenaMode.handleDeath 呼叫 arenaKill（擊殺紀錄給全部參賽者、圖示與音效給擊殺者）。
 *   - 大逃殺：BattleRoyaleMode 淘汰時呼叫 brKill（只給擊殺者圖示與音效；擊殺紀錄沿用大逃殺自己的）。
 *   - 迷你死鬥（場地 minidm）：這裡自己聽死亡事件，記錄每人連殺；死亡時連殺 ≥ 10 → 全服聊天欄公告＋音效，然後歸零。
 *   公告一律用聊天欄小字，不用畫面中央標題（A1）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class KillEvents {

    public static final int STREAK_ANNOUNCE = 10;

    private record TimedStreak(long lastMs, int streak) {}

    private static final Map<UUID, Integer> MINIDM_STREAK = new HashMap<>();
    private static final Map<UUID, TimedStreak> TIMED_BANNER_STREAK = new HashMap<>();
    private static final Map<UUID, Map<UUID, Long>> MINIDM_DAMAGERS = new HashMap<>();
    @Nullable private static DamageSource lastSource;

    private KillEvents() {}

    /** ArenaManager 在轉交死亡事件前記下傷害來源（判斷爆頭與致死來源）。 */
    public static void setSource(@Nullable DamageSource source) { lastSource = source; }

    /** 取得並推進非大逃殺模式「8 秒制」連殺數。 */
    public static int advanceTimedStreak(@Nullable ServerPlayer killer) {
        if (killer == null) return 1;
        long now = System.currentTimeMillis();
        TimedStreak prev = TIMED_BANNER_STREAK.get(killer.getUUID());
        int next = KillBannerLogic.nextTimedStreak(prev == null ? 0L : prev.lastMs(), now, prev == null ? 0 : prev.streak());
        TIMED_BANNER_STREAK.put(killer.getUUID(), new TimedStreak(now, next));
        return next;
    }

    public static void resetTimedStreak(@Nullable UUID id) {
        if (id != null) TIMED_BANNER_STREAK.remove(id);
    }

    /** 擊殺紀錄的旗標（含爆頭／近戰／投擲物／特殊道具）。 */
    public static int flagsFor(@Nullable ServerPlayer killer, ServerPlayer victim, @Nullable DamageSource source) {
        if (killer == null) return 0;
        var res = KillSourceResolver.resolve(killer, source, null);
        return KillNoticePacket.flags(headshot(victim, source)) | res.extraFlags();
    }

    private static boolean headshot(ServerPlayer victim, @Nullable DamageSource source) {
        return source != null && Boolean.TRUE.equals(ArmorEvents.wasHeadshot(victim, source));
    }

    public static void arenaKill(ArenaMode m, @Nullable ServerPlayer killer, @Nullable ArenaMode.ArenaPlayer k,
                                 ServerPlayer victim, ArenaMode.ArenaPlayer v, int lostStreak) {
        resetTimedStreak(victim.getUUID());
        DamageSource src = lastSource;
        boolean hs = killer != null && headshot(victim, src);
        var res = KillSourceResolver.resolve(killer, src, null);
        String kName = killer != null ? killer.getGameProfile().name() : "";
        int flags = KillNoticePacket.flags(hs) | res.extraFlags();
        int bannerStreak = killer != null && k != null ? advanceTimedStreak(killer) : 0;
        int kColor = k != null ? m.colorOf(k) : 0xFFFFFF;
        for (ServerPlayer p : victim.level().getServer().getPlayerList().getPlayers()) {
            if (!m.isParticipant(p.getUUID())) continue;
            PGNetwork.sendTo(p, new KillNoticePacket(true, p == killer, kName, kColor, v.name, m.colorOf(v),
                res.weaponIcon(), res.label(), flags, bannerStreak));
        }
        if (lostStreak >= STREAK_ANNOUNCE) announceEnded(victim.level().getServer(), v.name, lostStreak, kName);
        lastSource = null;
    }

    /** 掉線分身被殺（計畫書 7 D）：沒有被擊殺者的玩家物件，用名字與隊伍顏色。 */
    public static void arenaKillOffline(ArenaMode m, net.minecraft.server.MinecraftServer server, @Nullable ServerPlayer killer,
                                        @Nullable ArenaMode.ArenaPlayer k, ArenaMode.ArenaPlayer v, int lostStreak) {
        resetTimedStreak(v.id);
        var res = KillSourceResolver.resolve(killer, null, null);
        String kName = killer != null ? killer.getGameProfile().name() : "";
        int bannerStreak = killer != null && k != null ? advanceTimedStreak(killer) : 0;
        int kColor = k != null ? m.colorOf(k) : 0xFFFFFF;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!m.isParticipant(p.getUUID())) continue;
            PGNetwork.sendTo(p, new KillNoticePacket(true, p == killer, kName, kColor, v.name, m.colorOf(v),
                res.weaponIcon(), res.label(), res.extraFlags(), bannerStreak));
        }
        if (lostStreak >= STREAK_ANNOUNCE) announceEnded(server, v.name, lostStreak, kName);
    }

    /** 大逃殺擊倒：給擊倒者「擊倒」旗幟與專屬破甲擊倒音效。 */
    public static void brKnock(@Nullable ServerPlayer attacker, ServerPlayer victim, @Nullable DamageSource source) {
        if (attacker == null || attacker == victim) return;
        var res = KillSourceResolver.resolve(attacker, source, null);
        int flags = KillNoticePacket.KNOCK | KillNoticePacket.flags(headshot(victim, source)) | res.extraFlags();
        PGNetwork.sendTo(attacker, new KillNoticePacket(false, true, attacker.getGameProfile().name(), 0xFFFFFF,
            victim.getGameProfile().name(), 0xFFFFFF, res.weaponIcon(), res.label(), flags, 0));
    }

    /** 大逃殺淘汰：只給擊殺者一命制連殺旗幟與音效。 */
    public static void brKill(@Nullable ServerPlayer killer, ServerPlayer victim, @Nullable DamageSource source, int streak) {
        if (killer == null) return;
        var res = KillSourceResolver.resolve(killer, source, null);
        int flags = KillNoticePacket.flags(headshot(victim, source)) | res.extraFlags();
        PGNetwork.sendTo(killer, new KillNoticePacket(false, true, killer.getGameProfile().name(), 0xFFFFFF,
            victim.getGameProfile().name(), 0xFFFFFF, res.weaponIcon(), res.label(), flags, Math.max(1, streak)));
    }

    /** 所有模式通用：助攻旗幟與音效（計畫書 10）。 */
    public static void assist(ServerPlayer assister, String victimName) {
        PGNetwork.sendTo(assister, new KillNoticePacket(false, true, assister.getGameProfile().name(), 0xFFFFFF,
            victimName, 0xFFFFFF, ItemStack.EMPTY, KillNoticePacket.ASSIST, 0));
    }

    private static void announceEnded(net.minecraft.server.MinecraftServer server, String name, int streak, String by) {
        name = com.provinggrounds.modes.br.ai.AiDifficultyResolver.decorate(name); // 計畫書 N：AI 名字後附強度標籤
        by = com.provinggrounds.modes.br.ai.AiDifficultyResolver.decorate(by);
        Component msg = Component.literal(name + " 的 " + streak + " 連殺被" + (by.isEmpty() ? "" : " " + by + " ") + "終結了！")
            .withStyle(ChatFormatting.GOLD);
        server.getPlayerList().broadcastSystemMessage(msg, false);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PgServerCompat.playNotify(p, SoundEvents.RAID_HORN.value(), SoundSource.MASTER, 0.4f, 1.4f);
        }
    }

    // ── 迷你死鬥連殺（D1）──

    private static boolean inMiniDm(ServerPlayer p) {
        Venue v = VenueManager.current(p);
        return v != null && "minidm".equals(v.id());
    }

    @SubscribeEvent
    public static void onMiniDmHurt(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event) {
        if (event.isCanceled() || event.getAmount() <= 0 || !(event.getEntity() instanceof ServerPlayer victim) || !inMiniDm(victim)) return;
        if (event.getSource().getEntity() instanceof ServerPlayer atk && atk != victim && inMiniDm(atk)) {
            MINIDM_DAMAGERS.computeIfAbsent(victim.getUUID(), k -> new HashMap<>()).put(atk.getUUID(), victim.level().getGameTime());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer victim) || !inMiniDm(victim)) return;
        int lost = MINIDM_STREAK.getOrDefault(victim.getUUID(), 0);
        MINIDM_STREAK.remove(victim.getUUID());
        Map<UUID, Long> dmgs = MINIDM_DAMAGERS.remove(victim.getUUID());
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer k && k != victim && inMiniDm(k) ? k : null;
        int streak = 0;
        if (killer != null) {
            streak = MINIDM_STREAK.merge(killer.getUUID(), 1, Integer::sum);
            int bannerStreak = advanceTimedStreak(killer);
            boolean hs = headshot(victim, event.getSource());
            var res = KillSourceResolver.resolve(killer, event.getSource(), null);
            int flags = KillNoticePacket.flags(hs) | res.extraFlags();
            for (ServerPlayer p : victim.level().getServer().getPlayerList().getPlayers()) {
                if (!inMiniDm(p)) continue;
                PGNetwork.sendTo(p, new KillNoticePacket(true, p == killer, killer.getGameProfile().name(), 0xFFFFFF,
                    victim.getGameProfile().name(), 0xFFFFFF, res.weaponIcon(), res.label(), flags, bannerStreak));
            }
            if (dmgs != null) {
                long now = victim.level().getGameTime();
                for (Map.Entry<UUID, Long> en : dmgs.entrySet()) {
                    if (en.getKey().equals(killer.getUUID()) || now - en.getValue() > 300) continue;
                    ServerPlayer asst = victim.level().getServer().getPlayerList().getPlayer(en.getKey());
                    if (asst != null && inMiniDm(asst)) assist(asst, victim.getGameProfile().name());
                }
            }
        }
        if (lost >= STREAK_ANNOUNCE) announceEnded(victim.level().getServer(), victim.getGameProfile().name(), lost, killer != null ? killer.getGameProfile().name() : "");
    }

    /**
     * 其他所有生物（計畫書 6 A5）：玩家殺死任何生物（動物、怪物、訓練假人…）也有擊殺圖示與音效。
     * 玩家被殺時，大逃殺、團隊模式、迷你死鬥已經各自處理，這裡只處理不在這些模式裡的玩家。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAnyDeath(LivingDeathEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide()) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer killer) || killer == event.getEntity()) return;
        net.minecraft.world.entity.LivingEntity victim = event.getEntity();
        if (victim instanceof com.provinggrounds.special.entity.BoomMelonEntity) return; // 阿拉花瓜的小村民：不計擊殺、不播音效與旗幟
        if (victim instanceof com.provinggrounds.special.entity.DecoyEntity d && d.isBody()) return; // 掉線分身：各模式自己發擊殺提示（計畫書 7 D）
        if (victim instanceof ServerPlayer vp) {
            if (inMiniDm(vp) || com.provinggrounds.modes.BattleRoyaleMode.get().isParticipant(vp.getUUID())
                || com.provinggrounds.modes.arena.ArenaManager.isParticipant(vp.getUUID())) return;
        }
        int bannerStreak = advanceTimedStreak(killer);
        var res = KillSourceResolver.resolve(killer, event.getSource(), null);
        PGNetwork.sendTo(killer, new KillNoticePacket(false, true, killer.getGameProfile().name(), 0xFFFFFF,
            victim.getName().getString(), 0xFFFFFF, res.weaponIcon(), res.label(), res.extraFlags(), bannerStreak));
    }

    /** 離開迷你死鬥（換場地、離線）就歸零。 */
    public static void resetMiniDm(UUID id) {
        MINIDM_STREAK.remove(id);
        MINIDM_DAMAGERS.remove(id);
        TIMED_BANNER_STREAK.remove(id);
    }

    @SubscribeEvent
    public static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        resetMiniDm(id);
        EvoShieldSystem.resetPlayer(id);
        com.provinggrounds.item.ArmorBatteryItem.clearPlayerState(id);
    }
}
