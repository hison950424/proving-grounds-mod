package com.provinggrounds.ui;

import com.provinggrounds.client.PossessClientState;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.PossessMenuPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 檔案: PossessMenuScreen.java
 * 目的: 大逃殺陣亡後的觀戰選單（計畫書 Y-03），由 M 鍵開啟（不再有獨立按鍵）。
 *   附身隊友中：同隊存活隊友（點了切換）＋「前往跑酷塔」。
 *   在跑酷塔：隊內還有人活著就顯示「返回觀戰隊友」與隊友清單；全隊團滅什麼按鈕都沒有。
 *   名單由伺服器決定（敵隊、已陣亡者不會出現）；狀態改變時伺服器會主動重送。
 */
public final class PossessMenuScreen extends Screen {

    private static PossessMenuScreen open;
    private int ticks;
    private boolean requested;

    public PossessMenuScreen() {
        super(Component.literal(Tr.t("possess.menu_title")));
    }

    /** 伺服器送來狀態與隊友清單。 */
    public static void receive(PossessMenuPacket p) {
        PossessClientState.setMenu(p);
        if (open != null) open.rebuildWidgets();
    }

    @Override
    protected void init() {
        open = this;
        if (!requested) {
            requested = true;
            PGNetwork.sendToServer(PossessMenuPacket.request());
        }
        int y = height / 2 - 20;
        List<PossessMenuPacket.Entry> mates = PossessClientState.mates();
        byte state = PossessClientState.menuState();
        if (state == 2 && !mates.isEmpty()) {
            addRenderableWidget(Button.builder(Component.literal(Tr.t("possess.return")), b -> {
                PGNetwork.sendToServer(PossessMenuPacket.pick(mates.get(0).id()));
                onClose();
            }).bounds(width / 2 - 80, y, 160, 20).build());
            y += 28;
        }
        for (PossessMenuPacket.Entry e : mates) {
            addRenderableWidget(Button.builder(Component.literal(e.name()), b -> {
                PGNetwork.sendToServer(PossessMenuPacket.pick(e.id()));
                onClose();
            }).bounds(width / 2 - 80, y, 160, 20).build());
            y += 24;
        }
        if (state == 1) {
            addRenderableWidget(Button.builder(Component.literal(Tr.t("possess.to_tower")), b -> {
                PGNetwork.sendToServer(PossessMenuPacket.exit());
                onClose();
            }).bounds(width / 2 - 80, y + 6, 160, 20).build());
        }
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) PGNetwork.sendToServer(PossessMenuPacket.request());
        if (PossessClientState.menuState() == 0) onClose();
    }

    @Override
    public void removed() {
        if (open == this) open = null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.centeredText(font, title, width / 2, height / 2 - 50, 0xFFFFFFFF);
        if (PossessClientState.mates().isEmpty()) g.centeredText(font, Tr.t("possess.none"), width / 2, height / 2 - 30, 0xFFA0A8B8);
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
