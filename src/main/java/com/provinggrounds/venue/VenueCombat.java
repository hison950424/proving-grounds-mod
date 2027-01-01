package com.provinggrounds.venue;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.arena.ArenaManager;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import com.provinggrounds.special.SpecialType;
import java.util.*;

/**
 * 檔案: VenueCombat.java
 * 目的: 大廳子區域的戰鬥規則（伺服器端，只管沒在大逃殺／團隊模式裡的玩家）。
 *   - 訓練場（ID training 或旗標 practice）：打得中（音效、命中回饋），但傷害歸零、不扣耐久、不吃負面效果。
 *   - 迷你死鬥（旗標 pvp）：照常扣血；死亡不掉東西與經驗、馬上重生，重生後拿回死前的配裝。
 *   - 其他安全區：照舊打不到（VenueManager.onAttack）。
 *   玩家走路換區時，依最近的場地座標（30 格內）更新所在場地。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class VenueCombat {

    private static final double AREA_RADIUS = 30;

    /** 已經叫客戶端「死亡立刻重生」的玩家。 */
    private static final Set<UUID> IMMEDIATE = new HashSet<>();
    /** 每個人身上目前這套護甲是哪個等級換上的：管理員中途改等級，要等這個人死亡重生或重新進場才套用。 */
    private static final java.util.Map<UUID, Integer> ARMOR_APPLIED = new java.util.HashMap<>();
    /** 迷你死鬥死亡時的背包，重生後還原。 */
    private static final Map<UUID, List<ItemStack>> LOADOUT = new HashMap<>();

    private VenueCombat() {}

    /** 不在任何對局裡（場地規則只管這些人）。 */
    private static boolean free(ServerPlayer p) {
        return !BattleRoyaleMode.get().isParticipant(p.getUUID()) && !ArenaManager.isParticipant(p.getUUID());
    }

    public static boolean inTraining(ServerPlayer p) {
        if (!free(p)) return false;
        Venue v = VenueManager.current(p);
        return v != null && ("training".equals(v.id()) || v.has("practice"));
    }

    public static boolean inDeathmatch(ServerPlayer p) {
        if (!free(p)) return false;
        Venue v = VenueManager.current(p);
        return v != null && v.has("pvp");
    }

    /** 兩人在同一個可以互打的區域（訓練場或迷你死鬥）：不看隊伍的友軍誤傷開關。 */
    public static boolean openFire(ServerPlayer a, ServerPlayer b) {
        return (inTraining(a) && inTraining(b)) || (inDeathmatch(a) && inDeathmatch(b));
    }

    private static boolean harmless(DamageSource source) {
        return !source.is(DamageTypes.FELL_OUT_OF_WORLD) && !source.is(DamageTypes.GENERIC_KILL);
    }

    // ── 訓練場：傷害歸零（最先跑，防彈與耐久才不會扣） ──

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inTraining(p) && harmless(event.getSource())) event.setAmount(0f);
    }

    /** 保險：有別的處理把傷害加回來時，扣血前再歸零。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inTraining(p) && harmless(event.getSource())) event.setAmount(0f);
    }

    private static boolean negative(MobEffect effect) {
        ResourceLocation id = ForgeRegistries.MOB_EFFECTS.getKey(effect);
        return effect.getCategory() == MobEffectCategory.HARMFUL
            || (id != null && id.getNamespace().equals("lrtactical") && (id.getPath().equals("blind") || id.getPath().equals("deafened")));
    }

    /** 訓練場裡不吃閃光、耳鳴、減速、中毒等負面效果。 */
    @SubscribeEvent
    public static void onEffect(MobEffectEvent.Applicable event) {
        if (event.getEntity() instanceof ServerPlayer p && inTraining(p) && negative(event.getEffectInstance().getEffect())) {
            event.setResult(Event.Result.DENY);
        }
    }

    // ── 迷你死鬥：不掉落、還原配裝 ──

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || !inDeathmatch(p)) return;
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) items.add(p.getInventory().getItem(i).copy());
        LOADOUT.put(p.getUUID(), items);
        spawnHealPack(p);
        if (event.getSource().getEntity() instanceof ServerPlayer sk && sk != p) giveKillSpecial(sk);
        recordKill(p, event.getSource().getEntity() instanceof ServerPlayer k && k != p ? k : null);
        if (event.getSource().getEntity() instanceof ServerPlayer k && k != p) { // 第 8 批：擊殺者每把槍補一份備彈（不再直接補滿彈匣）
            com.provinggrounds.modes.arena.AmmoReserve.add(k);
        }
        if (p instanceof com.provinggrounds.modes.br.ai.AiPlayer && com.provinggrounds.modes.br.ai.AiVenue.isMember(p.getUUID())) {
            // 迷你死鬥 AI：每隻各自隨機死 2～4 次換一組槍；換的時候直接改寫要還原的配裝，重生後新槍＋一份備彈
            if (com.provinggrounds.modes.br.ai.AiManager.deathRollDue(p.getUUID())) {
                com.provinggrounds.modes.br.ai.AiManager.rollLoadout(p);
                swapGuns(items, p);
                SWAPPED.add(p.getUUID());
            }
            event.setCanceled(true);
            com.provinggrounds.modes.br.ai.AiVenue.revive(p); // AI 沒有客戶端按不了重生：就地復活並走真人同一套重生流程
        }
    }

    /** 迷你死鬥 AI 剛換了一組槍：重生還原配裝後要把舊槍的備彈清掉重發。 */
    private static final Set<UUID> SWAPPED = new HashSet<>();

    /** 把要還原的配裝裡的槍與配件換成這位 AI 剛抽到的一大一小（刀、其他物品不動）。 */
    private static void swapGuns(List<ItemStack> items, ServerPlayer p) {
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = items.get(i);
            if (com.provinggrounds.compat.GunCompat.gunId(s) != null || com.provinggrounds.compat.GunCompat.isAttachment(s)) items.set(i, ItemStack.EMPTY);
        }
        var l = com.provinggrounds.modes.arena.GunLoadouts.get(p);
        var arsenal = com.provinggrounds.modes.arena.GunLoadouts.ARSENAL;
        if (items.size() > 1) {
            items.set(com.provinggrounds.modes.br.HotbarRules.LARGE_A, arsenal.build(l, l.large, true));
            items.set(com.provinggrounds.modes.br.HotbarRules.LARGE_B, arsenal.build(l, l.small, true));
        }
    }

    /** 迷你死鬥：取消所有回血（原版飽食回血、再生效果、模組回血都走 heal）；補血包用 setHealth 不受影響。離開後自然恢復。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHeal(net.minecraftforge.event.entity.living.LivingHealEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inDeathmatch(p)) event.setCanceled(true);
    }

    // ── 迷你死鬥戰績（按住「戰績」鍵顯示，與大逃殺、團隊模式同一個面板 ui/ScoreboardPanel；全大廳都看得到）──
    private static final String BOARD = "pgmdm_board"; // 舊版原版計分板側邊欄的物件名，只用來清掉殘留
    private static final Map<UUID, int[]> STATS = new HashMap<>();   // [殺, 死, 助攻]
    private static final Map<UUID, String> NAMES = new HashMap<>();
    private static boolean boardSentEmpty = true; // 最後一次送出去的是不是空清單（空了只送一次）

    private static void recordKill(ServerPlayer victim, @Nullable ServerPlayer killer) {
        STATS.computeIfAbsent(victim.getUUID(), k -> new int[3])[1]++;
        NAMES.put(victim.getUUID(), victim.getGameProfile().getName());
        if (killer != null) {
            STATS.computeIfAbsent(killer.getUUID(), k -> new int[3])[0]++;
            NAMES.put(killer.getUUID(), killer.getGameProfile().getName());
        }
    }

    /** 助攻（KillEvents 判定；只記戰績，沒有獎勵）。 */
    public static void recordAssist(ServerPlayer p) {
        if (inDeathmatch(p)) com.provinggrounds.modes.arena.AmmoReserve.add(p); // 助攻補一份備彈
        STATS.computeIfAbsent(p.getUUID(), k -> new int[3])[2]++;
        NAMES.put(p.getUUID(), p.getGameProfile().getName());
    }

    /** 正式遊戲開始：清零；回大廳後從零累計。 */
    private static boolean matchRunning() {
        return BattleRoyaleMode.get().isRunning() || ArenaManager.isRunning();
    }

    /** 每秒把戰績送給所有人（依擊殺多到少、死亡少到多、名字排序）；沒資料時只在剛清空那次送空清單。 */
    private static void refreshBoard(net.minecraft.server.MinecraftServer server) {
        var sb = server.getScoreboard();
        var old = sb.getObjective(BOARD);
        if (old != null) sb.removeObjective(old); // 清掉舊版側邊欄（含升級前殘留在存檔裡的）
        if (matchRunning() && !STATS.isEmpty()) { STATS.clear(); NAMES.clear(); }
        if (STATS.isEmpty()) {
            if (!boardSentEmpty) {
                var empty = new com.provinggrounds.network.VenueBoardPacket(java.util.List.of());
                for (ServerPlayer p : server.getPlayerList().getPlayers()) com.provinggrounds.network.PGNetwork.sendTo(p, empty);
                boardSentEmpty = true;
            }
            return;
        }
        var rows = new java.util.ArrayList<com.provinggrounds.network.VenueBoardPacket.Row>();
        for (var en : STATS.entrySet()) {
            int[] v = en.getValue();
            rows.add(new com.provinggrounds.network.VenueBoardPacket.Row(NAMES.getOrDefault(en.getKey(), "?"), v[0], v[1], v[2]));
        }
        rows.sort(java.util.Comparator.comparingInt((com.provinggrounds.network.VenueBoardPacket.Row r) -> -r.kills())
            .thenComparingInt(com.provinggrounds.network.VenueBoardPacket.Row::deaths)
            .thenComparing(com.provinggrounds.network.VenueBoardPacket.Row::name));
        var pkt = new com.provinggrounds.network.VenueBoardPacket(rows);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) com.provinggrounds.network.PGNetwork.sendTo(p, pkt);
        boardSentEmpty = false;
    }

    @SubscribeEvent
    public static void onBoardTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 0) return;
        refreshBoard(event.getServer());
        sweepMdmSpecial(event.getServer(), false);
    }

    // ── 迷你死鬥特殊道具掉落（管理員開關，預設關）──
    private static final String MDM_SPECIAL_TAG = "pg_mdm_special";
    /** 只抽能在迷你死鬥正常運作、不破壞地形、不依賴大逃殺（空投、跳傘、圈外、護甲、假箱、隊伍規則、造結構等）的道具。 */
    static final SpecialType[] MDM_POOL = {
        SpecialType.ADRENALINE, SpecialType.SPRING_SHOES, SpecialType.DASH, SpecialType.GRAPPLE_HOOK, SpecialType.SMOKE_BURST,
        SpecialType.SHIELD_BUBBLE, SpecialType.INVIS_CLOAK, SpecialType.SILENT_BOOTS, SpecialType.BLIND_ORB, SpecialType.GAS_GRENADE,
        SpecialType.ROOT_ORB, SpecialType.WIND_BOMB, SpecialType.SLOW_BALL, SpecialType.STINK_BOMB, SpecialType.SONIC_BOMB,
        SpecialType.DECOY, SpecialType.REFLECT_SHIELD, SpecialType.KNOCKBACK_SHIELD, SpecialType.KEYBOARD_WET, SpecialType.HEAVY_GUN,
        SpecialType.EMPTY_MAG, SpecialType.HIGH_SENSITIVITY, SpecialType.FLOOR_LOOK, SpecialType.VIEW_SWAP, SpecialType.ICE_SKATES,
        SpecialType.WARP_PEARL, SpecialType.BIG_HEAD, SpecialType.GO_TO_SLEEP };
    private static boolean specialGiven;

    private static boolean specialEnabled() {
        try { return com.provinggrounds.config.PGConfig.SERVER.venueSpecialDrops.get(); } catch (IllegalStateException e) { return false; }
    }

    /** 擊殺獎勵：直接給擊殺者的特殊道具欄（已經有就不給；AI 不領）。不再掉在地上。 */
    private static void giveKillSpecial(ServerPlayer killer) {
        if (!specialEnabled() || matchRunning() || !inDeathmatch(killer)) return;
        if (killer instanceof com.provinggrounds.modes.br.ai.AiPlayer || !killer.isAlive()) return;
        if (!com.provinggrounds.special.SpecialSlot.get(killer).isEmpty()) return; // 已經有就不重複給
        SpecialType t = MDM_POOL[killer.getRandom().nextInt(MDM_POOL.length)];
        var item = com.provinggrounds.special.SpecialRegistry.ITEM.get(t);
        if (item == null) return;
        ItemStack st = new ItemStack(item.get());
        st.getOrCreateTag().putBoolean(MDM_SPECIAL_TAG, true);
        com.provinggrounds.special.SpecialSlot.set(killer, st);
        specialGiven = true;
        killer.displayClientMessage(net.minecraft.network.chat.Component.literal("擊殺獎勵：獲得 " + t.zh + "（按 E 拿起、右鍵施放）")
            .withStyle(net.minecraft.ChatFormatting.GOLD), true);
    }

    /** 迷你死鬥：特殊道具丟掉即銷毀（不會掉在地上）。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSpecialToss(net.minecraftforge.event.entity.item.ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer p) || !inDeathmatch(p)) return;
        if (!com.provinggrounds.special.SpecialSlot.isSpecial(event.getEntity().getItem())) return;
        if (com.provinggrounds.special.Plan9Specials.isForcedDrop(p)) return; // 干擾道具強迫丟出的照舊
        event.setCanceled(true);
        p.displayClientMessage(net.minecraft.network.chat.Component.literal("特殊道具已銷毀").withStyle(net.minecraft.ChatFormatting.GRAY), true);
        p.inventoryMenu.broadcastChanges();
    }

    /** 迷你死鬥：特殊道具只能放在特殊道具欄；跑到快捷欄、背包或游標上就移回欄位（欄位有東西就銷毀）。 */
    private static void guardSpecialPlacement(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isCreative() || p.isSpectator() || !inDeathmatch(p)) continue;
            var inv = p.getInventory();
            boolean moved = false;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!com.provinggrounds.special.SpecialSlot.isSpecial(s)) continue;
                inv.setItem(i, ItemStack.EMPTY);
                if (com.provinggrounds.special.SpecialSlot.get(p).isEmpty()) com.provinggrounds.special.SpecialSlot.set(p, s.copyWithCount(1));
                moved = true;
            }
            ItemStack carried = p.containerMenu.getCarried();
            if (com.provinggrounds.special.SpecialSlot.isSpecial(carried)) {
                p.containerMenu.setCarried(ItemStack.EMPTY);
                if (com.provinggrounds.special.SpecialSlot.get(p).isEmpty()) com.provinggrounds.special.SpecialSlot.set(p, carried.copyWithCount(1));
                moved = true;
            }
            if (moved) {
                p.displayClientMessage(net.minecraft.network.chat.Component.literal("特殊道具只能放在特殊道具欄").withStyle(net.minecraft.ChatFormatting.GRAY), true);
                p.containerMenu.broadcastChanges();
            }
        }
    }

    @SubscribeEvent
    public static void onGuardTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 4 != 0) return;
        guardSpecialPlacement(event.getServer());
    }

    private static boolean isMdmSpecial(ItemStack s) { return !s.isEmpty() && s.hasTag() && s.getTag().getBoolean(MDM_SPECIAL_TAG); }

    /** 收掉這個玩家身上（含特殊道具欄）迷你死鬥掉的特殊道具。 */
    private static void stripMdmSpecial(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (isMdmSpecial(inv.getItem(i))) inv.setItem(i, ItemStack.EMPTY);
        if (isMdmSpecial(com.provinggrounds.special.SpecialSlot.get(p))) com.provinggrounds.special.SpecialSlot.clear(p);
    }

    /** 關閉開關、正式遊戲開始、或沒人在迷你死鬥：收掉所有人身上與地上的，並清除場上殘留的道具效果與實體。 */
    private static void sweepMdmSpecial(net.minecraft.server.MinecraftServer server, boolean force) {
        if (!specialGiven) return;
        boolean anyIn = false;
        for (ServerPlayer q : server.getPlayerList().getPlayers()) if (inDeathmatch(q)) { anyIn = true; break; }
        if (!force && specialEnabled() && !matchRunning() && anyIn) return;
        for (ServerPlayer q : server.getPlayerList().getPlayers()) stripMdmSpecial(q);
        for (var lvl : server.getAllLevels()) {
            for (var ent : lvl.getAllEntities()) {
                if (ent instanceof net.minecraft.world.entity.item.ItemEntity ie && isMdmSpecial(ie.getItem())) ie.discard();
            }
        }
        com.provinggrounds.special.SpecialWorld.cleanup(server);
        specialGiven = false;
    }

    // ── 迷你死鬥：死亡處留下補血包 ──
    private record HealPack(net.minecraft.world.entity.item.ItemEntity visual, long expire) {}
    private static final List<HealPack> PACKS = new ArrayList<>();
    private static final long PACK_TICKS = 200; // 10 秒沒人拿就消失（外觀逐漸縮小）

    private static void spawnHealPack(ServerPlayer p) {
        ItemStack vis = new ItemStack(com.provinggrounds.registry.PGBlocks.HEAL_PACK.get());
        vis.getOrCreateTag().putBoolean("pg_healpack", true);
        var e = new net.minecraft.world.entity.item.ItemEntity(p.level(), p.getX(), p.getY() + 0.3, p.getZ(), vis);
        e.setPickUpDelay(32767);
        e.setNeverPickUp();
        e.setNoGravity(true);
        e.lifespan = 260; // 客戶端用 age 算縮小，不能設無限壽命
        e.setDeltaMovement(0, 0, 0);
        e.setCustomName(net.minecraft.network.chat.Component.literal("補血包"));
        e.setCustomNameVisible(true);
        p.level().addFreshEntity(e);
        PACKS.add(new HealPack(e, p.server.getTickCount() + PACK_TICKS));
    }

    /** 每 tick：碰到的人（含 AI、任何隊伍）血量或護盾有缺就全部回滿並消失；血盾都滿的人碰到不消耗；逾時或離開迷你死鬥清掉。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PACKS.isEmpty()) return;
        long now = event.getServer().getTickCount();
        for (var it = PACKS.iterator(); it.hasNext(); ) {
            HealPack hp = it.next();
            var e = hp.visual();
            if (!e.isAlive()) { it.remove(); continue; }
            Vec3 at = e.position();
            boolean gone = now >= hp.expire();
            if (!gone) {
                boolean anyInDm = false;
                for (ServerPlayer q : ((net.minecraft.server.level.ServerLevel) e.level()).players()) {
                    if (!inDeathmatch(q)) continue;
                    anyInDm = true;
                    if (!q.isAlive() || q.isSpectator() || !com.provinggrounds.core.MatchArmor.hurt(q)) continue;
                    if (Math.abs(q.getX() - at.x) > 1.0 || Math.abs(q.getZ() - at.z) > 1.0 || q.getY() > at.y + 1.8 || q.getY() < at.y - 1.5) continue;
                    com.provinggrounds.core.MatchArmor.healFull(q);
                    com.provinggrounds.achieve.AchEvents.add(q.getUUID(), com.provinggrounds.achieve.AchMode.MINI, com.provinggrounds.achieve.AchCatalog.HEAL_PACKS);
                    gone = true;
                    break;
                }
                if (!anyInDm) gone = true; // 沒人在迷你死鬥（都離開了）就清掉
            }
            if (gone) { e.discard(); it.remove(); }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inDeathmatch(p)) {
            event.getDrops().clear();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onExperience(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && inDeathmatch(p)) event.setCanceled(true);
    }

    /** 要比 VenueManager.onRespawn 晚跑：先傳回場內、給彈藥箱，再還原配裝。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        List<ItemStack> items = LOADOUT.remove(p.getUUID());
        if (items == null || event.isEndConquered() || !inDeathmatch(p)) return;
        for (int i = 0; i < items.size() && i < p.getInventory().getContainerSize(); i++) p.getInventory().setItem(i, items.get(i));
        // 重生：身上每把槍的彈匣（含擴容配件的容量）與膛室補滿；還原的是死亡當下的拷貝，彈匣原本是空的或打到一半
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!s.isEmpty() && com.provinggrounds.compat.GunCompat.gunId(s) != null) com.provinggrounds.compat.GunCompat.fillAmmo(s);
        }
        if (!p.isCreative()) equipArmor(p); // 全新一套（用現在的等級），護盾全滿
        if (SWAPPED.remove(p.getUUID())) com.provinggrounds.modes.arena.AmmoReserve.reset(p); // 換了新槍：舊槍的備彈清掉，下面補新槍的一份
        com.provinggrounds.modes.arena.AmmoReserve.add(p); // 死亡重生補一份備彈
        p.clearFire();
        p.inventoryMenu.broadcastChanges();
    }

    // ── 所在區域與立刻重生 ──

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p) || p.tickCount % 10 != 0) return;
        if (!p.isAlive()) return;
        if (free(p) && !p.isSpectator() && p.level() == p.server.overworld()) {
            Venue near = nearest(p.position());
            if (near != null) VenueManager.setCurrent(p, near);
        }
        if (inTraining(p)) {
            p.clearFire();
            for (MobEffectInstance e : new ArrayList<>(p.getActiveEffects())) {
                if (negative(e.getEffect())) p.removeEffect(e.getEffect());
            }
        }
        // 訓練場狀態同步給客戶端（M 開選槍畫面；進迷你死鬥或離開就不能開），只在變動時送
        if (!(p instanceof com.provinggrounds.modes.br.ai.AiPlayer)) {
            boolean tr = inTraining(p), dmNow = inDeathmatch(p);
            int code = (tr ? 1 : 0) | (dmNow ? 2 : 0);
            Integer was = ZONE_SYNCED.get(p.getUUID());
            if (code != (was == null ? 0 : was)) {
                if (code == 0) ZONE_SYNCED.remove(p.getUUID()); else ZONE_SYNCED.put(p.getUUID(), code);
                com.provinggrounds.network.PGNetwork.sendTo(p, new com.provinggrounds.network.TrainingPacket(tr, dmNow));
            }
        }
        boolean want = inDeathmatch(p);
        hideSoloName(p, want);
        if (want) keepKnifeSlot(p);
        else if (specialGiven) stripMdmSpecial(p);
        if (want) enforceTwoGuns(p);
        if (want) com.provinggrounds.modes.arena.AmmoReserve.tick(p, p instanceof com.provinggrounds.modes.br.ai.AiPlayer); // 有限備彈：新槍發一份、收掉創造彈藥箱（AI 歸零就補一份）
        if (!want && free(p)) com.provinggrounds.core.MatchArmor.clear(p, true); // 離開（或團隊死鬥結束）：只收走模式發的護甲；對局中的人不碰
        else if (!p.isCreative() && IMMEDIATE.contains(p.getUUID())) com.provinggrounds.core.MatchArmor.enforce(p, appliedArmor(p));
        if (want && IMMEDIATE.add(p.getUUID())) {
            if (!p.isCreative()) equipArmor(p); // 清掉原有防具，換成管理員設定的一套
            enforceTwoGuns(p);
            if (!p.isCreative() && countGuns(p) == 0) giveTwoRandomGuns(p);
            p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, 1f));
        } else if (!want && IMMEDIATE.remove(p.getUUID())) { // 離開：改回伺服器的遊戲規則
            ARMOR_APPLIED.remove(p.getUUID());
            boolean rule = p.level().getGameRules().getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN);
            p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, rule ? 1f : 0f));
        }
    }

    /** 換上現在設定的等級並記下來（只在進場、死亡重生時呼叫）。 */
    private static void equipArmor(ServerPlayer p) {
        int level = armorLevel();
        ARMOR_APPLIED.put(p.getUUID(), level);
        com.provinggrounds.core.MatchArmor.equip(p, level);
    }

    /** 這個人身上這套護甲的等級（沒記錄＝現在設定）。 */
    private static int appliedArmor(ServerPlayer p) { return ARMOR_APPLIED.getOrDefault(p.getUUID(), armorLevel()); }

    /** 迷你死鬥全員護甲等級（管理員在大廳選單設定，預設無甲；中途改動只對之後進場或死亡重生的人生效）。 */
    public static int armorLevel() {
        try { return com.provinggrounds.config.PGConfig.SERVER.venueArmor.get(); } catch (IllegalStateException e) { return 0; }
    }

    /** 區域內快捷欄第 3 格固定是刀：身上有刀就移到第 3 格（原本第 3 格的東西換到刀原來的位置，不刪），沒有就隨機給一把。 */
    private static void keepKnifeSlot(ServerPlayer p) {
        if (p.isCreative()) return;
        var inv = p.getInventory();
        int slot = com.provinggrounds.modes.br.HotbarRules.PISTOL;
        if (inv.getItem(slot).is(com.provinggrounds.compat.GunCompat.MELEE)) return;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (i != slot && inv.getItem(i).is(com.provinggrounds.compat.GunCompat.MELEE)) {
                ItemStack knife = inv.getItem(i), other = inv.getItem(slot);
                inv.setItem(slot, knife);
                inv.setItem(i, other);
                p.inventoryMenu.broadcastChanges();
                return;
            }
        }
        ItemStack knife = com.provinggrounds.modes.br.HotbarRules.randomMelee(p);
        if (knife.isEmpty()) return;
        ItemStack other = inv.getItem(slot);
        inv.setItem(slot, knife);
        if (!other.isEmpty() && !inv.add(other)) p.drop(other, false);
        p.inventoryMenu.broadcastChanges();
    }

    private static int countGuns(ServerPlayer p) {
        var inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (com.provinggrounds.compat.GunCompat.gunId(inv.getItem(i)) != null) n++;
        return n;
    }

    /** 迷你死鬥最多兩把槍：依快捷欄由左到右、再物品欄、再其餘格（含副手）數，前兩把保留，其餘刪除。創造管理員除外。 */
    private static void enforceTwoGuns(ServerPlayer p) {
        if (p.isCreative()) return;
        var inv = p.getInventory();
        int kept = 0;
        boolean changed = false;
        for (int i = 0; i < inv.getContainerSize(); i++) { // 容器順序＝快捷欄 0～8、背包 9～35、護甲、副手
            if (com.provinggrounds.compat.GunCompat.gunId(inv.getItem(i)) == null) continue;
            if (kept < 2) kept++;
            else { inv.setItem(i, ItemStack.EMPTY); changed = true; }
        }
        if (changed) {
            p.inventoryMenu.broadcastChanges();
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("迷你死鬥最多帶兩把槍，多的已移除").withStyle(net.minecraft.ChatFormatting.RED), true);
        }
    }

    /**
     * 進場身上沒有槍：隨機給一大一小（彈匣裝滿）。大槍放快捷欄第 1 格、小槍放第 2 格。
     * 大＝步槍／衝鋒槍／機槍／長管散彈／射手與狙擊；小＝手槍＋短管散彈（與選槍畫面同一份清單 TdmArsenal.guns）。
     */
    private static void giveTwoRandomGuns(ServerPlayer p) {
        var arsenal = com.provinggrounds.modes.arena.GunLoadouts.ARSENAL;
        giveRandomFrom(p, arsenal.guns(true), com.provinggrounds.modes.br.HotbarRules.LARGE_A);
        giveRandomFrom(p, arsenal.guns(false), com.provinggrounds.modes.br.HotbarRules.LARGE_B);
        p.inventoryMenu.broadcastChanges();
    }

    private static void giveRandomFrom(ServerPlayer p, java.util.Map<String, List<String>> pool, int slot) {
        List<String> ids = new ArrayList<>();
        for (List<String> l : pool.values()) ids.addAll(l);
        java.util.Collections.shuffle(ids, new java.util.Random(p.getRandom().nextLong()));
        for (String id : ids) {
            ItemStack g = com.provinggrounds.compat.GunCompat.createLoadedGun(new net.minecraft.resources.ResourceLocation(id), null);
            if (g.isEmpty()) continue;
            ItemStack old = p.getInventory().getItem(slot);
            p.getInventory().setItem(slot, g);
            if (!old.isEmpty() && !p.getInventory().add(old)) p.drop(old, false);
            return;
        }
    }

    private static final String MDM_PREFIX = "pgmdm_";

    /**
     * 迷你死鬥：每個人放進原版隊伍並設「名條只對同隊顯示」：同隊看得到，不同隊與孤狼彼此都看不到
     * （蹲下、隔牆、準心指到都一樣，伺服器端就不送顯示）。離開迷你死鬥或進入對局時移出。
     */
    private static void hideSoloName(ServerPlayer p, boolean inDm) {
        var sb = p.server.getScoreboard();
        String me = p.getScoreboardName();
        var cur = sb.getPlayersTeam(me);
        boolean mine = cur != null && cur.getName().startsWith(MDM_PREFIX);
        String want = null;
        if (inDm) {
            // 同隊共用一個原版隊伍（同隊看得到）；孤狼每人一隊（誰都看不到）；名條一律只給同隊顯示
            String key = com.provinggrounds.core.TeamManager.get().teamKey(p.getUUID());
            want = MDM_PREFIX + (key.startsWith("solo:") ? "s" + p.getUUID().toString().substring(0, 8) : "t" + key.substring(5));
        }
        if (want != null && (cur == null || mine) && !(mine && cur.getName().equals(want))) {
            if (mine) removeFrom(sb, me, cur);
            var t = sb.getPlayerTeam(want);
            if (t == null) {
                t = sb.addPlayerTeam(want);
                t.setNameTagVisibility(net.minecraft.world.scores.Team.Visibility.HIDE_FOR_OTHER_TEAMS);
                t.setAllowFriendlyFire(true);
            }
            sb.addPlayerToTeam(me, t);
        } else if (want == null && mine) {
            removeFrom(sb, me, cur);
        }
    }

    private static void removeFrom(net.minecraft.world.scores.Scoreboard sb, String me, net.minecraft.world.scores.PlayerTeam t) {
        sb.removePlayerFromTeam(me, t);
        if (t.getPlayers().isEmpty()) sb.removePlayerTeam(t);
    }

    @Nullable
    private static Venue nearest(Vec3 at) {
        Venue best = null;
        double bestDist = AREA_RADIUS * AREA_RADIUS;
        for (Venue v : VenueManager.venues()) {
            for (Vec3 point : v.points()) {
                double d = at.distanceToSqr(point);
                if (d < bestDist) {
                    bestDist = d;
                    best = v;
                }
            }
        }
        return best;
    }

    /** 已經告訴客戶端「你在訓練場／迷你死鬥」的人（值：1＝訓練場、2＝迷你死鬥）。 */
    private static final java.util.Map<java.util.UUID, Integer> ZONE_SYNCED = new java.util.concurrent.ConcurrentHashMap<>(); // 1＝訓練場、2＝迷你死鬥（已同步給客戶端的狀態）
    private static final java.util.Map<java.util.UUID, Integer> TRAINING_CLAIMED = new java.util.concurrent.ConcurrentHashMap<>();

    /** 訓練場「領取配槍」：把玩家目前的配法（大槍、小槍、兩種投擲物）發到身上；不在訓練場（例如進了迷你死鬥）一律不給。 */
    public static void claimTrainingGear(ServerPlayer p) {
        if (!p.isAlive() || p instanceof com.provinggrounds.modes.br.ai.AiPlayer || !inTraining(p)) return;
        Integer last = TRAINING_CLAIMED.get(p.getUUID());
        if (last != null && p.tickCount - last >= 0 && p.tickCount - last < 20) return; // 每秒最多領一次，防連點
        TRAINING_CLAIMED.put(p.getUUID(), p.tickCount);
        // 先清空身上所有物品（背包、快捷欄、護甲、副手），再發配槍；訓練場的無限彈藥箱照場地規則補回
        com.provinggrounds.modes.arena.AmmoReserve.forget(p.getUUID());
        p.getInventory().clearContent();
        Venue here = VenueManager.current(p);
        if (here != null && here.has("ammo") && !here.has("pvp")) VenueManager.giveAmmoBox(p);
        var l = com.provinggrounds.modes.arena.GunLoadouts.get(p);
        var arsenal = com.provinggrounds.modes.arena.GunLoadouts.ARSENAL;
        for (ItemStack st : new ItemStack[] { arsenal.build(l, l.large, false), arsenal.build(l, l.small, false),
                com.provinggrounds.modes.br.RespawnKit.parse(l.throwA), com.provinggrounds.modes.br.RespawnKit.parse(l.throwB) }) {
            if (st.isEmpty()) continue;
            if (!p.getInventory().add(st) && !st.isEmpty()) p.drop(st, false); // 背包滿了就掉在腳邊
        }
        p.inventoryMenu.broadcastChanges();
        p.displayClientMessage(net.minecraft.network.chat.Component.literal("已清空身上物品並領取配槍（大槍、小槍、投擲物）"), true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        IMMEDIATE.remove(event.getEntity().getUUID());
        ZONE_SYNCED.remove(event.getEntity().getUUID());
        TRAINING_CLAIMED.remove(event.getEntity().getUUID());
        ARMOR_APPLIED.remove(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer sp) hideSoloName(sp, false);
        LOADOUT.remove(event.getEntity().getUUID());
        SWAPPED.remove(event.getEntity().getUUID());
    }
}
