package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.GrenadeItem;
import com.provinggrounds.network.GrenadeModePacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 檔案: ClientGrenadeMode.java（只在客戶端，計畫書 47）
 * 目的: 拿著自製手榴彈時，左鍵只用來切換高拋／低拋（原版的攻擊與破壞方塊全部攔掉）；記住目前拋法給準心圓弧顯示。
 *   點一下切一次；長按不重複切（用滑鼠按下事件，不用持續按住的狀態）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGrenadeMode {
    private static boolean low;

    private ClientGrenadeMode() {}

    public static boolean low() { return low; }

    /** 特殊道具丟出類拿在手上時左鍵也切換同一個狀態。 */
    public static void toggle() {
        low = !low;
        PGNetwork.sendToServer(new GrenadeModePacket(low));
    }

    /**
     * 主手是手榴彈或繩梯。手上拿著特殊道具（按 E 拿起）時不算：左鍵由 SpecialPreviewClient 處理
     * （丟出類切高低拋）。否則兩邊各切一次會互相抵消，手榴彈切到特殊道具後就切不動高低拋。
     */
    private static boolean holding(Minecraft mc) {
        if (com.provinggrounds.special.client.SpecialPreviewClient.localType() != null) return false;
        return mc.player != null && (mc.player.getMainHandItem().getItem() instanceof GrenadeItem || mc.player.getMainHandItem().getItem() instanceof com.provinggrounds.item.RopeLadderItem);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || !holding(mc) || !mc.options.keyAttack.matchesMouse(event.getButton())) return;
        event.setCanceled(true); // 連按下都不讓原版收到，就不會揮手、攻擊或開始破壞方塊
        if (event.getAction() == GLFW.GLFW_PRESS) {
            low = !low;
            PGNetwork.sendToServer(new GrenadeModePacket(low));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttackKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack() && holding(Minecraft.getInstance())) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** 原本按著左鍵才切到手榴彈：把持續按住的狀態清掉，不然會繼續挖方塊。 */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        if (holding(mc) && mc.options.keyAttack.isDown()) {
            mc.options.keyAttack.setDown(false);
            if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
        }
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        low = false; // 伺服器登出時已清成高拋
    }
}
