package com.provinggrounds.ui;

import com.provinggrounds.network.StatsLeaderboardPacket;
import com.provinggrounds.network.StatsPersonalPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 檔案: ClientStatsBoard.java
 * 目的: 數據看板的客戶端資料與顯示狀態（計畫書 B5）。
 *   - personal：伺服器送來的自己的數據；leaderboard：附近看板同步來的全服排行。
 *   - 顯示狀態（看個人或排行、排行依什麼排序）只存在這個客戶端，所有看板共用，不存檔；重新登入回到個人數據。
 */
public final class ClientStatsBoard {

    public enum Sort {
        WINS("勝場", Comparator.comparingInt(StatsLeaderboardPacket.Entry::wins)),
        KILLS("擊殺", Comparator.comparingInt(StatsLeaderboardPacket.Entry::kills)),
        KD("K/D", Comparator.comparingDouble(StatsLeaderboardPacket.Entry::kd)),
        LEVEL("等級", Comparator.comparingInt(StatsLeaderboardPacket.Entry::level)),
        ASSISTS("助攻", Comparator.comparingInt(StatsLeaderboardPacket.Entry::assists)),
        RANK_SOLO("競技單排牌位", 0),
        RANK_DUO("競技雙排牌位", 1),
        RANK_TRIO("競技三排牌位", 2),
        RANK_SQUAD("競技四排牌位", 3);

        public final String label;
        final Comparator<StatsLeaderboardPacket.Entry> order;

        /** 排位排行是第幾個排位（0～3）；-1 = 一般排行。 */
        public final int queue;

        Sort(String label, int queue) {
            this.label = label;
            this.queue = queue;
            Comparator<StatsLeaderboardPacket.Entry> asc = Comparator.<StatsLeaderboardPacket.Entry>comparingInt(e -> e.ranks()[queue * 3])
                .thenComparingInt(e -> e.ranks()[queue * 3 + 2]);
            this.order = asc.reversed();
        }

        Sort(String label, Comparator<StatsLeaderboardPacket.Entry> asc) {
            this.queue = -1;
            this.label = label;
            this.order = asc.reversed().thenComparing(Comparator.comparingInt(StatsLeaderboardPacket.Entry::wins).reversed());
        }
    }

    @Nullable private static StatsPersonalPacket personal;
    private static List<StatsLeaderboardPacket.Entry> leaderboard = List.of();
    private static boolean showRanking;
    private static Sort sort = Sort.WINS;
    @Nullable private static List<StatsLeaderboardPacket.Entry> sortedCache;
    private static int version; // 資料或顯示狀態一變就加 1，StatsBoardRenderer 用來決定要不要重組文字

    private ClientStatsBoard() {}

    public static void setPersonal(StatsPersonalPacket p) { personal = p; version++; }

    public static void setLeaderboard(List<StatsLeaderboardPacket.Entry> list) {
        leaderboard = list;
        sortedCache = null;
        version++;
    }

    /** 右鍵看板：切換畫面；蹲下＋右鍵：排行畫面切換排序（在個人畫面時先切到排行）。 */
    public static void onClick(boolean sneak) {
        version++;
        if (sneak && showRanking) {
            sort = Sort.values()[(sort.ordinal() + 1) % Sort.values().length];
            sortedCache = null;
            actionBar("排行依「" + sort.label + "」排序");
        } else {
            showRanking = !showRanking;
            actionBar(showRanking ? "全服排行（蹲下＋右鍵換排序）" : "個人數據");
        }
    }

    private static void actionBar(String s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(s), true);
    }

    @Nullable public static StatsPersonalPacket personal() { return personal; }
    public static int version() { return version; }
    public static boolean showRanking() { return showRanking; }
    public static Sort sort() { return sort; }

    public static List<StatsLeaderboardPacket.Entry> sorted() {
        if (sortedCache == null) {
            List<StatsLeaderboardPacket.Entry> list = new ArrayList<>(leaderboard);
            if (sort.queue >= 0) list.removeIf(e -> e.ranks()[sort.queue * 3 + 1] <= 0); // 排位排行只列打過這個排位的人
            list.sort(sort.order);
            sortedCache = list;
        }
        return sortedCache;
    }

    public static void clear() {
        version++;
        personal = null;
        leaderboard = List.of();
        sortedCache = null;
        showRanking = false;
        sort = Sort.WINS;
    }
}
