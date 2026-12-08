package com.provinggrounds.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;

/**
 * 檔案: CrosshairEditorScreen.java
 * 目的: 計畫書 v0.52.0 (16) 動態準心自訂編輯介面：
 *   - 即時預覽視窗（支援明／暗背景切換測試對比度，並模擬動態擴散）。
 *   - 中心圓點、四向線長／線寬／間隙、外框描邊、動態散布開關與 RGBA 四通道調整。
 *   - 四大一鍵預設模板（預設動態、競技綠十字、點狀精準、極簡）＋分享代碼複製與匯入。
 */
public class CrosshairEditorScreen extends Screen {

    private static final int BG = 0xE80F141E, PANEL = 0xE0161D2A, BORDER = 0xFF2B3548, ACCENT = 0xFFE8D060,
        TEXT = 0xFFF0F4F8, DIM = 0xFF94A3B8;

    @Nullable private final Screen parent;
    private CrosshairConfig editing;
    private boolean showCrosshairEditing;
    private boolean showCrosshairWithLaserEditing;
    private boolean brightPreviewBg;
    private boolean previewPulse = true;
    @Nullable private EditBox codeBox;
    private String statusMsg = "";
    private int statusColor = 0xFF4ADE80;
    private int leftX, topY, panelW, panelH, prevX, prevY, prevW, prevH;

    public CrosshairEditorScreen(@Nullable Screen parent) {
        super(Component.literal("自訂準心設定"));
        this.parent = parent;
        this.editing = CrosshairConfig.get().copy();
        this.showCrosshairEditing = com.provinggrounds.config.PGClientConfig.CLIENT.showCrosshair.get();
        this.showCrosshairWithLaserEditing = com.provinggrounds.config.PGClientConfig.CLIENT.showCrosshairWithLaser.get();
    }

    @Override
    protected void init() {
        panelW = Math.min(width - 24, 480);
        panelH = Math.min(height - 24, 336);
        leftX = (width - panelW) / 2;
        topY = (height - panelH) / 2;

        int ctrlX = leftX + 12;
        int ctrlW = 248;
        prevX = ctrlX + ctrlW + 14;
        prevY = topY + 28;
        prevW = leftX + panelW - prevX - 12;
        prevH = 148;

        int y = topY + 28;
        int rowH = 18;
        addToggleRow(ctrlX, y, ctrlW, "顯示螢幕準心", showCrosshairEditing, () -> { showCrosshairEditing = !showCrosshairEditing; rebuildWidgets(); }); y += rowH;
        addToggleRow(ctrlX, y, ctrlW, "紅外線下顯示準心", showCrosshairWithLaserEditing, () -> { showCrosshairWithLaserEditing = !showCrosshairWithLaserEditing; rebuildWidgets(); }); y += rowH;
        addToggleRow(ctrlX, y, ctrlW, "中心圓點", editing.showDot, () -> { editing.showDot = !editing.showDot; rebuildWidgets(); }); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "圓點大小", editing.dotSize + " px", editing.dotSize > 1, editing.dotSize < 4,
            () -> { editing.dotSize--; editing.clamp(); rebuildWidgets(); },
            () -> { editing.dotSize++; editing.clamp(); rebuildWidgets(); }); y += rowH;

