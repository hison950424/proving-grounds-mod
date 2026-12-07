package com.provinggrounds.modes.arena;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.br.RespawnKit;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 檔案: GkMode.java
 * 目的: 槍王之王（照舊版 gamemode/gk）。所有隊伍（含孤狼）都能參加，沒有商店、沒有職業。
 *   計畫書 AP-04：固定 9 階（沒有投擲物階段）。每位參賽者各自抽：第 1～7 階是 7 把互不重複的隨機槍、
 *   第 8 階從自己那 7 把裡隨機挑 1 把、第 9 階近戰（沒有任何特殊道具滿 15 秒補 1 個、移速 +100%）。
 *   每把槍另外抽好 6 類配件各 2 個。隊伍累積擊殺「人數 × 倍率」就整隊晉級；最後一階段完成就獲勝。
 *   計畫書 AP-05：死亡重生時沒有任何特殊道具就補 1 個。
 *   重生在 126 個隨機重生點之一，血量 100；開局隨機一種防具（無／皮革／金／鐵，不會壞、脫不掉）。
 */
public final class GkMode extends ArenaMode {

    /** 一個隊伍的進度。 */
    private static final class Progress {
        final String key, label;
        final int color;
        int stage = 1, kills;
        Progress(String key, String label, int color) { this.key = key; this.label = label; this.color = color; }
    }

    private static final String[] ATTACH_TYPES = { "mag", "scope", "muzzle", "stock", "grip" };
    /** 槍王之王丟棄槍械的專屬拾取者 NBT 標記（除了丟棄者本人以外無法撿起）。 */
    private static final String GK_OWNER_TAG = "pg_gk_owner";

