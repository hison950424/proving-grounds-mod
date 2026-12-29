package com.provinggrounds.achieve;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: AchCatalog.java
 * 目的: 模組自製成就的完整清單（第 35 批，純資料，伺服器與客戶端共用，有單測）。
 *   一個系列（Series）＝一個統計值（stat）加上一到十階門檻；統計值達到門檻就解鎖那一階。
 *   十階命名為 3＋3＋3＋1：三個名字各 I～III，第 10 階是專屬名。
 *   系列編號「模式.key」與階級編號「模式.key.第幾階」會寫進存檔：只能新增，不可改名、不可改順序。
 *   加新成就：在下面登記一行，再到遊戲事件發生的地方呼叫 {@link AchEvents}；某模式拿不到的不要登記。
 */
public final class AchCatalog {

    // ── 統計值名稱 ──
    public static final String KILLS = "kills", HEADSHOTS = "headshots", KNIFE = "knife", LONGSHOT = "longshot",
        DOUBLE_BLAST = "double_blast", SELF_BLAST = "self_blast", SCARED = "scared", DEATHS = "deaths", DEATH_STREAK = "death_streak",
        KILL_ASSISTS = "kill_assists", KNOCK_ASSISTS = "knock_assists",
        WINS = "wins", WIN_STREAK = "win_streak", AIRDROPS = "airdrops", MATCH_KILLS = "match_kills", RED_ARMOR = "red_armor",
        ALTAR = "altar", QUICK_DEATH = "quick_death", MVP = "mvp", KILL_STREAK = "kill_streak", LAST_HP = "last_hp",
        CAPTURE_STREAK = "capture_streak", COMEBACK = "comeback", LADDER = "ladder", FLAWLESS = "flawless", HEAL_PACKS = "heal_packs";

    /** 一階：門檻、名稱、解鎖給的經驗。 */
    public record Tier(String id, String name, int goal, int xp) {}

    /** 一個系列。desc 裡的 {n} 會換成門檻數字；hidden＝解鎖前條件顯示 ???（名稱一律看得到）。 */
    public record Series(AchMode mode, String stat, String desc, boolean hidden, List<Tier> tiers) {
        public String id() { return mode.key + "." + stat; }

        public String describe(Tier t) { return desc.replace("{n}", String.format("%,d", t.goal())); }
    }

    /** 查單一階用。 */
    public record Entry(Series series, Tier tier) {}

    private static final int[] KILL_GOALS = { 100, 250, 500, 1000, 2000, 3500, 6000, 10000, 17500, 30000 };
    private static final int[] ASSIST_GOALS = Arrays.stream(KILL_GOALS).map(g -> g / 2).toArray();
    private static final int[] HEAD_GOALS = { 100, 200, 350, 600, 1000, 1600, 2500, 4000, 6500, 10000 };
    private static final int[] KNIFE_GOALS = { 10, 25, 50, 90, 150, 250, 400, 650, 1000, 1600 };
    private static final int[] WIN_GOALS = { 1, 3, 5, 10, 20, 35, 60, 100, 175, 300 };
    private static final int[] PACK_GOALS = { 10, 25, 50, 100, 175, 300, 500, 850, 1400, 2500 };

    /** 十階的經驗：I～IV 100、V 300、VI～IX 200、X 1000。 */
    private static final int[] XP_TEN = { 100, 100, 100, 100, 300, 200, 200, 200, 200, 1000 };
    private static final int[] XP_THREE = { 200, 400, 800 };
    private static final int XP_SINGLE = 200, XP_HIDDEN = 100;
    private static final String[] ROMAN = { "I", "II", "III" };

    private static final Map<String, Series> SERIES = new LinkedHashMap<>();
    private static final Map<String, Entry> TIERS = new LinkedHashMap<>();
    private static final Map<AchMode, List<Series>> BY_MODE = new LinkedHashMap<>();

