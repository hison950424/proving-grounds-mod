package com.provinggrounds.modes.arena;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.MatchArmor;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.modes.br.RespawnKit;
import com.provinggrounds.modes.br.Tombstones;
import com.provinggrounds.network.ArenaStatePacket;
import com.provinggrounds.network.DomShopStatePacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.special.SpecialSlot;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.*;

/**
 * 檔案: DomMode.java
 * 目的: 佔點（非競技版，批次 4 簡化）。回合制：結算 → 準備（傳回基地、出口封住、買東西、按準備）→ 戰鬥。
 *   每回合隨機開一個據點（90 秒時 50% 機率再開一個），前 30 秒不能佔。
 *   一隊單獨在點上每秒進度 ±1（人多不加速），到上限＝佔領成功、贏本回合。
 *   - 沒有職業：槍與配件免費，在跟團隊死鬥同一個畫面自選（只有準備階段會換）；護甲、投擲物、電池、補品用錢買（DomShop）。
 *   - 只有準備階段能買；戰鬥中陣亡的人（旁觀）可以先下單，下回合準備開始才發。左鍵買、右鍵退，錢立刻增減。
 *   - 陣亡到回合結束都是旁觀。除了槍、配件、近戰、彈藥箱，身上的東西連同胸甲（護盾補滿）進墓碑，誰都能撿，回合結束清掉。
 *   - 護甲整場保留：陣亡後下次準備換上「自己等級」的新護甲，耐久上限每死一次 -15（最多扣一半，可花錢修）。
 *   - 特殊道具（大廳開關）：每回合開始身上沒有才給 1 個，擊殺不補；可丟在地上，撿起時已有就互換。
 */
public final class DomMode extends ArenaMode {

    private enum Phase { RESULT, PREP, ROUND }

    /** 一個據點。progress：正 = 紅隊、負 = 藍隊。 */
    private static final class Point {
        final String name;
        final Vec3 center;
        final int radius;
        @Nullable final BlockPos[] floor;
        boolean open;
        int progress, red, blue;

        Point(String name, Vec3 center, int radius, @Nullable BlockPos[] floor) {
            this.name = name; this.center = center; this.radius = radius; this.floor = floor;
        }

        boolean contains(ServerPlayer p) {
            return Math.abs(p.getX() - center.x) <= radius + 0.5 && Math.abs(p.getZ() - center.z) <= radius + 0.5
                && p.getY() >= center.y - 1 && p.getY() <= center.y + 3;
        }
    }

    private static final int N = DomShop.Product.values().length;
    private static final Map<String, DomShop.Product> BY_ID = new HashMap<>();
    static { for (DomShop.Product pr : DomShop.Product.values()) BY_ID.put(pr.itemId, pr); }

    /** 每位玩家的商店紀錄（整場有效）。 */
    private static final class Rec {
        /** 自己的護甲等級與耐久上限損耗（整場保留，陣亡後下次準備換上）。 */
        int level;
        double loss;
        /** 本回合購買視窗：開始前的護甲狀態與花費（退款還原用）。 */
        int baseLevel;
        double baseLoss;
        double baseShield;
        int armorSpent;
        /** 本回合買的數量與其中還能退的數量（丟出、撿來的不能退）。 */
        final int[] bought = new int[N], refundable = new int[N];
        /** 陣亡旁觀時下的單，下次準備開始才發。 */
        final List<Integer> pending = new ArrayList<>();
        /** 上次發槍的配法（槍與配件有改才重發）。 */
        String gunSig = "";
        boolean ready;
        int lastReadyTick = -1000;
    }

    private final int targetScore;
    private final List<Point> points = new ArrayList<>();
    private final Map<UUID, Rec> recs = new HashMap<>();
    private Phase phase = Phase.RESULT;
    private int phaseSeconds, roundSeconds, round, prepTicks;
    private int redScore, blueScore;
    private boolean secondOpen;
    /** 競技：已經換過邊／下回合要換邊／目前是加賽回合（兩隊同分都達標）。 */
    private boolean swapped, swapPending, overtime;
    private final Map<UUID, Integer> pickupWarn = new HashMap<>();

    public DomMode(MinecraftServer server, int targetScore) {
        super(server);
        this.targetScore = Math.max(100, targetScore);
        for (ArenaMapRegistry.DomPointDef d : activeArena.domPoints()) {
            points.add(new Point(d.name(), d.center(), d.radius(), d.floor()));
        }
    }

    @Override public GameManager.GameMode kind() { return GameManager.GameMode.DOM; }
    @Override public String title() { return "佔點・第 " + Math.max(1, round) + " 回合" + (overtime ? "（加賽）" : ""); }
    @Override public boolean usesClasses() { return false; }
    /** 陣亡時自己處理（槍、配件、近戰、彈藥箱留身上，其他進墓碑），不讓原版整包清掉或噴出。 */
    @Override protected boolean keepInventory() { return true; }
    @Override protected int moneyCap() { return cfg.domMoneyCap.get(); }
    @Override protected int startMoney() { return cfg.domStartMoney.get(); }
    @Override public boolean specialsDroppable() { return true; }
    @Override protected double reviveSeconds() { return PGConfig.SERVER.brReviveSeconds.get() / 3.0; }
    @Override protected String startHint() { return "準備階段按 M 買東西、更改配槍，按「準備」可以提早開始"; }
    /** 補品、電池的上限由 DomShop 管（基底的固定 4 個上限不適用）。 */
    @Override protected int maxHeals() { return Integer.MAX_VALUE / 2; }