        addToggleRow(ctrlX, y, ctrlW, "四向刻度", editing.showArms, () -> { editing.showArms = !editing.showArms; rebuildWidgets(); }); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "刻度長度", editing.armLength + " px", editing.armLength > 2, editing.armLength < 18,
            () -> { editing.armLength--; editing.clamp(); rebuildWidgets(); },
            () -> { editing.armLength++; editing.clamp(); rebuildWidgets(); }); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "刻度粗細", editing.armThickness + " px", editing.armThickness > 1, editing.armThickness < 5,
            () -> { editing.armThickness--; editing.clamp(); rebuildWidgets(); },
            () -> { editing.armThickness++; editing.clamp(); rebuildWidgets(); }); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "中心間隙", editing.innerGap + " px", editing.innerGap > 1, editing.innerGap < 16,
            () -> { editing.innerGap--; editing.clamp(); rebuildWidgets(); },
            () -> { editing.innerGap++; editing.clamp(); rebuildWidgets(); }); y += rowH;

        addToggleRow(ctrlX, y, ctrlW, "黑色描邊", editing.outline, () -> { editing.outline = !editing.outline; rebuildWidgets(); }); y += rowH;
        addToggleRow(ctrlX, y, ctrlW, "動態擴散", editing.dynamicSpread, () -> { editing.dynamicSpread = !editing.dynamicSpread; rebuildWidgets(); }); y += rowH;

        // RGBA 4 通道
        int a = (editing.colorArgb >>> 24) & 0xFF;
        int r = (editing.colorArgb >>> 16) & 0xFF;
        int g = (editing.colorArgb >>> 8) & 0xFF;
        int b = editing.colorArgb & 0xFF;
        addStepperRow(ctrlX, y, ctrlW, "紅色 (R)", String.valueOf(r), r > 0, r < 255,
            () -> adjustChannel(16, -20), () -> adjustChannel(16, 20)); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "綠色 (G)", String.valueOf(g), g > 0, g < 255,
            () -> adjustChannel(8, -20), () -> adjustChannel(8, 20)); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "藍色 (B)", String.valueOf(b), b > 0, b < 255,
            () -> adjustChannel(0, -20), () -> adjustChannel(0, 20)); y += rowH;
        addStepperRow(ctrlX, y, ctrlW, "不透明度", Math.round(a * 100f / 255f) + "%", a > 32, a < 255,
            () -> adjustChannel(24, -24), () -> adjustChannel(24, 24)); y += rowH + 4;

        // 預設模板一列
        int py = prevY + prevH + 6;
        int pw2 = (prevW - 4) / 2;
        addRenderableWidget(new PGButton(prevX, py, pw2, 15, Component.literal(brightPreviewBg ? "背景：明亮" : "背景：深暗"), false, false,
            () -> { brightPreviewBg = !brightPreviewBg; rebuildWidgets(); }));
        addRenderableWidget(new PGButton(prevX + pw2 + 4, py, pw2, 15, Component.literal(previewPulse ? "動態示範：開" : "動態示範：關"), previewPulse, false,
            () -> { previewPulse = !previewPulse; rebuildWidgets(); }));

        int preY = py + 20;
        addRenderableWidget(new PGButton(prevX, preY, pw2, 15, Component.literal("預設動態"), false, false, () -> applyPreset(CrosshairConfig.presetDefault())));
        addRenderableWidget(new PGButton(prevX + pw2 + 4, preY, pw2, 15, Component.literal("競技綠"), false, false, () -> applyPreset(CrosshairConfig.presetProGreen())));
        addRenderableWidget(new PGButton(prevX, preY + 18, pw2, 15, Component.literal("點狀精準"), false, false, () -> applyPreset(CrosshairConfig.presetDotOnly())));
        addRenderableWidget(new PGButton(prevX + pw2 + 4, preY + 18, pw2, 15, Component.literal("極簡細線"), false, false, () -> applyPreset(CrosshairConfig.presetMinimal())));

        // 分享代碼輸入框與複製／匯入
        int codeY = preY + 40;
        codeBox = new EditBox(font, prevX, codeY, prevW, 16, Component.literal("準心分享代碼"));
        codeBox.setMaxLength(96);
        codeBox.setValue(editing.encodeShareCode());
        addRenderableWidget(codeBox);

        int btnY = codeY + 20;
        addRenderableWidget(new PGButton(prevX, btnY, pw2, 15, Component.literal("複製代碼"), false, false, () -> {
            String code = editing.encodeShareCode();
            Minecraft.getInstance().keyboardHandler.setClipboard(code);
            if (codeBox != null) codeBox.setValue(code);
            statusMsg = "已複製準心代碼至剪貼簿！";
            statusColor = 0xFF4ADE80;
        }));
        addRenderableWidget(new PGButton(prevX + pw2 + 4, btnY, pw2, 15, Component.literal("匯入代碼"), false, false, () -> {
            String raw = codeBox != null ? codeBox.getValue() : "";
            CrosshairConfig parsed = CrosshairConfig.decodeShareCode(raw);
            if (parsed == null) {
                statusMsg = "代碼格式無效（應為 PGXH:v1:...）";
                statusColor = 0xFFF87171;
                PGButton.playClick(0.7f);
            } else {
                editing = parsed;
                statusMsg = "已成功匯入準心配置！";
                statusColor = 0xFF4ADE80;
                rebuildWidgets();
            }
        }));

        // 底部儲存與關閉
        int footY = topY + panelH - 22;
        addRenderableWidget(new PGButton(leftX + 12, footY, 76, 16, Component.literal("重設預設"), false, false, () -> applyPreset(CrosshairConfig.presetDefault())));
        addRenderableWidget(new PGButton(leftX + panelW - 154, footY, 68, 16, Component.literal("取消"), false, false, this::onClose));
        addRenderableWidget(new PGButton(leftX + panelW - 82, footY, 70, 16, Component.literal("儲存套用"), true, false, () -> {
            CrosshairConfig.setAndSave(editing);
            var clientCfg = com.provinggrounds.config.PGClientConfig.CLIENT;
            clientCfg.showCrosshair.set(showCrosshairEditing);
            clientCfg.showCrosshairWithLaser.set(showCrosshairWithLaserEditing);
            com.provinggrounds.config.PGClientConfig.SPEC.save();
            onClose();
        }));
    }

    private void addToggleRow(int x, int y, int w, String label, boolean on, Runnable action) {
        addRenderableWidget(new PGButton(x + w - 46, y, 46, 15, Component.literal(on ? "開啟" : "關閉"), on, false, action));
    }

    private void addStepperRow(int x, int y, int w, String label, String val, boolean canMinus, boolean canPlus, Runnable minus, Runnable plus) {
        PGButton mBtn = new PGButton(x + w - 82, y, 16, 15, Component.literal("－"), false, false, minus);
        mBtn.active = canMinus;
        addRenderableWidget(mBtn);
        PGButton pBtn = new PGButton(x + w - 16, y, 16, 15, Component.literal("＋"), false, false, plus);
        pBtn.active = canPlus;
        addRenderableWidget(pBtn);
    }

    private void adjustChannel(int shift, int delta) {
        int ch = (editing.colorArgb >>> shift) & 0xFF;
        int min = shift == 24 ? 32 : 0;
        int next = Math.max(min, Math.min(255, ch + delta));
        editing.colorArgb = (editing.colorArgb & ~(0xFF << shift)) | (next << shift);
        editing.clamp();
        rebuildWidgets();
    }

    private void applyPreset(CrosshairConfig preset) {
        editing = preset.copy();
        statusMsg = "已套用預設準心模板";
        statusColor = 0xFF38BDF8;
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {}

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0x70000000);
        g.fill(leftX - 1, topY - 1, leftX + panelW + 1, topY + panelH + 1, BORDER);
        g.fill(leftX, topY, leftX + panelW, topY + panelH, BG);
        g.text(font, "自訂準心與瞄具編輯器", leftX + 12, topY + 9, ACCENT, false);
        g.fill(leftX + 10, topY + 22, leftX + panelW - 10, topY + 23, BORDER);

        // 左欄文字
        int ctrlX = leftX + 12;
        int ctrlW = 248;
        int y = topY + 31;
        int rowH = 18;
        int a = (editing.colorArgb >>> 24) & 0xFF;
        int r = (editing.colorArgb >>> 16) & 0xFF;
        int gr = (editing.colorArgb >>> 8) & 0xFF;
        int b = editing.colorArgb & 0xFF;

        drawLabel(g, ctrlX, y, "顯示螢幕準心"); y += rowH;
        drawLabel(g, ctrlX, y, "紅外線下顯示準心"); y += rowH;
        drawLabel(g, ctrlX, y, "中心圓點"); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "圓點大小", editing.dotSize + " px"); y += rowH;
        drawLabel(g, ctrlX, y, "四向刻度"); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "刻度長度", editing.armLength + " px"); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "刻度粗細", editing.armThickness + " px"); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "中心間隙", editing.innerGap + " px"); y += rowH;
        drawLabel(g, ctrlX, y, "黑色描邊"); y += rowH;
        drawLabel(g, ctrlX, y, "動態擴散"); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "紅色 (R)", String.valueOf(r)); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "綠色 (G)", String.valueOf(gr)); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "藍色 (B)", String.valueOf(b)); y += rowH;
        drawStepperLabel(g, ctrlX, y, ctrlW, "不透明度", Math.round(a * 100f / 255f) + "%");

        // 顏色預覽方塊
        g.fill(leftX + panelW - 94, topY + 7, leftX + panelW - 12, topY + 19, BORDER);
        g.fill(leftX + panelW - 93, topY + 8, leftX + panelW - 13, topY + 18, editing.colorArgb);

        // 右側即時準心預覽框
        g.fill(prevX - 1, prevY - 1, prevX + prevW + 1, prevY + prevH + 1, BORDER);
        g.fill(prevX, prevY, prevX + prevW, prevY + prevH, brightPreviewBg ? 0xFFDCE4EE : PANEL);
        if (brightPreviewBg) {
            g.fill(prevX, prevY + prevH / 2, prevX + prevW, prevY + prevH, 0xFF8AA2B8);
        } else {
            g.fill(prevX, prevY + prevH / 2, prevX + prevW, prevY + prevH, 0xFF212B3B);
        }
        g.text(font, "即時準心預覽", prevX + 6, prevY + 6, brightPreviewBg ? 0xFF1E293B : DIM, false);

        float pulse = previewPulse && editing.dynamicSpread
            ? (float) (1.2 + 1.2 * Math.sin(System.currentTimeMillis() * 0.004))
            : 0.0f;
        CrosshairConfig.renderAt(g, prevX + prevW / 2, prevY + prevH / 2, 1.0, pulse, editing);

        if (!statusMsg.isEmpty()) {
            g.text(font, statusMsg, leftX + 94, topY + panelH - 18, statusColor, false);
        }

        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    private void drawLabel(GuiGraphicsExtractor g, int x, int y, String label) {
        g.text(font, label, x, y, TEXT, false);
    }

    private void drawStepperLabel(GuiGraphicsExtractor g, int x, int y, int w, String label, String val) {
        g.text(font, label, x, y, TEXT, false);
        int vw = font.width(val);
        g.text(font, val, x + w - 49 - vw / 2, y, TEXT, false);
    }
}
