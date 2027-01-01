package com.provinggrounds.modes.arena;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.achieve.AchCatalog;
import com.provinggrounds.achieve.AchEvents;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.data.PlayerDataManager;
import com.provinggrounds.modes.br.RespawnKit;
import com.provinggrounds.network.ArenaStatePacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: ArenaMode.java
 * 目的: 團隊死鬥、佔點、槍王之王共用的對戰框架（機制模組化：共用的事放這裡，規則放子類別）。
 *   - 參賽者名單、隊伍、職業、金錢（取代舊版的 gd656killicon 分數）、轉帳
 *   - UI 商店購買（只能在自己的基地）、基地範圍、防蹲點羊毛
 *   - 重生、補消耗品、無限彈藥箱、丟東西自動撿回
 *   - 每 10 tick 同步 HUD（{@link ArenaStatePacket}）、比賽結束與還原
 * 執行者：伺服器（ArenaManager 每 tick 呼叫 tick()）。
 */
public abstract class ArenaMode {

    public static final int RED = 1, BLUE = 2;
    private static final UUID HEALTH_MOD = UUID.fromString("2f6b1c84-9d3e-4a57-b0c2-71e5d8a9f314");
    private static final UUID CLASS_SPEED_MOD = UUID.fromString("8a4c2f91-7b3d-4e65-a12c-5d9e0f4b8c22");

    /** 一位參賽者的對戰資料。 */
    public static final class ArenaPlayer {
        public final UUID id;
        public final String name;
        public int team;           // 1 紅、2 藍；槍王之王用 TeamManager 的隊伍編號（0 = 孤狼）
        public String teamKey;     // 槍王之王的進度鍵（孤狼每人一個）
        public ArenaClass cls = ArenaClass.FREELANCER;
        public int money, kills, deaths;
        public long lastTransferTick = -100000;
        public int respawnKitTicks = -1;  // 重生後幾 tick 發裝備
        public boolean alive = true;       // 佔點：本回合還活著
        public int stillTicks;             // 哨兵：蹲著不動的 tick 數
        public int pointEarn;              // 佔點：本回合佔點收入
        @Nullable public Vec3 lastPos;
        // 計畫書 5
        @Nullable public Vec3 deathPos;     // 死亡位置（重生倒數時在這裡旁觀）
        public int respawnAt = -1;          // 倒數結束的 tick；-1 = 沒在倒數
        public int protectUntil;            // 重生保護到哪個 tick
        public int campTicks;               // 在敵方重生區裡待了幾 tick
        public int offlineSince = -1;       // 掉線的 tick；-1 = 在線
        public int streak;                  // 連殺數
        public int assists;                 // 本場擊殺助攻（結算寫進累計數據）
        public int knockAssists;            // 本場倒地助攻（倒地當下記，被拉起也不收回）
        public float damage;                // 本場對敵方造成的傷害
        // 計畫書 9：九大職業計時與團隊死鬥特殊道具累計
        public int reconSec, supportSec;    // 偵察兵 20 秒掃描、支援兵 30 秒補投擲物
        @Nullable public UUID watchId;      // 競技：陣亡等待重生時正在看的隊友
        @Nullable public Vec3 lockPos;      // 競技：沒有隊友可看時，釘在這個位置
        public int tdmSpecialHalfCharges;   // 團隊死鬥特殊道具充能（半格為單位：擊殺 +2、助攻 +1，滿 4 = 2 格給予 1 個並歸零）

        ArenaPlayer(UUID id, String name) { this.id = id; this.name = name; }
    }

    /** HUD 上的一行分數。 */
    public record ScoreLine(int color, String label, int value, int target, String extra) {}

    protected final MinecraftServer server;
    protected final ServerLevel level;
    protected final ArenaConfig cfg = PGConfig.SERVER.arena;
    protected final ArenaMapRegistry.ActiveArena activeArena;
    protected final Map<UUID, ArenaPlayer> players = new LinkedHashMap<>();
    /** 助攻紀錄（所有模式同一套規則，見 AssistTracker）；時鐘用 ticks。 */
    protected final com.provinggrounds.core.AssistTracker assistLog = new com.provinggrounds.core.AssistTracker();
    protected int ticks;
    private int endTicks = -1;
    /** 團隊模式倒地（計畫書 7 E）：開關在大廳設定，開局時設好。 */
    public boolean downedEnabled;
    /** 正在處理的這次死亡的傷害來源（ArenaManager 設定，成就用）。 */
    @Nullable net.minecraft.world.damagesource.DamageSource deathSource;
    /** 競技對局（ArenaManager.start 在開局前設好）：人數必須相同、關特殊道具、強制倒地、等待重生只能看隊友、結算更新排位。 */
    public boolean competitive;
    /** 競技：因掉線過久被移出比賽的人（結算時一樣記敗場）。 */
    private final List<ArenaPlayer> removedPlayers = new ArrayList<>();
    public final ArenaDowned downed = new ArenaDowned(this);
    private boolean savedKeepInventory, savedImmediateRespawn;

    protected ArenaMode(MinecraftServer server) {
        this.server = server;
        this.level = server.overworld();
        this.activeArena = ArenaMapRegistry.get(server).active(cfg);
    }

    protected List<BlockPos[]> arenaBarriers() {
        return activeArena.barriers();
    }

    protected List<Vec3> arenaGkSpawns() {
        return activeArena.gkSpawns();
    }

    // ── 子類別要提供的規則 ─────────────────────────────────────────────────

    public abstract GameManager.GameMode kind();
    public abstract String title();
    /** 開局（玩家已經加入、傳送前）。 */
    protected abstract void onStart();
    /** 每 tick（比賽進行中）。 */
    protected abstract void tickRules();
    /** 有人擊殺了別人（隊友誤殺、自殺不會呼叫）。 */
    protected abstract void onKill(ServerPlayer killer, ArenaPlayer k, ServerPlayer victim, ArenaPlayer v);
    /** 有人死了（先於 onKill）。 */
    protected void onDeath(ServerPlayer victim, ArenaPlayer v) {}
    /** 有人擊倒敵人（開啟倒地時，給予擊殺獎金的 25%）。 */
    protected void onKnock(ServerPlayer attacker, ArenaPlayer ap, String victimName) {}
    /** 重生後（已傳送）：預設發職業消耗品。 */
    protected void onRespawned(ServerPlayer p, ArenaPlayer ap) {}
    /** 重生點。 */
    protected abstract Vec3 spawnOf(ArenaPlayer ap);
    /** HUD：標題下面的分數。 */
    protected abstract List<ScoreLine> scoreLines(ArenaPlayer viewer);
    /** HUD：計時（秒，-1 = 不顯示）與它的說明。 */
    protected int timerSeconds() { return -1; }
    protected String timerLabel() { return ""; }
    /** HUD：額外一行（例如佔點進度）。 */
    protected String statusLine(ArenaPlayer viewer) { return ""; }

    public boolean usesShop() { return true; }
    public boolean usesClasses() { return true; }
    /** 有沒有紅藍基地（基地內快速回血）。 */
    protected boolean hasBases() { return usesShop(); }
    /** 扶起倒地隊友要幾秒。 */
    protected double reviveSeconds() { return cfg.arenaReviveSeconds.get(); }
    /** 開局標題下面的提示。 */
    protected String startHint() { return usesShop() ? "在基地裡按 M 打開商店" : "擊殺敵人升級武器"; }
    protected boolean keepInventory() { return true; }
    /**
     * 能不能丟東西。預設（團隊死鬥）：槍、近戰、投擲物、補品（繃帶、治療針）、護甲、擊退盾、背包、彈藥箱不能丟，
     * 其餘（配件、護甲電池、散裝彈藥等）可以丟給隊友。特殊道具不走這裡：丟出即銷毀（ArenaManager.onToss）。
     */
    protected boolean allowToss(ItemStack stack) {
        if (stack.isEmpty()) return false;
        switch (com.provinggrounds.modes.br.HotbarRules.kind(stack)) {
            case LARGE, PISTOL, MELEE, THROWABLE, HEALING, SHIELD, BACKPACK, SPECIAL -> { return false; }
            default -> { }
        }
        if (stack.getItem() instanceof net.minecraft.world.item.ArmorItem) return false;
        ItemStack box = RespawnKit.parse(cfg.ammoBox.get());
        return box.isEmpty() || !matches(stack, box);
    }
    /** 金錢上限（0 = 沒有上限）。 */
    protected int moneyCap() { return 0; }
    /** 開局金錢。 */
    protected int startMoney() { return cfg.startMoney.get(); }
    /** 特殊道具可以丟在地上讓人撿（預設丟出即銷毀；佔點可以）。 */
    public boolean specialsDroppable() { return false; }
    /** 掉線分身被殺後本人回來：各模式處理身上的東西（佔點收進墓碑）。 */
    protected void onDeadBodyLogin(ServerPlayer p, ArenaPlayer ap) {}
    /** 現在能不能買東西（另外還要在基地裡）。 */
    protected boolean shopOpen() { return true; }
    /** 開局前 10 秒選角／選特殊道具期間（團隊死鬥開局準備、佔點第一回合準備）。 */
    public boolean loadoutOpen() { return false; }

    // ── 開局 ────────────────────────────────────────────────────────────────

