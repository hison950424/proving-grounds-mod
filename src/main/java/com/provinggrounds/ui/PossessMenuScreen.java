package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PossessMenuPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: PossessMenuScreen.java
 * 目的: 大逃殺跑酷塔的「隊友觀戰」選單（計畫書 Y-03，無指令）。按 H 開啟，列出同隊還活著的隊友，點名字就附身觀戰；
 *       名單由伺服器決定（敵隊、已陣亡者不會出現；不在跑酷塔時是空的）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class PossessMenuScreen extends Screen {

    public static final KeyMapping KEY = new KeyMapping("key.provinggrounds.possess_menu", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.categories.provinggrounds");

    private static List<PossessMenuPacket.Entry> entries = List.of();
    private static PossessMenuScreen open;
    private int ticks;
    private boolean requested;

    private PossessMenuScreen() {
        super(Component.literal(Tr.t("possess.menu_title")));
    }

    public static void receive(PossessMenuPacket p) {
        entries = List.copyOf(p.entries());
        if (open != null) open.rebuildWidgets();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        while (KEY.consumeClick()) {
            if (mc.screen == null) {
                entries = List.of();
                mc.setScreen(new PossessMenuScreen());
            }
        }
    }

    @Override
    protected void init() {
        open = this;
        if (!requested) {
            requested = true;
            PGNetwork.sendToServer(PossessMenuPacket.request());
        }
        int y = height / 2 - 20;
        List<PossessMenuPacket.Entry> list = new ArrayList<>(entries);
        for (PossessMenuPacket.Entry e : list) {
            addRenderableWidget(Button.builder(Component.literal(e.name()), b -> {
                PGNetwork.sendToServer(PossessMenuPacket.pick(e.id()));
                onClose();
            }).bounds(width / 2 - 80, y, 160, 20).build());
            y += 24;
        }
        addRenderableWidget(Button.builder(Component.literal(Tr.t("possess.exit")), b -> {
            PGNetwork.sendToServer(PossessMenuPacket.exit());
            onClose();
        }).bounds(width / 2 - 80, y + 6, 160, 20).build());
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) PGNetwork.sendToServer(PossessMenuPacket.request());
    }

    @Override
    public void removed() {
        if (open == this) open = null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, height / 2 - 50, 0xFFFFFFFF);
        if (entries.isEmpty()) g.drawCenteredString(font, Tr.t("possess.none"), width / 2, height / 2 - 30, 0xFFA0A8B8);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
