package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpectateCyclePacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/** 檔案: ClientSpectate.java　目的: 計劃書 9：旁觀時按鍵切換下一位／上一位（備援，不依賴準心點選）。 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSpectate {

    public static final KeyMapping NEXT = new KeyMapping("key.provinggrounds.spectate_next", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_BRACKET, "key.categories.provinggrounds");
    public static final KeyMapping PREV = new KeyMapping("key.provinggrounds.spectate_prev", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_BRACKET, "key.categories.provinggrounds");

    private ClientSpectate() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.player.isSpectator()) {
            while (NEXT.consumeClick()) {}
            while (PREV.consumeClick()) {}
            return;
        }
        while (NEXT.consumeClick()) PGNetwork.sendToServer(new SpectateCyclePacket(1));
        while (PREV.consumeClick()) PGNetwork.sendToServer(new SpectateCyclePacket(-1));
    }
}
