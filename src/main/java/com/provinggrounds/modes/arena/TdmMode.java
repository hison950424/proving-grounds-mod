package com.provinggrounds.modes.arena;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.MatchArmor;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.modes.br.RespawnKit;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: TdmMode.java
 * 目的: 團隊死鬥。紅藍兩隊，擊殺 +1 隊伍分數，先到目標或時間到分數高的贏。沒有金錢、商店、職業、階段。
 *   - 裝備：自選大槍、小槍、兩種投擲物（GunLoadouts），固定一把刀、補品 1 大 1 小、依護甲等級的電池；每次重生整套換新。
 *   - 擊殺補回小補品、小電池、用掉的投擲物；護盾不會自動回。
 *   - 護甲由管理員設定等級，全員同一套（MatchArmor），整場固定。
 */
public final class TdmMode extends ArenaMode {

    private static final int RESPAWN_SECONDS = 3;
    /** 小補品、投擲物二、大小電池放第 6～9 格（大補品與投擲物一在專用的第 4、5 格）。 */
    private static final int SLOT_SMALL_HEAL = 5, SLOT_THROW_B = 6, SLOT_LARGE_BATTERY = 7, SLOT_SMALL_BATTERY = 8;

    /** 裝備裡的一項：放哪一格、樣板（數量＝上限）、擊殺補不補。 */
    private record Part(int slot, ItemStack item, boolean onKill) {}

    private final int targetKills, totalSeconds, armorLevel;
    private int redKills, blueKills;
    private int fightTicks;
    /** 每個人這條命拿到的整套裝備。 */
    private final Map<UUID, List<Part>> kits = new HashMap<>();
    /** 被打破的玻璃（隔一段時間復原）。 */
    private final GlassRestore glass = new GlassRestore();

    public TdmMode(MinecraftServer server, int targetKills, int minutes, int armorLevel) {
        super(server);
        this.targetKills = Math.max(1, targetKills);
        this.totalSeconds = Math.max(60, minutes * 60);
        this.armorLevel = armorLevel;
    }

    @Override public GameManager.GameMode kind() { return GameManager.GameMode.TDM; }
    @Override public String title() { return "團隊死鬥"; }
    @Override public boolean usesShop() { return false; }
    @Override public boolean usesClasses() { return false; }
    @Override protected boolean hasBases() { return true; }
    @Override protected String startHint() { return "按 M 可以更改配槍，下次重生套用"; }
    @Override protected int respawnDelaySeconds() { return RESPAWN_SECONDS; }
    @Override protected double reviveSeconds() { return PGConfig.SERVER.brReviveSeconds.get() / 3.0; }
    @Override public boolean allowsGlassDamage(net.minecraft.core.BlockPos pos) { return true; }

    @Override
    public void onGlassBroken(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState originalState) {
        glass.add(pos, originalState, ticks);
    }

    @Override
    public String debug(String action, String arg, int n) {
        if (!action.equals("addkills")) return super.debug(action, arg, n);
        int team = arg.toLowerCase().startsWith("b") || arg.contains("藍") ? BLUE : RED;
        if (team == RED) redKills += n; else blueKills += n;
        checkTarget();
        return "已加 " + n + " 擊殺給" + teamName(team);
    }

