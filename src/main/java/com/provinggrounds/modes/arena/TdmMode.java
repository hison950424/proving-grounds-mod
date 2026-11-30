package com.provinggrounds.modes.arena;

import com.provinggrounds.core.GameManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: TdmMode.java
 * 目的: 團隊死鬥（照舊版 gamemode/tdm）。紅藍兩隊，擊殺 +1 隊伍分數，先到目標或時間到分數高的贏。
 *   時間的 20%／50% 換階段（前期 20% → 中期 30% → 後期 50%），預設金錢倍率 ×1／×2／×4；落後隊伍有額外補貼。
 */
public final class TdmMode extends ArenaMode {

    private final int targetKills, totalSeconds;
    private int redKills, blueKills;
    private int stage; // 0 早期、1 中期、2 後期
    /** 計畫書 9：開局 10 秒準備期間（封住基地出口、自動跳出選角介面）。 */
    private int prepSeconds;
    private int fightTicks;
    /** 團隊死鬥被破壞的玻璃：每塊獨立於 10 秒（200 tick）後自動復原。 */
    private record BrokenGlass(net.minecraft.world.level.block.state.BlockState state, int restoreAtTick) {}
    private final java.util.Map<net.minecraft.core.BlockPos, BrokenGlass> brokenGlass = new java.util.LinkedHashMap<>();

    public TdmMode(MinecraftServer server, int targetKills, int minutes) {
        super(server);
        this.targetKills = Math.max(1, targetKills);
        this.totalSeconds = Math.max(60, minutes * 60);
    }

    @Override public GameManager.GameMode kind() { return GameManager.GameMode.TDM; }
    @Override public String title() { return "團隊死鬥・" + stageName(); }
    @Override public boolean loadoutOpen() { return false; }
    @Override public boolean allowsGlassDamage(net.minecraft.core.BlockPos pos) { return true; }

    @Override
    public void onGlassBroken(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState originalState) {
        net.minecraft.core.BlockPos imm = pos.immutable();
        brokenGlass.putIfAbsent(imm, new BrokenGlass(originalState, ticks + 200));
    }

    private String stageName() { return stage == 0 ? "早期" : stage == 1 ? "中期" : "後期"; }

    private int mult() { return ArenaConfig.at(cfg.tdmStageMultiplier.get(), stage); }

    private int timeOffset; // 測試指令 skipstage 往後跳的秒數

    private int elapsed() { return fightTicks / 20 + timeOffset; }

    @Override
    public String debug(String action, String arg, int n) {
        switch (action) {
            case "addkills" -> {
                int team = arg.toLowerCase().startsWith("b") || arg.contains("藍") ? BLUE : RED;
                if (team == RED) redKills += n; else blueKills += n;
                if (redKills >= targetKills) win(RED, "達到目標擊殺數！");
                else if (blueKills >= targetKills) win(BLUE, "達到目標擊殺數！");
                return "已加 " + n + " 擊殺給" + teamName(team);
            }
            case "skipstage" -> {
                int e = elapsed();
                int next = stage == 0 ? totalSeconds / 5 : stage == 1 ? totalSeconds / 2 : totalSeconds;
                timeOffset += Math.max(0, next - e);
                return "跳到下一階段";
            }
            default -> { return super.debug(action, arg, n); }
        }
    }