    static {
        for (AchMode m : AchMode.values()) BY_MODE.put(m, new ArrayList<>());

        // ── 大逃殺 ──
        AchMode m = AchMode.BR;
        ten(m, WINS, "獲勝 {n} 場", WIN_GOALS, "初登王座", "君臨天下", "萬王之王", "永世帝王");
        three(m, WIN_STREAK, "連續獲勝 {n} 場", new int[] { 5, 10, 20 }, "勢如破竹", "不敗傳說", "永恆王朝");
        combat(m);
        three(m, LONGSHOT, "用槍擊殺 {n} 格以外的敵人", new int[] { 150, 200, 250 }, "鷹眼", "千里眼", "天眼");
        three(m, MATCH_KILLS, "單場擊殺 {n} 人", new int[] { 10, 15, 20 }, "戰神", "殺神", "滅世者");
        assists(m);
        ten(m, AIRDROPS, "第一個打開 {n} 個空投箱", WIN_GOALS, "天降橫財", "空投獵人", "天選之人", "天命所歸");
        one(m, RED_ARMOR, "把護甲進化到紅甲", 1, "血色鎧甲");
        one(m, ALTAR, "用靈魂祭壇復活隊友", 1, "初見招魂師");
        common(m, true);
        hidden(m, QUICK_DEATH, "落地後 10 秒內就被打死", 1, "落地成盒");

        // ── 團隊死鬥 ──
        m = AchMode.TDM;
        ten(m, MVP, "拿下 {n} 次全場 MVP（擊殺最多）", WIN_GOALS, "扛霸子", "MVP 收割機", "傳奇扛霸子", "永恆 MVP");
        combat(m);
        three(m, KILL_STREAK, "不死連續擊殺 {n} 人", new int[] { 10, 15, 20 }, "殺紅了眼", "勢不可擋", "天下無雙");
        assists(m);
        common(m, true);
        hidden(m, LAST_HP, "自己只剩 1 血時打倒敵人", 1, "死神點名");

        // ── 佔點 ──
        m = AchMode.DOM;
        three(m, CAPTURE_STREAK, "連續 {n} 個回合成功佔下據點獲勝（可跨場，輸掉回合就歸零）", new int[] { 10, 15, 20 }, "寸土不讓", "固若金湯", "銅牆鐵壁");
        combat(m);
        assists(m);
        one(m, COMEBACK, "落後目標分數的 65% 以上後逆轉獲勝", 1, "力挽狂瀾");
        common(m, true);

        // ── 槍王之王（沒有助攻成就）──
        m = AchMode.GK;
        combat(m);
        one(m, LADDER, "完成所有階段並獲勝", 1, "十八般武藝");
        one(m, FLAWLESS, "零死亡完成所有階段並獲勝", 1, "一鼓作氣");
        common(m, true);

        // ── 迷你死鬥（沒有助攻成就；掉落的特殊道具沒有蟑螂，所以沒有小強剋星）──
        m = AchMode.MINI;
        combat(m);
        three(m, KILL_STREAK, "不死連續擊殺 {n} 人", new int[] { 10, 15, 20 }, "街頭霸王", "街頭梟雄", "街頭傳奇");
        ten(m, HEAL_PACKS, "吃掉 {n} 個補血包", PACK_GOALS, "回春妙手", "藥罐子", "不死之身", "不滅金身");
        common(m, false);

        // ── 競技（三種分開）──
        ranked(AchMode.BR_RANKED, new String[] { "競技新星", "競技強者", "競技宗師", "競技之神" },
            new String[] { "連戰連捷", "所向披靡", "無人能擋" }, "完美王者");
        ranked(AchMode.TDM_RANKED, new String[] { "對決新秀", "對決好手", "對決宗師", "對決之王" },
            new String[] { "乘勝追擊", "銳不可當", "橫掃千軍" }, "完美對決");
        ranked(AchMode.DOM_RANKED, new String[] { "攻堅新兵", "攻堅先鋒", "攻堅名將", "不敗將軍" },
            new String[] { "步步為營", "攻無不克", "戰無不勝" }, "完美攻防");
    }

    private AchCatalog() {}

    // ── 各模式共用的組合 ──

