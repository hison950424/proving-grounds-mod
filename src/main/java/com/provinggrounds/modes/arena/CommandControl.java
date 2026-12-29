package com.provinggrounds.modes.arena;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.MapMarks;
import com.provinggrounds.modes.br.ai.AiIds;
import com.provinggrounds.network.CommandStatePacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.TeamStatusPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: CommandControl.java
 * 目的: 團隊死鬥、佔點的「AI 指揮」（第 14 批）：誰能指揮哪些 AI、指令內容、控制權轉讓，以及同步給客戶端。
 *   - 開局把每隊的 AI 平均分給同隊真人（輪流發牌；那隊沒有真人就沒有人指揮，AI 自己行動）。沒有控制權的人完全不能下令。
 *   - 真人可以把「自己指揮的全部 AI」交給同隊的另一位真人（{@link #transfer}）。
 *   - 團隊死鬥：指揮者陣亡期間，他的 AI 自己行動（指令作廢，重生後要重下）。
 *   - 佔點：指揮者陣亡時，他的 AI 暫時由「離那隻 AI 最近的存活同隊真人」指揮；同隊真人都陣亡就自己行動；下一回合還原。
 *   - 指令只是「建議」：AI 交戰中或緊急時自己決定（見 modes/br/ai/AiOrders）。做不到的指令由 AI 回報原因。
 *   AI 怎麼執行不在這裡；AI 只問 {@link #orderOf}。槍王之王沒有 AI，這裡不處理。
 * 執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class CommandControl {

    /** 指令種類。id 是封包編號，不可改順序（只能往後加）。 */
    public enum Type {
        FOLLOW("跟我", false),
        HOLD("守這裡", true),
        ATTACK("進攻這裡", true),
        RETREAT("撤退集合", true),
        THROW("投擲物丟這裡", true),
        FREE("自由行動", false);

        public final String label;
        /** 需要準心指到的位置。 */
        public final boolean needsPoint;

        Type(String label, boolean needsPoint) {
            this.label = label;
            this.needsPoint = needsPoint;
        }

        public byte id() { return (byte) ordinal(); }

        @Nullable
        public static Type byId(int id) {
            Type[] all = values();
            return id < 0 || id >= all.length ? null : all[id];
        }
    }

    /** 一道指令。tick＝下令時的伺服器 tick（AI 用來判斷是不是新指令）；commander＝下令的真人。 */
    public record Order(Type type, @Nullable Vec3 point, float yaw, long tick, UUID commander) {}

    /** 目前這一場（只在團隊死鬥、佔點有值）。 */
    @Nullable private static ArenaMode mode;
    /** AI → 原本的指揮者（開局分配、交出指揮權會改；插入順序＝編號順序）。 */
    private static final Map<UUID, UUID> ORIGINAL = new LinkedHashMap<>();
    private static final Map<UUID, Order> ORDERS = new HashMap<>();
    /** 每位玩家上次收到的指揮狀態與隊友列（沒變化就不重送）。 */
    private static final Map<UUID, CommandStatePacket> SENT = new HashMap<>();
    private static final Map<UUID, List<TeamStatusPacket.Entry>> TEAM_SENT = new HashMap<>();
    private static final Map<UUID, Integer> TEAM_SENT_TICK = new HashMap<>();
    private static int syncTick;

    private CommandControl() {}

    // ── 查詢（給 AI 與同步用）────────────────────────────────────────────────

    /** 現在是不是支援指揮的對局（團隊死鬥或佔點，進行中）。 */
    @Nullable
    private static ArenaMode live() {
        ArenaMode m = mode;
        if (m == null || m != ArenaManager.current() || m.isEnding()) return null;
        return m;
    }

    /**
     * 這隻 AI 現在由誰指揮（沒有人＝自己行動）。原指揮者站著就是他；
     * 佔點原指揮者陣亡時換成離這隻 AI 最近的存活同隊真人；團隊死鬥原指揮者陣亡期間沒有人。
     */
    @Nullable
    public static UUID ownerOf(UUID ai) {
        ArenaMode m = live();
        if (m == null) return null;
        UUID orig = ORIGINAL.get(ai);
        if (orig == null) return null;
        if (m.isFighting(orig)) return orig;
        if (m.kind() != GameManager.GameMode.DOM) return null;
        ServerPlayer self = m.server.getPlayerList().getPlayer(ai);
        if (self == null) return null;
        int side = m.sideOf(ai);
        ServerPlayer best = null;
        double bestD = Double.MAX_VALUE;
        for (UUID id : m.players.keySet()) {
            if (id.equals(orig) || AiIds.isAi(id) || m.sideOf(id) != side || !m.isFighting(id)) continue;
            ServerPlayer p = m.server.getPlayerList().getPlayer(id);
            if (p == null || p.level() != self.level()) continue;
            double d = p.distanceToSqr(self);
            if (d < bestD) { bestD = d; best = p; }
        }
        return best == null ? null : best.getUUID();
    }

    /** 這隻 AI 手上有效的指令（沒有、或下令的人已經不是它的指揮者就是 null）。 */
    @Nullable
    public static Order orderOf(UUID ai) {
        Order o = ORDERS.get(ai);
        if (o == null) return null;
        UUID owner = ownerOf(ai);
        return owner != null && owner.equals(o.commander()) ? o : null;
    }

    /** 指令做完或做不到：清掉這隻 AI 的指令（只清自己的）。 */
    public static void finish(UUID ai) { ORDERS.remove(ai); }

    /** 這位真人現在可以指揮的 AI（原本就屬於他的在前，佔點臨時接手的在後；順序就是頭上的編號）。 */
    public static List<UUID> commandable(UUID human) {
        List<UUID> own = new ArrayList<>(), inherited = new ArrayList<>();
        for (Map.Entry<UUID, UUID> e : ORIGINAL.entrySet()) {
            UUID owner = ownerOf(e.getKey());
            if (owner == null || !owner.equals(human)) continue;
            (e.getValue().equals(human) ? own : inherited).add(e.getKey());
        }
        own.addAll(inherited);
        return own;
    }

    private static String nameOf(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p != null ? p.getGameProfile().getName() : "AI";
    }

    // ── 開局、結束 ───────────────────────────────────────────────────────────

    /** ArenaMode.start 在分隊、發裝備之後呼叫：平均分配 AI、清掉舊的地圖標點、告訴每位真人他指揮誰。 */
    static void onStart(ArenaMode m) {
        reset();
        MapMarks.clear(); // 上一場的地圖標點不留到這一場
        if (m.kind() != GameManager.GameMode.TDM && m.kind() != GameManager.GameMode.DOM) return;
        mode = m;
        for (int side : new int[] { ArenaMode.RED, ArenaMode.BLUE }) {
            List<UUID> humans = new ArrayList<>(), ais = new ArrayList<>();
            for (UUID id : m.players.keySet()) {
                if (m.sideOf(id) != side) continue;
                (AiIds.isAi(id) ? ais : humans).add(id);
            }
            if (humans.isEmpty()) continue; // 這隊沒有真人：AI 自己行動
            for (int i = 0; i < ais.size(); i++) ORIGINAL.put(ais.get(i), humans.get(i % humans.size()));
        }
        for (UUID human : new ArrayList<>(m.players.keySet())) {
            if (AiIds.isAi(human)) continue;
            ServerPlayer p = m.server.getPlayerList().getPlayer(human);
            if (p == null) continue;
            List<UUID> mine = commandable(human);
            if (mine.isEmpty()) continue;
            p.sendSystemMessage(Component.literal("【AI 指揮】你負責指揮 " + mine.size() + " 位 AI：" + describe(m.server, mine)
                + "。短按 X 標點，長按 X 開指令輪盤。").withStyle(ChatFormatting.AQUA));
        }
    }

    private static String describe(MinecraftServer server, List<UUID> ais) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ais.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(i + 1).append(" 號 ").append(nameOf(server, ais.get(i)));
        }
        return sb.toString();
    }

    private static void reset() {
        ORIGINAL.clear();
        ORDERS.clear();
        mode = null;
    }

    /** 佔點每回合開始：所有 AI 回到沒有指令的狀態（臨時接手的指揮權自然還原，因為原指揮者又站著了）。 */
    public static void clearOrders() { ORDERS.clear(); }

    /** 有人（真人或 AI）死亡：AI 的指令作廢；真人死亡時他下的指令作廢（重生後要重下）。 */
    public static void onDeath(ServerPlayer victim) {
        if (mode == null) return;
        UUID id = victim.getUUID();
        ORDERS.remove(id);
        ORDERS.values().removeIf(o -> o.commander().equals(id));
    }

    // ── 下令、交出指揮權 ─────────────────────────────────────────────────────

    /** 真人下令。point＝準心位置（不需要位置的指令可為 null）。所有檢查在這裡，客戶端送什麼都不信。 */
    public static void issue(ServerPlayer p, Type type, @Nullable Vec3 point) {
        ArenaMode m = live();
        if (m == null || !m.isParticipant(p.getUUID())) return;
        if (!m.isFighting(p.getUUID()) || ArenaManager.isDowned(p.getUUID())) {
            p.displayClientMessage(Component.literal("現在不能下指令").withStyle(ChatFormatting.RED), true);
            return;
        }
        List<UUID> mine = commandable(p.getUUID());
        if (mine.isEmpty()) {
            p.displayClientMessage(Component.literal("你沒有可以指揮的 AI").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (type.needsPoint && point == null) {
            p.displayClientMessage(Component.literal("沒有瞄準到位置，請對準地面或牆面再下令").withStyle(ChatFormatting.RED), true);
            return;
        }
        long tick = m.server.getTickCount();
        StringBuilder nums = new StringBuilder();
        for (int i = 0; i < mine.size(); i++) {
            UUID ai = mine.get(i);
            if (!m.isFighting(ai)) continue; // 重生中、本回合陣亡的 AI 不收令
            if (type == Type.FREE) ORDERS.remove(ai);
            else ORDERS.put(ai, new Order(type, type.needsPoint ? point : null, p.getYRot(), tick, p.getUUID()));
            if (nums.length() > 0) nums.append("、");
            nums.append(i + 1);
        }
        if (nums.length() == 0) {
            p.displayClientMessage(Component.literal("你的 AI 目前都不能行動").withStyle(ChatFormatting.RED), true);
            return;
        }
        p.displayClientMessage(Component.literal("指令：" + type.label + "（" + nums + " 號）").withStyle(ChatFormatting.AQUA), true);
        syncTick = 0; // 下一個 tick 就同步畫面
    }

    /** 把自己原本指揮的全部 AI 交給同隊真人 to。 */
    public static void transfer(ServerPlayer from, UUID to) {
        ArenaMode m = live();
        if (m == null || from.getUUID().equals(to) || !m.isParticipant(from.getUUID()) || !m.isParticipant(to)
            || AiIds.isAi(to) || m.sideOf(from.getUUID()) != m.sideOf(to)) return;
        ServerPlayer target = m.server.getPlayerList().getPlayer(to);
        if (target == null) {
            from.displayClientMessage(Component.literal("對方不在線上").withStyle(ChatFormatting.RED), true);
            return;
        }
        List<UUID> moved = new ArrayList<>();
        for (Map.Entry<UUID, UUID> e : ORIGINAL.entrySet()) {
            if (e.getValue().equals(from.getUUID())) moved.add(e.getKey());
        }
        if (moved.isEmpty()) {
            from.displayClientMessage(Component.literal("你沒有可以交出的 AI").withStyle(ChatFormatting.RED), true);
            return;
        }
        for (UUID ai : moved) {
            ORIGINAL.put(ai, to);
            ORDERS.remove(ai);
        }
        from.sendSystemMessage(Component.literal("【AI 指揮】你把 " + moved.size() + " 位 AI 交給了 " + target.getGameProfile().getName()).withStyle(ChatFormatting.AQUA));
        List<UUID> now = commandable(to);
        target.sendSystemMessage(Component.literal("【AI 指揮】" + from.getGameProfile().getName() + " 把 " + moved.size() + " 位 AI 交給你，你現在指揮："
            + describe(m.server, now)).withStyle(ChatFormatting.AQUA));
        syncTick = 0;
    }

    /** AI 回報：指令做不到或做完了的原因，告訴它的指揮者（聊天欄，不會被動作列蓋掉）。 */
    public static void report(UUID ai, String message) {
        ArenaMode m = live();
        if (m == null) return;
        UUID owner = ownerOf(ai);
        if (owner == null) return;
        ServerPlayer p = m.server.getPlayerList().getPlayer(owner);
        if (p == null) return;
        List<UUID> mine = commandable(owner);
        int idx = mine.indexOf(ai);
        p.sendSystemMessage(Component.literal("【AI 回報】" + (idx >= 0 ? (idx + 1) + " 號 " : "") + nameOf(m.server, ai) + "：" + message)
            .withStyle(ChatFormatting.YELLOW));
    }

    // ── 同步 ─────────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ArenaMode current = ArenaManager.current();
        if (mode != null && (mode != current || mode.isEnding())) { // 這一場結束了：清掉狀態與標點
            reset();
            MapMarks.clear();
        }
        if (--syncTick > 0) return;
        syncTick = 10;
        MinecraftServer server = event.getServer();
        ArenaMode m = live();
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            if (AiIds.isAi(viewer.getUUID())) continue;
            CommandStatePacket state = m != null && m.isParticipant(viewer.getUUID()) ? stateFor(m, viewer) : CommandStatePacket.NONE;
            CommandStatePacket before = SENT.getOrDefault(viewer.getUUID(), CommandStatePacket.NONE);
            if (!state.equals(before)) {
                SENT.put(viewer.getUUID(), state);
                PGNetwork.sendTo(viewer, state);
            }
            syncTeam(server, m, viewer);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SENT.remove(id);
        TEAM_SENT.remove(id);
        TEAM_SENT_TICK.remove(id);
    }

    private static CommandStatePacket stateFor(ArenaMode m, ServerPlayer viewer) {
        UUID me = viewer.getUUID();
        List<UUID> mine = commandable(me);
        List<CommandStatePacket.Ai> ais = new ArrayList<>();
        for (int i = 0; i < mine.size(); i++) {
            UUID ai = mine.get(i);
            Order o = orderOf(ai);
            Vec3 pt = o == null ? null : o.point();
            ais.add(new CommandStatePacket.Ai(ai, i + 1, nameOf(m.server, ai), o == null ? -1 : o.type().id(), pt != null,
                pt == null ? 0 : Math.round(pt.x * 10) / 10.0, pt == null ? 0 : Math.round(pt.y * 10) / 10.0, pt == null ? 0 : Math.round(pt.z * 10) / 10.0));
        }
        List<CommandStatePacket.Mate> mates = new ArrayList<>();
        for (UUID id : m.players.keySet()) {
            if (id.equals(me) || AiIds.isAi(id) || m.sideOf(id) != m.sideOf(me)) continue;
            mates.add(new CommandStatePacket.Mate(id, nameOf(m.server, id)));
        }
        boolean hasOriginal = ORIGINAL.containsValue(me); // 就算這回合陣亡，也還能把自己的 AI 交出去
        return new CommandStatePacket(true, m.isFighting(me) && !mine.isEmpty(), ais, hasOriginal || !mine.isEmpty() ? mates : List.of(), bounds(m));
    }

    /** 團隊模式大地圖範圍：兩隊重生點與據點外加邊界，至少 160 格見方。 */
    private static List<Double> bounds(ArenaMode m) {
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        List<Vec3> pts = new ArrayList<>(m.activeArena.redSpawns());
        pts.addAll(m.activeArena.blueSpawns());
        pts.addAll(m.activeArena.supplyChests());
        for (var dp : m.activeArena.domPoints()) {
            pts.add(dp.center().add(dp.radius(), 0, dp.radius()));
            pts.add(dp.center().add(-dp.radius(), 0, -dp.radius()));
        }
        for (Vec3 v : pts) {
            minX = Math.min(minX, v.x); maxX = Math.max(maxX, v.x);
            minZ = Math.min(minZ, v.z); maxZ = Math.max(maxZ, v.z);
        }
        if (minX > maxX) return List.of();
        double pad = 48;
        minX -= pad; minZ -= pad; maxX += pad; maxZ += pad;
        if (maxX - minX < 160) { double c = (minX + maxX) / 2; minX = c - 80; maxX = c + 80; }
        if (maxZ - minZ < 160) { double c = (minZ + maxZ) / 2; minZ = c - 80; maxZ = c + 80; }
        return List.of((double) Math.floor(minX), (double) Math.floor(minZ), (double) Math.ceil(maxX), (double) Math.ceil(maxZ));
    }

    /** 團隊模式隊友血量護甲（同大逃殺的 TeamStatusPacket；沒變化不重送，每 100 tick 補送一次）。 */
    private static void syncTeam(MinecraftServer server, @Nullable ArenaMode m, ServerPlayer viewer) {
        UUID me = viewer.getUUID();
        List<TeamStatusPacket.Entry> list = new ArrayList<>();
        if (m != null && m.isParticipant(me)) {
            List<UUID> mine = commandable(me);
            for (UUID id : m.players.keySet()) {
                if (id.equals(me) || m.sideOf(id) != m.sideOf(me)) continue;
                ServerPlayer sp = server.getPlayerList().getPlayer(id);
                byte state;
                float hp = 0, maxHp = 0, shield = 0, shieldMax = 0;
                byte tier = 0;
                if (sp == null) {
                    state = TeamStatusPacket.OFFLINE;
                } else if (ArenaManager.isDowned(id)) {
                    state = TeamStatusPacket.DOWNED;
                } else if (!m.isFighting(id)) {
                    state = TeamStatusPacket.DEAD;
                } else {
                    state = TeamStatusPacket.ALIVE;
                }
                if (sp != null && state != TeamStatusPacket.DEAD) {
                    hp = sp.getHealth();
                    maxHp = sp.getMaxHealth();
                    ItemStack chest = sp.getItemBySlot(EquipmentSlot.CHEST);
                    shieldMax = (float) EvoShieldSystem.maxShield(chest);
                    shield = (float) EvoShieldSystem.getShield(chest);
                    tier = (byte) EvoShieldSystem.tierOf(chest).level;
                }
                int cmd = mine.indexOf(id) + 1; // 0＝不是我指揮的
                list.add(new TeamStatusPacket.Entry(m.sideIndex(id), nameOf(server, id), Math.round(hp), Math.round(maxHp),
                    Math.round(shield), Math.round(shieldMax), tier, state, cmd));
            }
            list.sort(java.util.Comparator.comparingInt(TeamStatusPacket.Entry::number));
        }
        List<TeamStatusPacket.Entry> before = TEAM_SENT.get(me);
        int now = server.getTickCount();
        int last = TEAM_SENT_TICK.getOrDefault(me, -1000);
        boolean same = (before == null ? List.<TeamStatusPacket.Entry>of() : before).equals(list);
        if (same && (list.isEmpty() || now - last < 100)) return;
        TEAM_SENT.put(me, list);
        TEAM_SENT_TICK.put(me, now);
        PGNetwork.sendTo(viewer, new TeamStatusPacket(list));
    }
}