    @Override
    protected void onStart() {
        prepSeconds = 0; // 計畫書 10：選角改在大廳準備後強制完成，開局即進入戰鬥
        fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true);
        clearSupplyChests();
        clearFloorItems();
    }

    @Override
    protected void onFinish() {
        if (!brokenGlass.isEmpty()) {
            for (var e : brokenGlass.entrySet()) {
                restoreGlassBlock(e.getKey(), e.getValue().state());
            }
            brokenGlass.clear();
        }
        fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true);
    }

    @Override
    protected void tickRules() {
        if (prepSeconds > 0) {
            if (ticks % 20 == 0 && --prepSeconds <= 0) {
                fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true); // 拆掉基地出口屏障
                broadcastTitle(Component.literal("⚔ 戰鬥開始！").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                    Component.literal("在基地裡按 M 打開商店").withStyle(ChatFormatting.YELLOW), 40);
                playAll(SoundEvents.RAID_HORN.value(), 0.6f, 1.2f);
                syncHud();
            }
            return;
        }
        fightTicks++;
        if (!brokenGlass.isEmpty()) {
            java.util.Iterator<java.util.Map.Entry<net.minecraft.core.BlockPos, BrokenGlass>> it = brokenGlass.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                if (ticks >= e.getValue().restoreAtTick()) {
                    restoreGlassBlock(e.getKey(), e.getValue().state());
                    it.remove();
                }
            }
        }
        if (ticks % 20 != 0) return;
        int e = elapsed();
        int newStage = e >= totalSeconds / 2 ? 2 : e >= totalSeconds / 5 ? 1 : 0;
        if (newStage != stage) {
            stage = newStage;
            int loser = losingTeam();
            broadcastTitle(Component.literal("進入" + stageName()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                Component.literal("金錢獎勵 ×" + mult()).withStyle(ChatFormatting.YELLOW), 40);
            playAll(SoundEvents.RAID_HORN.value(), 0.6f, 1f);
            if (loser != 0) {
                int bonus = ArenaConfig.at(cfg.tdmStageBonus.get(), stage - 1);
                addMoneyTeam(loser, bonus, "落後補貼（進入" + stageName() + "）", true);
            }
        }
        if (e >= totalSeconds) {
            if (redKills > blueKills) win(RED, "時間到！");
            else if (blueKills > redKills) win(BLUE, "時間到！");
            else endMatch(Component.literal("時間到！平手").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD), Set.of());
        }
    }

    /** 擊殺數較少的隊伍（平手 = 0）。 */
    private int losingTeam() {
        return redKills < blueKills ? RED : blueKills < redKills ? BLUE : 0;
    }

    @Override
    protected void onDeath(ServerPlayer victim, ArenaPlayer v) {
        int m = mult();
        boolean losing = losingTeam() == v.team;
        addMoney(victim, v, cfg.tdmDeathMoney.get() * m + (losing ? cfg.tdmLoserBonus.get() * m : 0), "陣亡補貼");
    }

    @Override
    protected void onKill(ServerPlayer killer, ArenaPlayer k, ServerPlayer victim, ArenaPlayer v) {
        int m = mult();
        boolean losing = losingTeam() == k.team;
        if (k.team == RED) redKills++; else blueKills++;
        int pay = sniperBonus(k, cfg.tdmKillMoney.get() * m + (losing ? cfg.tdmLoserBonus.get() * m : 0));
        addMoney(killer, k, pay, "擊殺 " + v.name);
        refillConsumables(killer, k, false); // 擊殺補投擲物
        if (redKills >= targetKills) win(RED, "達到目標擊殺數！");
        else if (blueKills >= targetKills) win(BLUE, "達到目標擊殺數！");
    }

    @Override
    protected void onAssist(ServerPlayer assister, ArenaPlayer ap, String victimName) {
        int m = mult();
        boolean losing = losingTeam() == ap.team;
        int killPay = sniperBonus(ap, cfg.tdmKillMoney.get() * m + (losing ? cfg.tdmLoserBonus.get() * m : 0));
        int assistPay = Math.max(1, killPay / 2);
        addMoney(assister, ap, assistPay, "助攻 " + victimName);
    }

    @Override
    protected void onKnock(ServerPlayer attacker, ArenaPlayer ap, String victimName) {
        int m = mult();
        boolean losing = losingTeam() == ap.team;
        int killPay = sniperBonus(ap, cfg.tdmKillMoney.get() * m + (losing ? cfg.tdmLoserBonus.get() * m : 0));
        int knockPay = Math.max(1, killPay / 4);
        addMoney(attacker, ap, knockPay, "擊倒 " + victimName);
    }

    private void win(int team, String why) {
        Set<UUID> winners = new HashSet<>();
        for (ArenaPlayer ap : players.values()) if (ap.team == team) winners.add(ap.id);
        endMatch(Component.literal(teamName(team) + "獲勝！").withStyle(teamColor(team), ChatFormatting.BOLD)
            .append(Component.literal(" " + why).withStyle(ChatFormatting.WHITE)), winners);
    }

    @Override
    protected void onRespawned(ServerPlayer p, ArenaPlayer ap) {
        if (!hasGun(p)) giveStarterPistol(p, ap); // 身上沒有任何槍：補發初始手槍到第 3 格
        refillConsumables(p, ap, false);
        refillTeamHeals(p, false);
        giveSupportRespawnThrowable(p, ap);
    }

    @Override protected Vec3 spawnOf(ArenaPlayer ap) { return randomTeamSpawn(ap.team); }

    @Override
    protected List<ScoreLine> scoreLines(ArenaPlayer viewer) {
        return List.of(new ScoreLine(rgb(ChatFormatting.RED), "紅隊", redKills, targetKills, ""),
            new ScoreLine(rgb(ChatFormatting.BLUE), "藍隊", blueKills, targetKills, ""));
    }

    @Override protected int timerSeconds() { return prepSeconds > 0 ? prepSeconds : Math.max(0, totalSeconds - elapsed()); }
    @Override protected String timerLabel() { return prepSeconds > 0 ? "準備選角" : "剩餘時間"; }

    @Override
    protected String statusLine(ArenaPlayer viewer) {
        return "金錢獎勵 ×" + mult() + (losingTeam() == viewer.team ? "　落後補貼中" : "");
    }

    @Override
    protected String scoreSummary() { return "紅隊 " + redKills + " : " + blueKills + " 藍隊"; }
}
