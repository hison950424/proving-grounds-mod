package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.network.OpenNearbyPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientNearbyOpen.java（只在客戶端）
 * 目的: 按背包鍵時的畫面選擇。玩家可以在「PUBG 式」（預設）與「原版」背包之間切換（客戶端設定 [general] pack_style_pubg，所有模式通用）：
 *   - PUBG 式：先問伺服器附近（準心指著的優先，其次 4.5 格內最近、看得到的）有沒有物資箱、墓碑與地面物品，開同一個三欄背包畫面（旁觀者例外）；
 *   - 原版：不攔截，開原版物品欄（創造模式是原版創造物品清單）。
 *   切換入口：遊戲設定頁、PUBG 背包畫面標題列的按鈕、原版物品欄與創造物品欄左上角的按鈕。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientNearbyOpen {

    private static boolean bypass;
    private static long lastAsk;

    private ClientNearbyOpen() {}

    /** 目前是不是 PUBG 式（設定未載入時當作預設的 PUBG 式）。 */
    public static boolean pubgStyle() {
        try {
            return PGClientConfig.CLIENT.packPubg.get();
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** 存下玩家選的樣式。 */
    public static void setPubgStyle(boolean pubg) {
        try {
            PGClientConfig.CLIENT.packPubg.set(pubg);
            PGClientConfig.CLIENT.packPubg.save();
        } catch (RuntimeException ignored) {
            // 設定未載入：不存
        }
    }

    @SubscribeEvent
    public static void onOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof InventoryScreen)) return;
        if (bypass) { bypass = false; return; }
        if (!pubgStyle()) return; // 玩家選了原版背包：照常開
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator()) return;
        if (mc.screen != null) return; // 只處理在遊戲畫面按鍵的情況
        event.setCanceled(true);
        askServer(mc);
    }

    private static void askServer(Minecraft mc) {
        long now = mc.level.getGameTime();
        if (now - lastAsk < 3) return; // 防連點
        lastAsk = now;
        PGNetwork.sendToServer(new OpenNearbyPacket());
    }

    /** 創造模式：從 PUBG 式背包切到原版創造物品清單（InventoryScreen 在創造模式會自己換成創造畫面，這裡直接開並略過攔截）。 */
    public static void openCreative() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) return;
        bypass = true;
        try {
            mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
        } finally {
            bypass = false;
        }
    }

    /** 伺服器說附近沒有箱子：照常開物品欄。 */
    public static void openInventory() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        bypass = true;
        try {
            mc.setScreen(new InventoryScreen(mc.player));
        } finally {
            bypass = false;
        }
    }

    /** 從 PUBG 背包畫面切成原版：存設定，換成原版物品欄（創造模式是創造物品清單）。 */
    public static void switchToVanilla() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) return;
        setPubgStyle(false);
        bypass = true;
        try {
            if (mc.player.isCreative()) {
                mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
            } else {
                mc.setScreen(new InventoryScreen(mc.player));
            }
        } finally {
            bypass = false;
        }
    }

    /** 從原版物品欄切成 PUBG 式：存設定，關掉原版畫面，請伺服器開背包。 */
    public static void switchToPubg() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        setPubgStyle(true);
        mc.setScreen(null);
        if (!mc.player.isSpectator()) {
            lastAsk = mc.level.getGameTime();
            PGNetwork.sendToServer(new OpenNearbyPacket());
        }
    }

    /** 原版物品欄與創造物品清單左上角的切換鈕（旁觀者沒有 PUBG 背包，不加）。 */
    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen) && !(event.getScreen() instanceof CreativeModeInventoryScreen)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;
        event.addListener(new PGButton(6, 6, 76, 16, net.minecraft.network.chat.Component.literal("PUBG 式背包"), false, false, ClientNearbyOpen::switchToPubg));
    }
}
