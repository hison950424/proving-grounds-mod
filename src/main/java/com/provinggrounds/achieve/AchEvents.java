package com.provinggrounds.achieve;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.data.PlayerDataManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.modes.br.ai.AiIds;
import com.provinggrounds.network.AchievementUnlockPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.venue.VenueCombat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import static com.provinggrounds.achieve.AchCatalog.*;

/**
 * 檔案: AchEvents.java
 * 目的: 成就的伺服器端入口（第 35 批）：各模式在事件發生時呼叫這裡，由這裡更新進度、發經驗與通知。
 *   - AI 不記錄自己的成就，但打 AI、被 AI 打都照算。
 *   - 擊殺細節（爆頭、刀、距離、同一顆爆炸物、剩 1 血）以擊倒當下為準（knocked 先記，死透時 killed 才結算；被扶起就 revived 作廢）。
 *   - 某模式沒登記的成就會自動略過，呼叫端不用判斷。
 *   - 結算時離線的人照樣記進度與經驗，只是看不到通知。
 */
public final class AchEvents {

    /** 倒地中的人是怎麼被打倒的。 */
    private static final Map<UUID, Hit> KNOCKED = new HashMap<>();
    /** 每顆爆炸物殺了幾人（只留最近的）。 */
    private static final Map<UUID, Integer> BLASTS = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<UUID, Integer> e) { return size() > 256; }
    };

    private AchEvents() {}

    // ── 進度 ──

    public static void add(UUID id, @Nullable AchMode m, String stat) { update(id, m, stat, s -> s.ach.add(series(m, stat), 1)); }

    public static void set(UUID id, @Nullable AchMode m, String stat, int v) { update(id, m, stat, s -> s.ach.set(series(m, stat), v)); }

    public static void best(UUID id, @Nullable AchMode m, String stat, int v) { update(id, m, stat, s -> s.ach.best(series(m, stat), v)); }

    private static void update(UUID id, @Nullable AchMode m, String stat, Function<PlayerDataManager.PlayerStats, List<Tier>> change) {
        if (m == null || AiIds.isAi(id)) return;
        Series series = series(m, stat);
        if (series == null) return;
        PlayerDataManager data = PlayerDataManager.get();
        List<Tier> fresh = change.apply(data.getStats(id));
        data.markDirty();
        if (fresh.isEmpty()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(id);
        for (Tier t : fresh) {
            ProvingGroundsMod.LOGGER.info("Achievement unlocked: {} {}", id, t.id());
            if (p == null) { data.addXpOffline(id, t.xp()); continue; }
            PGNetwork.sendTo(p, new AchievementUnlockPacket(t.id()));
            p.sendSystemMessage(Component.literal("★ 成就解鎖：").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(t.name()).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                .append(Component.literal("（" + m.title + "・" + series.describe(t) + "）+" + t.xp() + " 經驗").withStyle(ChatFormatting.GRAY)));
            data.addXp(p, t.xp(), false); // 成就經驗不乘競技倍率
        }
    }

    /** 這位玩家現在在哪個模式裡；都不是回傳 null。 */
    @Nullable
    public static AchMode modeOf(ServerPlayer p) {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        if (br.isRunning()) return br.isParticipant(p.getUUID()) ? AchMode.BR : null;
        var arena = ArenaManager.current();
        if (arena != null) return arena.isParticipant(p.getUUID()) ? of(arena.kind()) : null;
        return VenueCombat.inDeathmatch(p) ? AchMode.MINI : null;
    }

    @Nullable
    public static AchMode of(GameManager.GameMode kind) {
        return switch (kind) {
            case BATTLE_ROYALE -> AchMode.BR;
            case TDM -> AchMode.TDM;
            case DOM -> AchMode.DOM;
            case GK -> AchMode.GK;
            default -> null;
        };
    }

    // ── 戰鬥 ──

    public static void knocked(ServerPlayer victim, DamageSource source) { KNOCKED.put(victim.getUUID(), Hit.of(victim, source)); }

    public static void revived(UUID id) { KNOCKED.remove(id); }

    /**
     * 有人死透。killer＝算到擊殺的敵人（沒有就 null；隊友、自己不算）；victim＝null 代表掉線分身被殺。
     * source＝這次死亡的傷害來源，只有沒倒地直接死時才會用到。
     */
    public static void killed(AchMode m, UUID victimId, @Nullable ServerPlayer victim, @Nullable ServerPlayer killer, @Nullable DamageSource source) {
        Hit hit = KNOCKED.remove(victimId);
        if (hit == null && victim != null && source != null) hit = Hit.of(victim, source);
        add(victimId, m, DEATHS);
        add(victimId, m, DEATH_STREAK);
        if (hit != null && hit.self()) add(victimId, m, SELF_BLAST); // 致命一擊是自己打的（就算擊殺算給先前打過他的敵人）
        if (killer == null) return;
        UUID k = killer.getUUID();
        add(k, m, KILLS);
        set(k, m, DEATH_STREAK, 0);
        if (hit == null || !k.equals(hit.attacker())) return; // 別人補掉的：武器細節不算給擊倒者
        if (hit.headshot()) add(k, m, HEADSHOTS);
        if (hit.knife()) add(k, m, KNIFE);
        if (hit.gunDistance() > 0) best(k, m, LONGSHOT, hit.gunDistance());
        if (hit.lastHp()) add(k, m, LAST_HP);
        if (hit.blast() != null && BLASTS.merge(hit.blast(), 1, Integer::sum) == 2) add(k, m, DOUBLE_BLAST);
    }

    /** 被「欸幹你手上有蟑螂」嚇到。 */
    public static void scared(ServerPlayer p) { add(p.getUUID(), modeOf(p), SCARED); }

    // ── 整場結算 ──

    /** 勝場與連勝：贏了 +1，沒贏（含平手、中途退出）連勝歸零。 */
    public static void matchResult(UUID id, @Nullable AchMode m, boolean won) {
        if (won) {
            add(id, m, WINS);
            add(id, m, WIN_STREAK);
        } else {
            set(id, m, WIN_STREAK, 0);
        }
    }

    /** 競技結算：勝場、連勝、零死亡獲勝（倒地後被扶起不算死亡）。 */
    public static void rankedResult(UUID id, AchMode base, boolean won, int deaths) {
        AchMode r = base.ranked();
        matchResult(id, r, won);
        if (won && deaths == 0) add(id, r, FLAWLESS);
    }

    /** 一場結束、強制停止、伺服器關閉：清掉暫存。 */
    public static void clear() {
        KNOCKED.clear();
        BLASTS.clear();
    }
}
