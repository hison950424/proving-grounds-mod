package com.provinggrounds.modes.arena;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: ArenaManager.java
 * 目的: 團隊死鬥／佔點／槍王之王的入口：開局、每 tick、強制結束，並把 Forge 事件轉給目前的模式。
 *   同一時間只會有一個對戰（也不會和大逃殺同時進行）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ArenaManager {

    /** 大廳選的對戰設定。 */
    /** downed：團隊模式倒地開關（計畫書 7 E，大廳設定，預設關）。 */
    public record Settings(int tdmKills, int tdmMinutes, int domScore, int gkMultiplier, boolean downed, int tdmArmor) {}

    /** 團隊模式倒地中（倒地開關開著時）。 */
    public static boolean isDowned(java.util.UUID id) {
        ArenaMode m = current;
        return m != null && m.downedEnabled && m.downed.isDowned(id);
    }

    public static java.util.Set<java.util.UUID> downedIds() {
        ArenaMode m = current;
        return m != null && m.downedEnabled ? m.downed.ids() : java.util.Set.of();
    }

    /** 掉線分身被殺（計畫書 7 D）。 */
    public static void onBodyKilled(com.provinggrounds.core.DisconnectBodies.OfflineState s, @javax.annotation.Nullable ServerPlayer killer,
                                    @javax.annotation.Nullable net.minecraft.world.damagesource.DamageSource source) {
        if (current != null) current.handleBodyDeath(s, killer, source);
    }

    public static boolean debugGoOffline(ServerPlayer p) {
        return current != null && !current.isEnding() && current.debugGoOffline(p);
    }

    /** 測試指令的模擬回歸。 */
    public static boolean debugReturn(ServerPlayer p) {
        if (current == null) return false;
        current.handleLogin(p);
        return true;
    }

    /** F 鍵：扶團隊模式倒地的隊友。 */
    public static boolean startReviveByKey(ServerPlayer helper, @javax.annotation.Nullable net.minecraft.world.entity.Entity looked) {
        ArenaMode m = current;
        return m != null && m.downedEnabled && !m.isEnding() && m.downed.startReviveByKey(helper, looked);
    }

    /** 團隊模式倒地長按 F 3 秒放棄並直接死亡。 */
    public static boolean giveUpDowned(ServerPlayer p) {
        ArenaMode m = current;
        return m != null && m.downedEnabled && !m.isEnding() && m.downed.giveUp(p);
    }

    /** 致命傷：倒地開關開著、有站著的隊友 → 改成倒地（取消這次死亡）。比一般死亡處理先跑。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLethal(LivingDeathEvent event) {
        ArenaMode m = current;
        if (m == null || !m.downedEnabled || m.isEnding() || event.isCanceled() || !(event.getEntity() instanceof ServerPlayer victim)) return;
        if (m.downed.onLethal(victim, event.getSource())) event.setCanceled(true);
    }

    @Nullable private static ArenaMode current;

    private ArenaManager() {}

    @Nullable
    public static ArenaMode current() { return current; }

    public static boolean isRunning() { return current != null; }

    public static boolean isParticipant(UUID id) {
        return current != null && current.isParticipant(id);
    }

    /** 團隊模式現在是不是競技對局（團隊死鬥、佔點競技）。 */
    public static boolean isCompetitiveActive() {
        ArenaMode m = current;
        return m != null && m.isCompetitive();
    }

    /** 開局（一般模式）。成功回傳 null。 */
    @Nullable
    public static String start(MinecraftServer server, GameManager.GameMode mode, List<ServerPlayer> participants, Settings s) {
        return start(server, mode, participants, s, false);
    }

    /**
     * 開局。成功回傳 null。competitive＝競技：兩隊人數必須相同、關閉特殊道具、強制倒地、AI 惡夢、
     * 結算更新排位（槍王之王沒有競技，會被忽略）。
     */
    @Nullable
    public static String start(MinecraftServer server, GameManager.GameMode mode, List<ServerPlayer> participants, Settings s, boolean competitive) {
        if (current != null || BattleRoyaleMode.get().isRunning() || !GameManager.get().isInLobby()) return "已經有遊戲在進行中。";
        ArenaMode m = switch (mode) {
            case TDM -> new TdmMode(server, s.tdmKills(), s.tdmMinutes(), s.tdmArmor());
            case DOM -> new DomMode(server, s.domScore());
            case GK -> new GkMode(server, s.gkMultiplier());
            default -> null;
        };
        if (m != null) {
            m.competitive = competitive && mode != GameManager.GameMode.GK; // 先設好，開局流程（特殊道具、AI 強度）就會照競技規則走
            m.downedEnabled = s.downed() || m.competitive; // 計畫書 7 E：團隊模式倒地開關；競技固定開啟
        }
        if (m == null) return "不支援的模式：" + mode;
        // 任何模式 1 個人就能開始（方便測試）
        current = m;
        String error = m.start(participants);
        if (error != null) current = null;
        return error;
    }

    private static int speed = 1;

    public static void setSpeed(int n) { speed = Math.max(1, Math.min(20, n)); }
    public static int speed() { return speed; }

    public static void tick() {
        for (int i = 0; i < speed && current != null; i++) current.tick();
        if (current == null) speed = 1; // 測試加速只在這一場有效
    }

    /** 團隊死鬥／佔點允許破壞玻璃類方塊（TDM 10 秒自動復原、DOM 每回合復原）。 */
    public static boolean allowsGlassDamage(net.minecraft.core.BlockPos pos) {
        ArenaMode m = current;
        return m != null && !m.isEnding() && m.allowsGlassDamage(pos);
    }

    /** 通知目前進行中的團隊模式有一塊玻璃被打破，排程自動復原。 */
    public static void onGlassBroken(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos,
                                     net.minecraft.world.level.block.state.BlockState state) {
        ArenaMode m = current;
        if (m != null && !m.isEnding() && level == m.level) {
            m.onGlassBroken(pos, state);
        }
    }

    /** 敵方重生區內不能開槍（anti_camp_no_fire）。給 GunCompat 的開槍攔截用。 */
    public static boolean blocksFire(net.minecraft.world.entity.LivingEntity e) {
        return current != null && e instanceof ServerPlayer p && current.blocksFire(p.getUUID());
    }

    /** 開槍：結束重生保護。 */
    public static void onShoot(net.minecraft.world.entity.LivingEntity e) {
        if (current != null && e instanceof ServerPlayer p) current.endProtection(p.getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() instanceof ServerPlayer p) { current.handleLogout(p); current.downed.onLogout(p); }
    }

    /** 重生保護：被保護的人不會受傷，也不能攻擊別人（計畫書 5 的 H2）。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (current == null || !(event.getEntity() instanceof ServerPlayer victim)) return;
        if ((current.loadoutOpen() || current.isProtected(victim.getUUID())) && !event.getSource().is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)) {
            event.setCanceled(true);
            return;
        }
        if (event.getSource().getEntity() instanceof ServerPlayer attacker && (current.loadoutOpen() || current.isProtected(attacker.getUUID()))) event.setCanceled(true);
    }

    /** 管理員強制結束、或重置：立刻還原（finish 會呼叫 GameManager.reset）。 */
    public static void forceStop() {
        ArenaMode m = current;
        if (m == null) return;
        com.provinggrounds.core.IncendiaryAttributionTracker.clear();
        current = null;
        m.finish();
    }

    static void clear(ArenaMode m) {
        com.provinggrounds.core.IncendiaryAttributionTracker.clear();
        if (current == m) current = null;
    }

    // ── 事件 ─────────────────────────────────────────────────────────────────

    /** 要比護盾（ArmorEvents，LOW）晚跑：這裡只記真正扣到血的部分，打在護盾上的由 EvoShieldSystem 登記。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (current == null || event.isCanceled() || event.getAmount() <= 0) return;
        if (event.getEntity() instanceof ServerPlayer victim && event.getSource().getEntity() instanceof ServerPlayer attacker) {
            current.recordDamage(victim, attacker, event.getAmount());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (current == null || event.isCanceled() || !(event.getEntity() instanceof ServerPlayer victim)) return;
        ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer k && k != victim ? k : null;
        // 倒地後才死（流血、放棄、環境致死、被別人補掉）：擊殺一律歸當初擊倒他的敵人
        ServerPlayer downedBy = current.downed.consumeDownedBy(victim.getUUID());
        if (downedBy != null && downedBy != victim && current.enemies(downedBy.getUUID(), victim.getUUID())) killer = downedBy;
        net.minecraft.world.item.Item downedSpecial = current.downed.consumeDownedSpecial(victim.getUUID());
        com.provinggrounds.core.KillEvents.setDownedSpecial(downedBy != null && killer == downedBy ? downedSpecial : null); // 擊殺圖示：倒地後流血死亡仍顯示當初擊倒的道具
        com.provinggrounds.core.KillEvents.setSource(event.getSource().getEntity() == killer ? event.getSource() : null); // 別人補掉的不算擊倒者爆頭
        current.deathSource = event.getSource(); // 成就用
        current.handleDeath(victim, killer);
        if (current != null) current.deathSource = null;
        CommandControl.onDeath(victim); // AI 指令作廢（AI 自己死、或下令的真人死）
        if (victim instanceof com.provinggrounds.modes.br.ai.AiPlayer && !current.isEnding()) {
            event.setCanceled(true);
            reviveAi(victim); // AI 沒有客戶端按不了「重生」：就地復活，再走一次跟真人重生完全相同的事件
            return;
        }
        pinRespawnInArena(victim);
    }

    /** AI 陣亡後就地復活（取消死亡、補滿血、清狀態），並觸發原版重生事件讓各模式的重生流程照常執行。 */
    private static void reviveAi(ServerPlayer ai) {
        ai.setHealth(ai.getMaxHealth());
        ai.removeAllEffects();
        ai.clearFire();
        ai.fallDistance = 0;
        ai.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        ai.setPose(net.minecraft.world.entity.Pose.STANDING);
        ai.deathTime = 0;
        ai.invulnerableTime = 0;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerRespawnEvent(ai, false));
    }

    /** 原重生點備份（重生後還原，避免影響大廳）。 */
    private record SavedRespawn(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim,
                                @Nullable net.minecraft.core.BlockPos pos, float angle, boolean forced) {}
    private static final java.util.Map<UUID, SavedRespawn> SAVED_RESPAWN = new java.util.HashMap<>();

    /** 修正「團隊模式死亡等待重生時會閃回大廳一瞬間」：把原版重生點暫時設在場內。 */
    private static void pinRespawnInArena(ServerPlayer victim) {
        ArenaMode m = current;
        if (m == null) return;
        net.minecraft.world.phys.Vec3 t = m.respawnTargetFor(victim.getUUID());
        if (t == null) return;
        SAVED_RESPAWN.putIfAbsent(victim.getUUID(), new SavedRespawn(victim.getRespawnDimension(),
            victim.getRespawnPosition(), victim.getRespawnAngle(), victim.isRespawnForced()));
        victim.setRespawnPosition(m.arenaDimension(), net.minecraft.core.BlockPos.containing(t), victim.getYRot(), true, false);
    }

    private static void restoreRespawn(ServerPlayer p) {
        SavedRespawn s = SAVED_RESPAWN.remove(p.getUUID());
        if (s != null) p.setRespawnPosition(s.dim(), s.pos(), s.angle(), s.forced(), false);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) restoreRespawn(sp);
        if (current == null || event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer p)) return;
        current.handleRespawn(p);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (current == null || !(event.getEntity() instanceof ServerPlayer p)) return;
        if (current.isParticipant(p.getUUID())) current.handleLogin(p);
        else if (current.wasRemoved(p.getUUID())) { // 掉線過久被移出：回來只能旁觀
            p.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("你因掉線過久被移出比賽，這場只能旁觀。")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        }

    }

    /** 不能丟的東西（裝備）立刻放回背包；允許丟出的通知模式（槍王之王會標記專屬拾取者）。 */
    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (current == null || !(event.getPlayer() instanceof ServerPlayer p)) return;
        ItemStack stack = event.getEntity().getItem();
        if (current.isParticipant(p.getUUID()) && com.provinggrounds.modes.br.HotbarRules.kind(stack) == com.provinggrounds.modes.br.HotbarRules.Kind.SPECIAL
                && !com.provinggrounds.special.Plan9Specials.isForcedDrop(p) && !current.specialsDroppable()) {
            event.setCanceled(true); // 特殊道具丟掉即銷毀（取消丟棄事件＝這個物品不會生成也不會回到身上）
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("特殊道具已銷毀").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            p.inventoryMenu.broadcastChanges();
            return;
        }
        if (!current.handleToss(p, stack)) {
            current.onTossed(p, event.getEntity());
            return;
        }
        event.setCanceled(true);
        if (current.isParticipant(p.getUUID())) p.displayClientMessage(net.minecraft.network.chat.Component.literal("這個物品不能丟棄").withStyle(net.minecraft.ChatFormatting.RED), true);
        ItemStack back = stack.copy();
        if (!p.getInventory().add(back)) {
            // 背包放不下：直接生成只有本人撿得起來的掉落物。
            // 不可以呼叫 p.drop()，它會再觸發一次丟棄事件、無限循環讓伺服器當機（StackOverflowError）
            net.minecraft.world.entity.item.ItemEntity left = p.spawnAtLocation(back);
            if (left != null) left.setTarget(p.getUUID());
        }
        p.inventoryMenu.broadcastChanges();
    }

    /** 撿取物品過濾：團隊死鬥／佔點禁止撿非本職業限定槍械；槍王之王丟出的槍除了自己以外不能撿。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPickup(net.minecraftforge.event.entity.player.EntityItemPickupEvent event) {
        if (current == null || !(event.getEntity() instanceof ServerPlayer p)) return;
        if (current.handlePickup(p, event.getItem())) event.setCanceled(true);
    }

    /** 掉落物：佔點死亡不噴裝也不產墓碑（全部取消）；其他模式不掉無限彈藥箱。 */
    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (current == null || !(event.getEntity() instanceof ServerPlayer p) || !current.isParticipant(p.getUUID())) return;
        if (current.kind() == GameManager.GameMode.DOM) {
            event.getDrops().clear();
            event.setCanceled(true);
            return;
        }
        ItemStack box = com.provinggrounds.modes.br.RespawnKit.parse(com.provinggrounds.config.PGConfig.SERVER.arena.ammoBox.get());
        event.getDrops().removeIf((ItemEntity e) -> !box.isEmpty() && ArenaMode.matches(e.getItem(), box));
    }
}
