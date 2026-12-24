package com.provinggrounds.special.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.SizeSyncPacket;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderBlockScreenEffectEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: ClientPlan15.java
 * 目的: 巨大化／縮小化的客戶端部分（只在客戶端載入）：套用伺服器同步的體型倍率到碰撞箱與模型、巨人不顯示卡在方塊裡的畫面；
 *   以及 DASH 衝刺期間的旗標（空中操控的限速要讓開，見 ui/ClientAirStrafe）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientPlan15 {

    /** 已經套用到實體上的體型倍率（用來知道誰要重新算碰撞箱）。 */
    private static final Map<UUID, Float> APPLIED = new HashMap<>();
    /** 這個畫格有沒有幫某個玩家縮放（RenderPlayerEvent 前後要對稱）。 */
    private static boolean scaledPose;
    /** DASH 還剩幾個客戶端 tick。 */
    private static int dashTicks;

    private ClientPlan15() {}

    public static void clear() {
        APPLIED.clear();
        dashTicks = 0;
        SpecialHooks.CLIENT_SCALE.clear();
        SpecialHooks.clientGiant = false;
    }

    public static void startDash(int ticks) { dashTicks = ticks; }

    /** 本地玩家正在 DASH。 */
    public static boolean dashing() { return dashTicks > 0; }

    public static void applySizes(SizeSyncPacket packet) {
        SpecialHooks.CLIENT_SCALE.clear();
        SpecialHooks.CLIENT_SCALE.putAll(packet.scales());
        boolean giant = false;
        for (float f : packet.scales().values()) if (f > 1.5f) giant = true;
        SpecialHooks.clientGiant = giant;
        refreshSizes();
    }

    private static void refreshSizes() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        for (Player p : mc.level.players()) {
            float want = SpecialHooks.CLIENT_SCALE.getOrDefault(p.getUUID(), 1f);
            float have = APPLIED.getOrDefault(p.getUUID(), 1f);
            // 倍率變了，或重新進入視野的實體（碰撞箱大小對不上）
            if (want != have || (want != 1f && Math.abs(p.getBbHeight() - 1.8f) < 0.35f)) {
                p.refreshDimensions();
                APPLIED.put(p.getUUID(), want);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (dashTicks > 0) dashTicks--;
        Player p = Minecraft.getInstance().player;
        if (p != null && p.tickCount % 5 == 0) refreshSizes();
    }

    // 縮放放在最後一個 Pre：別的處理取消繪製時不會走到這裡，pushPose 與 popPose 才會成對
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        float f = SpecialHooks.scaleOf(event.getEntity());
        scaledPose = f != 1f;
        if (!scaledPose) return;
        event.getPoseStack().pushPose();
        event.getPoseStack().scale(f, f, f);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (!scaledPose) return;
        scaledPose = false;
        event.getPoseStack().popPose();
    }

    @SubscribeEvent
    public static void onBlockOverlay(RenderBlockScreenEffectEvent event) {
        if (SpecialHooks.isGiant(event.getPlayer()) && event.getOverlayType() == RenderBlockScreenEffectEvent.OverlayType.BLOCK) {
            event.setCanceled(true);
        }
    }
}