    /** 開局。回傳錯誤訊息，成功回傳 null。 */
    @Nullable
    public final String start(List<ServerPlayer> participants) {
        if (participants.isEmpty()) return "沒有參賽者。";
        if (competitive) {
            String err = balanceError(participants);
            if (err != null) return err;
        }
        assignTeams(participants);
        GameRules rules = server.getGameRules();
        savedKeepInventory = rules.getBoolean(GameRules.RULE_KEEPINVENTORY);
        savedImmediateRespawn = rules.getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN);
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(keepInventory(), server);
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, server);
        GameManager.get().startGame(kind());
        TeamManager.get().syncVanillaTeams(server, participants);
        com.provinggrounds.special.SpecialWorld.cleanup(server); // 上一場留下的特殊道具效果（地雷、煙霧、領域…）先清掉
        beginBlockLedger();
        for (ServerPlayer p : participants) com.provinggrounds.core.ScreenCloser.closeAll(p); // 開局強制關閉所有人的介面
        for (ServerPlayer p : participants) {
            ArenaPlayer ap = players.get(p.getUUID());
            GameManager.get().addPlayer(p);
            com.provinggrounds.venue.VenueManager.leave(p);
            com.provinggrounds.special.KnockbackShield.restore(p);
            ap.money = startMoney();
            if (p.isPassenger()) p.stopRiding();
            p.getInventory().clearContent();
            AmmoReserve.reset(p); // 備彈記錄歸零（上一場的槍不算發過）
            com.provinggrounds.special.SpecialSlot.clear(p); // 大廳留下來的特殊物品不帶進比賽
            p.removeAllEffects();
            p.setGameMode(GameType.ADVENTURE);
            p.setCamera(p);
        }
        onStart();
        for (ServerPlayer p : participants) {
            ArenaPlayer ap = players.get(p.getUUID());
            prepare(p, ap, true);
            // 取消團隊模式套用大逃殺移動速度（跳躍規則仍於 BRMovement.onJump 保留）
            com.provinggrounds.modes.br.BRMovement.remove(p);
            teleport(p, spawnOf(ap));
            giveStartSpecial(p);
        }
        CommandControl.onStart(this); // 團隊死鬥、佔點：AI 平均分給真人指揮、清掉舊地圖標點
        syncHud(); // 立即同步一次，讓開局 10 秒選角介面馬上彈出
        if (competitive) announceRank(participants);
        broadcastTitle(Component.literal(displayTitle()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
            Component.literal(loadoutOpen() ? "準備期間 10 秒：請選擇職業" + (com.provinggrounds.special.SpecialConfig.enabledSafe() ? "與特殊道具" : "")
                : startHint()).withStyle(ChatFormatting.YELLOW), 60);
        playAll(SoundEvents.WITHER_SPAWN, 0.5f, 0.5f);
        ProvingGroundsMod.LOGGER.info("Arena {} started with {} players", kind(), participants.size());
        return null;
    }

    /** 競技開局前的人數檢查：已選紅藍隊的真人各自計算，沒選隊的真人與 AI 開局時會補到人少的那隊。 */
    @Nullable
    private String balanceError(List<ServerPlayer> participants) {
        TeamManager tm = TeamManager.get();
        int red = 0, blue = 0, free = 0;
        for (ServerPlayer p : participants) {
            int t = com.provinggrounds.modes.br.ai.AiIds.isAi(p.getUUID()) ? -1 : tm.getTeam(p).map(x -> x.id).orElse(-1);
            if (t == RED) red++; else if (t == BLUE) blue++; else free++;
        }
        return com.provinggrounds.core.CompetitiveRules.teamBalanceError(red, blue, free);
    }

    /** 這個模式的排位（沒有排位的模式回傳 null）。 */
    @Nullable
    protected com.provinggrounds.modes.br.RankSystem.Track rankTrack() {
        return switch (kind()) {
            case TDM -> com.provinggrounds.modes.br.RankSystem.Track.TDM;
            case DOM -> com.provinggrounds.modes.br.RankSystem.Track.DOM;
            default -> null;
        };
    }

    public boolean isCompetitive() { return competitive; }

    /** HUD 與開局標題用的名稱（競技加標記）。 */
    protected String displayTitle() { return competitive ? "【競技】" + title() : title(); }

    /** 競技開局：告訴每位真人目前的段位。 */
    private void announceRank(List<ServerPlayer> participants) {
        var track = rankTrack();
        if (track == null) return;
        for (ServerPlayer p : participants) {
            if (com.provinggrounds.modes.br.ai.AiIds.isAi(p.getUUID())) continue;
            var rs = PlayerDataManager.get().getStats(p).rank(track);
            p.sendSystemMessage(Component.literal("[競技排位・" + track.displayName + "] 你的段位：" + rs.tier().displayName + "（" + rs.rp + " RP）")
                .withStyle(rs.tier().color));
        }
    }

    /** 分隊：預設紅藍兩隊（已在紅藍隊的人不動，其他人補到人少的那隊）。槍王之王覆寫。 */
    protected void assignTeams(List<ServerPlayer> participants) {
        TeamManager tm = TeamManager.get();
        List<ServerPlayer> rest = new ArrayList<>();
        int red = 0, blue = 0;
        for (ServerPlayer p : participants) {
            ArenaPlayer ap = new ArenaPlayer(p.getUUID(), p.getGameProfile().getName());
            if (usesClasses()) ap.cls = com.provinggrounds.core.LobbyManager.get().chosenClass(p.getUUID()); // 大廳預選的職業（計畫書 6 C1）
            players.put(p.getUUID(), ap);
            int t = tm.getTeam(p).map(x -> x.id).orElse(-1);
            if (t == RED) red++;
            else if (t == BLUE) blue++;
            else rest.add(p);
        }
        Collections.shuffle(rest);
        for (ServerPlayer p : rest) {
            int t = red <= blue ? RED : BLUE;
            if (t == RED) red++; else blue++;
            tm.assignTeam(p, TeamManager.Team.of(t));
        }
        for (ServerPlayer p : participants) {
            ArenaPlayer ap = players.get(p.getUUID());
            ap.team = tm.getTeam(p).map(x -> x.id).orElse(RED);
            ap.teamKey = "team:" + ap.team;
        }
    }

    /** 職業屬性、起始槍（first 或換職業時）、消耗品、彈藥箱、補血。 */
    protected void prepare(ServerPlayer p, ArenaPlayer ap, boolean giveGun) {
        applyHealth(p, usesClasses() ? ap.cls.maxHealth : 100);
        clearAutoRegen(p); // 第 8 批：所有模式取消自然回血（不再給再生與飽和效果）
        if (usesClasses()) {
            if (giveGun) giveStarterPistol(p, ap);
            refillConsumables(p, ap, false);
            refillTeamHeals(p, false);
        }
        if (!equipKit(p, ap)) {
            if (giveGun) ensureOneBattery(p);
        }
        AmmoReserve.tick(p, com.provinggrounds.modes.br.ai.AiManager.get(p.getUUID()) != null); // 有限備彈：新槍發一份（取代無限彈藥箱）
        com.provinggrounds.core.EvoShieldSystem.repairAllFull(p); // 開局、重生、換職業：身上護甲的護盾補滿
        p.setHealth(p.getMaxHealth());
    }

    /** 開局與每次重生換上整套固定裝備（團隊死鬥）。回傳 false = 這個模式沒有固定裝備。 */
    protected boolean equipKit(ServerPlayer p, ArenaPlayer ap) { return false; }

    private static void ensureOneBattery(ServerPlayer p) {
        net.minecraft.world.item.Item bat = com.provinggrounds.registry.PGBlocks.ARMOR_BATTERY.get();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(bat)) return;
        }
        ItemStack stack = new ItemStack(bat, 1);
        com.provinggrounds.modes.br.HotbarRules.insert(p, stack);
        if (!stack.isEmpty()) inv.add(stack);
    }

    /**
     * 發初始手槍到第 3 格（手槍專用格）。身上已經有同一把、或第 3 格已經是槍時不發
     * （佔點開局會先後呼叫兩次，以前因此拿到兩把）。第 3 格是近戰武器時把它移到其他格。
     */
    protected void giveStarterPistol(ServerPlayer p, ArenaPlayer ap) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            net.minecraft.resources.ResourceLocation id = GunCompat.gunId(inv.getItem(i));
            if (id != null && id.toString().equals(ap.cls.gun)) return;
        }
        int slot = com.provinggrounds.modes.br.HotbarRules.PISTOL;
        ItemStack there = inv.getItem(slot);
        if (GunCompat.gunId(there) != null) return;
        ItemStack gun = GunCompat.createLoadedGun(new net.minecraft.resources.ResourceLocation(ap.cls.gun), ap.cls.fireMode);
        if (gun.isEmpty()) return;
        inv.setItem(slot, gun);
        if (!there.isEmpty()) give(p, there);
    }

    // ── 補品上限 ──

    /** 團隊模式身上最多幾個醫療補品。 */
    public static final int MAX_TEAM_HEALS = 4;

    private static boolean isHeal(ItemStack s) {
        return !s.isEmpty() && com.provinggrounds.modes.br.HotbarRules.kind(s) == com.provinggrounds.modes.br.HotbarRules.Kind.HEALING;
    }

    protected static int countHeals(ServerPlayer p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (isHeal(inv.getItem(i))) n += inv.getItem(i).getCount();
        return n;
    }

    protected int maxHeals() { return MAX_TEAM_HEALS; }

    /** 超過上限的補品銷毀（從背包後面開始扣，第 4 格最後扣）並提示。 */
    private void limitHeals(ServerPlayer p) {
        int extra = countHeals(p) - maxHeals();
        if (extra <= 0) return;
        Inventory inv = p.getInventory();
        for (int i = inv.getContainerSize() - 1; i >= 0 && extra > 0; i--) {
            if (i == com.provinggrounds.modes.br.HotbarRules.HEAL || !isHeal(inv.getItem(i))) continue;
            int take = Math.min(extra, inv.getItem(i).getCount());
            inv.getItem(i).shrink(take);
            extra -= take;
        }
        ItemStack main = inv.getItem(com.provinggrounds.modes.br.HotbarRules.HEAL);
        if (extra > 0 && isHeal(main)) main.shrink(Math.min(extra, main.getCount()));
        p.inventoryMenu.broadcastChanges();
        p.displayClientMessage(Component.literal("補品最多攜帶 " + maxHeals() + " 個，多的已銷毀").withStyle(ChatFormatting.YELLOW), true);
    }

    /** 團隊模式補品（計畫書 10）：兩個 AI-2 急救包。limit = 超過 2 個時收回多的（佔點每回合重置）。 */
    protected void refillTeamHeals(ServerPlayer p, boolean limit) {
        if (!usesClasses() || p == null || !p.isAlive()) return;
        ItemStack tpl = RespawnKit.parse(ArenaClass.Kits.AI2_MEDKIT);
        if (tpl.isEmpty()) return;
        int want = ArenaClass.Kits.TEAM_HEAL_COUNT;
        int have = count(p, tpl);
        if (have < want) {
            for (int i = 0; i < want - have; i++) give(p, tpl.copy());
        } else if (limit && have > want) {
            remove(p, tpl, have - want);
        }
    }

    /** 記錄敵方對 victim 造成傷害（ArenaManager.onHurt 呼叫），作為助攻依據。 */
    public void recordDamage(ServerPlayer victim, ServerPlayer attacker, float amount) {
        if (victim == attacker || endTicks >= 0) return;
        ArenaPlayer vp = players.get(victim.getUUID());
        ArenaPlayer ap = players.get(attacker.getUUID());
        if (vp == null || ap == null || sameSide(vp, ap)) return;
        assistLog.hit(victim.getUUID(), attacker.getUUID(), ticks);
        ap.damage += Math.min(amount, victim.getHealth() + victim.getAbsorptionAmount());
    }

    /** 打在護盾上的傷害（EvoShieldSystem 呼叫）：登記助攻並全額計入傷害。 */
    public void recordShieldDamage(ServerPlayer victim, ServerPlayer attacker, float amount) {
        if (victim == attacker || endTicks >= 0) return;
        ArenaPlayer vp = players.get(victim.getUUID()), ap = players.get(attacker.getUUID());
        if (vp == null || ap == null || sameSide(vp, ap)) return;
        assistLog.hit(victim.getUUID(), attacker.getUUID(), ticks);
        ap.damage += amount;
    }

    /** 有人倒地：記倒地助攻（只有戰績與提示，獎勵等死亡時才發）。 */
    void onKnocked(ArenaPlayer v, @Nullable UUID downer) {
        for (UUID aid : assistLog.knock(v.id, downer, ticks)) {
            ArenaPlayer aap = players.get(aid);
            if (aap == null) continue;
            aap.knockAssists++;
            AchEvents.add(aid, AchEvents.of(kind()), AchCatalog.KNOCK_ASSISTS);
            ServerPlayer asst = server.getPlayerList().getPlayer(aid);
            if (asst != null) {
                com.provinggrounds.core.KillEvents.knockAssist(asst, v.name);
                AmmoReserve.add(asst); // 倒地助攻補一份備彈
            }
        }
    }

    /** 結算擊殺助攻（規則見 AssistTracker）：每次死亡每人一次，獎勵只在這裡發。沒有擊殺者（摔死、自殺）也照算。 */
    private void awardAssists(UUID victimId, String victimName, @Nullable ServerPlayer killer) {
        for (UUID aid : assistLog.death(victimId, killer == null ? null : killer.getUUID(), ticks)) {
            ServerPlayer asst = server.getPlayerList().getPlayer(aid);
            if (asst == null || !players.containsKey(aid)) continue;
            PlayerDataManager.get().addAssist(asst);
            com.provinggrounds.core.KillEvents.assist(asst, victimName);
            AmmoReserve.add(asst); // 擊殺助攻補一份備彈
            ArenaPlayer aap = players.get(aid);
            if (aap != null) {
                aap.assists++;
                AchEvents.add(aid, AchEvents.of(kind()), AchCatalog.KILL_ASSISTS);
                onAssist(asst, aap, victimName);
                if (kind() == GameManager.GameMode.TDM && com.provinggrounds.special.SpecialConfig.enabledSafe()) {
                    addTdmSpecialCharge(asst, aap, 1); // 助攻充能 +0.5 格
                }
            }
            if (usesClasses() && asst.isAlive() && !asst.isSpectator()) {
                refillTeamHeals(asst, false);
            }
        }
    }

    /** 助攻時各模式可覆寫發放減半收入。 */
    protected void onAssist(ServerPlayer assister, ArenaPlayer ap, String victimName) {}

    protected static void applyHealth(ServerPlayer p, double max) {
        AttributeInstance attr = p.getAttribute(Attributes.MAX_HEALTH);
        if (attr == null) return;
        attr.removeModifier(HEALTH_MOD);
        double extra = max - attr.getBaseValue();
        if (extra != 0) attr.addTransientModifier(new AttributeModifier(HEALTH_MOD, "pg_arena_health", extra, AttributeModifier.Operation.ADDITION));
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    /** 職業的固有消耗品：沒有就補 1 個；limit = 超過 1 個時收回多的（佔點）。 */
    protected void refillConsumables(ServerPlayer p, ArenaPlayer ap, boolean limit) {
        for (String spec : ap.cls.consumables) {
            ItemStack template = RespawnKit.parse(spec);
            if (template.isEmpty()) continue;
            int have = count(p, template);
            if (have == 0) {
                if (!template.is(com.provinggrounds.modes.br.HotbarRules.THROWABLE) || countThrowables(p) < maxThrowables(ap)) {
                    give(p, template.copy());
                }
            } else if (limit && have > 1) {
                remove(p, template, have - 1);
            }
        }
    }

    /** 團隊模式投擲物攜帶上限：一般職業 3 個、支援兵 4 個。 */
    public static int maxThrowables(@Nullable ArenaPlayer ap) {
        return ap != null && ap.cls == ArenaClass.SUPPORT ? 4 : 3;
    }

    /** 計算玩家身上目前攜帶的投擲物總數。 */
    public static int countThrowables(ServerPlayer p) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(com.provinggrounds.modes.br.HotbarRules.THROWABLE)) n += s.getCount();
        }
        return n;
    }

    /** 清空玩家身上的所有投擲物（支援兵陣亡時呼叫，避免囤雷）。 */
    public static void clearThrowables(ServerPlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.is(com.provinggrounds.modes.br.HotbarRules.THROWABLE)) inv.setItem(i, ItemStack.EMPTY);
        }
    }

    /** 若未達該職業投擲物上限，給予 1 顆隨機投擲物；成功回傳 true。 */
    protected boolean giveRandomThrowable(ServerPlayer p, ArenaPlayer ap) {
        if (countThrowables(p) >= maxThrowables(ap)) return false;
        List<String> pool = ArenaClass.Kits.SUPPORT_THROWABLES;
        String tid = pool.get(level.random.nextInt(pool.size()));
        ItemStack stack = RespawnKit.parse(ArenaClass.Kits.throwable(tid));
        if (stack.isEmpty()) return false;
        give(p, stack);
        return true;
    }

    /** 支援兵重生／開局補給：只給 1 顆隨機投擲物（遵守上限 4 個）。 */
    protected void giveSupportRespawnThrowable(ServerPlayer p, ArenaPlayer ap) {
        if (usesClasses() && ap != null && ap.cls == ArenaClass.SUPPORT) {
            giveRandomThrowable(p, ap);
        }
    }

    /** 狙擊手發育加速：擊殺／助攻／擊倒金錢 +30%。 */
    protected int sniperBonus(ArenaPlayer ap, int base) {
        return usesClasses() && ap != null && ap.cls == ArenaClass.SNIPER
            ? (int) Math.round(base * 1.30)
            : base;
    }

    // ── 每 tick ─────────────────────────────────────────────────────────────

    public final void tick() {
        ticks++;
        if (endTicks >= 0) {
            if (--endTicks <= 0) finish();
            else if (ticks % 10 == 0) syncHud();
            return;
        }
        if (GameManager.get().getState() == GameManager.GameState.END) { // 參賽者全部離線
            endMatch(Component.literal("沒有參賽者了"), Set.of());
            return;
        }
        if (ticks % 20 == 0) removeTimedOut();
        if (competitive && ticks % 5 == 0) lockSpectators();
        if (downedEnabled) downed.tick();
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap.respawnAt > 0) {
                if (ticks >= ap.respawnAt) { ap.respawnAt = -1; doRespawn(p, ap); }
                else if (ticks % 10 == 0) p.displayClientMessage(Component.literal((ap.respawnAt - ticks + 19) / 20 + " 秒後重生").withStyle(ChatFormatting.GRAY), true);
                continue;
            }
            if (ticks % 10 == 3 && com.provinggrounds.modes.br.ai.AiManager.get(p.getUUID()) != null) aiPrepare(p); // AI 買東西、按準備
            if (ap.respawnKitTicks > 0 && --ap.respawnKitTicks == 0) {
                ap.respawnKitTicks = -1;
                onRespawned(p, ap);
            }
            if (ticks % 10 == 0 && usesAntiCamp() && cfg.antiCamp.get() && p.gameMode.getGameModeForPlayer() == GameType.ADVENTURE && p.isAlive()) antiCamp(p, ap);
            if (usesClasses() && p.isAlive() && !p.isSpectator()) refreshClassSpeed(p, ap);
            if (ticks % 5 == 0 && p.isAlive() && !p.isSpectator()) limitHeals(p);
            if (ticks % 20 == 0 && p.isAlive() && !p.isSpectator()) {
                AmmoReserve.tick(p, com.provinggrounds.modes.br.ai.AiManager.get(p.getUUID()) != null);
                if (usesClasses()) classPassive(p, ap);
            }
        }
        tickRules();
        if (ticks % 10 == 0) syncHud();
    }

    /** 職業移動速度加成（每 tick 更新，支援刺客拔刀 +30%、突擊兵 +20%、偵察兵 +10%、重裝兵 -15%）。 */
    private void refreshClassSpeed(ServerPlayer p, ArenaPlayer ap) {
        AttributeInstance attr = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        double want = ap.cls.speedBonus;
        if (ap.cls.meleeSpeedBonus != 0 && com.provinggrounds.events.MeleeDrawSpeed.drawn(p)) {
            want += ap.cls.meleeSpeedBonus;
        }
        AttributeModifier cur = attr.getModifier(CLASS_SPEED_MOD);
        if (Math.abs(want) < 1e-6) {
            if (cur != null) attr.removeModifier(CLASS_SPEED_MOD);
            return;
        }
        if (cur != null && Math.abs(cur.getAmount() - want) < 1e-6) return;
        attr.removeModifier(CLASS_SPEED_MOD);
        attr.addTransientModifier(new AttributeModifier(CLASS_SPEED_MOD, "pg_class_speed", want, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    /** 職業被動（每秒；計畫書 9 重製）。 */
    private void classPassive(ServerPlayer p, ArenaPlayer ap) {
        if (loadoutOpen()) return; // 開局選角準備期不觸發掃描與補給
        switch (ap.cls) {
            case RECON -> {
                // 偵察兵：每 15 秒發光最近的敵人 1 秒（自己與同隊可見）
                if (++ap.reconSec >= 15) {
                    ap.reconSec = 0;
                    ServerPlayer nearest = null;
                    double best = Double.MAX_VALUE;
                    for (ServerPlayer o : online()) {
                        ArenaPlayer oa = players.get(o.getUUID());
                        if (oa == null || sameSide(ap, oa) || !o.isAlive() || o.isSpectator()) continue;
                        if (kind() == GameManager.GameMode.DOM && !oa.alive) continue;
                        double d = o.distanceToSqr(p);
                        if (d < best) { best = d; nearest = o; }
                    }
                    if (nearest != null) {
                        com.provinggrounds.special.GlowManager.add(nearest, com.provinggrounds.special.GlowManager.Audience.TEAM, p, true, 1.0, false);
                        p.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.3f, 1.8f);
                    }
                }
            }
            case SUPPORT -> {
                // 支援兵：每 20 秒給予自己 1 隨機投擲物（上限 4）＋1 醫療用品；給予 6 格內隊友 1 隨機投擲物（上限 3）或 1 醫療用品
                if (++ap.supportSec >= 20) {
                    ap.supportSec = 0;
                    ItemStack medTpl = RespawnKit.parse(ArenaClass.Kits.AI2_MEDKIT);
                    // 自己：1 隨機投擲物（未達上限）＋ 1 醫療用品
                    boolean selfThrow = giveRandomThrowable(p, ap);
                    boolean selfMed = !medTpl.isEmpty() && countHeals(p) < MAX_TEAM_HEALS;
                    if (selfMed) give(p, medTpl.copy());
                    p.displayClientMessage(Component.literal("[支援兵] 補給" + (selfThrow ? " 1 隨機投擲物" : "（投擲物已達上限）")
                        + (selfMed ? "＋1 醫療用品" : "（補品已滿）")).withStyle(ChatFormatting.AQUA), true);
                    p.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4f, 1.2f);

                    // 6 格內其他隊友：隨機給 1 投擲物（未達 3 個上限）或 1 醫療用品
                    for (ServerPlayer mate : online()) {
                        ArenaPlayer ma = players.get(mate.getUUID());
                        if (mate == p || ma == null || !sameSide(ap, ma) || !mate.isAlive() || mate.isSpectator()) continue;
                        if (mate.distanceToSqr(p) > 36.0) continue; // 6 格內
                        boolean healFull = countHeals(mate) >= MAX_TEAM_HEALS; // 補品滿了只給投擲物
                        boolean wantThrow = healFull || level.random.nextBoolean();
                        boolean gaveThrow = wantThrow && giveRandomThrowable(mate, ma);
                        if (gaveThrow) {
                            mate.displayClientMessage(Component.literal("[支援兵] 補給一顆隨機投擲物").withStyle(ChatFormatting.AQUA), true);
                            mate.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4f, 1.2f);
                        } else if (!healFull && !medTpl.isEmpty()) {
                            give(mate, medTpl.copy());
                            mate.displayClientMessage(Component.literal("[支援兵] 補給一個醫療用品").withStyle(ChatFormatting.AQUA), true);
                            mate.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4f, 1.2f);
                        }
                    }
                }
            }
            case MEDIC -> {
                // 醫護兵：身邊 6 格內的隊友每秒回 2 HP
                for (ServerPlayer mate : online()) {
                    ArenaPlayer ma = players.get(mate.getUUID());
                    if (mate == p || ma == null || !sameSide(ap, ma) || !mate.isAlive() || mate.isSpectator()) continue;
                    if (downedEnabled && downed.isDowned(mate.getUUID())) continue;
                    if (mate.distanceToSqr(p) <= 36.0 && mate.getHealth() < mate.getMaxHealth()) {
                        mate.heal(2f);
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART, mate.getX(), mate.getY() + 1.8, mate.getZ(), 1, 0.2, 0.1, 0.2, 0);
                    }
                }
            }
            default -> {}
        }
    }

    /**
     * 防蹲點（計畫書 5 的 H2；每 10 tick 一次）：和敵方重生點的水平距離（平方比較，不掃方塊）在範圍內 →
     * 先警告 anti_camp_warn 秒，之後每秒受傷（start、start+step、…，上限 max），並緩速、發光；離開就歸零。
     */
    private void antiCamp(ServerPlayer p, ArenaPlayer ap) {
        if (!inEnemySpawn(p, ap)) { ap.campTicks = 0; return; }
        ap.campTicks += 10;
        int warn = cfg.antiCampWarn.get() * 20;
        if (ap.campTicks <= warn) {
            int left = (warn - ap.campTicks + 19) / 20 + 1;
            p.displayClientMessage(Component.literal("敵方重生區！" + left + " 秒後開始受傷").withStyle(ChatFormatting.RED), true);
            return;
        }
        int after = ap.campTicks - warn; // 10、20、30…
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 2, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.GLOWING, 30, 0, false, false, true));
        if ((after - 10) % 20 != 0) return; // 每秒一次
        int n = (after - 10) / 20;
        int dmg = Math.min(cfg.antiCampMax.get(), cfg.antiCampStart.get() + cfg.antiCampStep.get() * n);
        p.displayClientMessage(Component.literal("離開敵方重生區！-" + dmg).withStyle(ChatFormatting.RED), true);
        p.hurt(p.damageSources().magic(), dmg);
    }

    /** 在敵方任一個重生點的防蹲點範圍內（依場地設定為圓形或紅藍各自獨立四邊方形；高度差 16 格內以涵蓋二樓／高台）。 */
    public boolean inEnemySpawn(ServerPlayer p, ArenaPlayer ap) {
        return inCampOf(ap.team == RED ? BLUE : (ap.team == BLUE ? RED : 0), p.getX(), p.getY(), p.getZ());
    }

    /** 這個位置在 campTeam 那一隊的重生區（防蹲點範圍）內。 */
    public boolean inCampOf(int campTeam, double x, double y, double z) {
        if (campTeam != RED && campTeam != BLUE) return false;
        double r = activeArena.antiCampRadius();
        boolean square = activeArena.antiCampSquare();
        ArenaMapRegistry.CampBounds bounds = campTeam == RED ? activeArena.redCampBounds() : activeArena.blueCampBounds();
        for (Vec3 s : teamSpawns(campTeam)) {
            if (Math.abs(y - s.y) > 16) continue;
            double dx = x - s.x, dz = z - s.z;
            if (square) {
                if (bounds.contains(dx, dz)) return true;
            } else {
                if (dx * dx + dz * dz <= r * r) return true;
            }
        }
        return false;
    }

    /** 這個模式有沒有紅藍基地的防蹲點（槍王之王沒有）。 */
    /** 敵方重生區懲罰只在團隊死鬥有效（計畫書 6 A13）。 */
    protected boolean usesAntiCamp() { return kind() == GameManager.GameMode.TDM; }

    /** 在敵方重生區、而且設定不能開槍。 */
    public boolean blocksFire(UUID id) {
        ArenaPlayer ap = players.get(id);
        return ap != null && cfg.antiCampNoFire.get() && ap.campTicks > 0;
    }

    // ── 重生保護（計畫書 5 的 H2）：無敵但不能攻擊，開槍或時間到結束 ──

    public boolean isProtected(UUID id) {
        ArenaPlayer ap = players.get(id);
        return ap != null && ap.protectUntil > ticks;
    }

    public void endProtection(UUID id) {
        ArenaPlayer ap = players.get(id);
        if (ap != null) ap.protectUntil = 0;
    }

    // ── 玻璃破壞與復原（團隊死鬥 10 秒復原、佔點每回合復原） ──

    /** 本模式是否允許破壞玻璃。 */
    public boolean allowsGlassDamage(BlockPos pos) { return false; }

    /** 玻璃被破壞時記錄原方塊狀態以供復原。 */
    public void onGlassBroken(BlockPos pos, BlockState originalState) {}

    /** 復原單格玻璃並更新鄰近連接（玻璃板／窗格會正確相連）。 */
    protected void restoreGlassBlock(BlockPos pos, BlockState state) {
        if (level == null || pos == null || state == null) return;
        int flags = net.minecraft.world.level.block.Block.UPDATE_CLIENTS
            | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE
            | net.minecraft.world.level.block.Block.UPDATE_SUPPRESS_DROPS;
        level.setBlock(pos, state, flags);
        BlockState updated = net.minecraft.world.level.block.Block.updateFromNeighbourShapes(state, level, pos);
        if (updated != state) {
            level.setBlock(pos, updated, flags);
        }
        updated.updateNeighbourShapes(level, pos, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }

    // ── 掉線（計畫書 5 的 C4）：超過 disconnect_timeout 才移出比賽與隊伍，之前都算隊伍人數 ──

    private final Set<UUID> removed = new HashSet<>();

    public boolean wasRemoved(UUID id) { return removed.contains(id); }

    public void handleLogout(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null) return;
        ap.offlineSince = ticks;
        // 計畫書 7 D：比賽中活著的人掉線 → 原地留分身（重生倒數中、旁觀中不留）
        if (endTicks < 0 && !p.isSpectator() && p.isAlive() && ap.respawnAt < 0 && (kind() != GameManager.GameMode.DOM || ap.alive)) {
            com.provinggrounds.core.DisconnectBodies.spawn(p, "arena", downedEnabled && downed.isDowned(p.getUUID()));
            com.provinggrounds.core.DisconnectBodies.notifyTeam(server, p.getUUID(), ap.name + " 掉線了（原地留下分身）");
        }
    }

    /** 測試指令：模擬掉線（計畫書 7 G）。 */
    public boolean debugGoOffline(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || ap.offlineSince >= 0) return false;
        handleLogout(p);
        downed.onLogout(p);
        com.provinggrounds.core.DisconnectBodies.setSimulated(p.getUUID(), true);
        p.setGameMode(GameType.SPECTATOR);
        return true;
    }

    /** 掉線分身被殺（計畫書 7 D）：等於這位玩家死亡一次（擊殺、金錢、分數照常）；回來之前不重生，回來後走重生倒數。 */
    public void handleBodyDeath(com.provinggrounds.core.DisconnectBodies.OfflineState s, @Nullable ServerPlayer killer,
                                @Nullable net.minecraft.world.damagesource.DamageSource source) {
        ArenaPlayer v = players.get(s.owner);
        if (v == null || endTicks >= 0) return;
        v.deaths++;
        v.deathPos = s.pos;
        v.campTicks = 0;
        int lostStreak = v.streak;
        v.streak = 0;
        onDeath(null, v);
        ArenaPlayer k = killer == null ? null : players.get(killer.getUUID());
        boolean counted = k != null && !sameSide(k, v);
        if (counted) {
            k.kills++;
            k.streak++;
        }
        noteDeath(v, null, counted ? killer : null, k);
        com.provinggrounds.core.KillEvents.arenaKillOffline(this, server, counted ? killer : null, counted ? k : null, v, lostStreak, source);
        awardAssists(s.owner, v.name, counted ? killer : null);
        if (!counted) return;
        AmmoReserve.add(killer); // 擊殺補一份備彈
        onKill(killer, k, null, v);
        onClassKill(killer, k);
        if (com.provinggrounds.special.SpecialConfig.enabledSafe()) {
            if (kind() == GameManager.GameMode.TDM) addTdmSpecialCharge(killer, k, 2);
            else if (kind() == GameManager.GameMode.GK) {
                ItemStack sp = com.provinggrounds.special.SpecialLoot.roll(level);
                if (!sp.isEmpty()) level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, s.pos.x, s.pos.y + 0.5, s.pos.z, sp));
            }
        }
    }

    /** 成就：一次死亡（連殺數要先加好）。killer＝null 代表沒有算到擊殺。 */
    private void noteDeath(ArenaPlayer v, @Nullable ServerPlayer victim, @Nullable ServerPlayer killer, @Nullable ArenaPlayer k) {
        var m = AchEvents.of(kind());
        AchEvents.killed(m, v.id, victim, killer, victim == null ? null : deathSource);
        if (killer != null && k != null) AchEvents.best(k.id, m, AchCatalog.KILL_STREAK, k.streak);
    }

    /** 成就：整場結束時各模式自己的成就（winners 為空＝平手或沒人了）。 */
    protected void noteMatchEnd(Set<UUID> winners) {}

    private void removeTimedOut() {
        int limit = cfg.disconnectTimeout.get() * 20;
        for (ArenaPlayer ap : new ArrayList<>(players.values())) {
            if (ap.offlineSince < 0 || ticks - ap.offlineSince < limit) continue;
            players.remove(ap.id);
            removed.add(ap.id);
            if (competitive) removedPlayers.add(ap);
            com.provinggrounds.core.DisconnectBodies.remove(server, ap.id); // 掉線分身也消失（計畫書 7 D）
            for (ServerPlayer mate : online()) {
                ArenaPlayer m = players.get(mate.getUUID());
                if (m != null && sameSide(m, ap)) mate.sendSystemMessage(Component.literal(ap.name + " 因掉線過久被移出").withStyle(ChatFormatting.GRAY));
            }
            onRemoved(ap);
        }
    }

    /** 掉線過久被移出後（槍王之王重算門檻）。 */
    protected void onRemoved(ArenaPlayer ap) {}

    /** 測試指令（/pg arena debug；計畫書 5 的 C7）。各模式覆寫自己支援的動作。 */
    public String debug(String action, String arg, int n) {
        return "這個模式不支援 " + action;
    }


    /** 取消自然回血：拿掉再生與飽和效果（含舊存檔留下的無限效果），飽食度固定 17（低於 18 原版不回血、高於 6 仍可衝刺）。 */
    public static void clearAutoRegen(ServerPlayer p) {
        p.removeEffect(MobEffects.REGENERATION);
        p.removeEffect(MobEffects.SATURATION);
        p.getFoodData().setFoodLevel(17);
        p.getFoodData().setSaturation(0f);
    }

    /** 整套裝備重生時會把背包清空（團隊死鬥）：重生補的備彈由重發取代，不再另外加。 */
    protected boolean kitWipesAmmo() { return false; }

    // ── 事件（ArenaManager 轉過來）──────────────────────────────────────────

    public final void handleDeath(ServerPlayer victim, @Nullable ServerPlayer killer) {
        ArenaPlayer v = players.get(victim.getUUID());
        if (v == null || endTicks >= 0) return;
        v.deaths++;
        if (aiRollsLoadout() && com.provinggrounds.modes.br.ai.AiManager.deathRollDue(victim.getUUID())) {
            // AI 沒有選槍畫面：每隻各自隨機死 2～4 次才換一組配槍（團隊死鬥重生時套用；佔點下一個準備階段 ensureGuns 套用）
            com.provinggrounds.modes.br.ai.AiManager.rollLoadout(victim);
        }
        v.deathPos = victim.position();
        v.campTicks = 0;
        int lostStreak = v.streak;
        v.streak = 0;
        if (usesClasses() && v.cls == ArenaClass.SUPPORT) {
            clearThrowables(victim); // 支援兵陣亡清空投擲物
        }
        onDeath(victim, v);
        ArenaPlayer k = killer == null || killer == victim ? null : players.get(killer.getUUID());
        boolean counted = k != null && !sameSide(k, v);
        if (counted) {
            k.kills++;
            k.streak++;
        }
        noteDeath(v, victim, counted ? killer : null, k);
        com.provinggrounds.core.KillEvents.arenaKill(this, counted ? killer : null, counted ? k : null, victim, v, lostStreak);
        awardAssists(victim.getUUID(), v.name, counted ? killer : null);
        if (!counted) return;
        AmmoReserve.add(killer); // 擊殺補一份備彈
        onKill(killer, k, victim, v);
        onClassKill(killer, k);
        if (com.provinggrounds.special.SpecialConfig.enabledSafe()) { // 特殊道具模式（大廳開關）
            // 團隊死鬥：擊殺充能 1 格（+2 半格）、助攻充能 0.5 格（+1 半格），滿 2 格給予 1 個並歸零；重生另外給 1 個，不動進度
            if (kind() == GameManager.GameMode.TDM) addTdmSpecialCharge(killer, k, 2);
            else if (kind() == GameManager.GameMode.GK) {
                com.provinggrounds.special.DomGear.giveRandom(killer, "擊殺獎勵"); // 直接進特殊道具欄（已有就不給）
            }
        }
    }

    /** 職業擊殺效果：團隊模式補滿 AI-2 急救包；突擊兵回 20 HP、工兵刷新手榴彈與瞬爆手榴彈。 */
    private void onClassKill(ServerPlayer killer, ArenaPlayer k) {
        if (!usesClasses() || killer == null || !killer.isAlive()) return;
        refillTeamHeals(killer, false);
        if (k.cls == ArenaClass.ASSAULT) {
            killer.heal(20f);
            killer.displayClientMessage(Component.literal("[突擊兵] 擊殺回復 +20 HP").withStyle(ChatFormatting.GREEN), true);
        } else if (k.cls == ArenaClass.ENGINEER) {
            refillConsumables(killer, k, false);
            killer.displayClientMessage(Component.literal("[工兵] 擊殺刷新手榴彈與瞬爆手榴彈").withStyle(ChatFormatting.GOLD), true);
        }
    }

    /** 團隊死鬥特殊道具充能（半格單位：擊殺 +2 = 1 格、助攻 +1 = 0.5 格；滿 4 半格 = 2 格給予 1 個並從 0 重新計算）。 */
    private void addTdmSpecialCharge(ServerPlayer p, ArenaPlayer ap, int halfUnits) {
        if (p == null || ap == null || halfUnits <= 0) return;
        ap.tdmSpecialHalfCharges += halfUnits;
        if (ap.tdmSpecialHalfCharges >= 4) {
            ap.tdmSpecialHalfCharges = 0;
            com.provinggrounds.special.DomGear.giveRandom(p, "充能滿 2 格");
        }
        sendTdmCharge(p, ap);
    }

    /** 把團隊死鬥特殊道具充能（能量球）送給本人；不是團隊死鬥、道具關閉或已結束就送「不顯示」。 */
    private void sendTdmCharge(ServerPlayer p, ArenaPlayer ap) {
        boolean show = kind() == GameManager.GameMode.TDM && endTicks < 0 && com.provinggrounds.special.SpecialConfig.enabledSafe();
        PGNetwork.sendTo(p, com.provinggrounds.network.SpecialFxPacket.of(com.provinggrounds.network.SpecialFxPacket.CHARGE,
            show ? Math.min(4, Math.max(0, ap.tdmSpecialHalfCharges)) + 1 : 0, 0));
    }

    /** 隊伍顏色（RGB）：給擊殺紀錄用。 */
    public int colorOf(ArenaPlayer ap) {
        return rgb(teamColor(ap.team));
    }

    public final void handleRespawn(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null) return;
        if (endTicks >= 0) { teleport(p, spawnOf(ap)); return; }
        respawn(p, ap);
    }

    /**
     * 死亡後讓原版重生直接落在場內（旁觀位置或重生點），避免先在世界出生點（大廳）出現一瞬間再被傳送。
     * 回傳 null 表示不是參賽者。
     */
    @Nullable
    public Vec3 respawnTargetFor(UUID id) {
        ArenaPlayer ap = players.get(id);
        if (ap == null) return null;
        if (endTicks < 0 && respawnDelaySeconds() > 0 && ap.deathPos != null) return ap.deathPos.add(0, 1.5, 0);
        return spawnOf(ap);
    }

    public net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> arenaDimension() {
        return level.dimension();
    }

    /** 重生：死亡後先在死亡位置旁觀 respawn_delay 秒（計畫書 5），再傳回重生點。佔點覆寫（回合中變旁觀）。 */
    protected void respawn(ServerPlayer p, ArenaPlayer ap) {
        int delay = respawnDelaySeconds();
        if (delay > 0 && ap.deathPos != null) {
            ap.respawnAt = ticks + delay * 20;
            p.setGameMode(GameType.SPECTATOR);
            teleport(p, ap.deathPos.add(0, 1.5, 0));
            ap.deathPos = null;
            return;
        }
        ap.deathPos = null;
        doRespawn(p, ap);
    }

    /** 真正重生：冒險模式、傳回重生點、10 tick 後發職業消耗品、重生保護。 */
    protected void doRespawn(ServerPlayer p, ArenaPlayer ap) {
        assistLog.clear(p.getUUID());
        p.setGameMode(GameType.ADVENTURE);
        teleport(p, spawnOf(ap));
        if (!kitWipesAmmo()) AmmoReserve.add(p); // 死亡重生補一份備彈（整套換新的模式由 prepare 重發）
        prepare(p, ap, false);
        ap.respawnKitTicks = 10;
        // 團隊死鬥：死亡後重生固定給予 1 個特殊道具（身上已有就不給），充能進度歸零（第 9 批）
        if (kind() == GameManager.GameMode.TDM && com.provinggrounds.special.SpecialConfig.enabledSafe()) {
            ap.tdmSpecialHalfCharges = 0;
            com.provinggrounds.special.DomGear.giveRandom(p, "死亡重生補給");
            sendTdmCharge(p, ap);
        }
        int protect = cfg.spawnProtect.get();
        if (protect > 0) ap.protectUntil = ticks + protect * 20;
    }

    protected int respawnDelaySeconds() { return cfg.respawnDelay.get(); }

    public void handleLogin(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        com.provinggrounds.core.DisconnectBodies.setSimulated(p.getUUID(), false);
        var body = com.provinggrounds.core.DisconnectBodies.get(server, p.getUUID());
        if (ap == null) { if (body != null) com.provinggrounds.core.DisconnectBodies.remove(server, p.getUUID()); return; }
        ap.offlineSince = -1;
        ap.respawnAt = -1;
        if (kind() != GameManager.GameMode.GK && (ap.team == RED || ap.team == BLUE)) {
            TeamManager.get().assignTeam(p, TeamManager.Team.of(ap.team)); // 掉線期間可能換過邊（佔點競技）
        }
        GameManager.get().addPlayer(p);
        TeamManager.get().syncVanillaTeams(server, online());
        if (body != null && "arena".equals(body.mode) && !body.dead) {
            // 計畫書 7 D：分身還活著 → 回到分身的位置與血量繼續（倒地狀態不保留，回來是站著的）
            com.provinggrounds.core.DisconnectBodies.restore(p);
            ap.deathPos = null;
            ap.protectUntil = 0;
            p.setGameMode(GameType.ADVENTURE);
            com.provinggrounds.core.DisconnectBodies.clearInvulnerability(p, true);
            com.provinggrounds.core.DisconnectBodies.notifyTeam(server, p.getUUID(), ap.name + " 回來了");
            return;
        }
        if (body != null) {
            // 分身已被殺：照死亡後的規則（死亡位置旁觀 → 重生倒數；佔點順便清空背包）
            com.provinggrounds.core.DisconnectBodies.remove(server, p.getUUID());
            onDeadBodyLogin(p, ap);
            com.provinggrounds.core.DisconnectBodies.notifyTeam(server, p.getUUID(), ap.name + " 回來了");
        } else {
            ap.deathPos = null;
        }
        com.provinggrounds.core.DisconnectBodies.clearInvulnerability(p, true);
        respawn(p, ap);
    }

    /** 丟東西：不能丟的立刻撿回來。回傳 true = 要取消丟出。「欸幹你手上有蟑螂」強制丟出時例外。 */
    public boolean handleToss(ServerPlayer p, ItemStack stack) {
        if (!players.containsKey(p.getUUID())) return false;
        if (com.provinggrounds.special.Plan9Specials.isForcedDrop(p)) return false;
        return !allowToss(stack);
    }

    /** 允許丟出後呼叫（槍王之王用來標記丟出的槍只能自己撿）。 */
    public void onTossed(ServerPlayer p, net.minecraft.world.entity.item.ItemEntity dropped) {}

    private final Map<UUID, Integer> pickupWarnAt = new HashMap<>();

    /** 撿取過濾：回傳 true = 取消撿取。團隊死鬥／佔點禁止拾取非本職業限定槍械。 */
    public boolean handlePickup(ServerPlayer p, net.minecraft.world.entity.item.ItemEntity item) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || !usesClasses()) return false;
        ItemStack stack = item.getItem();
        if (GunCompat.gunId(stack) == null) return false;
        String gunType = GunCompat.gunType(stack);
        if (ap.cls.canUseGunType(gunType)) return false;
        int last = pickupWarnAt.getOrDefault(p.getUUID(), -100);
        if (ticks - last >= 40) {
            pickupWarnAt.put(p.getUUID(), ticks);
            p.displayClientMessage(Component.literal("[" + ap.cls.displayName + "] 無法拾取不屬於本職業的槍械").withStyle(ChatFormatting.RED), true);
        }
        return true;
    }

    public boolean isParticipant(UUID id) { return players.containsKey(id); }

    // ── 給 AI 用的查詢與掛勾（modes/br/ai/AiMatch、AiArena）──────────────────

    private static long matchCounter;
    /** 本場識別碼（負數，和大逃殺的場次編號不會撞；AI 小隊黑板換場時用它清空）。 */
    private long matchId = -(++matchCounter);

    /** 換新的場次編號：AI 小隊黑板、箱子佔用等依場次編號保存的狀態一律作廢（佔點競技換邊時用）。 */
    protected void newMatchEpoch() { matchId = -(++matchCounter); }

    public long matchId() { return matchId; }

    /** 現在能不能打：參賽者、活著、不是旁觀（重生倒數中是旁觀）、比賽沒結束；佔點另外要求本回合沒陣亡且在戰鬥階段。 */
    public boolean isFighting(UUID id) {
        ArenaPlayer ap = players.get(id);
        if (ap == null || endTicks >= 0) return false;
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p != null && p.isAlive() && !p.isSpectator() && fightingNow(ap);
    }

    protected boolean fightingNow(ArenaPlayer ap) { return true; }

    /** AI 可以去佔的據點（只有佔點有；團隊死鬥沒有）。 */
    public record AiPoint(String name, Vec3 center, int radius, int progress, boolean ownSide) {}

    /** 這位 AI 這回合要處理的開放據點（含各隊佔領進度，正＝紅隊）。預設沒有。 */
    public List<AiPoint> aiPoints(int team) { return List.of(); }

    /** 準備階段 AI 要做的事（買東西、按準備）；開局後每 10 tick 呼叫一次，只在需要的階段動作。 */
    public void aiPrepare(ServerPlayer ai) {}

    /** AI 這場配槍：開局抽一組，之後每隻 AI 各自隨機死 2～4 次才重抽（走真人同一份規則，只用槍包裡有的槍與配件）。 */
    protected boolean aiRollsLoadout() { return false; }

    /** 這個模式要不要讓 AI 在重生、準備時重抽配槍。 */
    public final boolean rollsAiLoadout() { return aiRollsLoadout(); }

    /** 防蹲點會懲罰這個位置嗎（敵方重生區；只有團隊死鬥有）。AI 選巡戰點時要避開。 */
    public boolean punishesCamp(int myTeam, Vec3 at) {
        return usesAntiCamp() && inCampOf(myTeam == RED ? BLUE : (myTeam == BLUE ? RED : 0), at.x, at.y, at.z);
    }

    /** 這位玩家屬於哪一邊（紅 1／藍 2；不是參賽者回傳 0）。 */
    public int sideOf(UUID id) {
        ArenaPlayer ap = players.get(id);
        return ap == null ? 0 : ap.team;
    }

    /** 這位玩家在自己這邊的參賽順序（1 起，整場固定；隊友列與地圖標點的編號用）。不是參賽者回傳 0。 */
    public int sideIndex(UUID id) {
        int side = sideOf(id);
        if (side == 0) return 0;
        int i = 0;
        for (UUID k : players.keySet()) {
            if (sideOf(k) != side) continue;
            i++;
            if (k.equals(id)) return i;
        }
        return 0;
    }

    @Nullable
    public ArenaPlayer player(UUID id) { return players.get(id); }

    /** 兩人都是參賽者而且不同邊。 */
    boolean enemies(UUID a, UUID b) {
        ArenaPlayer pa = players.get(a), pb = players.get(b);
        return pa != null && pb != null && !sameSide(pa, pb);
    }

    protected boolean sameSide(ArenaPlayer a, ArenaPlayer b) {
        return a.teamKey != null && a.teamKey.equals(b.teamKey);
    }

    // ── 金錢、商店、轉帳、職業 ──────────────────────────────────────────────

    /** 加錢（負數 = 扣錢，不會小於 0）。reason 不是 null 就在物品欄上方顯示。 */
    protected void addMoney(@Nullable ServerPlayer p, ArenaPlayer ap, int amount, @Nullable String reason) {
        if (amount == 0) return;
        int cap = moneyCap();
        ap.money = Math.max(0, ap.money + amount);
        if (cap > 0 && ap.money > cap) ap.money = cap;
        if (p != null && reason != null) {
            p.displayClientMessage(Component.literal((amount > 0 ? "+$" : "-$") + Math.abs(amount) + " " + reason)
                .withStyle(amount > 0 ? ChatFormatting.GREEN : ChatFormatting.RED), true);
        }
    }

    protected void addMoneyTeam(int team, int amount, String reason, boolean chat) {
        for (ArenaPlayer ap : players.values()) {
            if (ap.team != team) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(ap.id);
            addMoney(p, ap, amount, chat ? null : reason);
            if (chat && p != null) {
                p.sendSystemMessage(Component.literal("[金錢] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                    .append(Component.literal((amount >= 0 ? "+$" : "-$") + Math.abs(amount) + " " + reason).withStyle(ChatFormatting.GREEN)));
            }
        }
    }

    public boolean inBase(ServerPlayer p, ArenaPlayer ap) {
        if (!hasBases() || (ap.team != RED && ap.team != BLUE)) return false;
        int r = activeArena.baseRadius();
        for (Vec3 s : teamSpawns(ap.team)) {
            if (Math.abs(p.getX() - s.x) <= r + 0.5 && Math.abs(p.getZ() - s.z) <= r + 0.5
                && p.getY() >= s.y - 1 && p.getY() <= s.y + 4) return true;
        }
        return false;
    }

    public boolean canShop(ServerPlayer p, ArenaPlayer ap) {
        return usesShop() && shopOpen() && p.isAlive() && !p.isSpectator() && inBase(p, ap);
    }

    /** 防具套裝（計畫書 7 A8）：材質的商品 ID 前綴與顯示名稱；部位依序是 帽、胸甲、褲、靴。 */
    public static final String[][] ARMOR_SETS = { { "leather", "皮革" }, { "chainmail", "鎖鏈" }, { "golden", "金" },
        { "iron", "鐵" }, { "diamond", "鑽石" }, { "netherite", "獄髓" } };
    public static final String[] ARMOR_PIECES = { "helmet", "chestplate", "leggings", "boots" };

    /** 某個材質在商店裡的四件（沒有的部位是 null）。 */
    public static ArenaData.ShopItem[] armorSet(int set) {
        ArenaData.ShopItem[] out = new ArenaData.ShopItem[4];
        if (set < 0 || set >= ARMOR_SETS.length) return out;
        for (ArenaData.ShopItem i : ArenaData.shop()) {
            for (int k = 0; k < 4; k++) if (i.id().equals(ARMOR_SETS[set][0] + "_" + ARMOR_PIECES[k])) out[k] = i;
        }
        return out;
    }

    /** 購買整套：價格 = 四件總和（不打折；自由人八折照舊），每一件照單件購買的規則穿上（舊的放回背包）。 */
    public void buySet(ServerPlayer p, int set) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || !usesShop()) return;
        if (!canShop(p, ap)) { deny(p, "必須在自己的基地內才能購買！"); return; }
        ArenaData.ShopItem[] pieces = armorSet(set);
        int total = 0, n = 0;
        for (ArenaData.ShopItem i : pieces) if (i != null) { total += shopPrice(p, ap, i); n++; }
        if (n == 0) return;
        if (ap.money < total) { deny(p, "金錢不足！還差 $" + (total - ap.money)); return; }
        ap.money -= total;
        for (ArenaData.ShopItem item : pieces) {
            if (item == null) continue;
            ItemStack stack = RespawnKit.parse(item.item() + " " + item.count());
            if (!(stack.getItem() instanceof ArmorItem a)) { ap.money += shopPrice(p, ap, item); continue; } // 伺服器缺少物品：退錢
            EquipmentSlot slot = a.getEquipmentSlot();
            ItemStack old = p.getItemBySlot(slot);
            p.setItemSlot(slot, stack);
            if (!old.isEmpty()) give(p, old);
        }
        p.sendSystemMessage(Component.literal("[商店] 已購買整套" + ARMOR_SETS[set][1] + "防具（-$" + total + "）").withStyle(ChatFormatting.GREEN));
        p.playNotifySound(SoundEvents.ARMOR_EQUIP_DIAMOND, SoundSource.MASTER, 1f, 1f);
        syncHud();
    }

    public void buy(ServerPlayer p, int index) {
        ArenaPlayer ap = players.get(p.getUUID());
        List<ArenaData.ShopItem> shop = ArenaData.shop();
        if (ap == null || !usesShop() || index < 0 || index >= shop.size()) return;
        if (!canShop(p, ap)) { deny(p, "必須在自己的基地內才能購買！"); return; }
        ArenaData.ShopItem item = shop.get(index);
        if (usesClasses() && !ap.cls.canBuyCategory(item.category())) {
            deny(p, "你的職業（" + ap.cls.displayName + "）無法購買" + item.category() + "！");
            return;
        }
        int price = shopPrice(p, ap, item);
        if (ap.money < price) { deny(p, "金錢不足！還差 $" + (price - ap.money)); return; }
        ItemStack stack = RespawnKit.parse(item.item() + " " + item.count());
        if (stack.isEmpty()) { deny(p, "這個商品目前無法購買（伺服器缺少物品）"); return; }
        GunCompat.fillAmmo(stack);
        boolean armor = stack.getItem() instanceof ArmorItem;
        if (usesClasses() && stack.is(com.provinggrounds.modes.br.HotbarRules.THROWABLE)
                && countThrowables(p) + stack.getCount() > maxThrowables(ap)) {
            deny(p, "投擲物已達上限（" + maxThrowables(ap) + " 個）！");
            return;
        }
        if (!armor && p.getInventory().getFreeSlot() < 0) { deny(p, "背包已滿！"); return; }
        ap.money -= price;
        if (armor) {
            EquipmentSlot slot = ((ArmorItem) stack.getItem()).getEquipmentSlot();
            ItemStack old = p.getItemBySlot(slot);
            p.setItemSlot(slot, stack);
            if (!old.isEmpty()) give(p, old);
        } else {
            give(p, stack);
        }
        p.sendSystemMessage(Component.literal("[商店] 成功購買 " + item.name() + "！（-$" + price + "）").withStyle(ChatFormatting.GREEN));
        p.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.MASTER, 1f, 1.2f);
        syncHud();
    }

    /** 團隊死鬥＋特殊道具模式：只有開局時免費發給所有人一個隨機特殊道具（計畫書 9）。 */
    private void giveStartSpecial(ServerPlayer p) {
        if (kind() == GameManager.GameMode.TDM && com.provinggrounds.special.SpecialConfig.enabledSafe()) {
            com.provinggrounds.special.DomGear.giveRandom(p, "開局");
        }
    }

    /** 商店價格：職業折扣，再加上佔點特殊道具的獨立加價。 */
    protected int shopPrice(ServerPlayer p, ArenaPlayer ap, ArenaData.ShopItem item) {
        return com.provinggrounds.special.DomGear.applyMarkup(item.priceFor(priceClass(ap)), com.provinggrounds.special.DomGear.activeGear(p));
    }

    /** 算價格用的職業（沒有職業的模式 = null，不打折）。 */
    @Nullable
    private ArenaClass priceClass(ArenaPlayer ap) { return usesClasses() ? ap.cls : null; }

    /** 花錢買不是商店清單裡的東西（佔點的特殊物品；計畫書 8）。檢查基地、金錢，成功就扣錢、提示、同步 HUD。 */
    public boolean trySpend(ServerPlayer p, int price, String what) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || !usesShop()) return false;
        if (!canShop(p, ap)) { deny(p, "必須在自己的基地內才能購買！"); return false; }
        if (ap.money < price) { deny(p, "金錢不足！還差 $" + (price - ap.money)); return false; }
        ap.money -= price;
        p.sendSystemMessage(Component.literal("[商店] 成功購買 " + what + "！（-$" + price + "）").withStyle(ChatFormatting.GREEN));
        p.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.MASTER, 1f, 1.2f);
        syncHud();
        return true;
    }

    public void transfer(ServerPlayer p, UUID targetId, int amount) {
        ArenaPlayer ap = players.get(p.getUUID()), tp = players.get(targetId);
        if (ap == null || tp == null || ap == tp || !usesShop()) return;
        if (!sameSide(ap, tp)) { deny(p, "只能轉帳給隊友"); return; }
        long wait = ap.lastTransferTick + cfg.transferCooldown.get() * 20L - ticks;
        if (wait > 0) { deny(p, "轉帳冷卻中，還要 " + ((wait + 19) / 20) + " 秒"); return; }
        int amt = amount <= 0 ? ap.money : Math.min(amount, ap.money);
        if (amt <= 0) { deny(p, "沒有錢可以轉"); return; }
        int cap = moneyCap();
        if (cap > 0) amt = Math.min(amt, cap - tp.money);
        if (amt <= 0) { deny(p, tp.name + " 的錢已經到上限了"); return; }
        ap.money -= amt;
        tp.money += amt;
        ap.lastTransferTick = ticks;
        p.sendSystemMessage(Component.literal("[轉帳] 已轉 $" + amt + " 給 " + tp.name).withStyle(ChatFormatting.GREEN));
        ServerPlayer t = server.getPlayerList().getPlayer(targetId);
        if (t != null) {
            t.sendSystemMessage(Component.literal("[轉帳] " + ap.name + " 轉給你 $" + amt).withStyle(ChatFormatting.GREEN));
            t.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.MASTER, 1f, 1.5f);
        }
        syncHud();
    }

    public void setClass(ServerPlayer p, int ordinal) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || !usesClasses()) return;
        if (!loadoutOpen()) { deny(p, "比賽開始後無法更換職業！"); return; }
        ArenaClass c = ArenaClass.byOrdinal(ordinal);
        if (c == ap.cls) return;
        // 拿掉舊職業的起始槍與固有消耗品，換成新的
        removeGun(p, ap.cls.gun);
        for (String spec : ap.cls.consumables) {
            ItemStack t = RespawnKit.parse(spec);
            if (!t.isEmpty()) remove(p, t, Integer.MAX_VALUE);
        }
        ap.cls = c;
        com.provinggrounds.core.LobbyManager.get().rememberClass(p.getUUID(), c);
        prepare(p, ap, true);
        refreshClassSpeed(p, ap);
        p.sendSystemMessage(Component.literal("[職業] 已選擇 " + c.displayName + "（" + c.description + "）").withStyle(ChatFormatting.AQUA));
        p.playNotifySound(SoundEvents.ARMOR_EQUIP_IRON, SoundSource.MASTER, 1f, 1f);
        syncHud();
    }

    // ── 結束 ────────────────────────────────────────────────────────────────

    public boolean isEnding() { return endTicks >= 0; }

    /** 比賽結束：顯示結果，幾秒後回大廳。winners = 獲勝的玩家（平手是空的）。 */
    protected void endMatch(Component headline, Set<UUID> winners) {
        if (endTicks >= 0) return;
        endTicks = cfg.endSeconds.get() * 20;
        GameManager.get().endGame();
        broadcastTitle(headline, Component.literal(scoreSummary()).withStyle(ChatFormatting.WHITE), 100);
        // 團隊死鬥、佔點的獲勝音效音量 50%（計畫書 6 A3）
        playAll(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, kind() == GameManager.GameMode.GK ? 1f : 0.5f, 1f);
        server.getPlayerList().broadcastSystemMessage(Component.literal("[PG] ").withStyle(ChatFormatting.GOLD)
            .append(headline.copy()).append(Component.literal("　" + scoreSummary()).withStyle(ChatFormatting.GRAY)), false);
        // 擊殺榜前三
        List<ArenaPlayer> top = new ArrayList<>(players.values());
        top.sort((a, b) -> Integer.compare(b.kills, a.kills));
        for (int i = 0; i < Math.min(3, top.size()); i++) {
            ArenaPlayer ap = top.get(i);
            server.getPlayerList().broadcastSystemMessage(Component.literal("  " + (i + 1) + ". " + ap.name + "　擊殺 " + ap.kills + "／死亡 " + ap.deaths)
                .withStyle(i == 0 ? ChatFormatting.YELLOW : ChatFormatting.GRAY), false);
        }
        for (UUID id : winners) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            ArenaPlayer wp = players.get(id);
            if (p != null && !(wp != null && quit(wp))) PlayerDataManager.get().addWin(p); // 競技中途退出的人不算勝場
        }
        // 各團隊模式分開累計（伺服器數據介面）
        String statKey = kind().name().toLowerCase(java.util.Locale.ROOT);
        for (ArenaPlayer ap : players.values()) {
            boolean won = winners.contains(ap.id) && !quit(ap);
            PlayerDataManager.get().addMatch(ap.id, ap.name, statKey, won, ap.kills, ap.deaths, ap.assists, ap.knockAssists, ap.damage, ticks);
            // 競技另外分開記（鍵 tdm_ranked／dom_ranked），之後的競技成就、經驗值也從這裡判斷「這局是競技」
            if (competitive) PlayerDataManager.get().addMatch(ap.id, ap.name, statKey + "_ranked", won, ap.kills, ap.deaths, ap.assists, ap.knockAssists, ap.damage, ticks);
        }
        if (competitive) {
            for (ArenaPlayer ap : removedPlayers) { // 掉線過久被移出的人：一樣記一場敗場
                PlayerDataManager.get().addMatch(ap.id, ap.name, statKey, false, ap.kills, ap.deaths, ap.assists, ap.knockAssists, ap.damage, ticks);
                PlayerDataManager.get().addMatch(ap.id, ap.name, statKey + "_ranked", false, ap.kills, ap.deaths, ap.assists, ap.knockAssists, ap.damage, ticks);
            }
            settleRanked(winners);
        }
        noteAchievements(winners);
        awardMatchXp(winners); // 一定要在 settleRanked 之後：客戶端先播排位動畫、再播經驗動畫
        com.provinggrounds.modes.br.StatsBoard.onStatsChanged();
        for (ServerPlayer p : online()) {
            p.setInvulnerable(true);
            p.setGameMode(GameType.ADVENTURE);
            p.setCamera(p);
        }
        ProvingGroundsMod.LOGGER.info("Arena {} ended: {}", kind(), headline.getString());
    }

    /**
     * 對局經驗（只有團隊死鬥與佔點；槍王之王沒有）：擊殺、擊殺助攻、勝負，結算時一次發，競技乘 {@code xp_competitive_multiplier_v2}。
     * AI 不記；競技中途退出的人（算敗場）不發。離線的人只加數字不通知。結算後送經驗動畫封包（排位動畫之後播）。
     */
    private void awardMatchXp(Set<UUID> winners) {
        GameManager.GameMode k = kind();
        if (k != GameManager.GameMode.TDM && k != GameManager.GameMode.DOM) return;
        var c = PGConfig.SERVER;
        boolean draw = winners.isEmpty();
        PlayerDataManager data = PlayerDataManager.get();
        for (ArenaPlayer ap : players.values()) {
            if (com.provinggrounds.modes.br.ai.AiIds.isAi(ap.id) || quit(ap)) continue;
            int base = ap.kills * c.xpArenaKill.get() + ap.assists * c.xpArenaAssist.get()
                + (winners.contains(ap.id) ? c.xpArenaWin.get() : draw ? c.xpArenaDraw.get() : 0);
            if (base <= 0) continue;
            ServerPlayer sp = server.getPlayerList().getPlayer(ap.id);
            if (sp == null) {
                data.addXpOffline(ap.id, PlayerDataManager.scaledXp(base, competitive));
                continue;
            }
            int gained = data.addXp(sp, base, competitive, false); // 升級由經驗動畫顯示
            sp.sendSystemMessage(Component.literal("[對局經驗] +" + gained + " XP（擊殺 " + ap.kills + "、助攻 " + ap.assists
                + (winners.contains(ap.id) ? "、勝利" : draw ? "、平手" : "") + (competitive ? "，競技加成" : "") + "）").withStyle(ChatFormatting.YELLOW));
            com.provinggrounds.network.XpResultPacket.send(sp, "對局經驗", gained);
        }
    }

    private void noteAchievements(Set<UUID> winners) {
        var m = AchEvents.of(kind());
        if (competitive) {
            for (ArenaPlayer ap : players.values()) AchEvents.rankedResult(ap.id, m, winners.contains(ap.id) && !quit(ap), ap.deaths);
            for (ArenaPlayer ap : removedPlayers) AchEvents.rankedResult(ap.id, m, false, ap.deaths);
        }
        noteMatchEnd(winners);
    }

    /** 結算用的一行分數（例如「紅隊 100 : 87 藍隊」）。 */
    protected abstract String scoreSummary();

    /** 競技：結算時還離線（含被移出）的人＝中途退出，算敗場。 */
    private boolean quit(ArenaPlayer ap) {
        return competitive && (ap.offlineSince >= 0 || removedPlayers.contains(ap));
    }

    /** 競技結算：更新排位積分並告訴本人。勝＝自己隊伍獲勝，winners 為空＝平手，其餘敗；中途退出一律敗場。AI 不留紀錄。 */
    private void settleRanked(Set<UUID> winners) {
        var track = rankTrack();
        if (track == null) return;
        boolean draw = winners.isEmpty();
        List<ArenaPlayer> all = new ArrayList<>(players.values());
        all.addAll(removedPlayers);
        for (ArenaPlayer ap : all) {
            if (com.provinggrounds.modes.br.ai.AiIds.isAi(ap.id)) continue;
            boolean quit = quit(ap);
            var result = winners.contains(ap.id) ? com.provinggrounds.modes.br.RankSystem.Result.WIN
                : draw ? com.provinggrounds.modes.br.RankSystem.Result.DRAW : com.provinggrounds.modes.br.RankSystem.Result.LOSS;
            var rd = PlayerDataManager.get().applyRankedDuel(ap.id, ap.name, track, result, ap.kills, ap.assists, quit);
            ServerPlayer sp = server.getPlayerList().getPlayer(ap.id);
            if (sp == null) continue;
            com.provinggrounds.network.RankResultPacket.send(sp, rd); // 結算動畫
            String outcome = quit ? "中途退出" : result == com.provinggrounds.modes.br.RankSystem.Result.WIN ? "勝利"
                : result == com.provinggrounds.modes.br.RankSystem.Result.DRAW ? "平手" : "落敗";
            String tierChange = rd.afterTier().ordinal() > rd.beforeTier().ordinal() ? " ▲ 升段至 " + rd.afterTier().displayName + "！"
                : rd.afterTier().ordinal() < rd.beforeTier().ordinal() ? " ▼ 降段至 " + rd.afterTier().displayName
                : rd.shieldUsed() ? "（降段保護生效）" : "";
            sp.sendSystemMessage(Component.literal(String.format("[競技排位・%s] %s｜勝負 +%d｜戰鬥 +%d｜門票 -%d%s → %s%d RP｜%s（%d RP）%s",
                rd.label(), outcome, rd.placementScore(), rd.combatScore(), rd.entryFee(),
                rd.abandonPenalty() > 0 ? "｜中途退出 -" + rd.abandonPenalty() : "",
                rd.delta() >= 0 ? "+" : "", rd.delta(), com.provinggrounds.modes.br.RankLevel.nameOf(rd.afterRp()), rd.afterRp(), tierChange))
                .withStyle(rd.delta() >= 0 ? ChatFormatting.GOLD : ChatFormatting.RED));
        }
    }

    // ── 競技：陣亡等待時只能看隊友（不能自由飛、不能用旁觀選單傳到敵人身邊）──

    /** 這位玩家現在是不是「陣亡旁觀中」（競技要鎖在隊友視角）。預設＝重生倒數中；佔點＝本回合陣亡。 */
    protected boolean watchingDead(ArenaPlayer ap) { return ap.respawnAt > 0; }

    /** 這位隊友現在能不能被看（活著、沒旁觀；佔點另外要求本回合沒陣亡）。 */
    protected boolean mateWatchable(ArenaPlayer mateAp, ServerPlayer mate) {
        return mateAp.respawnAt < 0 && mate.isAlive() && !mate.isSpectator();
    }

    /** 每 5 tick：陣亡旁觀的真人把視角鎖在同隊活著的隊友身上；按 Shift 離開視角會立刻補回並換下一位隊友。沒隊友可看就釘在原地。 */
    private void lockSpectators() {
        for (ServerPlayer p : online()) {
            if (com.provinggrounds.modes.br.ai.AiIds.isAi(p.getUUID())) continue; // AI 沒有客戶端
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap == null || !p.isSpectator() || !watchingDead(ap)) { if (ap != null) { ap.lockPos = null; } continue; }
            List<ServerPlayer> mates = new ArrayList<>();
            for (ServerPlayer o : online(ap.team)) {
                ArenaPlayer oa = players.get(o.getUUID());
                if (oa != null && oa != ap && mateWatchable(oa, o)) mates.add(o);
            }
            if (mates.isEmpty()) {
                if (p.getCamera() != p) p.setCamera(p);
                if (ap.lockPos == null) ap.lockPos = p.position();
                else if (p.position().distanceToSqr(ap.lockPos) > 4.0) teleport(p, ap.lockPos);
                continue;
            }
            ap.lockPos = null;
            net.minecraft.world.entity.Entity cam = p.getCamera();
            if (cam instanceof ServerPlayer t && t != p && mates.contains(t)) {
                ap.watchId = t.getUUID();
                continue;
            }
            int i = -1;
            for (int k = 0; k < mates.size(); k++) if (mates.get(k).getUUID().equals(ap.watchId)) i = k;
            ServerPlayer next = mates.get((i + 1) % mates.size()); // 沒看過任何人時 i = -1 → 第一位
            ap.watchId = next.getUUID();
            p.setCamera(next);
        }
    }

    /** 還原所有參賽者、回大廳。 */
    /**
     * 方塊還原：記錄對戰場地（兩隊重生點、槍王之王重生點的範圍外加 48 格）裡所有方塊的變化，結束時還原。
     * 不記整個主世界，管理員在別處蓋東西不會被還原。
     */
    private void beginBlockLedger() {
        List<Vec3> pts = new ArrayList<>(teamSpawns(RED));
        pts.addAll(teamSpawns(BLUE));
        pts.addAll(arenaGkSpawns());
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Vec3 v : pts) { minX = Math.min(minX, v.x); maxX = Math.max(maxX, v.x); minZ = Math.min(minZ, v.z); maxZ = Math.max(maxZ, v.z); }
        final double x0 = minX - 48, x1 = maxX + 48, z0 = minZ - 48, z1 = maxZ + 48;
        com.provinggrounds.data.BlockLedger.get(server).restoreAll(level); // 上一場沒還原到的先修回去
        com.provinggrounds.data.BlockLedger.beginMatch(server, pos -> pos.getX() >= x0 && pos.getX() <= x1 && pos.getZ() >= z0 && pos.getZ() <= z1,
            (int) Math.floor(x0), (int) Math.floor(z0), (int) Math.ceil(x1), (int) Math.ceil(z1));
        com.provinggrounds.lift.Lifts.beginMatch(level, pos -> pos.getX() >= x0 && pos.getX() <= x1 && pos.getZ() >= z0 && pos.getZ() <= z1); // 每部電梯停在隨機樓層
    }

    public final void finish() {
        GameRules rules = server.getGameRules();
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(savedKeepInventory, server);
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(savedImmediateRespawn, server);
        downed.clearAll();
        AchEvents.clear();
        onFinish();
        // 特殊道具效果全部結束（領域沒收的東西先還回去、地雷煙霧雪牆清掉），之後才清背包回大廳（大逃殺本來就有，團隊模式漏了）
        com.provinggrounds.special.SpecialWorld.cleanup(server);
        com.provinggrounds.data.BlockLedger.endMatch(server); // 場地方塊還原
        com.provinggrounds.lift.Lifts.endMatch();

        for (ServerPlayer p : online()) restorePlayer(p);
        ArenaManager.clear(this);
        GameManager.get().reset();
    }

    /** at 是不是在任何一個重生點的水平 radius 格內。 */
    public boolean nearSpawn(Vec3 at, double radius) {
        List<Vec3> spawns = new ArrayList<>(teamSpawns(RED));
        spawns.addAll(teamSpawns(BLUE));
        spawns.addAll(arenaGkSpawns());
        for (Vec3 s : spawns) {
            double dx = s.x - at.x, dz = s.z - at.z;
            if (dx * dx + dz * dz <= radius * radius && Math.abs(s.y - at.y) < 4) return true;
        }
        return false;
    }

    /** 結束時清理場地（屏障、據點地板…）。 */
    protected void onFinish() {}

    public static void restorePlayer(ServerPlayer p) {
        p.setInvulnerable(false);
        p.getInventory().clearContent();
        p.removeAllEffects();
        AttributeInstance attr = p.getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.removeModifier(HEALTH_MOD);
        AttributeInstance spd = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (spd != null) spd.removeModifier(CLASS_SPEED_MOD);
        com.provinggrounds.modes.br.BRMovement.remove(p);
        p.setGameMode(GameType.ADVENTURE);
        p.setCamera(p);
        PGNetwork.sendTo(p, ArenaStatePacket.NONE);
        List<com.provinggrounds.venue.Venue> venues = com.provinggrounds.venue.VenueManager.venues();
        com.provinggrounds.venue.Venue lobby = venues.stream().filter(v -> v.has("clear_all")).findFirst().orElse(venues.isEmpty() ? null : venues.get(0));
        if (lobby != null) com.provinggrounds.venue.VenueManager.enter(p, lobby, false);
        else p.setHealth(p.getMaxHealth());
    }

    // ── HUD ─────────────────────────────────────────────────────────────────

    /** 世界標記（計畫書 5）：預設是敵方重生區（防蹲點邊界）；佔點再加開放中的據點。 */
    protected List<ArenaStatePacket.Marker> markers(ArenaPlayer viewer) {
        List<ArenaStatePacket.Marker> out = new ArrayList<>();
        if (!usesAntiCamp() || !cfg.antiCamp.get() || (viewer.team != RED && viewer.team != BLUE)) return out;
        int enemy = viewer.team == RED ? BLUE : RED;
        byte kind = activeArena.antiCampSquare() ? (byte) 2 : (byte) 1;
        ArenaMapRegistry.CampBounds bounds = enemy == RED ? activeArena.redCampBounds() : activeArena.blueCampBounds();
        String label = activeArena.antiCampSquare() ? bounds.encodeCsv() : "";
        for (Vec3 s : teamSpawns(enemy)) {
            out.add(new ArenaStatePacket.Marker(kind, label, s.x, s.y, s.z, activeArena.antiCampRadius(), 0xFF3030, false));
        }
        return out;
    }

    /** 戰績面板：所有參賽者（擊殺多的在前）。 */
    private List<ArenaStatePacket.Row> board() {
        List<ArenaPlayer> all = new ArrayList<>(players.values());
        all.sort((a, b) -> a.team != b.team ? Integer.compare(a.team, b.team) : b.kills != a.kills ? Integer.compare(b.kills, a.kills) : Integer.compare(a.deaths, b.deaths));
        List<ArenaStatePacket.Row> out = new ArrayList<>();
        for (ArenaPlayer a : all) {
            out.add(new ArenaStatePacket.Row(a.name, colorOf(a), a.kills, a.deaths, usesShop() ? a.money : -1, a.offlineSince < 0,
                a.assists, downedEnabled ? a.knockAssists : -1));
        }
        return out;
    }

    protected void syncHud() {
        List<ArenaStatePacket.Row> board = board();
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            sendTdmCharge(p, ap);
            List<ArenaStatePacket.Mate> mates = new ArrayList<>();
            for (ArenaPlayer o : players.values()) {
                if (o != ap && sameSide(o, ap)) mates.add(new ArenaStatePacket.Mate(o.id, o.name, o.money));
            }
            long wait = Math.max(0, ap.lastTransferTick + cfg.transferCooldown.get() * 20L - ticks);
            PGNetwork.sendTo(p, new ArenaStatePacket(kindByte(), displayTitle(), timerSeconds(), timerLabel(), statusLine(ap),
                scoreLines(ap), ap.money, ap.cls.ordinal(), usesShop(), usesClasses(), canShop(p, ap), loadoutOpen(), ap.team,
                (int) ((wait + 19) / 20), ap.kills, ap.deaths, mates, markers(ap), board));

        }
    }

    private byte kindByte() {
        return switch (kind()) { case TDM -> 1; case DOM -> 2; case GK -> 3; default -> 0; };
    }

    // ── 工具 ────────────────────────────────────────────────────────────────

    protected List<ServerPlayer> online() {
        List<ServerPlayer> out = new ArrayList<>();
        for (UUID id : players.keySet()) {
            if (com.provinggrounds.core.DisconnectBodies.isSimulated(id)) continue; // 測試指令的「模擬掉線」
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) out.add(p);
        }
        return out;
    }

    protected List<ServerPlayer> online(int team) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : online()) if (players.get(p.getUUID()).team == team) out.add(p);
        return out;
    }

    protected Vec3 teamSpawn(int team) {
        return team == BLUE ? activeArena.blueSpawn() : activeArena.redSpawn();
    }

    /** 這隊所有重生點（主重生點＋額外的；計畫書 5 的 H2）。 */
    public List<Vec3> teamSpawns(int team) {
        List<Vec3> list = team == BLUE ? activeArena.blueSpawns() : activeArena.redSpawns();
        return list.isEmpty() ? List.of(Vec3.atBottomCenterOf(level.getSharedSpawnPos())) : list;
    }

    /** 隨機一個重生點。 */
    protected Vec3 randomTeamSpawn(int team) {
        List<Vec3> all = teamSpawns(team);
        return all.get(level.random.nextInt(all.size()));
    }


    protected void teleport(ServerPlayer p, Vec3 pos) {
        if (p.isPassenger()) p.stopRiding();
        p.teleportTo(level, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot());
        p.fallDistance = 0;
    }

    /** 發物品：照快捷欄規則放進專用格（槍 1、2，近戰 3，補品 4，投擲物 5；計畫書 6 C2），放不下才丟在腳邊。 */
    protected static void give(ServerPlayer p, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (com.provinggrounds.modes.br.HotbarRules.active(p)) com.provinggrounds.modes.br.HotbarRules.insert(p, stack);
        if (!stack.isEmpty() && !p.getInventory().add(stack) && !stack.isEmpty()) p.drop(stack, false);
    }

    /** 背包裡沒有就補 1 個（彈藥箱、醫療包）；多的收掉。 */
    protected static void ensureOne(ServerPlayer p, String spec) {
        if (spec == null || spec.isBlank()) return;
        ItemStack t = RespawnKit.parse(spec);
        if (t.isEmpty()) return;
        int have = count(p, t);
        if (have == 0) give(p, t);
        else if (have > 1) remove(p, t, have - 1);
    }

    /** 物品相同、而且 template 的 NBT 都在裡面（數量不算）。 */
    protected static boolean matches(ItemStack stack, ItemStack template) {
        if (stack.isEmpty() || !stack.is(template.getItem())) return false;
        return template.getTag() == null || NbtUtils.compareNbt(template.getTag(), stack.getTag(), true);
    }

    protected static int count(ServerPlayer p, ItemStack template) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (matches(inv.getItem(i), template)) n += inv.getItem(i).getCount();
        return n;
    }

    protected static void remove(ServerPlayer p, ItemStack template, int amount) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize() && amount > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!matches(s, template)) continue;
            int take = Math.min(amount, s.getCount());
            s.shrink(take);
            amount -= take;
        }
    }

    protected static void removeGun(ServerPlayer p, String gunId) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            net.minecraft.resources.ResourceLocation id = GunCompat.gunId(inv.getItem(i));
            if (id != null && id.toString().equals(gunId)) { inv.setItem(i, ItemStack.EMPTY); return; }
        }
    }

    protected static boolean hasGun(ServerPlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (GunCompat.gunId(inv.getItem(i)) != null) return true;
        return false;
    }

    protected void fill(List<BlockPos[]> boxes, BlockState state, boolean onlyAirOrBarrier) {
        for (BlockPos[] b : boxes) {
            for (BlockPos pos : BlockPos.betweenClosed(b[0], b[1])) {
                BlockState cur = level.getBlockState(pos);
                if (onlyAirOrBarrier && !(cur.isAir() || cur.is(Blocks.BARRIER))) continue;
                level.setBlockAndUpdate(pos, state);
            }
        }
    }

    protected void clearSupplyChests() {
        for (Vec3 v : activeArena.supplyChests()) {
            if (level.getBlockEntity(BlockPos.containing(v)) instanceof Container c) c.clearContent();
        }
    }

    /** 清掉場地附近地上的物品（以兩隊重生點為中心）。 */
    protected void clearFloorItems() {
        Vec3 a = teamSpawn(RED), b = teamSpawn(BLUE);
        AABB box = new AABB(a, b).inflate(80, 40, 80);
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, box)) e.discard();
    }

    protected static void deny(ServerPlayer p, String msg) {
        p.sendSystemMessage(Component.literal("[PG] " + msg).withStyle(ChatFormatting.RED));
        p.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.MASTER, 1f, 0.5f);
    }

    protected void broadcast(Component msg) {
        for (ServerPlayer p : online()) p.sendSystemMessage(msg);
    }

    protected void broadcastTitle(Component title, Component subtitle, int stay) {
        for (ServerPlayer p : online()) {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(10, stay, 20));
            p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
            p.connection.send(new ClientboundSetTitleTextPacket(title));
        }
    }

    protected void playAll(SoundEvent sound, float volume, float pitch) {
        for (ServerPlayer p : online()) p.playNotifySound(sound, SoundSource.MASTER, volume, pitch);
    }

    protected static String teamName(int team) {
        return team == RED ? "紅隊" : team == BLUE ? "藍隊" : TeamManager.Team.of(team).displayName;
    }

    protected static ChatFormatting teamColor(int team) {
        return TeamManager.Team.of(team).color;
    }

    protected static int rgb(ChatFormatting f) {
        Integer c = f.getColor();
        return c == null ? 0xFFFFFF : c;
    }
}
