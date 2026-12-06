package com.provinggrounds.special.client;

import com.provinggrounds.client.ClientLobbyData;
import com.provinggrounds.network.LobbyStatePacket;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.SpecialSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 檔案: SpecialHotbar.java
 * 目的: 特殊物品快捷欄（只在客戶端）：特殊物品模式開啟時，原版快捷欄右邊（隔一小段距離）多畫一格，
 *   顯示特殊物品欄裡的物品；格子上方用小字提示要按什麼鍵：使用、擊退盾「衝撞」、傳送珠飛行中「傳送」。
 *   只是顯示，物品實際放在特殊物品欄（物品欄畫面裡背包欄上方那格）。
 */
public final class SpecialHotbar {

    private static final Identifier HOTBAR_OFFHAND_RIGHT = Identifier.withDefaultNamespace("hud/hotbar_offhand_right");
    private static final Identifier HOTBAR_SELECTION = Identifier.withDefaultNamespace("hud/hotbar_selection");

    private SpecialHotbar() {}

    public static final GuiLayer OVERLAY = (g, delta) -> render(g, g.guiWidth(), g.guiHeight());

    /** 傳送珠是否還在飛（伺服器用 SpecialFxPacket 通知）。 */
    static volatile boolean pearlFlying;

    public static boolean modeOn() {
        LobbyStatePacket lobby = ClientLobbyData.get();
        return lobby == null || lobby.special();
    }

    /** 特殊物品格裡是佔點的整場特殊物品時的剩餘冷卻回合數（0 = 可用）。 */
    private static int domCooldown(ItemStack stack) {
        if (!com.provinggrounds.special.DomGear.isGearStack(stack)) return 0;
        int cd = com.provinggrounds.special.DomGear.cooldownLeft(stack);
        if (cd > 0) return cd;
        return com.provinggrounds.client.ClientDomGear.used() ? 1 : 0;
    }

    private static void render(GuiGraphicsExtractor g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gui.hud.isHidden() || p.isSpectator() || !modeOn()) return;
        if (!com.provinggrounds.ui.HudLayout.push(g, com.provinggrounds.ui.HudLayout.El.SPECIAL, w, h)) return; // 自訂位置、大小（HUD 介面設定）
        try { draw(g, mc, p, w, h); } finally { com.provinggrounds.ui.HudLayout.pop(g); }
    }

    private static void draw(GuiGraphicsExtractor g, Minecraft mc, LocalPlayer p, int w, int h) {
        int x = w / 2 + 91 + 8, y = h - 22; // 原版快捷欄右邊，隔 8 像素
        g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR_OFFHAND_RIGHT, x - 7, y - 1, 29, 24);
        ItemStack stack = SpecialSlot.get(p);
        Font font = mc.font;
        int cd = domCooldown(stack);
        boolean used = cd > 0;
        boolean previewing = SpecialPreviewClient.isLocalPreviewing();
        if (!stack.isEmpty()) {
            g.item(stack, x + 3, y + 3);
            g.itemDecorations(font, stack, x + 3, y + 3);
            if (used) g.fill(x + 3, y + 3, x + 19, y + 19, 0xA0000000); // 佔點：冷卻中
        }
        if (previewing) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR_SELECTION, x - 1, y - 1, 24, 24); // AX-03：預瞄手持時焦點選取框高亮特殊道具欄位
        }
        String key = ClientSpecial.USE_KEY.getTranslatedKeyMessage().getString();
        String hint = null;
        if (previewing) {
            int usesLeft = com.provinggrounds.special.SpecialItem.usesLeft(stack);
            boolean throwable = com.provinggrounds.special.SpecialPreviewSpec.isThrowableSpecial(
                SpecialPreviewClient.localPreviewType(), usesLeft, pearlFlying);
            if (throwable) {
                hint = SpecialPreviewClient.isPinPulled()
                    ? "鬆開右鍵丟出 (" + key + "收起/滾輪取消)"
                    : "[右鍵] 長按拔銷 (" + key + "收起)";
            } else {
                hint = "[右鍵] 施放 (" + key + "收起/滾輪切回)";
            }
        }
        else if (holdingShield(p)) hint = "[" + key + "] 衝撞";
        else if (pearlFlying) hint = "[" + key + "] 傳送";
        else if (cd == 1) hint = "下回合可用";
        else if (cd > 1) hint = "冷卻剩 " + cd + " 回合";
        else if (!stack.isEmpty()) hint = "[" + key + "] 拿取";
        if (hint == null) return;
        g.pose().pushMatrix();
        float s = 0.75f;
        g.pose().scale(s, s);
        int tw = font.width(hint);
        float cx = (x + 11) / s, ty = (y - 9) / s;
        int tx = Math.round(cx - tw / 2f);
        g.fill(tx - 2, Math.round(ty) - 1, tx + tw + 2, Math.round(ty) + 9, 0x80000000);
        g.text(font, hint, tx, Math.round(ty), 0xFFFFE070, false);
        g.pose().popMatrix();
    }

    private static boolean holdingShield(LocalPlayer p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(SpecialRegistry.SHIELD_HELD.get())) return true;
        return false;
    }
}
