package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.network.OpenNearbyPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientNearbyOpen.java（只在客戶端）
 * 目的: 計劃書 34 階段 2：大逃殺中按背包鍵，先問伺服器附近（準心指著的優先，其次 4.5 格內最近、看得到的）有沒有物資箱或墓碑，
 *       有就直接開那個箱子（左邊自己的背包、右邊箱子）；沒有才照常開物品欄。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientNearbyOpen {

    private static boolean bypass;
    private static long lastAsk;

    private ClientNearbyOpen() {}

    @SubscribeEvent
    public static void onOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof InventoryScreen)) return;
        if (bypass) { bypass = false; return; }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator()) return;
        // 大逃殺、團隊模式、創造模式都用同一個 PUBG 式背包（創造模式另有按鈕切到原版創造物品清單）
        if (!(Backpack.clientRulesActive || com.provinggrounds.client.ClientArenaState.active() || mc.player.isCreative())) return;
        if (mc.screen != null) return; // 只處理在遊戲畫面按鍵的情況
        event.setCanceled(true);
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
            mc.setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
        } finally {
            bypass = false;
        }
    }

    /** 伺服器說附近沒有箱子：照常開物品欄。 */
    public static void openInventory() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        bypass = true;
        mc.setScreen(new InventoryScreen(mc.player));
        bypass = false;
    }
}
