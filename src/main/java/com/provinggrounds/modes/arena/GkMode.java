package com.provinggrounds.modes.arena;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.br.RespawnKit;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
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
 *   開局排出 10 個階段並打亂順序（所有隊伍一樣）：手槍、衝鋒槍、散彈槍、步槍、射手步槍、機槍、狙擊槍、重武器、特殊道具各一階（步槍／射手步槍／狙擊槍照 TACZ 分類），
 *   再從這 9 類隨機多抽一階（槍類不會抽到這場已用過的同一把；特殊道具可以重複）。沒有投擲物與近戰階。
 *   每個槍階段也先選好 6 類配件各 2 個。特殊道具階段：不管大廳特殊道具開關，都給 1 個特殊道具與 1 把刀，
 *   身上沒有特殊道具 3 秒後再給，丟棄即銷毀。
 *   隊伍累積擊殺「人數 × 倍率」就整隊換下一階段的武器；最後一階段完成就獲勝。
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

    private static final String[] ATTACH_TYPES = { "mag", "scope", "muzzle", "stock", "grip", "laser" };
    /** 槍王之王丟棄槍械的專屬拾取者 NBT 標記（除了丟棄者本人以外無法撿起）。 */
    private static final String GK_OWNER_TAG = "pg_gk_owner";

    private final int multiplier;
    /** 一個階段：名稱、武器（特殊道具階段＝刀）、是不是特殊道具階段、配件。 */
    private record Stage(String name, ArenaData.GkEntry weapon, boolean special, List<String> attachments) {}

    /** 打亂後的所有階段。 */
    private final List<Stage> stageList = new ArrayList<>();
    /** 特殊道具階段：身上沒有特殊道具已經幾秒（滿 3 秒補發一個）。 */
    private final Map<UUID, Integer> noSpecialSeconds = new HashMap<>();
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
        dropped.getPersistentData().putUUID(GK_OWNER_TAG, p.getUUID());
        tossedDrops.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).add(dropped.getUUID());
    }

    @Override
    public boolean handlePickup(ServerPlayer p, net.minecraft.world.entity.item.ItemEntity item) {
        if (!item.getPersistentData().hasUUID(GK_OWNER_TAG)) return false;
        UUID owner = item.getPersistentData().getUUID(GK_OWNER_TAG);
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
        for (var e : level.getEntities(net.minecraft.world.entity.EntityType.ITEM,
                it -> it.getPersistentData().hasUUID(GK_OWNER_TAG) && owner.equals(it.getPersistentData().getUUID(GK_OWNER_TAG)))) {
            e.discard();
        }
    }

    @Override
    protected void onFinish() {
        glass.restoreAll(this::restoreGlassBlock);
        for (UUID id : new ArrayList<>(tossedDrops.keySet())) discardTossedDrops(id);
        tossedDrops.clear();
        unarmedSeconds.clear();
        noSpecialSeconds.clear();
        for (ServerPlayer p : online()) com.provinggrounds.special.SpecialSlot.clear(p); // 特殊道具階段發的道具不帶回大廳
    }

    private int stages() { return stageList.size(); }

    /** 這位玩家的隊伍現在是不是在特殊道具階段（給 SpecialUse 與大廳資料用：此階段不受大廳特殊道具開關影響）。 */
    public boolean inSpecialStage(UUID id) {
        ArenaPlayer ap = players.get(id);
        Progress pr = ap == null ? null : progress.get(ap.teamKey);
        if (pr == null || stages() == 0) return false;
        return stageList.get(safeTier(pr.stage - 1)).special();
    }

    /** 階段索引一律夾在清單範圍內（清單為空回傳 0，呼叫端要先看 stages()）。 */
    private int safeTier(int tier) { return Math.max(0, Math.min(stages() - 1, tier)); }

    /** 清單是空的或武器做不出來時的保底手槍。 */
    private static final String FALLBACK_PISTOL = "tacz:glock_17";

    /** 這一階的武器；做不出來就往前找上一階能用的，再不行給保底手槍。 */
    private ItemStack getWeaponForTier(int tier) {
        for (int i = Math.min(safeTier(tier), stageList.size() - 1); i >= 0; i--) {
            ItemStack weapon = weaponStack(stageList.get(i).weapon());
            if (weapon != null && !weapon.isEmpty()) return weapon;
        }
        com.provinggrounds.ProvingGroundsMod.LOGGER.warn("GK: no usable weapon for tier {}, giving fallback pistol.", tier);
        ResourceLocation id = ResourceLocation.tryParse(FALLBACK_PISTOL);
        ItemStack pistol = id == null ? null : GunCompat.createLoadedGun(id, null);
        return pistol == null ? ItemStack.EMPTY : pistol;
    }

    /** 隊伍照大廳的分隊（沒分隊的人當孤狼，每人一隊）。 */
    @Override
    protected void assignTeams(List<ServerPlayer> participants) {
        TeamManager tm = TeamManager.get();
        for (ServerPlayer p : participants) {
            ArenaPlayer ap = new ArenaPlayer(p.getUUID(), p.getGameProfile().getName());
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

    /** 成就：完成所有階段獲勝（槍王只有這樣才會有贏家）；整場零死亡另外一個。 */
    @Override
    protected void noteMatchEnd(java.util.Set<UUID> winners) {
        for (UUID id : winners) {
            ArenaPlayer ap = players.get(id);
            if (ap == null) continue;
            com.provinggrounds.achieve.AchEvents.set(id, com.provinggrounds.achieve.AchMode.GK, com.provinggrounds.achieve.AchCatalog.LADDER, 1);
            if (ap.deaths == 0) com.provinggrounds.achieve.AchEvents.set(id, com.provinggrounds.achieve.AchMode.GK, com.provinggrounds.achieve.AchCatalog.FLAWLESS, 1);
        }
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

    /** TACZ 目前載入的所有槍 ID（拿不到就是空集合，不做過濾）。 */
    private static java.util.Set<String> knownGuns() {
        return com.provinggrounds.compat.GunCompat.allGunIds();
    }

    /** 這個分類是不是刀（近戰）分類：沒有槍、第一項是 lrtactical 近戰。 */
    private static boolean isMeleeCategory(ArenaData.GkCategory c) {
        if (c.takesAttachments() || c.items().isEmpty()) return false;
        String item = c.items().get(0).item();
        return item != null && item.startsWith("lrtactical:melee");
    }

    /** 槍類分類（有槍可抽）。 */
    private static boolean isGunCategory(ArenaData.GkCategory c) { return c.takesAttachments(); }

    private static final String CAT_RIFLE = "步槍", CAT_DMR = "射手步槍", CAT_SNIPER = "狙擊槍";

    /**
     * 步槍／射手步槍／狙擊槍三類一律照 TACZ 槍包的分類重新分組（dmr＝射手步槍、sniper＝狙擊槍、rifle＝步槍），
     * 不看 gk.json 手寫的分類；查不到槍種（槍包沒載入、其他槍包）的槍維持在 gk.json 原本的分類。其他分類不動。
     * 射手步槍分類沒有任何槍時不會出現。純規則，typeOf 傳入槍 ID → TACZ 槍種（查不到回 null）。
     */
    static List<ArenaData.GkCategory> regroupMarksman(List<ArenaData.GkCategory> cats, java.util.function.Function<String, String> typeOf) {
        Map<String, List<ArenaData.GkEntry>> bucket = new LinkedHashMap<>();
        bucket.put(CAT_RIFLE, new ArrayList<>());
        bucket.put(CAT_DMR, new ArrayList<>());
        bucket.put(CAT_SNIPER, new ArrayList<>());
        List<ArenaData.GkCategory> out = new ArrayList<>();
        int at = -1;
        for (ArenaData.GkCategory c : cats) {
            if (!bucket.containsKey(c.name())) { out.add(c); continue; }
            if (at < 0) at = out.size();
            for (ArenaData.GkEntry e : c.items()) {
                String type = e.gun() == null ? null : typeOf.apply(e.gun());
                String cat = "dmr".equals(type) ? CAT_DMR : "sniper".equals(type) ? CAT_SNIPER : "rifle".equals(type) ? CAT_RIFLE : c.name();
                bucket.get(cat).add(e);
            }
        }
        if (at < 0) return cats;
        List<ArenaData.GkCategory> merged = new ArrayList<>();
        for (Map.Entry<String, List<ArenaData.GkEntry>> b : bucket.entrySet()) {
            if (!b.getValue().isEmpty()) merged.add(new ArenaData.GkCategory(b.getKey(), List.copyOf(b.getValue())));
        }
        out.addAll(at, merged);
        return out;
    }

    private static List<ArenaData.GkCategory> effectiveCategories() {
        java.util.Set<String> dmr = idsOf("dmr"), sniper = idsOf("sniper"), rifle = idsOf("rifle");
        return regroupMarksman(ArenaData.gkCategories(), id -> dmr.contains(id) ? "dmr" : sniper.contains(id) ? "sniper" : rifle.contains(id) ? "rifle" : null);
    }

    private static java.util.Set<String> idsOf(String type) {
        java.util.Set<String> s = new HashSet<>();
        for (net.minecraft.resources.ResourceLocation id : com.provinggrounds.compat.GunCompat.gunsOfType(type)) s.add(id.toString());
        return s;
    }

    /** 過濾掉 TACZ 沒有的槍（槍包沒裝或改名）：略過並寫 log，不要崩潰（計畫書 5 的 C6）。 */
    private static List<ArenaData.GkEntry> usableEntries(ArenaData.GkCategory c, java.util.Set<String> known) {
        List<ArenaData.GkEntry> ok = new ArrayList<>();
        for (ArenaData.GkEntry e : c.items()) {
            if (e.gun() != null && !known.isEmpty() && !known.contains(e.gun())) {
                com.provinggrounds.ProvingGroundsMod.LOGGER.warn("GK: unknown gun id {} in category {}, skipped.", e.gun(), c.name());
                continue;
            }
            ok.add(e);
        }
        return ok;
    }

    private static List<String> rollAttachments(Map<String, List<String>> pools, Random rand) {
        List<String> att = new ArrayList<>();
        for (String type : ATTACH_TYPES) {
            List<String> pool = pools.getOrDefault(type, List.of());
            for (int i = 0; i < 2 && !pool.isEmpty(); i++) att.add(pool.get(rand.nextInt(pool.size())));
        }
        return att;
    }

    @Override
    protected void onStart() {
        Random rand = new Random();
        Map<String, List<String>> pools = ArenaData.gkAttachments();
        java.util.Set<String> known = knownGuns();

        // 刀：特殊道具階段用（從原「近戰」分類隨機抽一把；找不到分類就給最基本的 lrtactical 近戰）
        List<ArenaData.GkEntry> knives = new ArrayList<>();
        for (ArenaData.GkCategory c : effectiveCategories()) if (isMeleeCategory(c)) knives.addAll(c.items());
        if (knives.isEmpty()) {
            com.provinggrounds.ProvingGroundsMod.LOGGER.warn("GK: no melee category in gk.json, special stage uses the default knife.");
            knives.add(new ArenaData.GkEntry(null, "lrtactical:melee", 1));
        }

        // 槍類階段：每類一把；記下已用的槍，隨機加階段不能再抽到
        List<Stage> base = new ArrayList<>();
        Map<ArenaData.GkCategory, List<ArenaData.GkEntry>> usable = new LinkedHashMap<>();
        java.util.Set<String> usedGuns = new HashSet<>();
        for (ArenaData.GkCategory c : effectiveCategories()) {
            if (!isGunCategory(c)) continue; // 投擲物、近戰階段已拿掉
            List<ArenaData.GkEntry> ok = usableEntries(c, known);
            if (ok.isEmpty()) {
                com.provinggrounds.ProvingGroundsMod.LOGGER.warn("GK: category {} has no usable weapon, removed from this match.", c.name());
                continue;
            }
            usable.put(c, ok);
            ArenaData.GkEntry pick = ok.get(rand.nextInt(ok.size()));
            usedGuns.add(pick.gun());
            base.add(new Stage(c.name(), pick, false, rollAttachments(pools, rand)));
        }
        base.add(new Stage("特殊道具", knives.get(rand.nextInt(knives.size())), true, List.of()));
        stageList.addAll(base);

        // 隨機再加一階：從上面 8 類抽（特殊道具可重複；槍類要有沒用過的槍）
        List<Object> classes = new ArrayList<>(usable.keySet());
        classes.add("special");
        Collections.shuffle(classes, rand);
        for (Object cls : classes) {
            if (cls instanceof String) {
                stageList.add(new Stage("特殊道具（隨機）", knives.get(rand.nextInt(knives.size())), true, List.of()));
                break;
            }
            ArenaData.GkCategory c = (ArenaData.GkCategory) cls;
            List<ArenaData.GkEntry> left = new ArrayList<>(usable.get(c));
            left.removeIf(e -> usedGuns.contains(e.gun()));
            if (left.isEmpty()) continue; // 這類沒有別把可抽，換下一類
            ArenaData.GkEntry pick = left.get(rand.nextInt(left.size()));
            usedGuns.add(pick.gun());
            stageList.add(new Stage(c.name() + "（隨機）", pick, false, rollAttachments(pools, rand)));
            break;
        }
        Collections.shuffle(stageList, rand);
        armorTier = rand.nextInt(4); // 0 無、1 皮革、2 金、3 鐵
        clearFloorItems();
        clearGkFloorItems();
        com.provinggrounds.core.LobbyManager.get().broadcast(); // 讓客戶端畫出特殊道具欄（特殊道具階段不看大廳開關）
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
            s.getOrCreateTag().putBoolean("Unbreakable", true);
            s.enchant(Enchantments.BINDING_CURSE, 1);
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
            String id = String.valueOf(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem()));
            if (GunCompat.gunId(s) != null || id.equals("tacz:attachment") || id.equals("lrtactical:melee") || s.is(com.provinggrounds.modes.br.HotbarRules.THROWABLE)) {
                inv.setItem(i, ItemStack.EMPTY);
            }
        }
        ItemStack weapon = getWeaponForTier(idx);
        if (!weapon.isEmpty()) {
            // 放在手上那一格
            if (inv.getSelected().isEmpty()) inv.setItem(inv.selected, weapon);
            else give(p, weapon);
        }
        if (idx < stageList.size()) {
            for (String a : stageList.get(idx).attachments()) give(p, RespawnKit.parse(a));
            if (stageList.get(idx).special()) {
                noSpecialSeconds.remove(p.getUUID());
                giveStageSpecial(p, "特殊道具階段"); // 進入階段給 1 個（身上已有就不再給）
            } else if (!com.provinggrounds.special.SpecialConfig.enabledSafe()) {
                com.provinggrounds.special.SpecialSlot.clear(p); // 離開特殊道具階段：開關沒開的話道具也收掉
            }
        }
    }

    /** 特殊道具階段發 1 個特殊道具（特殊道具欄或身上已經有就不發）。 */
    private void giveStageSpecial(ServerPlayer p, String why) {
        if (hasSpecial(p)) return;
        ItemStack sp = com.provinggrounds.special.DomGear.randomArena(level);
        if (sp.isEmpty()) return;
        com.provinggrounds.special.SpecialSlot.set(p, sp);
        com.provinggrounds.special.SpecialType t = com.provinggrounds.special.SpecialItem.typeOf(sp);
        p.displayClientMessage(Component.literal(why + "：獲得 " + (t == null ? "特殊道具" : t.zh) + "（按 E 拿起、右鍵施放）").withStyle(ChatFormatting.GOLD), true);
    }

    /** 特殊道具欄裡有沒有東西（身上其他格的特殊道具也算）。 */
    private static boolean hasSpecial(ServerPlayer p) {
        if (!com.provinggrounds.special.SpecialSlot.get(p).isEmpty()) return true;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && com.provinggrounds.modes.br.HotbarRules.kind(s) == com.provinggrounds.modes.br.HotbarRules.Kind.SPECIAL) return true;
        }
        return false;
    }

    private static ItemStack weaponStack(ArenaData.GkEntry e) {
        if (e.gun() != null) {
            ResourceLocation id = ResourceLocation.tryParse(e.gun());
            return id == null ? ItemStack.EMPTY : GunCompat.createLoadedGun(id, null);
        }
        return RespawnKit.parse(e.item() + " " + e.count());
    }

    @Override
    protected void tickRules() {
        glass.tick(level, ticks, this::restoreGlassBlock);
        for (Progress pr : new ArrayList<>(progress.values())) if (checkAdvance(pr)) return;
        if (ticks % 20 != 0) return;
        // 每秒檢查：特殊道具階段補發道具、醫療包補滿、以及沒有武器 5 秒自動補發本階段武器並清除丟棄武器
        for (ServerPlayer p : online()) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap == null || p.isRemoved()) continue;
            Progress pr = progress.get(ap.teamKey);
            if (pr == null || stages() == 0 || p.isSpectator() || !p.isAlive()) {
                unarmedSeconds.remove(p.getUUID());
                noSpecialSeconds.remove(p.getUUID());
                continue;
            }
            Stage stage = stageList.get(safeTier(pr.stage - 1));
            ArenaData.GkEntry e = stage.weapon();
            // 特殊道具階段：身上沒有特殊道具滿 3 秒就再給一個
            if (stage.special()) {
                if (hasSpecial(p)) {
                    noSpecialSeconds.remove(p.getUUID());
                } else if (noSpecialSeconds.merge(p.getUUID(), 1, Integer::sum) >= 3) {
                    noSpecialSeconds.remove(p.getUUID());
                    giveStageSpecial(p, "補發特殊道具");
                }
            } else {
                noSpecialSeconds.remove(p.getUUID());
            }
            {
                // 本階段物品解析失敗時，改用實際發出的保底武器來判斷，否則每 5 秒會重發一次
                ItemStack expected = e.gun() != null || e.item() == null ? ItemStack.EMPTY : RespawnKit.parse(e.item());
                if (e.gun() == null && expected.isEmpty()) expected = getWeaponForTier(pr.stage - 1);
                boolean armed = e.gun() != null || GunCompat.gunId(expected) != null
                    ? hasGun(p)
                    : count(p, expected) > 0;
                if (armed) {
                    unarmedSeconds.remove(p.getUUID());
                } else {
                    int sec = unarmedSeconds.merge(p.getUUID(), 1, Integer::sum);
                    if (sec >= 5) {
                        unarmedSeconds.remove(p.getUUID());
                        discardTossedDrops(p.getUUID());
                        giveStage(p, ap);
                        p.displayClientMessage(Component.literal("已自動補發本階段武器並清除丟棄的武器").withStyle(ChatFormatting.GOLD), true);
                    } else {
                        p.displayClientMessage(Component.literal("沒有武器：" + (5 - sec) + " 秒後自動補發本階段武器").withStyle(ChatFormatting.YELLOW), true);
                    }
                }
            }
            ensureOne(p, cfg.gkMedkit.get());
        }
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
        String cat = stageList.get(safeTier(pr.stage - 1)).name();
        for (ServerPlayer p : new ArrayList<>(online())) {
            ArenaPlayer ap = players.get(p.getUUID());
            if (ap == null || p.isRemoved() || !ap.teamKey.equals(pr.key)) continue;
            unarmedSeconds.remove(p.getUUID());
            noSpecialSeconds.remove(p.getUUID());
            discardTossedDrops(p.getUUID());
            giveStage(p, ap);
            p.playNotifySound(SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.MASTER, 1f, 1.2f);
            p.displayClientMessage(Component.literal("晉級！第 " + pr.stage + " 階段：" + cat).withStyle(ChatFormatting.GOLD), true);
        }
        broadcast(Component.literal("[槍王] " + pr.label + " 晉級到第 " + pr.stage + "／" + stages() + " 階段（" + cat + "）").withStyle(ChatFormatting.YELLOW));
        return false;
    }

    /** 重生：隨機重生點、血量 100、補彈藥箱與醫療包（武器 keepInventory 保留）。 */
    @Override
    protected void doRespawn(ServerPlayer p, ArenaPlayer ap) {
        super.doRespawn(p, ap);
        unarmedSeconds.remove(p.getUUID());
        if (!hasGun(p) && count(p, RespawnKit.parse("lrtactical:melee")) == 0) {
            discardTossedDrops(p.getUUID());
            giveStage(p, ap);
        }
    }

    @Override
    protected Vec3 spawnOf(ArenaPlayer ap) {
        List<Vec3> spawns = arenaGkSpawns();
        if (spawns.isEmpty()) return teamSpawn(RED);
        return spawns.get(level.random.nextInt(spawns.size()));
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
        String cat = stages() == 0 ? "" : stageList.get(safeTier(pr.stage - 1)).name();
        return new ScoreLine(pr.color, pr.label, pr.stage, stages(), cat + " " + pr.kills + "/" + needed(pr));
    }

    @Override
    protected String statusLine(ArenaPlayer viewer) {
        Progress pr = progress.get(viewer.teamKey);
        if (pr == null || stages() == 0) return "";
        int stage = Math.max(1, Math.min(stages(), pr.stage));
        String next = stage < stages() ? "　下一階段：" + stageList.get(stage).name() : "　最後一階段！";
        return "第 " + stage + "／" + stages() + " 階段：" + stageList.get(stage - 1).name() + "　擊殺 " + pr.kills + "/" + needed(pr) + next;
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
