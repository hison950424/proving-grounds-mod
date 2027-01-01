package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientMenuData;
import com.provinggrounds.network.MenuRequestPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: ClientForgeEvents.java
 * 目的: 客戶端遊戲中事件（只在客戶端載入）：
 *       按下主選單鍵 → 大廳開主選單、遊戲中開大地圖；離開伺服器時清掉快取。
 *       按下趴下鍵 → 請伺服器切換趴下／站起；替趴下與倒地的玩家套用趴姿，並把趴下／站起的動畫放慢一倍。
 *       BR 中：原版愛心換成數字血條、隱藏飢餓條。中彈不晃畫面。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientForgeEvents {

    private ClientForgeEvents() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            int draft = com.provinggrounds.client.ClientLobbyData.consumePendingDraft();
            var lobby = com.provinggrounds.client.ClientLobbyData.get();
            if (draft == 0 && lobby != null && lobby.inLobby() && lobby.draftPhase() != 0 && mc.screen == null
                && lobby.draftPhase() != com.provinggrounds.core.LobbyManager.DRAFT_CLASS) { // 配槍階段可以自己關掉，不自動重開
                // 強制選角／選道具階段中若尚未確認且畫面空著，自動重新顯示
                for (var e : lobby.players()) {
                    if (e.id().equals(mc.player.getUUID()) && !e.spectator() && !e.draftDone()) {
                        draft = lobby.draftPhase();
                        break;
                    }
                }
            }
            if (draft == com.provinggrounds.core.LobbyManager.DRAFT_CLASS) {
                boolean tdm = lobby.gameModeOrdinal() == com.provinggrounds.core.GameManager.GameMode.TDM.ordinal()
                    || lobby.gameModeOrdinal() == com.provinggrounds.core.GameManager.GameMode.DOM.ordinal(); // 佔點也是自選槍
                mc.setScreen(tdm ? new GunLoadoutScreen(GunLoadoutScreen.Mode.FORCED, null) : new LoadoutScreen(LoadoutScreen.Mode.CLASS_FORCED, null));
            } else if (draft == com.provinggrounds.core.LobbyManager.DRAFT_SPECIAL) {
                mc.setScreen(new LoadoutScreen(LoadoutScreen.Mode.SPECIAL_FORCED, null));
            }
        }
        // 淘汰等待結算時，已經開著的選單／大地圖一併關掉
        if (ClientBRState.isEliminatedWaitingResult() && !isAdminClient(mc)
                && (mc.screen instanceof MainMenuScreen || mc.screen instanceof BigMapScreen)) {
            mc.setScreen(null);
        }
        while (ClientModEvents.OPEN_MENU.consumeClick()) {
            if (mc.player == null || mc.screen != null) continue;
            if (ClientBRState.isEliminatedWaitingResult() && !isAdminClient(mc)) { // 管理員（OP）淘汰等結算時也能開選單
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal("對局尚未結束，結算完成後才能打開選單"), true);
                continue;
            }
            byte phase = ClientBRState.get().phase();
            if (com.provinggrounds.client.ClientArenaState.active()) {
                // 團隊死鬥：M 改配槍；佔點：M 開商店；槍王之王沒有商店，顯示戰況與選單按鈕
                mc.setScreen(com.provinggrounds.client.ClientArenaState.isTdm() ? new GunLoadoutScreen(GunLoadoutScreen.Mode.MATCH, null)
                    : com.provinggrounds.client.ClientDomShop.active() ? new DomShopScreen() : new ShopScreen());
            } else if (phase == ClientBRState.PHASE_PLANE || phase == ClientBRState.PHASE_ACTIVE) {
                // 遊戲中：M 開大地圖（大地圖左上有「選單」按鈕）
                mc.setScreen(new BigMapScreen());
            } else if (com.provinggrounds.client.ClientLobbyData.get() != null && com.provinggrounds.client.ClientLobbyData.get().inLobby()
                    && com.provinggrounds.client.ClientLobbyData.get().draftPhase() == com.provinggrounds.core.LobbyManager.DRAFT_CLASS
                    && (com.provinggrounds.client.ClientLobbyData.get().gameModeOrdinal() == com.provinggrounds.core.GameManager.GameMode.TDM.ordinal()
                        || com.provinggrounds.client.ClientLobbyData.get().gameModeOrdinal() == com.provinggrounds.core.GameManager.GameMode.DOM.ordinal())) {
                // 全員已準備、倒數中：M 重新打開配槍畫面（主選單按「取消準備」前不用回去）
                mc.setScreen(new GunLoadoutScreen(GunLoadoutScreen.Mode.FORCED, null));
            } else if (com.provinggrounds.client.ClientTrainingState.in()) {
                // 訓練場：M 開和團隊死鬥相同的選槍畫面（左下「選單」鈕才是主選單）；進迷你死鬥後 in() 為 false，就不會開
                mc.setScreen(new GunLoadoutScreen(GunLoadoutScreen.Mode.TRAINING, null));
            } else {
                // 大廳（含開局前的準備倒數、結算）：M 開主選單
                PGNetwork.sendToServer(new MenuRequestPacket());
                mc.setScreen(new MainMenuScreen());
            }
        }
        while (ClientModEvents.PRONE.consumeClick()) {
            if (mc.player == null || mc.screen != null || com.provinggrounds.special.ActionLock.piloting(mc.player)) continue;
            // 本地先擋一次冷卻（避免連按灌封包）；真正的判斷在伺服器
            long now = System.currentTimeMillis();
            if (now - lastProneRequest < 250) continue;
            // 計畫書 10：在空中就可以直接趴下（移除 onGround 限制）
            lastProneRequest = now;
            PGNetwork.sendToServer(ClientDive.togglePacket(mc.player)); // 附實際移動方向，伺服器決定飛撲或原地趴
        }
        // 趴著按蹲下鍵 → 請伺服器切成蹲下（只有趴下→蹲下）
        var sneakKey = mc.player != null && com.provinggrounds.special.client.ClientPrank.keysInverted(mc.player) ? mc.options.keyJump : mc.options.keyShift;
        boolean sneakDown = sneakKey.isDown() && mc.screen == null
            && !com.provinggrounds.special.ActionLock.piloting(mc.player); // 遙控無人機時蹲下鍵是下降
        if (sneakDown && !sneakWasDown && mc.player != null && mc.player.onGround()
            && com.provinggrounds.client.ClientProneData.isProne(mc.player.getUUID())) {
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastProneRequest >= 250) {
                lastProneRequest = nowMs;
                PGNetwork.sendToServer(new com.provinggrounds.network.ProneTogglePacket(true));
            }
        }
        sneakWasDown = sneakDown;
        // 趴著按跳躍＝起身（那一下不會跳）；完整站起來之後才能正常跳（BRMovement.onJump 擋掉還沒站直的起跳）
        var jumpKey = mc.player != null && com.provinggrounds.special.client.ClientPrank.keysInverted(mc.player) ? mc.options.keyShift : mc.options.keyJump;
        boolean jumpDown = jumpKey.isDown() && mc.screen == null;
        if (jumpDown && !jumpWasDown && mc.player != null && mc.player.onGround()
            && com.provinggrounds.client.ClientProneData.isProne(mc.player.getUUID())) {
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastProneRequest >= 250) {
                lastProneRequest = nowMs;
                PGNetwork.sendToServer(new com.provinggrounds.network.ProneTogglePacket(false));
            }
        }
        jumpWasDown = jumpDown;
        updateCrawlPoses(mc);
        syncBodyYaw(mc);
        if (mc.player != null) {
            com.provinggrounds.core.Footsteps.tickClientLanding(mc.player, com.provinggrounds.client.ClientDiveData.diving());
        }
    }

    /**
     * 趴著（或還沒站直）時，這一 tick 的跳躍輸入直接清掉。
     * 否則按下跳躍的同一 tick 客戶端已經離地，伺服器收到「起身」封包時玩家已在空中，會回「落地後才能站起來」而起身失敗。
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onMovementInput(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.client.player.LocalPlayer p) || !p.isAlive()) return;
        boolean notStoodUp = !p.isInWater() && p.getPose() == net.minecraft.world.entity.Pose.SWIMMING;
        if (event.getInput().jumping && (notStoodUp || com.provinggrounds.client.ClientProneData.isProne(p.getUUID()))) {
            event.getInput().jumping = false;
        }
    }

    /**
     * 創造模式飛行限制：只有「沒按任何方向鍵」時連按兩次跳躍才會進入飛行，按著方向鍵時雙擊跳躍不起飛（創造也能測身法）。
     * 原版切換飛行的判斷在輸入更新（本事件）之後、同一 tick 的 aiStep 內，且要 mayfly；
     * 所以按著方向鍵（且還沒在飛）時，這一 tick 暫時把 mayfly 關掉（連第一下跳躍的計時都不會啟動），tick 結束再還原。
     * 飛行中雙擊跳躍關閉飛行維持原版（任何時候都可以）。
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onCreativeFlyGate(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.client.player.LocalPlayer p) || !p.isAlive() || !p.isCreative()) return;
        var ab = p.getAbilities();
        if (!ab.mayfly || ab.flying) return;
        var in = event.getInput();
        if (in.up || in.down || in.left || in.right) {
            ab.mayfly = false;
            flyGateSuspended = true;
        }
    }

    @SubscribeEvent
    public static void onCreativeFlyGateRestore(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !flyGateSuspended) return;
        flyGateSuspended = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.isCreative()) mc.player.getAbilities().mayfly = true;
    }

    private static boolean flyGateSuspended;
    private static boolean sneakWasDown, jumpWasDown;
    /** 客戶端判斷自己是不是管理員：選單資料的 OP 旗標，或伺服器同步的權限等級 2 以上。 */
    static boolean isAdminClient(net.minecraft.client.Minecraft mc) {
        var menu = com.provinggrounds.client.ClientMenuData.get();
        if (menu != null && menu.isOp()) return true;
        return mc.player != null && mc.player.hasPermissions(2);
    }

    private static long lastProneRequest = 0;

    /**
     * 任何時候（大廳、BR、觀戰）：
     *   經驗值條與等級數字 → 不畫。
     *   愛心 → 改畫數字血條（同一個位置，依實際最大血量比例）。
     *   飢餓條 → 不畫（大廳與 BR 都不使用飢餓度，伺服器一直保持吃飽，可以一直跑）。
     *   護甲條 → 從左邊（血條上方）移到右邊原本飢餓條的位置。
     */
    @SubscribeEvent
    public static void onRenderOverlay(RenderGuiOverlayEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (event.getOverlay() == VanillaGuiOverlay.EXPERIENCE_BAR.type()
                || event.getOverlay() == VanillaGuiOverlay.ARMOR_LEVEL.type()
                || event.getOverlay() == VanillaGuiOverlay.FOOD_LEVEL.type()) {
            event.setCanceled(true); // 護甲已改為左側戰術人形護甲 HUD；經驗／飢餓隱藏
        } else if (event.getOverlay() == VanillaGuiOverlay.PLAYER_HEALTH.type()) {
            event.setCanceled(true);
            if (mc.gui instanceof ForgeGui gui && gui.shouldDrawSurvivalElements()) {
                HUD.renderHealthBar(event.getGuiGraphics(), mc.font, mc.player, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight(), gui.leftHeight);
                gui.leftHeight += 10;
            }
        }
    }

    /** 第一人稱使用護甲電池：手持電池移到胸口前方，往內按壓（胸口插能量核心），越接近完成按得越快。 */
    /** 0.89.5：手上拿的一般物品（方塊、補給等，不含槍、近戰、投擲物與有專用動畫的道具）放大，倍率 [general] hand_item_scale（預設 1.3）；以原版持物位置為中心放大。 */
    private static void enlargeHeldItem(net.minecraftforge.client.event.RenderHandEvent event) {
        net.minecraft.world.item.ItemStack st = event.getItemStack();
        if (st.isEmpty() || st.getItem() instanceof net.minecraft.world.item.MapItem) return;
        var it = st.getItem();
        if (com.provinggrounds.compat.GunCompat.classify(st) != com.provinggrounds.compat.GunClass.NONE || st.is(com.provinggrounds.compat.GunCompat.MELEE)
            || it instanceof com.provinggrounds.item.GrenadeItem || it instanceof com.provinggrounds.item.ArmorBatteryItem
            || it instanceof com.provinggrounds.item.EvolutionCoreItem || it instanceof com.provinggrounds.item.RopeLadderItem
            || com.provinggrounds.compat.GunCompat.isAttachment(st)) return;
        float k;
        try { k = com.provinggrounds.config.PGClientConfig.CLIENT.handItemScale.get().floatValue(); } catch (RuntimeException ex) { return; }
        if (Math.abs(k - 1f) < 1e-3) return;
        var pose = event.getPoseStack();
        pose.translate(0.0, -0.1, -0.5);   // 大約是手持物在畫面中的位置
        pose.scale(k, k, k);
        pose.translate(0.0, 0.1, 0.5);
    }

    @SubscribeEvent
    public static void onRenderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        enlargeHeldItem(event);
        if (mc.player == null || !mc.player.isUsingItem() || mc.player.getUsedItemHand() != event.getHand()) return;
        net.minecraft.world.item.ItemStack stack = event.getItemStack();
        boolean core = stack.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem;
        if (!core && !(stack.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem)) return;
        if (core && com.provinggrounds.compat.PgGrenadeClient.coreRenderer() != null) return;
        if (stack.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem b && com.provinggrounds.compat.PgGrenadeClient.batteryRenderer(b.isLarge()) != null) return; // TaCZ 動畫自己有按壓動作
        int total = stack.getUseDuration();
        float t = total - mc.player.getUseItemRemainingTicks() + event.getPartialTick();
        float lift = Math.min(1.0f, Math.max(0.0f, t / 8.0f));              // 舉起：0～0.4 秒
        float progress = Math.min(1f, t / (float) total);
        float push = Math.min(1f, Math.max(0f, (t - (total - 10f)) / 10f)); // 最後 0.5 秒往胸口用力一推
        float side = (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND)
            == (mc.player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT) ? 1.0f : -1.0f;
        com.mojang.blaze3d.vertex.PoseStack pose = event.getPoseStack();
        float wave = (float) Math.sin(t * (0.5f + 0.5f * progress));
        float press = wave * 0.10f * Math.max(0.35f, progress);              // 按壓幅度 0.03 → 0.10
        float wrist = wave > 0.9f ? 10.0f : 0.0f;                            // 按到底時手腕轉一下
        // 往畫面中央、往下（胸口方向），按壓與最後一推往前後動
        pose.translate(side * (-0.42f * lift), (core ? -0.10f : -0.22f) * lift, (-0.18f + press - 0.14f * push) * lift);
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(side * (-20.0f + wrist) * lift));
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(35.0f * lift));
        float grow = 1.0f + 0.2f * lift - 0.08f * push; // 舉起時放大到約 1.2 倍，推進時縮回
        pose.scale(grow, grow, grow);
        if (core) pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(360.0f * Math.min(1f, t / 14f))); // 核心：舉高轉一圈再插入
    }

    /**
     * 中彈不晃畫面：原版受傷時用 hurtTime 讓鏡頭歪一下。每一幀畫面前檢查，
     * 如果最近一次受傷是 TACZ 子彈造成的，就把 hurtTime 歸零（設定 [combat] bullet_hurt_shake = false 時）。
     * 圈外傷害（原版「世界邊界外」傷害類型）一律不晃，避免每秒扣血都像被擊退。
     */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        syncBodyYaw(mc);
        net.minecraft.client.player.LocalPlayer p = mc.player;
        if (p == null || p.hurtTime <= 0) return;
        net.minecraft.world.damagesource.DamageSource src = p.getLastDamageSource();
        if (src == null) return;
        if (src.is(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER)) { p.hurtTime = 0; return; }
        if (!src.is(com.provinggrounds.events.BulletHitEvents.BULLETS)) return;
        boolean shake;
        try {
            shake = com.provinggrounds.config.PGConfig.SERVER.bulletHurtShake.get();
        } catch (IllegalStateException e) {
            shake = false; // 設定還沒從伺服器同步過來：用預設（不晃）
        }
        if (!shake) p.hurtTime = 0;
    }

    /** 我們強制趴下的玩家（之後要還原）。 */
    private static final Set<UUID> FORCED_CRAWL = new HashSet<>();

    /**
     * 倒地趴下：姿勢每 tick 由各端自己計算，伺服器設的強制姿勢不會同步過來，
     * 所以客戶端也要對自己與看得到的倒地玩家設定 setForcedPose(SWIMMING)。
     */
    private static void updateCrawlPoses(Minecraft mc) {
        if (mc.level == null) {
            FORCED_CRAWL.clear();
            return;
        }
        Set<UUID> crawling = new HashSet<>(ClientBRState.get().crawling()); // 倒地趴下
        crawling.addAll(com.provinggrounds.client.ClientProneData.all());    // 自己按鍵趴下
        for (Player p : mc.level.players()) {
            UUID id = p.getUUID();
            if (crawling.contains(id)) {
                if (p.getForcedPose() != Pose.SWIMMING) p.setForcedPose(Pose.SWIMMING);
                FORCED_CRAWL.add(id);
            } else if (FORCED_CRAWL.remove(id)) {
                p.setForcedPose(null);
            }
        }
    }

    /**
     * 站立／蹲下／趴下即時同步轉身：原版 LivingEntity.tickHeadTurn 允許頭轉超過 ~45° 才帶動身體轉向。
     * 這裡在每個 tick 與每個渲染幀直接讓身體朝向（yBodyRot）跟隨視角同步轉動，零延遲、零死區。
     */
    private static void syncBodyYaw(Minecraft mc) {
        if (mc.level == null) return;
        for (Player p : mc.level.players()) {
            if (p.isPassenger() || p.isFallFlying() || p.isSleeping()) continue;
            float climbYaw = com.provinggrounds.core.WallClimb.climbBodyYaw(p);
            if (!Float.isNaN(climbYaw)) {
                p.yBodyRot = climbYaw;
                p.yBodyRotO = climbYaw;
                if (p == mc.player) {
                    p.yHeadRot = p.getYRot();
                    p.yHeadRotO = p.yRotO;
                }
                continue;
            }
            if (p == mc.player) {
                p.yHeadRot = p.getYRot();
                p.yHeadRotO = p.yRotO;
                p.yBodyRot = p.getYRot();
                p.yBodyRotO = p.yRotO;
            } else {
                p.yBodyRot = p.yHeadRot;
                p.yBodyRotO = p.yHeadRotO;
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientMenuData.clear();
        com.provinggrounds.network.VenueBoardPacket.clear();
        com.provinggrounds.client.ClientTrainingState.clear();
        ClientRankResult.clear();
        ClientAchievementToast.clear();
        AchievementScreen.clear();
        com.provinggrounds.client.ClientLobbyData.clear();
        com.provinggrounds.client.ClientMapData.clear();
        com.provinggrounds.client.ClientTaskProgress.clear();
        ClientBRState.clear();
        com.provinggrounds.client.ClientArenaState.clear();
        KillHud.clear();
        com.provinggrounds.client.ClientProneData.clear();
        ClientStatsBoard.clear();
        SpawnPointRenderer.clear();
        ClientAirStrafe.clear();
        com.provinggrounds.core.Footsteps.clearClient();
        com.provinggrounds.client.ClientArmorState.clear();
        StairCamera.clear();
        com.provinggrounds.client.ArenaCampPreview.clear();
        com.provinggrounds.core.WallClimb.clearClient();
        ClientLift.clear();
        com.provinggrounds.client.ClientCargoShip.clear();
        com.provinggrounds.core.DiveLock.clearClient();
        com.provinggrounds.special.client.ClientSpecial.clear();
        FORCED_CRAWL.clear();
    }

    /** 客戶端指令 /pgwalk：說明開著介面時會不會接管移動鍵、不接管的原因（只顯示給自己）。 */
    @SubscribeEvent
    public static void onClientCommands(net.minecraftforge.client.event.RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("pgwalk").executes(ctx -> {
            for (String line : UiWalk.diagnose()) {
                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(line), false);
            }
            return 1;
        }));
    }

    /** 護甲修復包／強化護甲修復包強化過的防具，在滑鼠懸停提示顯示已套用的強化效果。 */
    @SubscribeEvent
    public static void onItemTooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent event) {
        net.minecraft.world.item.ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof net.minecraft.world.item.ArmorItem)) return;
        double max = com.provinggrounds.core.EvoShieldSystem.maxShield(stack);
        if (max > 0) {
            double cur = com.provinggrounds.core.EvoShieldSystem.getShield(stack);
            com.provinggrounds.core.EvoShieldSystem.Tier t = com.provinggrounds.core.EvoShieldSystem.tierOf(stack);
            String tierLabel = switch (t) {
                case T1 -> "T1 白甲";
                case T2 -> "T2 藍甲";
                case T3 -> "T3 紫甲";
                case T4 -> "T4 紅甲";
                default -> "護甲";
            };
            net.minecraft.ChatFormatting cf = switch (t) {
                case T2 -> net.minecraft.ChatFormatting.AQUA;
                case T3 -> net.minecraft.ChatFormatting.LIGHT_PURPLE;
                case T4 -> net.minecraft.ChatFormatting.RED;
                default -> net.minecraft.ChatFormatting.WHITE;
            };
            event.getToolTip().add(net.minecraft.network.chat.Component.literal(
                String.format("%s｜全身護盾 %.0f / %.0f", tierLabel, Math.ceil(cur), max)).withStyle(cf));
        }
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null) return;
        if (tag.getInt(com.provinggrounds.special.SpecialUse.DURA_TAG) > 0) {
            event.getToolTip().add(net.minecraft.network.chat.Component.literal("護甲強化：護盾上限 +25%").withStyle(net.minecraft.ChatFormatting.AQUA));
        }
        if (tag.getBoolean(com.provinggrounds.special.SpecialUse.BULLETPROOF_TAG)) {
            event.getToolTip().add(net.minecraft.network.chat.Component.literal("護甲強化：多擋 1.5% 子彈傷害").withStyle(net.minecraft.ChatFormatting.GOLD));
        }
    }
}