    @Override
    protected void onStart() {
        fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true);
        clearSupplyChests();
        clearFloorItems();
    }

    @Override
    protected void onFinish() {
        glass.restoreAll(this::restoreGlassBlock);
        fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true);
    }

    @Override
    protected void tickRules() {
        fightTicks++;
        glass.tick(level, ticks, this::restoreGlassBlock);
        if (ticks % 10 == 0) {
            for (ServerPlayer p : online()) if (p.isAlive() && !p.isSpectator()) enforceKit(p);
        }
        if (ticks % 20 != 0 || fightTicks / 20 < totalSeconds) return;
        if (redKills > blueKills) win(RED, "時間到！");
        else if (blueKills > redKills) win(BLUE, "時間到！");
        else endMatch(Component.literal("時間到！平手").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD), Set.of());
    }

    @Override
    protected void onKill(ServerPlayer killer, ArenaPlayer k, @Nullable ServerPlayer victim, ArenaPlayer v) {
        if (k.team == RED) redKills++; else blueKills++;
        if (killer.isAlive() && !killer.isSpectator()) {
            List<Part> kit = kits.getOrDefault(killer.getUUID(), List.of());
            for (Part part : kit) if (part.onKill()) refill(killer, kit, part);
            killer.inventoryMenu.broadcastChanges();
        }
        checkTarget();
    }

    private void checkTarget() {
        if (redKills >= targetKills) win(RED, "達到目標擊殺數！");
        else if (blueKills >= targetKills) win(BLUE, "達到目標擊殺數！");
    }

    private void win(int team, String why) {
        Set<UUID> winners = new HashSet<>();
        for (ArenaPlayer ap : players.values()) if (ap.team == team) winners.add(ap.id);
        endMatch(Component.literal(teamName(team) + "獲勝！").withStyle(teamColor(team), ChatFormatting.BOLD)
            .append(Component.literal(" " + why).withStyle(ChatFormatting.WHITE)), winners);
    }

    /** 成就：全場 MVP＝擊殺最多；同分依序比擊殺助攻、傷害、死亡少（AI 也一起比）。結算時離線的人不算。 */
    @Override
    protected void noteMatchEnd(Set<UUID> winners) {
        ArenaPlayer best = players.values().stream().max(java.util.Comparator.<ArenaPlayer>comparingInt(a -> a.kills)
            .thenComparingInt(a -> a.assists).thenComparingDouble(a -> a.damage).thenComparingInt(a -> -a.deaths)).orElse(null);
        if (best == null || best.kills == 0 || best.offlineSince >= 0) return;
        com.provinggrounds.achieve.AchEvents.add(best.id, com.provinggrounds.achieve.AchMode.TDM, com.provinggrounds.achieve.AchCatalog.MVP);
    }

    // ── 裝備 ────────────────────────────────────────────────────────────────

    private List<Part> buildKit(ServerPlayer p) {
        GunLoadout l = GunLoadouts.get(p);
        return List.of(
            new Part(HotbarRules.LARGE_A, GunLoadouts.ARSENAL.build(l, l.large, true), false),
            new Part(HotbarRules.LARGE_B, GunLoadouts.ARSENAL.build(l, l.small, true), false),
            new Part(HotbarRules.PISTOL, RespawnKit.parse(ArenaClass.Kits.DAGGER), false),
            new Part(HotbarRules.HEAL, new ItemStack(PGBlocks.MEDICAL_SYRINGE.get()), false),
            new Part(HotbarRules.THROW, RespawnKit.parse(l.throwA), true),
            new Part(SLOT_SMALL_HEAL, new ItemStack(PGBlocks.MEDICAL_BANDAGE.get()), true),
            new Part(SLOT_THROW_B, RespawnKit.parse(l.throwB), true),
            new Part(SLOT_LARGE_BATTERY, new ItemStack(PGBlocks.ARMOR_BATTERY_LARGE.get(), GunLoadout.largeBatteries(armorLevel)), false),
            new Part(SLOT_SMALL_BATTERY, new ItemStack(PGBlocks.ARMOR_BATTERY.get(), GunLoadout.smallBatteries(armorLevel)), true));
    }

    @Override
    protected boolean aiRollsLoadout() { return true; }

    /** 每次重生整套換新（背包清空），備彈也由 prepare 重發一份。 */
    @Override
    protected boolean kitWipesAmmo() { return true; }

    @Override
    protected boolean equipKit(ServerPlayer p, ArenaPlayer ap) {
        com.provinggrounds.special.KnockbackShield.restore(p); // 擊退盾佔用的那一格先還原，再整個清掉
        Inventory inv = p.getInventory();
        inv.clearContent();
        AmmoReserve.reset(p); // 整套換新：備彈記錄歸零，prepare 結尾重發
        p.containerMenu.setCarried(ItemStack.EMPTY);
        List<Part> kit = buildKit(p);
        kits.put(p.getUUID(), kit);
        for (Part part : kit) if (!part.item().isEmpty()) inv.setItem(part.slot(), part.item().copy());
        MatchArmor.equip(p, armorLevel);
        p.inventoryMenu.broadcastChanges();
        return true;
    }

    /** 同一種東西：槍比槍 ID（子彈數、射擊模式會變），其他比物品與種類。 */
    private static boolean same(ItemStack s, ItemStack template) {
        if (s.isEmpty() || template.isEmpty()) return false;
        var id = GunCompat.gunId(template);
        if (id != null) return id.equals(GunCompat.gunId(s));
        return matches(s, template);
    }

    private static int have(ServerPlayer p, ItemStack template) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (same(inv.getItem(i), template)) n += inv.getItem(i).getCount();
        ItemStack held = p.containerMenu.getCarried();
        return same(held, template) ? n + held.getCount() : n;
    }

    /** 這份裝備該有幾個：同一種東西在套裝裡出現幾次就加起來（兩格投擲物選同一種時要帶 2 顆，不是各 1 顆再互相收掉）。 */
    private static int want(List<Part> kit, ItemStack template) {
        int n = 0;
        for (Part part : kit) if (same(part.item(), template)) n += part.item().getCount();
        return Math.max(n, template.getCount());
    }

    private static void refill(ServerPlayer p, List<Part> kit, Part part) {
        int missing = want(kit, part.item()) - have(p, part.item());
        if (part.item().isEmpty() || missing <= 0) return;
        ItemStack add = part.item().copyWithCount(missing);
        if (p.getInventory().getItem(part.slot()).isEmpty()) p.getInventory().setItem(part.slot(), add);
        else give(p, add);
    }

    /**
     * 身上只能有這條命的裝備：護甲固定一套，不是自己配的槍、散落的配件、超過上限的份數都收掉
     * （例如領域展開:刀戰沒收後死亡重生，領域結束又把舊裝備還回來）。只收不補。
     */
    private void enforceKit(ServerPlayer p) {
        List<Part> kit = kits.get(p.getUUID());
        if (kit == null) return;
        MatchArmor.enforce(p, armorLevel);
        Inventory inv = p.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            boolean foreignGun = GunCompat.gunId(s) != null && kit.stream().noneMatch(part -> same(s, part.item()));
            if (!foreignGun && !GunCompat.isAttachment(s)) continue;
            inv.setItem(i, ItemStack.EMPTY);
            changed = true;
        }
        for (Part part : kit) {
            int extra = have(p, part.item()) - want(kit, part.item());
            for (int i = inv.getContainerSize() - 1; i >= 0 && extra > 0; i--) { // 從背包後面收，快捷欄的最後才動
                ItemStack s = inv.getItem(i);
                if (!same(s, part.item())) continue;
                int take = Math.min(extra, s.getCount());
                s.shrink(take);
                extra -= take;
                changed = true;
            }
        }
        if (changed) p.inventoryMenu.broadcastChanges();
    }

    /** 裝備的份數由 enforceKit 管，這裡只要不誤刪電池（電池也算補品類）。 */
    @Override
    protected int maxHeals() {
        return Math.max(MAX_TEAM_HEALS, 2 + GunLoadout.largeBatteries(armorLevel) + GunLoadout.smallBatteries(armorLevel));
    }

    // ── HUD ─────────────────────────────────────────────────────────────────

    @Override protected Vec3 spawnOf(ArenaPlayer ap) { return randomTeamSpawn(ap.team); }

    @Override
    protected List<ScoreLine> scoreLines(ArenaPlayer viewer) {
        return List.of(new ScoreLine(rgb(ChatFormatting.RED), "紅隊", redKills, targetKills, ""),
            new ScoreLine(rgb(ChatFormatting.BLUE), "藍隊", blueKills, targetKills, ""));
    }

    @Override protected int timerSeconds() { return Math.max(0, totalSeconds - fightTicks / 20); }
    @Override protected String timerLabel() { return "剩餘時間"; }

    @Override
    protected String statusLine(ArenaPlayer viewer) {
        if (!com.provinggrounds.special.SpecialConfig.enabledSafe()) return "";
        int half = viewer.tdmSpecialHalfCharges;
        return "特殊道具進度 " + (half % 2 == 0 ? String.valueOf(half / 2) : half / 2 + ".5") + "／2";
    }

    @Override
    protected String scoreSummary() { return "紅隊 " + redKills + " : " + blueKills + " 藍隊"; }
}
