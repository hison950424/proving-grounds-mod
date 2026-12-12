package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.ClientMenuData;
import com.provinggrounds.network.MenuRequestPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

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
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientForgeEvents {

    private ClientForgeEvents() {}

    /** AB-03：附身中目標在瞄準，視角依瞄準進度縮小（只調 FOV，不碰 原生槍械的狙擊鏡 PiP）。 */
    @SubscribeEvent
    public static void onPossessFov(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFov event) {
        float a = com.provinggrounds.client.PossessClientState.aimSmooth();
        if (a <= 0f) return;
        event.setFOV((float) (event.getFOV() * (1.0 - 0.35 * a)));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientKeyDefaults.enforceDirectionalAudioOff(mc);
        if (mc.player != null) {
            int draft = com.provinggrounds.client.ClientLobbyData.consumePendingDraft();
            var lobby = com.provinggrounds.client.ClientLobbyData.get();
            if (draft == 0 && lobby != null && lobby.inLobby() && lobby.draftPhase() != 0 && mc.gui.screen() == null) {
                // 強制選角／選道具階段中若尚未確認且畫面空著，自動重新顯示
                for (var e : lobby.players()) {
                    if (e.id().equals(mc.player.getUUID()) && !e.spectator() && !e.draftDone()) {
                        draft = lobby.draftPhase();
                        break;
                    }
                }
            }
            if (draft == com.provinggrounds.core.LobbyManager.DRAFT_CLASS) {
                mc.gui.setScreen(new LoadoutScreen(LoadoutScreen.Mode.CLASS_FORCED, null));
            } else if (draft == com.provinggrounds.core.LobbyManager.DRAFT_SPECIAL) {
                mc.gui.setScreen(new LoadoutScreen(LoadoutScreen.Mode.SPECIAL_FORCED, null));
            }
        }
        // 淘汰等待結算時，已經開著的選單／大地圖一併關掉
        if (ClientBRState.isEliminatedWaitingResult()
                && (mc.gui.screen() instanceof MainMenuScreen || mc.gui.screen() instanceof BigMapScreen)) {
            mc.gui.setScreen(null);
        }
        com.provinggrounds.client.PossessClientState.tickProxy(); // 附身觀戰：對方的手持物代理到本地第一人稱（計畫書 Y）
        while (ClientModEvents.OPEN_MENU.consumeClick()) {
            if (mc.player == null || mc.gui.screen() != null) continue;
            if (com.provinggrounds.client.PossessClientState.menuState() != 0) { // 大逃殺陣亡：觀戰／跑酷塔選單
                mc.gui.setScreen(new PossessMenuScreen());
                continue;
            }
            if (ClientBRState.isEliminatedWaitingResult()) {
                mc.player.sendOverlayMessage(net.minecraft.network.chat.Component.literal("對局尚未結束，結算完成後才能打開選單"));
                continue;
            }
            byte phase = ClientBRState.get().phase();
            if (com.provinggrounds.client.ClientArenaState.active()) {
                // 團隊死鬥／佔點／槍王之王：M 開商店（槍王之王沒有商店，顯示戰況與選單按鈕）
                mc.gui.setScreen(new ShopScreen());
            } else if (phase == ClientBRState.PHASE_PLANE || phase == ClientBRState.PHASE_ACTIVE) {
                // 遊戲中：M 開大地圖（大地圖左上有「選單」按鈕）
                mc.gui.setScreen(new BigMapScreen());
            } else {
                // 大廳（含開局前的準備倒數、結算）：M 開主選單
                PGNetwork.sendToServer(new MenuRequestPacket());
                mc.gui.setScreen(new MainMenuScreen());
            }
        }
        while (ClientModEvents.PRONE.consumeClick()) {
            if (mc.player == null || mc.gui.screen() != null) continue;
            // 本地先擋一次冷卻（避免連按灌封包）；真正的判斷在伺服器
            long now = System.currentTimeMillis();
            if (now - lastProneRequest < 250) continue;
            // 計畫書 10：在空中就可以直接趴下（移除 onGround 限制）
            lastProneRequest = now;
            PGNetwork.sendToServer(ClientDive.togglePacket(mc.player)); // 計畫書 AM：附實際移動方向
        }
        // 計畫書 AJ-02：趴著按蹲下鍵 → 請伺服器切成蹲下（只有趴下→蹲下；蹲下鍵不會讓人趴下，也沒有連按偵測）
        boolean sneakDown = mc.options.keyShift.isDown() && mc.gui.screen() == null;
        if (sneakDown && !sneakWasDown && mc.player != null && mc.player.onGround()
            && com.provinggrounds.client.ClientProneData.isProne(mc.player.getUUID())) {
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastProneRequest >= 250) {
                lastProneRequest = nowMs;
                PGNetwork.sendToServer(new com.provinggrounds.network.ProneTogglePacket(true));
            }
        }
        sneakWasDown = sneakDown;
        updateCrawlPoses(mc);
        syncBodyYaw(mc);
        if (mc.player != null) {
            com.provinggrounds.core.Footsteps.tickClientLanding(mc.player, com.provinggrounds.client.ClientDiveData.diving());
            if (mc.player.hurtTime > 0 && mc.player.getLastDamageSource() != null
                    && !mc.player.getLastDamageSource().is(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER)) {
                com.provinggrounds.client.ClientModeAudio.markCombatActivity();
            }
        }
        boolean killSoundOn;
        float killSoundVol;
        try {
            killSoundOn = com.provinggrounds.config.PGClientConfig.CLIENT.killSoundEnabled.get();
            killSoundVol = com.provinggrounds.config.PGClientConfig.CLIENT.killSoundVolume.get().floatValue();
        } catch (IllegalStateException e) {
            killSoundOn = true;
            killSoundVol = 0.78f;
        }
        com.provinggrounds.client.ClientModeAudio.flushKillAudio(killSoundOn, killSoundVol);
    }

    private static long lastProneRequest = 0;
    private static boolean sneakWasDown;

    /**
     * 任何時候（大廳、BR、觀戰）：
     *   經驗值條與等級數字 → 不畫。
     *   愛心 → 改畫數字血條（同一個位置，依實際最大血量比例）。
     *   飢餓條 → 不畫（大廳與 BR 都不使用飢餓度，伺服器一直保持吃飽，可以一直跑）。
     *   護甲條 → 從左邊（血條上方）移到右邊原本飢餓條的位置。
     */
    @SubscribeEvent
    public static void onRenderOverlay(RenderGuiLayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Identifier layer = event.getName();
        if (layer.equals(VanillaGuiLayers.CONTEXTUAL_INFO_BAR)
                || layer.equals(VanillaGuiLayers.CONTEXTUAL_INFO_BAR_BACKGROUND)
                || layer.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)
                || layer.equals(VanillaGuiLayers.ARMOR_LEVEL)
                || layer.equals(VanillaGuiLayers.FOOD_LEVEL)) {
            event.setCanceled(true); // 護甲已改為左側戰術人形護甲 HUD；經驗／飢餓隱藏
        } else if (layer.equals(VanillaGuiLayers.CROSSHAIR)
                && (com.provinggrounds.gun.GunDataHelper.isNativeGun(mc.player.getMainHandItem())
                    || !ClientGunHudAndAds.shouldShowScreenCrosshair(mc.player))) {
            event.setCanceled(true); // 持槍或依設定隱藏準心時，全面隱藏原版準心
        } else if (layer.equals(VanillaGuiLayers.PLAYER_HEALTH)) {
            event.setCanceled(true);
            if (mc.gameMode != null && mc.gameMode.canHurtPlayer() && !mc.gui.hud.isHidden()) {
                var gg = event.getGuiGraphics();
                HUD.renderHealthBar(gg, mc.font, mc.player, gg.guiWidth(), gg.guiHeight(), mc.gui.hud.leftHeight);
                mc.gui.hud.leftHeight += 10;
            }
        }
    }

    /** 第一人稱使用護甲電池與原生槍械持槍／切槍／開鏡／後座位移／雙軌換彈姿勢動畫。 */
    @SubscribeEvent
    public static void onRenderHand(net.neoforged.neoforge.client.event.RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        net.minecraft.world.item.ItemStack stack = event.getItemStack();
        if (event.getHand() == net.minecraft.world.InteractionHand.OFF_HAND
                && mc.player.getMainHandItem().getItem() instanceof com.provinggrounds.item.PgMeleeItem) {
            event.setCanceled(true);
            return;
        }
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                && com.provinggrounds.gun.GunDataHelper.isNativeGun(stack)
                && !com.provinggrounds.gun.GunDataHelper.isNativeGun(mc.player.getMainHandItem())) {
            // 收槍過渡播完、已切到一般物品：原版可見物品還是舊槍（下一個 tick 才換），槍已沉出畫面，不再畫回來
            event.setCanceled(true);
            return;
        }
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                && com.provinggrounds.gun.GunDataHelper.isNativeGun(stack)) {
            ClientGunAnim.onRenderMainHand(event, mc.player);
            return;
        }
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                && stack.getItem() instanceof com.provinggrounds.item.PgMeleeItem melee) {
            ClientMeleeAnim.onRenderMainHand(event, mc.player, melee.style());
            return;
        }
        // 全物品通用黃金握持法則（投擲物／醫療用品／護甲電池皆扣除 0.125m 手臂半徑並適度穿模包覆本體）
        if (stack.getItem() instanceof com.provinggrounds.item.PgThrowableItem) {
            float useP = 0.0f;
            if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == event.getHand()) {
                int held = Math.max(0, stack.getUseDuration(mc.player) - mc.player.getUseItemRemainingTicks());
                // 蓄力進度以 partialTick 在本 tick 與下一 tick 之間內插，手的動作不會一格一格跳
                useP = net.minecraft.util.Mth.lerp(event.getPartialTick(),
                    com.provinggrounds.item.PgThrowableItem.computeFuseHudState(stack, held).progress(),
                    com.provinggrounds.item.PgThrowableItem.computeFuseHudState(stack, held + 1).progress());
            }
            ClientGunAnim.renderHeldItemWithGoldenArmRule(event, mc.player, stack, ClientGunAnim.HeldItemCategory.THROWABLE, useP);
            return;
        }
        if (stack.getItem() instanceof com.provinggrounds.item.PgMedkitItem) {
            float useP = 0.0f;
            if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == event.getHand()) {
                int dur = Math.max(1, stack.getUseDuration(mc.player));
                int elapsed = Math.max(0, dur - mc.player.getUseItemRemainingTicks());
                useP = Math.min(1.0f, (elapsed + event.getPartialTick()) / Math.min(12.0f, dur));
            }
            ClientGunAnim.renderHeldItemWithGoldenArmRule(event, mc.player, stack, ClientGunAnim.HeldItemCategory.MEDICAL, useP);
            return;
        }
        if (stack.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem) {
            float useP = 0.0f;
            if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == event.getHand()) {
                int elapsed = Math.max(0, stack.getUseDuration(mc.player) - mc.player.getUseItemRemainingTicks());
                useP = Math.min(1.0f, (elapsed + event.getPartialTick()) / 10.0f);
            }
            ClientGunAnim.renderHeldItemWithGoldenArmRule(event, mc.player, stack, ClientGunAnim.HeldItemCategory.ARMOR_BATTERY, useP);
        }
    }

    /**
     * 中彈不晃畫面：原版受傷時用 hurtTime 讓鏡頭歪一下。每一幀畫面前檢查，
     * 如果最近一次受傷是 原生子彈造成的，就把 hurtTime 歸零（設定 [combat] bullet_hurt_shake = false 時）。
     * 圈外傷害（原版「世界邊界外」傷害類型）一律不晃，避免每秒扣血都像被擊退。
     */
    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Pre event) {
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
        com.provinggrounds.client.PossessClientState.reset();
        com.provinggrounds.client.ClientLobbyData.clear();
        com.provinggrounds.client.ClientMapData.clear();
        com.provinggrounds.client.ClientTaskProgress.clear();
        ClientBRState.clear();
        com.provinggrounds.client.ClientArenaState.clear();
        KillHud.clear();
        com.provinggrounds.client.ClientProneData.clear();
        ClientStatsBoard.clear();
        SpawnPointRenderer.clear();
        com.provinggrounds.client.ArenaCampPreview.clear();
        ClientAirStrafe.clear();
        com.provinggrounds.client.ClientArmorState.clear();
        com.provinggrounds.client.ClientModeAudio.clear();
        com.provinggrounds.core.Footsteps.clearClient();
        StairCamera.clear();
        com.provinggrounds.core.WallClimb.clearClient();
        com.provinggrounds.core.PendingWheelSwitchManager.clearClient();
        com.provinggrounds.special.client.ClientSpecial.clear();
        FORCED_CRAWL.clear();
    }

    /** 進入伺服器或離開選項／音效設定畫面時，強制鎖定關閉原版定向音效（OpenAL HRTF）。 */
    @SubscribeEvent
    public static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientKeyDefaults.enforceDirectionalAudioOff(Minecraft.getInstance());
    }

    @SubscribeEvent
    public static void onScreenClosing(net.neoforged.neoforge.client.event.ScreenEvent.Closing event) {
        if (event.getScreen() instanceof net.minecraft.client.gui.screens.options.SoundOptionsScreen
                || event.getScreen() instanceof net.minecraft.client.gui.screens.options.OptionsScreen) {
            ClientKeyDefaults.enforceDirectionalAudioOff(Minecraft.getInstance());
        }
    }

    /** 客戶端指令 /pgwalk：說明開著介面時會不會接管移動鍵、不接管的原因（只顯示給自己）。 */
    @SubscribeEvent
    public static void onClientCommands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("pgwalk").executes(ctx -> {
            for (String line : UiWalk.diagnose()) {
                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(line), false);
            }
            return 1;
        }));
    }

    /** 護甲修復包／強化護甲修復包強化過的防具，在滑鼠懸停提示顯示已套用的強化效果。 */
    @SubscribeEvent
    public static void onItemTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        net.minecraft.world.item.ItemStack stack = event.getItemStack();
        if (!(com.provinggrounds.core.EvoShieldSystem.armorSlot(stack) != null)) return;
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
                String.format("%s｜部位護盾 %.0f / %.0f", tierLabel, Math.ceil(cur), max)).withStyle(cf));
        }
        if (com.provinggrounds.data.helper.PgItemDataHelper.getInt(stack, com.provinggrounds.special.SpecialUse.DURA_TAG, 0) > 0) {
            event.getToolTip().add(net.minecraft.network.chat.Component.literal("護甲強化：耐久上限 +25%").withStyle(net.minecraft.ChatFormatting.AQUA));
        }
        if (com.provinggrounds.data.helper.PgItemDataHelper.getBoolean(stack, com.provinggrounds.special.SpecialUse.BULLETPROOF_TAG)) {
            event.getToolTip().add(net.minecraft.network.chat.Component.literal("護甲強化：抗彈係數 +1.5%").withStyle(net.minecraft.ChatFormatting.GOLD));
        }
    }
}