    /** 能丟：槍、配件、投擲物、電池、補品、特殊道具。不能丟：近戰、護甲、背包、彈藥箱。 */
    @Override
    protected boolean allowToss(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof ArmorItem) return false;
        switch (HotbarRules.kind(stack)) {
            case MELEE, SHIELD, BACKPACK -> { return false; }
            default -> { }
        }
        ItemStack box = RespawnKit.parse(cfg.ammoBox.get());
        return box.isEmpty() || !matches(stack, box);
    }

    private int captureMax() { return cfg.domCaptureSeconds.get(); }

    /** 正在戰鬥（不是準備、結算）。 */
    public boolean fighting() { return phase == Phase.ROUND; }

    @Override public boolean loadoutOpen() { return false; }

    private Rec rec(UUID id) { return recs.computeIfAbsent(id, k -> new Rec()); }

    // ── 開始、結束 ──────────────────────────────────────────────────────────

    @Override
    protected void onStart() {
        for (Point pt : points) setFloor(pt, false);
        enterPrep();
    }

    @Override
    protected void onFinish() {
        restoreRoundGlass();
        fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true);
        for (Point pt : points) setFloor(pt, false);
        Tombstones.cleanupAll(level);
        for (ServerPlayer p : online()) PGNetwork.sendTo(p, DomShopStatePacket.NONE);
    }

    private void setFloor(Point pt, boolean open) {
        if (pt.floor == null) return;
        fill(List.<BlockPos[]>of(pt.floor), (open ? Blocks.GOLD_BLOCK : Blocks.IRON_BLOCK).defaultBlockState(), false);
    }

    // ── 回合流程 ────────────────────────────────────────────────────────────

    /** 準備：清地上與墓碑、預告據點、傳回基地、封出口、發槍、換護甲、發下單的東西、發回合金錢。 */
    private void enterPrep() {
        if (swapPending) doSwap(); // 競技換邊：先換好，下面傳回基地時就是新的那一邊
        restoreRoundGlass();
        assistLog.clearAll();
        clearFloorItems();
        Tombstones.cleanupAll(level);
        com.provinggrounds.special.SpecialWorld.cleanup(server);
        for (Point pt : points) { pt.open = false; pt.progress = 0; setFloor(pt, false); }
        openRandomPoint(false);
        phase = Phase.PREP;
        prepTicks = (round == 0 ? cfg.domFirstPrepSeconds.get() : cfg.domPrepSeconds.get()) * 20;
        boolean firstRound = round == 0;
        round++;
        secondOpen = level.random.nextBoolean();
        fill(arenaBarriers(), Blocks.BARRIER.defaultBlockState(), true);
        clearSupplyChests();
        for (ArenaPlayer ap : players.values()) {
            rec(ap.id).ready = false;
            if (!firstRound) { // 開局的 1000 就是第一回合的錢，第二回合起每回合準備開始發
                addMoney(server.getPlayerList().getPlayer(ap.id), ap, cfg.domRoundMoney.get(), "本回合收入");
            }
        }
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            Rec r = rec(p.getUUID());
            boolean wasDead = !ap.alive;
            ap.alive = true;
            ap.pointEarn = 0;
            p.setGameMode(GameType.ADVENTURE);
            p.setCamera(p);
            teleport(p, spawnOf(ap));
            if (wasDead) AmmoReserve.add(p); // 陣亡的人下回合復活補一份備彈
            prepare(p, ap, !hasGun(p));
            if (wasDead) p.setHealth(p.getMaxHealth());
            equipArmorForPrep(p, r, wasDead);
            deliverPending(p, r);
            enforceCaps(p, r);
        }
        String names = String.join(" + ", points.stream().filter(pt -> pt.open).map(pt -> pt.name + " 點").toList());
        broadcastTitle(Component.literal("第 " + round + " 回合").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
            Component.literal("本回合據點：" + names).withStyle(ChatFormatting.YELLOW), 60);
    }

    /** 準備開始時的護甲：陣亡的人、或穿著別人墓碑裡撿來的，換成自己等級的新護甲（護盾全滿）；沒死的繼續穿原本那件。 */
    private void equipArmorForPrep(ServerPlayer p, Rec r, boolean wasDead) {
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        if (r.level <= 0) {
            if (chest.getItem() instanceof ArmorItem) MatchArmor.clear(p, false);
            return;
        }
        boolean own = MatchArmor.ownedBy(chest, p.getUUID()) && EvoShieldSystem.tierOf(chest).ordinal() == r.level;
        if (wasDead || !own) MatchArmor.equipOwned(p, r.level, r.loss);
        else MatchArmor.followChest(p);
    }

    private final java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> roundBrokenGlass = new java.util.LinkedHashMap<>();

    @Override public boolean allowsGlassDamage(net.minecraft.core.BlockPos pos) { return true; }

    @Override
    public void onGlassBroken(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState originalState) {
        roundBrokenGlass.putIfAbsent(pos.immutable(), originalState);
    }

    private void restoreRoundGlass() {
        if (roundBrokenGlass.isEmpty()) return;
        for (var e : roundBrokenGlass.entrySet()) {
            restoreGlassBlock(e.getKey(), e.getValue());
        }
        roundBrokenGlass.clear();
    }

    private void startRound() {
        CommandControl.clearOrders(); // 新回合：AI 指令清空，臨時接手的指揮權還原
        restoreRoundGlass();
        phase = Phase.ROUND;
        roundSeconds = 0;
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            ap.alive = true;
            p.setGameMode(GameType.ADVENTURE);
        }
        // 新的購買視窗：本回合買的數量歸零、護甲退款起點重設（陣亡旁觀下的單算進這個視窗，下次準備還能退）
        for (Rec r : recs.values()) {
            Arrays.fill(r.bought, 0);
            Arrays.fill(r.refundable, 0);
            for (int idx : r.pending) { r.bought[idx]++; r.refundable[idx]++; }
            r.armorSpent = 0;
            r.baseLevel = r.level;
            r.baseLoss = r.loss;
        }
        giveRoundSpecials();
        fill(arenaBarriers(), Blocks.AIR.defaultBlockState(), true);
        broadcastTitle(Component.literal("⚔ 戰鬥開始！").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
            Component.literal("佔領將於 " + cfg.domFreezeSeconds.get() + " 秒後開放").withStyle(ChatFormatting.YELLOW), 40);
        playAll(SoundEvents.RAID_HORN.value(), 0.6f, 1.2f);
    }

    /** 特殊道具模式：回合開始時身上沒有特殊道具才給 1 個（有就不給、也不補；擊殺不補）。 */
    private void giveRoundSpecials() {
        if (!com.provinggrounds.special.SpecialConfig.enabledSafe()) return;
        for (ServerPlayer p : online()) {
            if (!SpecialSlot.get(p).isEmpty()) continue;
            ItemStack s = com.provinggrounds.special.DomGear.randomArena(level);
            if (s.isEmpty()) continue;
            SpecialSlot.set(p, s);
            p.displayClientMessage(Component.literal("獲得特殊道具（按 E 拿起、右鍵施放）").withStyle(ChatFormatting.GOLD), true);
        }
    }

    /** 從關閉的據點隨機開一個。 */
    private void openRandomPoint(boolean announce) {
        List<Point> closed = points.stream().filter(pt -> !pt.open).toList();
        if (closed.isEmpty()) return;
        Point pt = closed.get(level.random.nextInt(closed.size()));
        pt.open = true;
        pt.progress = 0;
        setFloor(pt, true);
        if (announce) {
            broadcast(Component.literal("[系統] 僵持過久！" + pt.name + " 點已開放").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            playAll(SoundEvents.BELL_BLOCK, 1f, 1f);
        }
    }

    @Override
    protected void tickRules() {
        if (phase == Phase.ROUND) {
            for (Point pt : points) {
                pt.red = 0; pt.blue = 0;
                if (!pt.open) continue;
                for (ServerPlayer p : online()) {
                    ArenaPlayer ap = players.get(p.getUUID());
                    if (!ap.alive || p.isSpectator() || !p.isAlive() || !pt.contains(p)) continue;
                    if (downedEnabled && downed.isDowned(p.getUUID())) continue; // 倒地的人不算佔領
                    if (ap.team == RED) pt.red++; else if (ap.team == BLUE) pt.blue++;
                }
            }
        }
        if (phase == Phase.PREP) {
            prepTicks--;
            if (prepTicks > DomShop.READY_COUNTDOWN_TICKS && allReady()) prepTicks = DomShop.READY_COUNTDOWN_TICKS; // 全員準備：3 秒後開打
            if (prepTicks <= 0) { startRound(); return; }
        }
        if (ticks % 10 == 0) tickShopChecks();
        if (ticks % 20 != 0) return;
        switch (phase) {
            case RESULT -> { if (--phaseSeconds <= 0) enterPrep(); }
            case PREP -> { }
            case ROUND -> secondRound();
        }
        if (phase == Phase.ROUND) {
            keepSpectating();
            checkWipe(); // 有人離線也要檢查全滅
        }
    }

    /** 每 0.5 秒：護甲、攜帶上限、可退數量、準備階段配槍有改就重發。 */
    private void tickShopChecks() {
        if (phase == Phase.RESULT) return;
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap == null || !p.isAlive() || p.isSpectator()) continue;
            Rec r = rec(p.getUUID());
            if (phase == Phase.PREP) ensureGuns(p, ap, false);
            MatchArmor.enforceOwned(p, r.level, r.loss);
            enforceCaps(p, r);
            reconcileRefundable(p, r);
        }
    }

    /** 戰鬥中每秒：據點進度、隊伍分數、第二據點、時間到。 */
    private void secondRound() {
        roundSeconds++;
        noteBehind();
        if (roundSeconds == cfg.domSecondPointAt.get() && secondOpen && points.stream().filter(pt -> pt.open).count() == 1) {
            openRandomPoint(true);
        }
        int max = captureMax();
        for (Point pt : points) {
            if (!pt.open) continue;
            boolean contested = pt.red > 0 && pt.blue > 0;
            if (roundSeconds > cfg.domFreezeSeconds.get() && !contested) {
                pt.progress += (pt.red > 0 ? 1 : 0) - (pt.blue > 0 ? 1 : 0);
                pt.progress = Math.max(-max, Math.min(max, pt.progress));
            }
            if (pt.progress > 0) redScore++;
            else if (pt.progress < 0) blueScore++;
            if (!competitive && checkMatchWin()) return; // 競技只在回合結束才判定勝負（同回合兩隊都達標要比分數、同分加賽）
            if (pt.progress >= max) { noteCapture(RED); roundWon(RED, "成功佔領 " + pt.name + " 點！", pt.name + " 點已被佔領！"); return; }
            if (pt.progress <= -max) { noteCapture(BLUE); roundWon(BLUE, "成功佔領 " + pt.name + " 點！", pt.name + " 點已被佔領！"); return; }
        }
        if (roundSeconds >= cfg.domRoundSeconds.get()) resolveByLead("時間結束！");
    }

    // ── 死亡、擊殺、助攻 ────────────────────────────────────────────────────

    @Override
    protected void onDeath(@Nullable ServerPlayer victim, ArenaPlayer v) {
        if (phase != Phase.ROUND) return;
        v.alive = false;
        Rec r = rec(v.id);
        r.loss = DomShop.lossAfterDeath(r.loss, r.level); // 死一次耐久上限 -15（最多扣一半）
        if (victim != null) stripToTombstone(victim, r, true);
    }

    /** 掉線分身被殺後本人回來：現在才把身上的東西收進墓碑（戰鬥中才放；已經過了回合就直接丟掉）。 */
    @Override
    protected void onDeadBodyLogin(ServerPlayer p, ArenaPlayer ap) {
        stripToTombstone(p, rec(p.getUUID()), phase == Phase.ROUND);
    }

    /**
     * 陣亡：胸甲（護盾補滿，耐久上限維持這件原本的值）、投擲物、電池、補品、特殊道具等收進墓碑，
     * 槍、配件、近戰、彈藥箱留在身上。place = false 時直接丟掉。
     */
    private void stripToTombstone(ServerPlayer p, Rec r, boolean place) {
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST).copy();
        if (chest.getItem() instanceof ArmorItem) EvoShieldSystem.setShield(chest, EvoShieldSystem.maxShield(chest));
        else chest = ItemStack.EMPTY;
        MatchArmor.clear(p, false);
        ItemStack box = RespawnKit.parse(cfg.ammoBox.get());
        List<ItemStack> loot = new ArrayList<>();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || keepOnDeath(s, box)) continue;
            loot.add(s.copy());
            inv.setItem(i, ItemStack.EMPTY);
        }
        ItemStack carried = p.containerMenu.getCarried();
        if (!carried.isEmpty() && !keepOnDeath(carried, box)) {
            loot.add(carried.copy());
            p.containerMenu.setCarried(ItemStack.EMPTY);
        }
        ItemStack special = SpecialSlot.get(p).copy();
        SpecialSlot.clear(p);
        p.inventoryMenu.broadcastChanges();
        if (place && (!chest.isEmpty() || !loot.isEmpty() || !special.isEmpty())) {
            Tombstones.placeDom(p, p.position(), chest, loot, special);
            p.sendSystemMessage(Component.literal("[佔點] 你的物品放進墓碑了，回合結束就會消失").withStyle(ChatFormatting.GRAY));
        }
        if (r.level > 0) {
            p.sendSystemMessage(Component.literal("[佔點] 護甲耐久上限 -" + (int) DomShop.LOSS_PER_DEATH + "（目前損耗 "
                + trim(r.loss) + "／最多 " + trim(DomShop.lossLimit(r.level)) + "），下次準備可以花錢修理").withStyle(ChatFormatting.YELLOW));
        }
    }

    private static boolean keepOnDeath(ItemStack s, ItemStack ammoBox) {
        if (GunCompat.gunId(s) != null || GunCompat.isAttachment(s)) return true;
        if (HotbarRules.kind(s) == HotbarRules.Kind.MELEE) return true;
        if (s.is(GunCompat.AMMO)) return true; // 備彈留在身上（有限備彈）
        return !ammoBox.isEmpty() && matches(s, ammoBox);
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((int) v) : String.format("%.1f", v);
    }

    @Override
    protected void onKill(ServerPlayer killer, ArenaPlayer k, @Nullable ServerPlayer victim, ArenaPlayer v) {
        if (phase != Phase.ROUND) return;
        addMoney(killer, k, cfg.domKillMoney.get(), "擊殺 " + v.name);
    }

    @Override
    protected void onAssist(ServerPlayer assister, ArenaPlayer ap, String victimName) {
        if (phase != Phase.ROUND) return;
        addMoney(assister, ap, cfg.domAssistMoney.get(), "助攻 " + victimName);
    }

    /** 死掉之後（下一 tick 重生時）檢查全滅。 */
    @Override
    protected void respawn(ServerPlayer p, ArenaPlayer ap) {
        if (phase != Phase.ROUND || ap.alive) {
            super.respawn(p, ap);
            return;
        }
        p.setGameMode(GameType.SPECTATOR);
        ServerPlayer mate = aliveMate(ap, null);
        if (mate != null) {
            teleport(p, mate.position());
            p.setCamera(mate);
        } else {
            teleport(p, spawnOf(ap));
        }
        p.sendSystemMessage(Component.literal("[佔點] 你陣亡了，下一回合才會復活。可以先下單，按 M 打開商店；Shift 切換觀看的隊友。").withStyle(ChatFormatting.GRAY));
        checkWipe();
    }

    /** 準備或結算時意外死亡的人，重生後血量補滿。 */
    @Override
    protected void onRespawned(ServerPlayer p, ArenaPlayer ap) {
        if (phase != Phase.ROUND) p.setHealth(p.getMaxHealth());
    }

    /** 旁觀的人一直看著活著的隊友（按 Shift 離開 → 換下一個隊友）。 */
    private void keepSpectating() {
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap.alive || !p.isSpectator()) continue;
            net.minecraft.world.entity.Entity cam = p.getCamera();
            boolean watching = cam instanceof ServerPlayer t && t != p && t.isAlive() && !t.isSpectator();
            if (watching) continue;
            ServerPlayer next = aliveMate(ap, cam instanceof ServerPlayer t ? t : null);
            if (next != null) {
                teleport(p, next.position());
                p.setCamera(next);
            }
        }
    }

    /** 活著的隊友（after 不是 null 就找它之後的下一個）。 */
    @Nullable
    private ServerPlayer aliveMate(ArenaPlayer ap, @Nullable ServerPlayer after) {
        List<ServerPlayer> alive = new ArrayList<>();
        for (ServerPlayer o : online(ap.team)) {
            ArenaPlayer oa = players.get(o.getUUID());
            if (oa != ap && oa.alive && o.isAlive() && !o.isSpectator()) alive.add(o);
        }
        if (alive.isEmpty()) return null;
        int i = after == null ? -1 : alive.indexOf(after);
        return alive.get((i + 1) % alive.size());
    }

    private int aliveCount(int team) {
        int n = 0;
        for (ServerPlayer p : online(team)) if (players.get(p.getUUID()).alive) n++;
        return n;
    }

    private void checkWipe() {
        if (phase != Phase.ROUND) return;
        // 單人測試：有一隊根本沒有人時不判全滅（不然回合一開始就結束），回合照佔點／時間結束
        if (online(RED).isEmpty() || online(BLUE).isEmpty()) return;
        int red = aliveCount(RED), blue = aliveCount(BLUE);

        if (red == 0 && blue == 0) resolveByLead("雙方同時全滅！");
        else if (red == 0) roundWon(BLUE, "敵方全員陣亡！", "我方全員陣亡！");
        else if (blue == 0) roundWon(RED, "敵方全員陣亡！", "我方全員陣亡！");
    }

    /** 開放中的據點：光柱顏色 無人＝白、紅領先＝紅、藍領先＝藍、爭奪中＝黃（客戶端閃爍）。 */
    @Override
    protected List<ArenaStatePacket.Marker> markers(ArenaPlayer viewer) {
        List<ArenaStatePacket.Marker> out = super.markers(viewer);
        for (Point pt : points) {
            if (!pt.open) continue;
            boolean contested = pt.red > 0 && pt.blue > 0;
            int color = contested ? 0xFFD030 : pt.progress > 0 ? 0xFF4040 : pt.progress < 0 ? 0x4080FF : 0xFFFFFF;
            out.add(new ArenaStatePacket.Marker((byte) 0, pt.name, pt.center.x, pt.center.y, pt.center.z, pt.radius, color, contested));
        }
        return out;
    }

    @Override
    public String debug(String action, String arg, int n) {
        if (action.equals("skipround")) {
            if (phase != Phase.ROUND) return "現在不是戰鬥階段";
            resolveByLead("管理員結束回合");
            return "已結束本回合";
        }
        return super.debug(action, arg, n);
    }

    /** 成就「力挽狂瀾」：這場曾經落後目標分數 65% 以上的人（記人不記隊，換邊也不受影響）。 */
    private final Set<UUID> behind = new HashSet<>();

    private void noteBehind() {
        int gap = redScore - blueScore;
        if (Math.abs(gap) * 100L < targetScore * 65L) return;
        int losing = gap > 0 ? BLUE : RED;
        for (ArenaPlayer ap : players.values()) if (ap.team == losing) behind.add(ap.id);
    }

    /** 成就「連續佔點」：真的把據點佔滿才 +1；靠全滅或時間到贏的回合不加也不歸零，平手也一樣。 */
    private void noteCapture(int team) {
        for (ServerPlayer p : online(team)) com.provinggrounds.achieve.AchEvents.add(p.getUUID(), com.provinggrounds.achieve.AchMode.DOM, com.provinggrounds.achieve.AchCatalog.CAPTURE_STREAK);
    }

    @Override
    protected void noteMatchEnd(Set<UUID> winners) {
        for (UUID id : winners) {
            if (behind.contains(id)) com.provinggrounds.achieve.AchEvents.set(id, com.provinggrounds.achieve.AchMode.DOM, com.provinggrounds.achieve.AchCatalog.COMEBACK, 1);
        }
    }

    /** 依開放據點的領先數判定（時間到、同時全滅）；一樣多就平手。 */
    private void resolveByLead(String why) {
        int red = 0, blue = 0;
        for (Point pt : points) {
            if (!pt.open) continue;
            if (pt.progress > 0) red++; else if (pt.progress < 0) blue++;
        }
        if (red > blue) roundWon(RED, why + "我方佔領領先", why + "敵方佔領領先");
        else if (blue > red) roundWon(BLUE, why + "我方佔領領先", why + "敵方佔領領先");
        else roundTie(why);
    }

    private void roundWon(int winner, String winMsg, String loseMsg) {
        for (ArenaPlayer ap : players.values()) { // 成就：輸掉回合（含離線的人）連續佔點就歸零
            if (ap.team != winner) com.provinggrounds.achieve.AchEvents.set(ap.id, com.provinggrounds.achieve.AchMode.DOM, com.provinggrounds.achieve.AchCatalog.CAPTURE_STREAK, 0);
        }
        if (winner == RED) redScore += cfg.domRoundScore.get(); else blueScore += cfg.domRoundScore.get();
        for (ServerPlayer p : online()) {
            boolean won = players.get(p.getUUID()).team == winner;
            p.sendSystemMessage(Component.literal("[系統] " + (won ? winMsg + "本回合勝利 +" + cfg.domRoundScore.get() + " 分" : loseMsg + "本回合失敗"))
                .withStyle(won ? ChatFormatting.GREEN : ChatFormatting.RED, ChatFormatting.BOLD));
            // 回合勝負音效：贏＝明亮的升級聲、輸＝低沉的號角
            if (won) p.playNotifySound(SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.MASTER, 0.8f, 1.2f);
            else p.playNotifySound(SoundEvents.RAID_HORN.value(), net.minecraft.sounds.SoundSource.MASTER, 0.5f, 0.7f);
        }
        addMoneyTeam(winner, cfg.domWinMoney.get(), "本回合勝利獎金", true);
        endRound();
    }

    private void roundTie(String why) {
        broadcast(Component.literal("[系統] " + why + "佔領平手，本回合平局").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
        playAll(SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 0.8f); // 平局音效
        int red = aliveCount(RED), blue = aliveCount(BLUE);
        if (red != blue) {
            int team = red > blue ? RED : BLUE;
            if (team == RED) redScore += cfg.domSurviveScore.get(); else blueScore += cfg.domSurviveScore.get();
            broadcast(Component.literal("[得分] " + teamName(team) + "存活優勢 +" + cfg.domSurviveScore.get() + " 分").withStyle(ChatFormatting.AQUA));
        }
        endRound();
    }

    private void endRound() {
        noteBehind();
        for (Point pt : points) { pt.open = false; setFloor(pt, false); }
        phase = Phase.RESULT;
        phaseSeconds = cfg.domResultSeconds.get();
        if (!competitive) { checkMatchWin(); return; }
        if (competitiveMatchEnd()) return;
        if (!swapped && Math.max(redScore, blueScore) >= targetScore / 2) { // 任一隊達目標分數一半：下回合換邊，只換一次
            swapped = true;
            swapPending = true;
            broadcast(Component.literal("[競技] 已有隊伍達到目標分數的一半，下回合兩隊換邊（分數、金錢、護甲都保留）").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        }
    }

    /**
     * 競技的勝負判定（每回合結束）：兩隊都達標且同分＝加賽一回合（再判一次）；否則有隊伍達標就由分數高的獲勝。
     * 回傳 true＝比賽結束。
     */
    private boolean competitiveMatchEnd() {
        boolean red = redScore >= targetScore, blue = blueScore >= targetScore;
        if (!red && !blue) { overtime = false; return false; }
        if (redScore == blueScore) {
            overtime = true;
            broadcast(Component.literal("[競技] 兩隊同分且都達到目標分數，加賽一回合！").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            return false;
        }
        overtime = false;
        int team = redScore > blueScore ? RED : BLUE;
        Set<UUID> winners = new HashSet<>();
        for (ArenaPlayer ap : players.values()) if (ap.team == team) winners.add(ap.id);
        endMatch(Component.literal(teamName(team) + "獲勝！").withStyle(teamColor(team), ChatFormatting.BOLD), winners);
        return true;
    }

    /** 競技換邊：每個人紅藍對調（含離線的人、AI），分數跟著隊伍走，金錢與護甲不動；AI 的小隊情報一併作廢。 */
    private void doSwap() {
        swapPending = false;
        com.provinggrounds.core.TeamManager tm = com.provinggrounds.core.TeamManager.get();
        for (ArenaPlayer ap : players.values()) {
            int nt = ap.team == RED ? BLUE : ap.team == BLUE ? RED : ap.team;
            ap.team = nt;
            ap.teamKey = "team:" + nt;
            tm.assignTeam(ap.id, com.provinggrounds.core.TeamManager.Team.of(nt));
        }
        int t = redScore; redScore = blueScore; blueScore = t;
        tm.syncVanillaTeams(server, online());
        newMatchEpoch();
        broadcastTitle(Component.literal("兩隊換邊").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
            Component.literal("分數、金錢、護甲保留").withStyle(ChatFormatting.YELLOW), 60);
    }

    @Override protected boolean watchingDead(ArenaPlayer ap) { return phase == Phase.ROUND && !ap.alive; }

    @Override
    protected boolean mateWatchable(ArenaPlayer mateAp, ServerPlayer mate) {
        return mateAp.alive && mate.isAlive() && !mate.isSpectator();
    }

    private boolean checkMatchWin() {
        int team = redScore >= targetScore ? RED : blueScore >= targetScore ? BLUE : 0;
        if (team == 0) return false;
        Set<UUID> winners = new HashSet<>();
        for (ArenaPlayer ap : players.values()) if (ap.team == team) winners.add(ap.id);
        endMatch(Component.literal(teamName(team) + "獲勝！").withStyle(teamColor(team), ChatFormatting.BOLD), winners);
        return true;
    }

    // ── 準備（槍、準備鈕）──────────────────────────────────────────────────

    /** 準備、重生時：血量上限與回血效果；沒槍或配槍改過才重發槍。血量不補滿（沒死的人帶著上一回合的狀態）。 */
    @Override
    protected void prepare(ServerPlayer p, ArenaPlayer ap, boolean giveGun) {
        applyHealth(p, 100);
        clearAutoRegen(p); // 第 8 批：取消自然回血
        ensureGuns(p, ap, false); // 沒槍或配法有改才重發（giveGun 在這個模式不用）
        AmmoReserve.tick(p, com.provinggrounds.modes.br.ai.AiManager.get(p.getUUID()) != null); // 有限備彈：新槍發一份
    }

    private static String gunSig(GunLoadout l) {
        return l.large + "|" + l.small + "|" + l.attachments(l.large, GunLoadouts.ARSENAL) + "|" + l.attachments(l.small, GunLoadouts.ARSENAL);
    }

    /** 發大槍、小槍（免費，配件照配槍畫面）與一把刀；上次發的配法沒變、身上又有槍就不重發。 */
    private void ensureGuns(ServerPlayer p, ArenaPlayer ap, boolean force) {
        GunLoadout l = GunLoadouts.get(p);
        Rec r = rec(p.getUUID());
        String sig = gunSig(l);
        if (!force && sig.equals(r.gunSig) && hasGun(p)) return;
        r.gunSig = sig;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (GunCompat.gunId(s) != null || GunCompat.isAttachment(s)) inv.setItem(i, ItemStack.EMPTY);
        }
        p.containerMenu.setCarried(ItemStack.EMPTY);
        putAt(p, HotbarRules.LARGE_A, GunLoadouts.ARSENAL.build(l, l.large, true));
        putAt(p, HotbarRules.LARGE_B, GunLoadouts.ARSENAL.build(l, l.small, true));
        boolean hasMelee = false;
        for (int i = 0; i < inv.getContainerSize() && !hasMelee; i++) hasMelee = HotbarRules.kind(inv.getItem(i)) == HotbarRules.Kind.MELEE;
        if (!hasMelee) giveMelee(p);
        p.inventoryMenu.broadcastChanges();
    }

    private static void putAt(ServerPlayer p, int slot, ItemStack gun) {
        if (gun.isEmpty()) return;
        Inventory inv = p.getInventory();
        ItemStack there = inv.getItem(slot);
        inv.setItem(slot, gun);
        if (!there.isEmpty()) give(p, there);
    }

    private static void giveMelee(ServerPlayer p) {
        ItemStack dagger = RespawnKit.parse(ArenaClass.Kits.DAGGER);
        if (!dagger.isEmpty()) give(p, dagger);
    }

    private boolean allReady() {
        List<ServerPlayer> on = online();
        if (on.isEmpty()) return false;
        for (ServerPlayer p : on) if (!rec(p.getUUID()).ready) return false;
        return true;
    }

    /** 準備鈕（按一下準備、再按取消；0.5 秒冷卻；剩 3 秒以內不能按）。 */
    public void domToggleReady(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || phase != Phase.PREP) return;
        Rec r = rec(p.getUUID());
        if (prepTicks <= DomShop.READY_LOCK_SECONDS * 20) { deny(p, "剩 3 秒以內不能更改準備狀態"); return; }
        if (ticks - r.lastReadyTick < DomShop.READY_COOLDOWN_TICKS) return;
        r.lastReadyTick = ticks;
        r.ready = !r.ready;
        int n = 0;
        for (ServerPlayer o : online()) if (rec(o.getUUID()).ready) n++;
        broadcast(Component.literal("[準備] " + ap.name + (r.ready ? " 已準備" : " 取消準備") + "（" + n + "／" + online().size() + "）")
            .withStyle(r.ready ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        syncHud();
    }

    // ── AI（第 5 批）────────────────────────────────────────────────────────

    /** 佔點只有戰鬥階段、本回合還活著的人能打（準備、結算時 AI 不思考，只買東西）。 */
    @Override protected boolean fightingNow(ArenaPlayer ap) { return phase == Phase.ROUND && ap.alive; }

    /** 這回合開著的據點；ownSide＝已經被我方佔了一部分（進度與我方同號）。 */
    @Override
    public List<AiPoint> aiPoints(int team) {
        if (phase != Phase.ROUND) return List.of();
        List<AiPoint> out = new ArrayList<>();
        for (Point pt : points) {
            if (!pt.open) continue;
            boolean mine = team == RED ? pt.progress > 0 : pt.progress < 0;
            out.add(new AiPoint(pt.name, pt.center, pt.radius, pt.progress, mine));
        }
        return out;
    }

    /** AI 每隻各自隨機死 2～4 次換一組槍；新配法在下一個準備階段由 ensureGuns 發出（本回合不動）。 */
    @Override
    protected boolean aiRollsLoadout() { return true; }

    /** AI 準備階段：照 DomAiShop 一次買一件，沒事做就按準備；來不及（鎖定前）直接視為已準備，不拖慢開局。 */
    @Override
    public void aiPrepare(ServerPlayer ai) {
        ArenaPlayer ap = players.get(ai.getUUID());
        if (ap == null || phase != Phase.PREP) return;
        Rec r = rec(ai.getUUID());
        if (r.ready) return;
        if (prepTicks <= DomShop.READY_LOCK_SECONDS * 20 + 20) { // 快到鎖定時間：不再買、直接準備
            r.ready = true;
            syncHud();
            return;
        }
        List<DomShop.Product> prefs = new ArrayList<>();
        GunLoadout l = GunLoadouts.get(ai);
        for (String id : new String[] { l.throwA, l.throwB }) {
            DomShop.Product pr = BY_ID.get(id);
            if (pr != null) prefs.add(pr);
        }
        for (int step = 0; step < 4; step++) { // 每次最多 4 件，避免一個 tick 做太多
            DomAiShop.Action act = DomAiShop.next(ap.money, r.level, r.loss,
                heldUnits(ai, DomShop.Cat.THROW) + pendingUnits(r, DomShop.Cat.THROW),
                heldUnits(ai, DomShop.Cat.HEAL) + pendingUnits(r, DomShop.Cat.HEAL),
                heldUnits(ai, DomShop.Cat.BATTERY) + pendingUnits(r, DomShop.Cat.BATTERY), prefs);
            int money = ap.money, h = heldUnits(ai, DomShop.Cat.HEAL) + heldUnits(ai, DomShop.Cat.THROW) + heldUnits(ai, DomShop.Cat.BATTERY);
            switch (act.kind()) {
                case ARMOR -> domBuyArmor(ai, act.arg());
                case REPAIR -> domRepair(ai);
                case BUY -> domBuy(ai, act.arg());
                case NONE -> {
                    domToggleReady(ai);
                    return;
                }
            }
            // 這一步沒成功（錢沒變、東西也沒多，例如背包滿）：不要卡住，直接準備
            int h2 = heldUnits(ai, DomShop.Cat.HEAL) + heldUnits(ai, DomShop.Cat.THROW) + heldUnits(ai, DomShop.Cat.BATTERY);
            if (ap.money == money && h2 == h) {
                if (ticks - r.lastReadyTick >= DomShop.READY_COOLDOWN_TICKS) domToggleReady(ai);
                return;
            }
        }
    }

    // ── 商店 ────────────────────────────────────────────────────────────────

    private boolean canBuyNow(ArenaPlayer ap) {
        return phase == Phase.PREP || (phase == Phase.ROUND && !ap.alive);
    }

    /** 錢花下去後東西立刻給（準備階段）；陣亡旁觀時只記下，下次準備才發。 */
    private boolean immediate() { return phase == Phase.PREP; }

    @Override
    public boolean canShop(ServerPlayer p, ArenaPlayer ap) { return canBuyNow(ap); }

    // 舊商店（基地內 M 選單）已停用
    @Override public void buy(ServerPlayer p, int index) { deny(p, "請用新的商店畫面"); }
    @Override public void buySet(ServerPlayer p, int set) { deny(p, "請用新的商店畫面"); }
    @Override public boolean trySpend(ServerPlayer p, int price, String what) { return false; }

    private static DomShop.Cat catOf(ItemStack s) {
        if (s.isEmpty()) return null;
        Item it = s.getItem();
        if (it == PGBlocks.ARMOR_BATTERY.get() || it == PGBlocks.ARMOR_BATTERY_LARGE.get()) return DomShop.Cat.BATTERY;
        HotbarRules.Kind k = HotbarRules.kind(s);
        if (k == HotbarRules.Kind.THROWABLE) return DomShop.Cat.THROW;
        if (k == HotbarRules.Kind.HEALING) return DomShop.Cat.HEAL;
        return null;
    }

    private static int unitsOf(ItemStack s) {
        Item it = s.getItem();
        return it == PGBlocks.ARMOR_BATTERY_LARGE.get() || it == PGBlocks.MEDICAL_SYRINGE.get() ? 2 : 1;
    }

    @Nullable
    private static DomShop.Product productOf(ItemStack s) {
        if (s.isEmpty()) return null;
        net.minecraft.resources.ResourceLocation id = ForgeRegistries.ITEMS.getKey(s.getItem());
        return id == null ? null : BY_ID.get(id.toString());
    }

    /** 身上（含滑鼠上拿著的）這個分類的單位數。 */
    private static int heldUnits(ServerPlayer p, DomShop.Cat c) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (catOf(s) == c) n += unitsOf(s) * s.getCount();
        }
        ItemStack held = p.containerMenu.getCarried();
        if (catOf(held) == c) n += unitsOf(held) * held.getCount();
        return n;
    }

    private static int pendingUnits(Rec r, DomShop.Cat c) {
        int n = 0;
        for (int idx : r.pending) {
            DomShop.Product pr = DomShop.Product.byIndex(idx);
            if (pr != null && pr.cat == c) n += pr.units;
        }
        return n;
    }

    private static int[] heldCounts(ServerPlayer p, Rec r) {
        int[] out = new int[N];
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            DomShop.Product pr = productOf(inv.getItem(i));
            if (pr != null) out[pr.ordinal()] += inv.getItem(i).getCount();
        }
        DomShop.Product c = productOf(p.containerMenu.getCarried());
        if (c != null) out[c.ordinal()] += p.containerMenu.getCarried().getCount();
        for (int idx : r.pending) out[idx]++;
        return out;
    }

    private static boolean removeOne(ServerPlayer p, DomShop.Product pr) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (productOf(s) != pr) continue;
            s.shrink(1);
            if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
            return true;
        }
        ItemStack held = p.containerMenu.getCarried();
        if (productOf(held) == pr) { held.shrink(1); return true; }
        return false;
    }

    public void domBuy(ServerPlayer p, int index) {
        ArenaPlayer ap = players.get(p.getUUID());
        DomShop.Product pr = DomShop.Product.byIndex(index);
        if (ap == null || pr == null) return;
        if (!canBuyNow(ap)) { deny(p, "只有準備階段可以購買"); return; }
        Rec r = rec(p.getUUID());
        int held = heldUnits(p, pr.cat) + pendingUnits(r, pr.cat);
        int cap = DomShop.cap(pr.cat, r.level);
        if (!DomShop.fits(pr.cat, held, pr.units, r.level)) {
            deny(p, pr.cat == DomShop.Cat.BATTERY && cap == 0 ? "沒有護甲不能攜帶電池" : "已達攜帶上限（" + held + "／" + cap + "）");
            return;
        }
        if (ap.money < pr.price) { deny(p, "金錢不足！還差 $" + (pr.price - ap.money)); return; }
        if (immediate()) {
            Item item = ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(pr.itemId));
            if (item == null) return;
            ItemStack st = new ItemStack(item);
            HotbarRules.insert(p, st);
            if (!st.isEmpty()) { deny(p, "背包已滿"); return; }
        } else {
            r.pending.add(index);
        }
        ap.money -= pr.price;
        r.bought[index]++;
        r.refundable[index]++;
        p.displayClientMessage(Component.literal("-$" + pr.price + " " + pr.label + (immediate() ? "" : "（下回合準備時發放）")).withStyle(ChatFormatting.RED), true);
        syncHud();
    }

    public void domRefund(ServerPlayer p, int index) {
        ArenaPlayer ap = players.get(p.getUUID());
        DomShop.Product pr = DomShop.Product.byIndex(index);
        if (ap == null || pr == null) return;
        if (!canBuyNow(ap)) { deny(p, "只有準備階段可以退款"); return; }
        Rec r = rec(p.getUUID());
        if (r.refundable[index] <= 0) { deny(p, "只能退這個回合買的、沒丟過的"); return; }
        if (!r.pending.remove((Integer) index) && !removeOne(p, pr)) { deny(p, "身上沒有這個物品"); return; }
        r.refundable[index]--;
        r.bought[index]--;
        ap.money += pr.price;
        p.displayClientMessage(Component.literal("+$" + pr.price + " 退款 " + pr.label).withStyle(ChatFormatting.GREEN), true);
        syncHud();
    }

    /** 本回合第一次動到護甲（買、修）：記下起點，之後退款能還原。 */
    private void beginArmorWindow(ServerPlayer p, Rec r) {
        if (r.armorSpent > 0) return;
        r.baseLevel = r.level;
        r.baseLoss = r.loss;
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        r.baseShield = chest.getItem() instanceof ArmorItem ? EvoShieldSystem.getShield(chest) : 0;
    }

    public void domBuyArmor(ServerPlayer p, int level) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null || level < 1 || level > 4) return;
        if (!canBuyNow(ap)) { deny(p, "只有準備階段可以購買"); return; }
        Rec r = rec(p.getUUID());
        int cost = DomShop.armorBuyCost(r.level, r.loss, level);
        if (cost < 0) { deny(p, "已經有同等或更高階、而且沒有損耗的護甲"); return; }
        if (ap.money < cost) { deny(p, "金錢不足！還差 $" + (cost - ap.money)); return; }
        beginArmorWindow(p, r);
        ap.money -= cost;
        r.armorSpent += cost;
        r.level = level;
        r.loss = 0;
        if (immediate()) MatchArmor.equipOwned(p, level, 0);
        p.displayClientMessage(Component.literal("-$" + cost + " " + DomShop.ARMOR_NAMES[level]).withStyle(ChatFormatting.RED), true);
        syncHud();
    }

    public void domRepair(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null) return;
        if (!canBuyNow(ap)) { deny(p, "只有準備階段可以修理"); return; }
        Rec r = rec(p.getUUID());
        int cost = r.level <= 0 ? 0 : DomShop.repairCost(r.loss);
        if (cost <= 0) { deny(p, "護甲沒有損耗"); return; }
        if (ap.money < cost) { deny(p, "金錢不足！還差 $" + (cost - ap.money)); return; }
        beginArmorWindow(p, r);
        ap.money -= cost;
        r.armorSpent += cost;
        r.loss = 0;
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        if (immediate() && MatchArmor.ownedBy(chest, p.getUUID())) {
            EvoShieldSystem.setCapLoss(chest, 0);
            EvoShieldSystem.syncPlayerArmorState(p, true);
        }
        p.displayClientMessage(Component.literal("-$" + cost + " 修理護甲").withStyle(ChatFormatting.RED), true);
        syncHud();
    }

    public void domRefundArmor(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null) return;
        if (!canBuyNow(ap)) { deny(p, "只有準備階段可以退款"); return; }
        Rec r = rec(p.getUUID());
        if (r.armorSpent <= 0) { deny(p, "本回合沒有買或修過護甲"); return; }
        int refund = r.armorSpent;
        r.armorSpent = 0;
        r.level = r.baseLevel;
        r.loss = r.baseLoss;
        ap.money += refund;
        if (immediate()) {
            if (r.level <= 0) MatchArmor.clear(p, false);
            else {
                MatchArmor.equipOwned(p, r.level, r.loss);
                ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
                EvoShieldSystem.setShield(chest, Math.min(EvoShieldSystem.maxShield(chest), r.baseShield)); // 退款不會變成免費補盾
                EvoShieldSystem.syncPlayerArmorState(p, true);
            }
        }
        p.displayClientMessage(Component.literal("+$" + refund + " 退回護甲").withStyle(ChatFormatting.GREEN), true);
        refundExcessBatteries(p, ap, r);
        syncHud();
    }

    /** 護甲退成低階後，電池超過新的上限：多的退錢收回（先收大的）。 */
    private void refundExcessBatteries(ServerPlayer p, ArenaPlayer ap, Rec r) {
        int cap = DomShop.cap(DomShop.Cat.BATTERY, r.level);
        int[] held = heldCounts(p, r);
        int small = held[DomShop.Product.BATTERY_SMALL.ordinal()], large = held[DomShop.Product.BATTERY_LARGE.ordinal()];
        int[] rem = DomShop.batteryRemoval(small, large, cap);
        int money = 0;
        for (int k = 0; k < rem[1]; k++) money += takeBack(p, r, DomShop.Product.BATTERY_LARGE);
        for (int k = 0; k < rem[0]; k++) money += takeBack(p, r, DomShop.Product.BATTERY_SMALL);
        if (money > 0) {
            ap.money += money;
            p.sendSystemMessage(Component.literal("[商店] 護甲降階，多出的電池已收回並退款 $" + money).withStyle(ChatFormatting.YELLOW));
        }
    }

    /** 收回一個商品並退全額（待發的先收）。 */
    private int takeBack(ServerPlayer p, Rec r, DomShop.Product pr) {
        int idx = pr.ordinal();
        if (!r.pending.remove((Integer) idx) && !removeOne(p, pr)) return 0;
        if (r.refundable[idx] > 0) r.refundable[idx]--;
        if (r.bought[idx] > 0) r.bought[idx]--;
        return pr.price;
    }

    /** 下單的東西準備開始時發出去；放不下的退款。 */
    private void deliverPending(ServerPlayer p, Rec r) {
        if (r.pending.isEmpty()) return;
        ArenaPlayer ap = players.get(p.getUUID());
        for (Iterator<Integer> it = r.pending.iterator(); it.hasNext(); ) {
            int idx = it.next();
            DomShop.Product pr = DomShop.Product.byIndex(idx);
            it.remove();
            Item item = pr == null ? null : ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(pr.itemId));
            if (item == null) continue;
            ItemStack st = new ItemStack(item);
            HotbarRules.insert(p, st);
            if (!st.isEmpty()) {
                ap.money += pr.price;
                if (r.refundable[idx] > 0) r.refundable[idx]--;
                if (r.bought[idx] > 0) r.bought[idx]--;
                p.sendSystemMessage(Component.literal("[商店] 背包放不下 " + pr.label + "，已退款 $" + pr.price).withStyle(ChatFormatting.YELLOW));
            }
        }
        p.inventoryMenu.broadcastChanges();
    }

    /** 超過攜帶上限的丟在腳邊（墓碑、背包畫面轉移進來的，或護甲降階後）。 */
    private void enforceCaps(ServerPlayer p, Rec r) {
        boolean dropped = false;
        for (DomShop.Cat c : DomShop.Cat.values()) {
            int excess = heldUnits(p, c) + pendingUnits(r, c) - DomShop.cap(c, r.level);
            if (excess <= 0) continue;
            Inventory inv = p.getInventory();
            for (int i = inv.getContainerSize() - 1; i >= 0 && excess > 0; i--) {
                ItemStack s = inv.getItem(i);
                if (catOf(s) != c) continue;
                int unit = unitsOf(s);
                while (!s.isEmpty() && excess > 0) {
                    ItemStack one = s.split(1);
                    noteTossed(p, one);
                    HotbarRules.dropAtFeet(p, one);
                    excess -= unit;
                    dropped = true;
                }
                if (s.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
            }
        }
        if (dropped) {
            p.inventoryMenu.broadcastChanges();
            p.displayClientMessage(Component.literal("超過攜帶上限，多的已丟在腳邊").withStyle(ChatFormatting.YELLOW), true);
        }
    }

    /** 可退數量不會超過持有數量（用掉、轉走就不能退）。 */
    private void reconcileRefundable(ServerPlayer p, Rec r) {
        int[] held = heldCounts(p, r);
        for (int i = 0; i < N; i++) if (r.refundable[i] > held[i]) r.refundable[i] = held[i];
    }

    /** 丟出去的東西不能退（撿回來也不行）。 */
    private void noteTossed(ServerPlayer p, ItemStack stack) {
        DomShop.Product pr = productOf(stack);
        if (pr != null) rec(p.getUUID()).refundable[pr.ordinal()] = 0;
    }

    @Override
    public void onTossed(ServerPlayer p, ItemEntity dropped) {
        noteTossed(p, dropped.getItem());
    }

    /** 撿取：超過攜帶上限不能撿；特殊道具已經有一個時互換（原本那個留在地上）。 */
    @Override
    public boolean handlePickup(ServerPlayer p, ItemEntity item) {
        ArenaPlayer ap = players.get(p.getUUID());
        if (ap == null) return false;
        ItemStack st = item.getItem();
        if (HotbarRules.kind(st) == HotbarRules.Kind.SPECIAL) {
            ItemStack cur = SpecialSlot.get(p);
            if (cur.isEmpty() || st.isEmpty()) return false;
            SpecialSlot.set(p, st.copyWithCount(1));
            item.setItem(cur.copy());
            item.setPickUpDelay(40);
            p.displayClientMessage(Component.literal("已換上新的特殊道具，原本的留在地上").withStyle(ChatFormatting.GOLD), true);
            p.playNotifySound(SoundEvents.ITEM_PICKUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.4f, 1.2f);
            return true;
        }
        DomShop.Cat c = catOf(st);
        if (c == null) return false;
        Rec r = rec(p.getUUID());
        int held = heldUnits(p, c) + pendingUnits(r, c);
        int add = unitsOf(st) * st.getCount();
        if (held + add <= DomShop.cap(c, r.level)) return false;
        int last = pickupWarn.getOrDefault(p.getUUID(), -100);
        if (ticks - last >= 40) {
            pickupWarn.put(p.getUUID(), ticks);
            p.displayClientMessage(Component.literal("已達攜帶上限（" + held + "／" + DomShop.cap(c, r.level) + "）").withStyle(ChatFormatting.RED), true);
        }
        return true;
    }

    // ── HUD ─────────────────────────────────────────────────────────────────

    @Override protected Vec3 spawnOf(ArenaPlayer ap) { return randomTeamSpawn(ap.team); }

    /** 佔點回合中死亡是旁觀到下一回合，不用重生倒數。 */
    @Override protected int respawnDelaySeconds() { return 0; }

    @Override
    protected void syncHud() {
        super.syncHud();
        int on = online().size(), readyN = 0;
        for (ServerPlayer o : online()) if (rec(o.getUUID()).ready) readyN++;
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            Rec r = rec(p.getUUID());
            boolean allowed = phase == Phase.PREP && prepTicks > DomShop.READY_LOCK_SECONDS * 20;
            int[] bought = r.bought.clone(), refundable = r.refundable.clone();
            PGNetwork.sendTo(p, new DomShopStatePacket((byte) phase.ordinal(), canBuyNow(ap), phase == Phase.ROUND && !ap.alive, r.ready,
                readyN, on, allowed, r.level, r.armorSpent > 0, (float) r.loss, r.level <= 0 ? 0 : DomShop.repairCost(r.loss),
                bought, refundable, heldCounts(p, r)));
        }
    }

    @Override
    protected List<ScoreLine> scoreLines(ArenaPlayer viewer) {
        return List.of(new ScoreLine(rgb(ChatFormatting.RED), "紅隊", redScore, targetScore, "存活 " + aliveCount(RED)),
            new ScoreLine(rgb(ChatFormatting.BLUE), "藍隊", blueScore, targetScore, "存活 " + aliveCount(BLUE)));
    }

    @Override
    protected int timerSeconds() {
        return switch (phase) {
            case ROUND -> Math.max(0, cfg.domRoundSeconds.get() - roundSeconds);
            case PREP -> Math.max(0, (prepTicks + 19) / 20);
            case RESULT -> Math.max(0, phaseSeconds);
        };
    }

    @Override
    protected String timerLabel() {
        return switch (phase) {
            case RESULT -> "回合結算";
            case PREP -> "準備（可以購買）";
            case ROUND -> roundSeconds < cfg.domFreezeSeconds.get() ? "佔領凍結 " + (cfg.domFreezeSeconds.get() - roundSeconds) + " 秒" : "回合時間";
        };
    }

    @Override
    protected String statusLine(ArenaPlayer viewer) {
        StringBuilder sb = new StringBuilder();
        int max = captureMax();
        for (Point pt : points) {
            if (!pt.open) continue;
            if (sb.length() > 0) sb.append("　");
            String owner = pt.progress > 0 ? "§c紅" : pt.progress < 0 ? "§9藍" : "§7中立";
            sb.append("§e◆").append(pt.name).append("點 ").append(owner).append("§f ").append(Math.abs(pt.progress)).append("/").append(max);
            if (pt.red > 0 && pt.blue > 0) sb.append(" §6⚠爭奪中");
        }
        return sb.length() == 0 ? "" : sb.toString();
    }

    @Override
    protected String scoreSummary() { return "紅隊 " + redScore + " : " + blueScore + " 藍隊（" + round + " 回合）"; }
}
