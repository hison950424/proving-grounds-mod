package com.provinggrounds.ui;

import com.provinggrounds.config.PGClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;

/**
 * 檔案: ClientSettingsScreen.java（只在客戶端）
 * 目的: 主選單「設定」分類裡的「遊戲設定」頁：本模組自己的客戶端選項（不必去改設定檔）。
 *   目前只有「閃光彈致盲畫面顏色」（白／黑，存到客戶端設定 [ui] flash_color）；以後的音效、煙霧等設定放這裡。
 */
public class ClientSettingsScreen extends Screen {
    private static final int BG = 0xEB0F141E, BORDER = 0xFF2A3344, ACCENT = 0xFFE8D060, TEXT_DIM = 0xFFA0A8B8;
    @Nullable private final Screen parent;
    private PGButton flashBtn, gunBtn, styleBtn;
    private int panelW, panelH, left, top;

    public ClientSettingsScreen(@Nullable Screen parent) {
        super(Component.literal("遊戲設定"));
        this.parent = parent;
    }

    private static boolean black() { return "black".equalsIgnoreCase(PGClientConfig.CLIENT.flashColor.get()); }

    @Override
    protected void init() {
        panelW = Math.min(500, width - 24);
        panelH = Math.min(320, height - 20);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        int w = Math.min(240, panelW - 28), x = left + (panelW - w) / 2;
        flashBtn = new PGButton(x, top + 56, w, 18, label(), false, false, () -> {
            PGClientConfig.CLIENT.flashColor.set(black() ? "white" : "black");
            flashBtn.setMessage(label());
        });
        addRenderableWidget(flashBtn);
        gunBtn = new PGButton(x, top + 100, w, 18, gunLabel(), false, false, () -> {
            PGClientConfig.CLIENT.nearGunFirst.set(!PGClientConfig.CLIENT.nearGunFirst.get());
            PGClientConfig.CLIENT.nearGunFirst.save();
            gunBtn.setMessage(gunLabel());
        });
        addRenderableWidget(gunBtn);
        styleBtn = new PGButton(x, top + 144, w, 18, styleLabel(), false, false, () -> {
            ClientNearbyOpen.setPubgStyle(!ClientNearbyOpen.pubgStyle());
            styleBtn.setMessage(styleLabel());
        });
        addRenderableWidget(styleBtn);
        addRenderableWidget(new PGButton(left + 12, top + panelH - 23, 72, 16, Component.literal("返回"), false, false, this::onClose));
    }

    private static Component gunLabel() {
        return Component.literal("缺槍（不到兩把）時附近清單槍置頂：" + (PGClientConfig.CLIENT.nearGunFirst.get() ? "開" : "關"));
    }

    private static Component styleLabel() {
        return Component.literal("背包畫面樣式：" + (ClientNearbyOpen.pubgStyle() ? "PUBG 式" : "原版"));
    }

    private static Component label() {
        return Component.literal("閃光彈致盲畫面顏色：" + (black() ? "黑色" : "白色"));
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        g.fill(left, top, left + panelW, top + panelH, BG);
        g.renderOutline(left, top, panelW, panelH, BORDER);
        g.drawString(font, "遊戲設定", left + 12, top + 10, ACCENT, false);
        g.fill(left + 10, top + 24, left + panelW - 10, top + 25, BORDER);
        g.drawString(font, "點按鈕切換；被閃光彈閃到時畫面是白色或黑色。", left + 14, top + 34, TEXT_DIM, false);
        g.drawString(font, "背包畫面：身上槍不到兩把時，左側清單把槍排第一、子彈第二。", left + 14, top + 84, TEXT_DIM, false);
        g.drawString(font, "按背包鍵時開哪種背包（所有模式通用）；背包畫面與原版物品欄角落的按鈕也能切換。", left + 14, top + 128, TEXT_DIM, false);
        super.render(g, mouseX, mouseY, partialTick);
    }
}
