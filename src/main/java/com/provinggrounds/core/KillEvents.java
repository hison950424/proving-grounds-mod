package com.provinggrounds.core;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.modes.arena.ArenaMode;
import com.provinggrounds.network.KillNoticePacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.world.item.Item;
import com.provinggrounds.venue.Venue;
import com.provinggrounds.venue.VenueManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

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
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class KillEvents {

    public static final int STREAK_ANNOUNCE = 10;

    private static final Map<UUID, Integer> MINIDM_STREAK = new HashMap<>();
    /** 迷你死鬥的助攻紀錄；時鐘用世界時間（game time）。 */
    private static final AssistTracker MINIDM_ASSISTS = new AssistTracker();
    @Nullable private static DamageSource lastSource;
    /** 倒地後才死時，當初把他打倒的特殊道具（ArenaManager 同時記下；沒有就是 null）。 */
    @Nullable private static Item lastDownedSpecial;

    private KillEvents() {}

    /** ArenaManager 在轉交死亡事件前記下傷害來源（判斷爆頭）。 */
    public static void setSource(@Nullable DamageSource source) { lastSource = source; }

    /** ArenaManager 在轉交死亡事件前記下「當初擊倒他的特殊道具」（擊殺圖示用）。 */
    public static void setDownedSpecial(@Nullable Item icon) { lastDownedSpecial = icon; }

    /**
     * 擊殺／倒地通知的武器圖示。特殊道具、手榴彈、燃燒彈造成的就顯示那個物品（手上拿著刀或槍時也一樣，這些不在手上）；
     * 倒地後才死（流血、放棄、被別人補掉；來源不是擊倒者自己的武器攻擊）時，沿用當初擊倒他的物品；其餘照舊顯示手上的東西。
     * @param downedIcon 當初把他打倒的物品（{@link #iconOf} 的結果），沒有或不適用傳 null
     */
    public static ItemStack weaponOf(@Nullable ServerPlayer killer, @Nullable DamageSource src, @Nullable Item downedIcon) {
        if (killer == null) return ItemStack.EMPTY;
        Item t = iconOf(src, killer);
        if (t == null && downedIcon != null && (src == null || src.getEntity() != killer || src.is(DamageTypes.GENERIC_KILL))) {
            t = downedIcon; // 最後一擊不是擊倒者自己用武器打的：照當初擊倒的物品
        }
        return t != null ? new ItemStack(t) : killer.getMainHandItem().copyWithCount(1);
    }

    /** 這次傷害若是特殊道具、手榴彈或燃燒彈造成、且算在 by 頭上，回傳該物品；否則 null（倒地時記下，之後流血死亡也用它）。 */
    @Nullable
    public static Item iconOf(@Nullable DamageSource src, @Nullable ServerPlayer by) {
        if (by == null || src == null) return null;
        if (src instanceof com.provinggrounds.achieve.AttackDamage a) {
            if (src.getEntity() != by && a.user != by) return null;
            if (a.icon != null) return a.icon;
            if (a.type != null) {
                var item = SpecialRegistry.ITEM.get(a.type);
                return item != null ? item.get() : null;
            }
            return null;
        }
        if (src.getEntity() == by && src.getDirectEntity() instanceof com.provinggrounds.item.GrenadeEntity g) return g.getItem().getItem();
        return null;
    }

    /** 擊殺紀錄的旗標（爆頭；大逃殺的擊殺資訊用）。 */
    public static int flagsFor(@Nullable ServerPlayer killer, ServerPlayer victim, @Nullable DamageSource source) {
        if (killer == null) return 0;
        return KillNoticePacket.flags(headshot(victim, source));
    }

    private static boolean headshot(ServerPlayer victim, @Nullable DamageSource source) {
        return source != null && Boolean.TRUE.equals(ArmorEvents.wasHeadshot(victim, source));
    }

    public static void arenaKill(ArenaMode m, @Nullable ServerPlayer killer, @Nullable ArenaMode.ArenaPlayer k,
                                 ServerPlayer victim, ArenaMode.ArenaPlayer v, int lostStreak) {
        boolean hs = killer != null && headshot(victim, lastSource);
        ItemStack weapon = weaponOf(killer, lastSource, lastDownedSpecial);
        String kName = killer != null ? killer.getGameProfile().getName() : "";
        int flags = KillNoticePacket.flags(hs);
        int kColor = k != null ? m.colorOf(k) : 0xFFFFFF;
        for (ServerPlayer p : victim.server.getPlayerList().getPlayers()) {
            if (!m.isParticipant(p.getUUID())) continue;
            PGNetwork.sendTo(p, new KillNoticePacket(true, p == killer, kName, kColor, v.name, m.colorOf(v), weapon, flags, k != null ? k.streak : 0));
        }
        if (lostStreak >= STREAK_ANNOUNCE) announceEnded(victim.server, v.name, lostStreak, kName);
        lastSource = null;
        lastDownedSpecial = null;
    }

    /** 死屍偽裝：假的擊殺紀錄。假擊殺者自己也看得到，但不給擊殺圖示與音效。 */
    public static void arenaFakeKill(ArenaMode m, @Nullable ServerPlayer killer, ServerPlayer victim, int flags) {
        ArenaMode.ArenaPlayer k = killer == null ? null : m.player(killer.getUUID()), v = m.player(victim.getUUID());
        if (v == null) return;
        ItemStack weapon = killer != null ? killer.getMainHandItem().copyWithCount(1) : ItemStack.EMPTY;
        for (ServerPlayer p : victim.server.getPlayerList().getPlayers()) {
            if (!m.isParticipant(p.getUUID())) continue;
            PGNetwork.sendTo(p, new KillNoticePacket(true, false, k == null ? "" : k.name, k == null ? 0xFFFFFF : m.colorOf(k), v.name, m.colorOf(v), weapon, flags, 0));
        }
    }

    /** 掉線分身被殺（計畫書 7 D）：沒有被擊殺者的玩家物件，用名字與隊伍顏色。 */
    public static void arenaKillOffline(ArenaMode m, net.minecraft.server.MinecraftServer server, @Nullable ServerPlayer killer,
                                        @Nullable ArenaMode.ArenaPlayer k, ArenaMode.ArenaPlayer v, int lostStreak, @Nullable DamageSource source) {
        ItemStack weapon = weaponOf(killer, source, null);
        String kName = killer != null ? killer.getGameProfile().getName() : "";
        int kColor = k != null ? m.colorOf(k) : 0xFFFFFF;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!m.isParticipant(p.getUUID())) continue;
            PGNetwork.sendTo(p, new KillNoticePacket(true, p == killer, kName, kColor, v.name, m.colorOf(v), weapon, 0, k != null ? k.streak : 0));
        }
        if (lostStreak >= STREAK_ANNOUNCE) announceEnded(server, v.name, lostStreak, kName);
    }

    /** 大逃殺擊倒：給擊倒者「擊倒」旗幟與專屬破甲擊倒音效。 */
    public static void brKnock(@Nullable ServerPlayer attacker, ServerPlayer victim, @Nullable DamageSource source) {
        if (attacker == null || attacker == victim) return;
        int flags = KillNoticePacket.KNOCK | KillNoticePacket.flags(headshot(victim, source));
        PGNetwork.sendTo(attacker, new KillNoticePacket(false, true, attacker.getGameProfile().getName(), 0xFFFFFF,
            victim.getGameProfile().getName(), 0xFFFFFF, weaponOf(attacker, source, null), flags, 0));
    }

    /** 大逃殺淘汰：只給擊殺者圖示與音效。 */
    public static void brKill(@Nullable ServerPlayer killer, ServerPlayer victim, @Nullable DamageSource source, @Nullable DamageSource weaponSource,
                              @Nullable Item downedType, int streak) {
        if (killer == null) return;
        PGNetwork.sendTo(killer, new KillNoticePacket(false, true, killer.getGameProfile().getName(), 0xFFFFFF,
            victim.getGameProfile().getName(), 0xFFFFFF, weaponOf(killer, weaponSource, downedType), KillNoticePacket.flags(headshot(victim, source)), streak));
    }

    /** 所有模式通用：助攻旗幟與音效（計畫書 10）。 */
    public static void assist(ServerPlayer assister, String victimName) {
        PGNetwork.sendTo(assister, new KillNoticePacket(false, true, assister.getGameProfile().getName(), 0xFFFFFF,
            victimName, 0xFFFFFF, ItemStack.EMPTY, KillNoticePacket.ASSIST, 0));
    }

    /** 倒地助攻提示：只有圖示與音效，獎勵等對方死亡才發。 */
    public static void knockAssist(ServerPlayer assister, String victimName) {
        PGNetwork.sendTo(assister, new KillNoticePacket(false, true, assister.getGameProfile().getName(), 0xFFFFFF,
            victimName, 0xFFFFFF, ItemStack.EMPTY, KillNoticePacket.ASSIST | KillNoticePacket.KNOCK, 0));
    }

    private static void announceEnded(net.minecraft.server.MinecraftServer server, String name, int streak, String by) {
        name = com.provinggrounds.modes.br.ai.AiDifficultyResolver.decorate(name); // AI 名字後附強度標籤
        by = com.provinggrounds.modes.br.ai.AiDifficultyResolver.decorate(by);
        Component msg = Component.literal(name + " 的 " + streak + " 連殺被" + (by.isEmpty() ? "" : " " + by + " ") + "終結了！")
            .withStyle(ChatFormatting.GOLD);
        server.getPlayerList().broadcastSystemMessage(msg, false);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.MASTER, 0.4f, 1.4f);
        }
    }

    // ── 迷你死鬥連殺（D1）──

    private static boolean inMiniDm(ServerPlayer p) {
        Venue v = VenueManager.current(p);
        return v != null && "minidm".equals(v.id());
    }

    @SubscribeEvent
    public static void onMiniDmHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.isCanceled() || event.getAmount() <= 0 || !(event.getEntity() instanceof ServerPlayer victim) || !inMiniDm(victim)) return;
        if (event.getSource().getEntity() instanceof ServerPlayer atk && atk != victim && inMiniDm(atk)) {
            MINIDM_ASSISTS.hit(victim.getUUID(), atk.getUUID(), victim.level().getGameTime());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer victim) || !inMiniDm(victim)) return;
        int lost = MINIDM_STREAK.getOrDefault(victim.getUUID(), 0);
        MINIDM_STREAK.remove(victim.getUUID());
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer k && k != victim && inMiniDm(k) ? k : null;
        int streak = 0;
        if (killer != null) {
            streak = MINIDM_STREAK.merge(killer.getUUID(), 1, Integer::sum);
            boolean hs = headshot(victim, event.getSource());
            ItemStack weapon = weaponOf(killer, event.getSource(), null);
            int flags = KillNoticePacket.flags(hs);
            for (ServerPlayer p : victim.server.getPlayerList().getPlayers()) {
                if (!inMiniDm(p)) continue;
                PGNetwork.sendTo(p, new KillNoticePacket(true, p == killer, killer.getGameProfile().getName(), 0xFFFFFF,
                    victim.getGameProfile().getName(), 0xFFFFFF, weapon, flags, streak));
            }
        }
        com.provinggrounds.achieve.AchEvents.killed(com.provinggrounds.achieve.AchMode.MINI, victim.getUUID(), victim, killer, event.getSource());
        if (killer != null) com.provinggrounds.achieve.AchEvents.best(killer.getUUID(), com.provinggrounds.achieve.AchMode.MINI, com.provinggrounds.achieve.AchCatalog.KILL_STREAK, streak);
        for (UUID id : MINIDM_ASSISTS.death(victim.getUUID(), killer == null ? null : killer.getUUID(), victim.level().getGameTime())) {
            ServerPlayer asst = victim.server.getPlayerList().getPlayer(id);
            if (asst == null || !inMiniDm(asst)) continue;
            assist(asst, victim.getGameProfile().getName());
            com.provinggrounds.venue.VenueCombat.recordAssist(asst);
            com.provinggrounds.data.PlayerDataManager.get().addFreeAssist(asst, com.provinggrounds.events.ModeStatsEvents.MINI_DM);
        }
        if (lost >= STREAK_ANNOUNCE) announceEnded(victim.server, victim.getGameProfile().getName(), lost, killer != null ? killer.getGameProfile().getName() : "");
    }

    /**
     * 其他所有生物（計畫書 6 A5）：玩家殺死任何生物（動物、怪物、訓練假人…）也有擊殺圖示與音效。
     * 玩家被殺時，大逃殺、團隊模式、迷你死鬥已經各自處理，這裡只處理不在這些模式裡的玩家。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAnyDeath(LivingDeathEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer killer) || killer == event.getEntity()) return;
        net.minecraft.world.entity.LivingEntity victim = event.getEntity();
        if (victim instanceof com.provinggrounds.special.entity.DecoyEntity d && d.isBody()) return; // 掉線分身：各模式自己發擊殺提示（計畫書 7 D）
        if (victim instanceof com.provinggrounds.special.entity.BoomMelonEntity) return; // 阿拉花瓜的小村民不算擊殺
        if (victim.getTags().contains(com.provinggrounds.special.ReconSpecials.DRONE_TAG)) return; // 無人機不算擊殺
        if (victim instanceof ServerPlayer vp) {
            if (inMiniDm(vp) || com.provinggrounds.modes.BattleRoyaleMode.get().isParticipant(vp.getUUID())
                || com.provinggrounds.modes.arena.ArenaManager.isParticipant(vp.getUUID())) return;
        }
        PGNetwork.sendTo(killer, new KillNoticePacket(false, true, killer.getGameProfile().getName(), 0xFFFFFF,
            victim.getName().getString(), 0xFFFFFF, weaponOf(killer, event.getSource(), null), 0, 0));
    }

    /** 離開迷你死鬥（換場地、離線）就歸零。 */
    public static void resetMiniDm(UUID id) { MINIDM_STREAK.remove(id); MINIDM_ASSISTS.clear(id); }
}