    private static void combat(AchMode m) {
        ten(m, KILLS, "擊殺 {n} 人", KILL_GOALS, "百人斬", "千人屠", "戰場死神", "萬魂之主");
        ten(m, HEADSHOTS, "爆頭擊殺 {n} 人", HEAD_GOALS, "爆頭收藏家", "獵頭者", "爆頭之神", "一槍入魂");
        ten(m, KNIFE, "用刀擊殺 {n} 人", KNIFE_GOALS, "近身肉搏", "刀鋒舞者", "刀聖", "無影刀神");
    }

    private static void assists(AchMode m) {
        ten(m, KILL_ASSISTS, "擊殺助攻 {n} 次", ASSIST_GOALS, "好幫手", "得力副手", "黃金搭檔", "最強綠葉");
        ten(m, KNOCK_ASSISTS, "倒地助攻 {n} 次", ASSIST_GOALS, "推波助瀾", "破防專家", "收網高手", "戰場導演");
    }

    private static void common(AchMode m, boolean cockroach) {
        one(m, DOUBLE_BLAST, "一顆手榴彈（榴彈、火箭彈也算）殺死兩個敵人", 1, "一箭雙鵰");
        hidden(m, SELF_BLAST, "被自己的爆炸物或攻擊道具害死", 1, "自作自受");
        if (cockroach) hidden(m, SCARED, "被「欸幹你手上有蟑螂」嚇到 {n} 次", 5, "小強剋星");
        put(m, DEATHS, "累計死亡 {n} 次", true, new int[] { 100, 1000 }, new int[] { XP_HIDDEN, XP_HIDDEN }, "百折不撓", "不死小強");
        hidden(m, DEATH_STREAK, "連續死亡 {n} 次都沒有擊殺", 5, "出師不利");
    }

    private static void ranked(AchMode m, String[] wins, String[] streak, String flawless) {
        ten(m, WINS, "競技獲勝 {n} 場", WIN_GOALS, wins);
        three(m, WIN_STREAK, "競技連續獲勝 {n} 場", new int[] { 3, 5, 10 }, streak);
        hidden(m, FLAWLESS, "競技零死亡獲勝（倒地後被扶起不算死亡）", 1, flawless);
    }

    // ── 登記 ──

    private static void ten(AchMode m, String stat, String desc, int[] goals, String... names) {
        String[] full = new String[10];
        for (int i = 0; i < 9; i++) full[i] = names[i / 3] + " " + ROMAN[i % 3];
        full[9] = names[3];
        put(m, stat, desc, false, goals, XP_TEN, full);
    }

    private static void three(AchMode m, String stat, String desc, int[] goals, String... names) { put(m, stat, desc, false, goals, XP_THREE, names); }

    private static void one(AchMode m, String stat, String desc, int goal, String name) { put(m, stat, desc, false, new int[] { goal }, new int[] { XP_SINGLE }, name); }

    private static void hidden(AchMode m, String stat, String desc, int goal, String name) { put(m, stat, desc, true, new int[] { goal }, new int[] { XP_HIDDEN }, name); }

    private static void put(AchMode m, String stat, String desc, boolean hidden, int[] goals, int[] xp, String... names) {
        if (goals.length != names.length || goals.length != xp.length) throw new IllegalStateException("成就登記數量不符：" + m.key + "." + stat);
        List<Tier> tiers = new ArrayList<>();
        for (int i = 0; i < goals.length; i++) tiers.add(new Tier(m.key + "." + stat + "." + (i + 1), names[i], goals[i], xp[i]));
        Series s = new Series(m, stat, desc, hidden, List.copyOf(tiers));
        if (SERIES.put(s.id(), s) != null) throw new IllegalStateException("成就重複登記：" + s.id());
        BY_MODE.get(m).add(s);
        for (Tier t : tiers) TIERS.put(t.id(), new Entry(s, t));
    }

    // ── 查詢 ──

    public static List<Series> of(AchMode m) { return BY_MODE.get(m); }

    /** 這個模式沒有這種成就時回傳 null（呼叫端就不用記）。 */
    @Nullable
    public static Series series(AchMode m, String stat) { return SERIES.get(m.key + "." + stat); }

    @Nullable
    public static Entry tier(String id) { return TIERS.get(id); }

    public static java.util.Collection<Entry> all() { return java.util.Collections.unmodifiableCollection(TIERS.values()); }
}