    /** 計畫書 AP-04：總階數、不重複槍階數。 */
    private static final int STAGES = 9, UNIQUE_GUNS = 7;
    /** 第 9 階身上沒有特殊道具要等多久才補發（tick）。 */
    private static final int FINAL_SPECIAL_DELAY = 15 * 20;
    private static final Identifier FINAL_SPEED_ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "gk_final_speed");

    /** 一個階段的裝備：武器、顯示名稱、配件。 */
    private record Stage(ArenaData.GkEntry weapon, String label, List<String> attachments) {}

    private final int multiplier;
    /** 可抽的槍（含類別名稱）與近戰武器。 */
    private final List<Map.Entry<ArenaData.GkEntry, String>> gunPool = new ArrayList<>();
    private final List<ArenaData.GkEntry> meleePool = new ArrayList<>();
    /** 每位玩家自己的 9 階裝備。 */
    private final Map<UUID, List<Stage>> loadouts = new HashMap<>();
    /** 第 9 階的玩家從哪個 tick 起身上沒有特殊道具。 */
    private final Map<UUID, Integer> noSpecialSince = new HashMap<>();
    private final Map<String, Progress> progress = new LinkedHashMap<>();
    /** 每位玩家丟在地上尚未清除的武器實體 UUID。 */
    private final Map<UUID, List<UUID>> tossedDrops = new HashMap<>();
    /** 每位玩家目前連續「身上沒有武器」的秒數（滿 5 秒自動補發並清除剛剛丟棄的武器）。 */
    private final Map<UUID, Integer> unarmedSeconds = new HashMap<>();
    private int armorTier;
    /** 冠軍已經產生：同一刻的第二個擊殺不再結算。 */
    private boolean matchEnded;
    /** 被打破的玻璃（隔一段時間復原）。 */
    private final GlassRestore glass = new GlassRestore();

    @Override public boolean allowsGlassDamage(net.minecraft.core.BlockPos pos) { return true; }

    @Override
    public void onGlassBroken(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState originalState) {
        glass.add(pos, originalState, ticks);
    }

    public GkMode(MinecraftServer server, int multiplier) {
        super(server);
        this.multiplier = Math.max(1, multiplier);
    }

    @Override public GameManager.GameMode kind() { return GameManager.GameMode.GK; }
    @Override public String title() { return "槍王之王"; }
    @Override public boolean usesShop() { return false; }
    @Override public boolean usesClasses() { return false; }
    /** 槍王之王允許丟棄槍械（丟出後鎖定僅限本人撿取，無武器 5 秒自動補發並清除丟棄的槍）。 */
    @Override protected boolean allowToss(ItemStack stack) { return GunCompat.gunId(stack) != null; }

    @Override
    public void onTossed(ServerPlayer p, net.minecraft.world.entity.item.ItemEntity dropped) {
        if (GunCompat.gunId(dropped.getItem()) == null) return;
        dropped.getPersistentData().store(GK_OWNER_TAG, UUIDUtil.CODEC, p.getUUID());
        tossedDrops.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).add(dropped.getUUID());
    }

    @Override
    public boolean handlePickup(ServerPlayer p, net.minecraft.world.entity.item.ItemEntity item) {
        UUID owner = item.getPersistentData().read(GK_OWNER_TAG, UUIDUtil.CODEC).orElse(null);
        if (owner == null) return false;
        if (!owner.equals(p.getUUID())) return true; // 除了丟棄者本人以外的人無法撿起
        List<UUID> list = tossedDrops.get(owner);
        if (list != null) list.remove(item.getUUID());
        unarmedSeconds.remove(owner);
        return false;
    }

    /** 清除某位玩家先前丟在地上（被標記為自己專屬）的武器實體。 */
    private void discardTossedDrops(UUID owner) {
        List<UUID> list = tossedDrops.remove(owner);
        if (list != null) {
            for (UUID eid : list) {
                var e = level.getEntity(eid);
                if (e != null && !e.isRemoved()) e.discard();
            }
        }
        // 保險掃描：確保場上所有標記為該玩家丟出的武器都清乾淨
        for (var e : level.getEntities(EntityTypes.ITEM,
                it -> owner.equals(it.getPersistentData().read(GK_OWNER_TAG, UUIDUtil.CODEC).orElse(null)))) {
            e.discard();
        }
    }

    @Override
    protected void onFinish() {
        for (ServerPlayer p : online()) setFinalSpeed(p, false);
        glass.restoreAll(this::restoreGlassBlock);
        for (UUID id : new ArrayList<>(tossedDrops.keySet())) discardTossedDrops(id);
        tossedDrops.clear();
        unarmedSeconds.clear();
    }

    private int stages() { return gunPool.isEmpty() ? 0 : STAGES; }

    /** 階段索引一律夾在清單範圍內（清單為空回傳 0，呼叫端要先看 stages()）。 */
    private int safeTier(int tier) { return Math.max(0, Math.min(stages() - 1, tier)); }

    /** 清單是空的或武器做不出來時的保底手槍。 */
    private static final String FALLBACK_PISTOL = "provinggrounds:glock_17";

    /** 這位玩家的 9 階裝備（第一次用到時抽好，整場固定）。 */
    private List<Stage> loadout(UUID id) {
        return loadouts.computeIfAbsent(id, k -> rollLoadout());
    }

    private List<Stage> rollLoadout() {
        Random rand = new Random();
        List<Map.Entry<ArenaData.GkEntry, String>> pool = new ArrayList<>(gunPool);
        Collections.shuffle(pool, rand);
        List<Stage> out = new ArrayList<>();
        for (int i = 0; i < UNIQUE_GUNS && !pool.isEmpty(); i++) {
            var pick = pool.get(i % pool.size()); // 槍池不到 7 把（槍包缺很多）才會重複
            out.add(new Stage(pick.getKey(), pick.getValue(), rollAttachments(rand)));
        }
        Stage again = out.get(rand.nextInt(out.size())); // 第 8 階：前 7 階的其中一把
        out.add(new Stage(again.weapon(), "復刻" + again.label(), again.attachments()));
        ArenaData.GkEntry melee = meleePool.isEmpty() ? new ArenaData.GkEntry(null, "provinggrounds:tactical_dagger", 1)
            : meleePool.get(rand.nextInt(meleePool.size()));
        out.add(new Stage(melee, "近戰", List.of()));
        return out;
    }

    private static List<String> rollAttachments(Random rand) {
        Map<String, List<String>> pools = ArenaData.gkAttachments();
        List<String> att = new ArrayList<>();
        for (String type : ATTACH_TYPES) {
            List<String> pool = pools.getOrDefault(type, List.of());
            for (int i = 0; i < 2 && !pool.isEmpty(); i++) att.add(pool.get(rand.nextInt(pool.size())));
        }
        return att;
    }

    /** 這一階的武器；做不出來就往前找上一階能用的，再不行給保底手槍。 */
    private ItemStack getWeaponForTier(List<Stage> list, int tier) {
        for (int i = Math.min(safeTier(tier), list.size() - 1); i >= 0; i--) {
            ItemStack weapon = weaponStack(list.get(i).weapon());
            if (weapon != null && !weapon.isEmpty()) return weapon;
        }
        com.provinggrounds.ProvingGroundsMod.LOGGER.warn("GK: no usable weapon for tier {}, giving fallback pistol.", tier);
        Identifier id = Identifier.tryParse(FALLBACK_PISTOL);
        ItemStack pistol = id == null ? null : GunCompat.createLoadedGun(id, null);
        return pistol == null ? ItemStack.EMPTY : pistol;
    }

    /** 這個人目前階段的裝備（還沒有槍池時回傳 null）。 */
    @javax.annotation.Nullable
    private Stage stageOf(UUID id, Progress pr) {
        if (stages() == 0) return null;
        List<Stage> list = loadout(id);
        return list.get(Math.min(safeTier(pr.stage - 1), list.size() - 1));
    }

    private boolean armedFor(ServerPlayer p, Stage st) {
        if (st.weapon().gun() != null) return hasGun(p);
        return st.weapon().item() != null && count(p, RespawnKit.parse(st.weapon().item())) > 0;
    }

    /** 隊伍照大廳的分隊（沒分隊的人當孤狼，每人一隊）。 */
    @Override
    protected void assignTeams(List<ServerPlayer> participants) {
        TeamManager tm = TeamManager.get();
        for (ServerPlayer p : participants) {
            ArenaPlayer ap = new ArenaPlayer(p.getUUID(), p.getGameProfile().name());
            TeamManager.Team t = tm.getTeam(p).orElse(TeamManager.Team.SOLO);
            if (t == TeamManager.Team.SOLO) tm.assignTeam(p, TeamManager.Team.SOLO);
            ap.team = t.id;
            ap.teamKey = tm.teamKey(p.getUUID());
            players.put(p.getUUID(), ap);
            Progress pr = progress.computeIfAbsent(ap.teamKey, k -> new Progress(k,
                t == TeamManager.Team.SOLO ? ap.name : t.displayName, rgb(t == TeamManager.Team.SOLO ? ChatFormatting.GRAY : t.color)));
        }
    }

    /**
     * 晉級門檻 ＝ 目前隊伍人數 × 倍率（計畫書 5 的 C4）。掉線的人在被移出比賽前都算人數；
     * 人數一變（移出、換隊）門檻就跟著變。
     */
    private int needed(Progress pr) {
        int members = 0;
        for (ArenaPlayer ap : players.values()) if (ap.teamKey.equals(pr.key)) members++;
        return Math.max(1, members * multiplier);
    }

    /** 擊殺數到門檻就晉級一階；多出來的擊殺帶到下一階段（同一刻兩個擊殺不會被吃掉）。回傳是否結束比賽。 */
    private boolean checkAdvance(Progress pr) {
        int need = needed(pr);
        if (pr.kills < need || matchEnded || isEnding()) return false;
        pr.kills -= need;
        return advance(pr);
    }

    @Override
    protected void onRemoved(ArenaPlayer ap) {
        // 人數變少：門檻在下一次 tick 的 checkAdvance 重算，已經達到就立刻晉級
    }

    @Override
    protected boolean usesAntiCamp() { return false; }

    // ── 測試指令（/pg arena debug）──

    @Override
    public String debug(String action, String arg, int n) {
        return switch (action) {
            case "advance" -> debugAdvance(arg) ? "已讓 " + arg + " 晉級" : "找不到隊伍 " + arg + "（可用隊伍名稱或孤狼玩家名）";
            case "addkills" -> debugAddKills(arg, n) ? "已加 " + n + " 擊殺給 " + arg : "找不到隊伍 " + arg;
            default -> super.debug(action, arg, n);
        };
    }

    public boolean debugAdvance(String teamKeyOrName) {

        for (Progress pr : progress.values()) {
            if (pr.key.equalsIgnoreCase(teamKeyOrName) || pr.label.equalsIgnoreCase(teamKeyOrName)) { pr.kills = 0; advance(pr); return true; }
        }
        return false;
    }

    public boolean debugAddKills(String teamKeyOrName, int n) {
        for (Progress pr : progress.values()) {
            if (pr.key.equalsIgnoreCase(teamKeyOrName) || pr.label.equalsIgnoreCase(teamKeyOrName)) { pr.kills += n; return true; }
        }
        return false;
    }

    /** 原生槍械 目前載入的所有槍 ID（拿不到就是空集合，不做過濾）。 */
    private static java.util.Set<String> knownGuns() {
        return com.provinggrounds.compat.GunCompat.allGunIds();
    }

    @Override
    protected void onStart() {
        java.util.Set<String> known = knownGuns();
        for (ArenaData.GkCategory c : ArenaData.gkCategories()) {
            if (c.name().equals("投擲物")) continue; // 計畫書 AP-04：沒有投擲物階段
            for (ArenaData.GkEntry e : c.items()) {
                if (e.gun() != null) {
                    // 武器清單裡有 原生槍械 沒有的槍（槍包沒裝或改名）：略過並寫 log，不要崩潰（計畫書 5 的 C6）
                    if (!known.isEmpty() && !known.contains(e.gun())) {
                        com.provinggrounds.ProvingGroundsMod.LOGGER.warn("GK: unknown gun id {} in category {}, skipped.", e.gun(), c.name());
                        continue;
                    }
                    gunPool.add(Map.entry(e, c.name()));
                } else if (e.item() != null && (e.item().contains("tactical_dagger") || e.item().contains("karambit") || e.item().contains("baseball_bat"))) {
                    meleePool.add(e);
                }
            }
        }
        armorTier = new Random().nextInt(4); // 0 無、1 皮革、2 金、3 鐵
        clearFloorItems();
        clearGkFloorItems();
    }

    /** 開局清掉槍王之王場地的地板物品：除了預設範圍，再涵蓋所有槍王重生點周圍（它們不一定在紅藍重生點附近）。 */
    private void clearGkFloorItems() {
        for (Vec3 v : arenaGkSpawns()) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(v, v).inflate(80, 40, 80);
            for (net.minecraft.world.entity.item.ItemEntity e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box)) e.discard();
        }
    }

    @Override
    protected void prepare(ServerPlayer p, ArenaPlayer ap, boolean giveGun) {
        super.prepare(p, ap, giveGun);
        ensureOne(p, cfg.gkMedkit.get());
        if (giveGun) {
            giveArmor(p);
            giveStage(p, ap);
        }
    }

    private void giveArmor(ServerPlayer p) {
        Item[][] sets = {
            {},
            { Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS },
            { Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS },
            { Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS } };
        EquipmentSlot[] slots = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
        Item[] set = sets[Math.max(0, Math.min(3, armorTier))];
        for (int i = 0; i < set.length; i++) {
            ItemStack s = com.provinggrounds.core.EvoShieldSystem.initializeArmor(new ItemStack(set[i]));
            com.provinggrounds.data.helper.PgItemDataHelper.setBoolean(s, "Unbreakable", true);
            s.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BINDING_CURSE), 1);
            p.setItemSlot(slots[i], s);
        }
    }

    /** 清掉舊階段的武器、發這一階段的武器與配件。 */
    private void giveStage(ServerPlayer p, ArenaPlayer ap) {
        Progress pr = progress.get(ap.teamKey);
        int idx = safeTier((pr == null ? 1 : pr.stage) - 1);
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (GunCompat.gunId(s) != null || GunCompat.isAttachment(s)
                    || s.getItem() instanceof com.provinggrounds.item.PgMeleeItem
                    || s.getItem() instanceof com.provinggrounds.item.PgThrowableItem) {
                inv.setItem(i, ItemStack.EMPTY);
            }
        }
        if (stages() == 0) return;
        List<Stage> list = loadout(p.getUUID());
        ItemStack weapon = getWeaponForTier(list, idx);
        if (!weapon.isEmpty()) {
            // 放在手上那一格
            if (inv.getSelectedItem().isEmpty()) inv.setItem(inv.getSelectedSlot(), weapon);
            else give(p, weapon);
        }
        if (idx < list.size()) for (String a : list.get(idx).attachments()) give(p, RespawnKit.parse(a));
    }

    private static ItemStack weaponStack(ArenaData.GkEntry e) {
        if (e.gun() != null) {
            Identifier id = Identifier.tryParse(e.gun());
            return id == null ? ItemStack.EMPTY : GunCompat.createLoadedGun(id, null);
        }
        return RespawnKit.parse(e.item() + " " + e.count());
    }

    @Override
    protected void tickRules() {
        glass.tick(level, ticks, this::restoreGlassBlock);
        for (Progress pr : new ArrayList<>(progress.values())) if (checkAdvance(pr)) return;
        for (ServerPlayer p : online()) tickFinalStage(p);
        if (ticks % 20 != 0) return;
        // 每秒檢查：醫療包補滿、以及沒有武器 5 秒自動補發本階段武器並清除丟棄武器
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap == null || p.isRemoved()) continue;
            Progress pr = progress.get(ap.teamKey);
            if (pr == null || stages() == 0 || p.isSpectator() || !p.isAlive()) {
                unarmedSeconds.remove(p.getUUID());
                continue;
            }
            if (armedFor(p, stageOf(p.getUUID(), pr))) {
                unarmedSeconds.remove(p.getUUID());
            } else {
                int sec = unarmedSeconds.merge(p.getUUID(), 1, Integer::sum);
                if (sec >= 5) {
                    unarmedSeconds.remove(p.getUUID());
                    discardTossedDrops(p.getUUID());
                    giveStage(p, ap);
                    p.sendOverlayMessage(Component.literal("已自動補發本階段武器並清除丟棄的武器").withStyle(ChatFormatting.GOLD));
                } else {
                    p.sendOverlayMessage(Component.literal("沒有武器：" + (5 - sec) + " 秒後自動補發本階段武器").withStyle(ChatFormatting.YELLOW));
                }
            }
            ensureOne(p, cfg.gkMedkit.get());
        }
    }

    /** 計畫書 AP-04：第 9 階期間移速 +100%，身上沒有任何特殊道具滿 15 秒補 1 個（死亡、拿到道具就重新計時）。 */
    private void tickFinalStage(ServerPlayer p) {
        ArenaPlayer ap = players.get(p.getUUID());
        Progress pr = ap == null ? null : progress.get(ap.teamKey);
        boolean on = pr != null && stages() > 0 && pr.stage >= STAGES && p.isAlive() && !p.isSpectator() && ap.respawnAt < 0;
        setFinalSpeed(p, on);
        if (!on || com.provinggrounds.special.DomGear.hasAnySpecial(p)) {
            noSpecialSince.remove(p.getUUID());
        } else if (ticks - noSpecialSince.computeIfAbsent(p.getUUID(), k -> ticks) >= FINAL_SPECIAL_DELAY) {
            noSpecialSince.remove(p.getUUID());
            grantSpecialIfNone(p, "最終階段補給");
        }
    }

    private static void setFinalSpeed(ServerPlayer p, boolean on) {
        var attr = p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (attr == null) return;
        boolean has = attr.getModifier(FINAL_SPEED_ID) != null;
        if (on && !has) {
            attr.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(FINAL_SPEED_ID, 1.0,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        } else if (!on && has) {
            attr.removeModifier(FINAL_SPEED_ID);
        }
    }

    /** 計畫書 AP-04／AP-05：沒有任何特殊道具就發 1 個（走團隊死鬥同一個發放介面；特殊道具模式關閉時不發）。 */
    private static void grantSpecialIfNone(ServerPlayer p, String why) {
        if (!com.provinggrounds.special.SpecialConfig.enabledSafe() || com.provinggrounds.special.DomGear.hasAnySpecial(p)) return;
        com.provinggrounds.special.DomGear.giveRandom(p, why);
    }

    @Override
    protected void onKill(ServerPlayer killer, ArenaPlayer k, ServerPlayer victim, ArenaPlayer v) {
        Progress pr = progress.get(k.teamKey);
        if (pr == null) return;
        pr.kills++;
        checkAdvance(pr);
    }

    /** 晉級一階（整隊換武器）；完成最後階段就獲勝。回傳是否結束比賽。 */
    private boolean advance(Progress pr) {
        // 階段永遠停在合法範圍（1～stages）；最後一階完成直接結算，不再往下一格取武器
        if (pr.stage >= stages()) {
            if (matchEnded || isEnding()) return true;
            matchEnded = true;
            Set<UUID> winners = new HashSet<>();
            for (ArenaPlayer ap : players.values()) if (ap.teamKey.equals(pr.key)) winners.add(ap.id);
            endMatch(Component.literal(pr.label + " 成為槍王！").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), winners);
            return true;
        }
        pr.stage++;
        for (ServerPlayer p : new ArrayList<>(online())) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap == null || p.isRemoved() || !ap.teamKey.equals(pr.key)) continue;
            unarmedSeconds.remove(p.getUUID());
            discardTossedDrops(p.getUUID());
            giveStage(p, ap);
            com.provinggrounds.network.PGNetwork.sendTo(p, new com.provinggrounds.network.TacticalAudioPacket(
                com.provinggrounds.network.TacticalAudioPacket.KIND_UPGRADE,
                SoundEvents.PLAYER_LEVELUP, 0.70f));
            Stage st = stageOf(p.getUUID(), pr);
            p.sendOverlayMessage(Component.literal("晉級！第 " + pr.stage + " 階段：" + (st == null ? "" : st.label())).withStyle(ChatFormatting.GOLD));
        }
        broadcast(Component.literal("[槍王] " + pr.label + " 晉級到第 " + pr.stage + "／" + stages() + " 階段").withStyle(ChatFormatting.YELLOW));
        return false;
    }

    /** 重生：隨機重生點、血量 100、補彈藥箱與醫療包（武器 keepInventory 保留）。 */
    @Override
    protected void doRespawn(ServerPlayer p, ArenaPlayer ap) {
        super.doRespawn(p, ap);
        unarmedSeconds.remove(p.getUUID());
        Progress pr = progress.get(ap.teamKey);
        if (pr != null && stages() > 0 && !armedFor(p, stageOf(p.getUUID(), pr))) {
            discardTossedDrops(p.getUUID());
            giveStage(p, ap);
        }
        grantSpecialIfNone(p, "死亡重生補給"); // 計畫書 AP-05
    }

    @Override
    protected Vec3 spawnOf(ArenaPlayer ap) {
        List<Vec3> spawns = arenaGkSpawns();
        if (spawns.isEmpty()) return teamSpawn(RED);
        return spawns.get(level.getRandom().nextInt(spawns.size()));
    }

    @Override
    protected List<ScoreLine> scoreLines(ArenaPlayer viewer) {
        List<Progress> list = new ArrayList<>(progress.values());
        list.sort((a, b) -> a.stage != b.stage ? Integer.compare(b.stage, a.stage) : Integer.compare(b.kills * needed(a), a.kills * needed(b)));
        List<ScoreLine> out = new ArrayList<>();
        Progress mine = progress.get(viewer.teamKey);
        for (int i = 0; i < list.size() && out.size() < 6; i++) out.add(line(list.get(i)));
        if (mine != null && list.indexOf(mine) >= 6) out.add(line(mine));
        return out;
    }

    private ScoreLine line(Progress pr) {
        String cat = stages() == 0 ? "" : pr.stage >= STAGES ? "近戰" : "槍械";
        return new ScoreLine(pr.color, pr.label, pr.stage, stages(), cat + " " + pr.kills + "/" + needed(pr));
    }

    @Override
    protected String statusLine(ArenaPlayer viewer) {
        Progress pr = progress.get(viewer.teamKey);
        if (pr == null || stages() == 0) return "";
        int stage = Math.max(1, Math.min(stages(), pr.stage));
        List<Stage> list = loadout(viewer.id);
        String next = stage < stages() ? "　下一階段：" + list.get(stage).label() : "　最後一階段！";
        return "第 " + stage + "／" + stages() + " 階段：" + list.get(stage - 1).label() + "　擊殺 " + pr.kills + "/" + needed(pr) + next;
    }

    @Override
    protected String scoreSummary() {
        List<Progress> list = new ArrayList<>(progress.values());
        list.sort((a, b) -> Integer.compare(b.stage, a.stage));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, list.size()); i++) {
            if (i > 0) sb.append("　");
            sb.append(list.get(i).label).append(" 第").append(Math.min(list.get(i).stage, stages())).append("階");
        }
        return sb.toString();
    }
}
