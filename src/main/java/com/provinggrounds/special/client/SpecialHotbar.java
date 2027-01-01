package com.provinggrounds.special.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.provinggrounds.client.ClientLobbyData;
import com.provinggrounds.network.LobbyStatePacket;
import com.provinggrounds.special.SpecialPreviewSpec;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/**
 * 檔案: SpecialHotbar.java
 * 目的: 特殊物品快捷欄（只在客戶端）：特殊物品模式開啟時，原版快捷欄右邊（隔一小段距離）多畫一格，
 *   顯示特殊物品欄裡的物品；格子上方用小字提示要按什麼鍵：拿起、施放、收起、擊退盾「衝撞」、傳送珠飛行中「傳送」。
 *   只是顯示，物品實際放在特殊物品欄（物品欄畫面裡背包欄上方那格）。
 */
public final class SpecialHotbar {

    private static final ResourceLocation WIDGETS = new ResourceLocation("textures/gui/widgets.png");

    private SpecialHotbar() {}

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, width, height) -> render(g, width, height);

    /** 傳送珠是否還在飛（伺服器用 SpecialFxPacket 通知）。 */
    static volatile boolean pearlFlying;
    /** 自己丟出去的炸彈包還在場上。 */
    static volatile boolean bombOut;

    /** 再按特殊道具鍵會引爆。 */
    static boolean bombReady(ItemStack slot) { return bombOut && com.provinggrounds.special.SpecialItem.typeOf(slot) == SpecialType.BOMB_PACK; }

    public static boolean modeOn() {
        LobbyStatePacket lobby = ClientLobbyData.get();
        return lobby == null || lobby.special();
    }

    /** 特殊物品格裡是佔點的整場特殊物品時的剩餘冷卻回合數（0 = 可用）。 */
    static int domCooldown(ItemStack stack) {
        if (!com.provinggrounds.special.DomGear.isGearStack(stack)) return 0;
        int cd = com.provinggrounds.special.DomGear.cooldownLeft(stack);
        if (cd > 0) return cd;
        return com.provinggrounds.client.ClientDomGear.used() ? 1 : 0;
    }

    private static void render(GuiGraphics g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.options.hideGui || p.isSpectator() || !modeOn()) return;
        if (!com.provinggrounds.ui.HudLayout.push(g, com.provinggrounds.ui.HudLayout.El.SPECIAL, w, h)) return; // 自訂位置、大小（HUD 介面設定）
        try { draw(g, mc, p, w, h); } finally { com.provinggrounds.ui.HudLayout.pop(g); }
    }

    private static void draw(GuiGraphics g, Minecraft mc, LocalPlayer p, int w, int h) {
        int x = w / 2 + 91 + 8, y = h - 22; // 原版快捷欄右邊，隔 8 像素
        RenderSystem.enableBlend();
        g.blit(WIDGETS, x, y, 0, 0, 21, 22);       // 一格的左邊框與格子
        g.blit(WIDGETS, x + 21, y, 181, 0, 1, 22); // 右邊框
        RenderSystem.disableBlend();
        ItemStack stack = SpecialSlot.get(p);
        Font font = mc.font;
        int cd = domCooldown(stack);
        boolean used = cd > 0;
        if (!stack.isEmpty()) {
            g.renderItem(stack, x + 3, y + 3);
            g.renderItemDecorations(font, stack, x + 3, y + 3);
            if (used) g.fill(net.minecraft.client.renderer.RenderType.guiOverlay(), x + 3, y + 3, x + 19, y + 19, 0xA0000000); // 佔點：冷卻中
        }
        SpecialType holding = SpecialPreviewClient.localType();
        if (holding != null) { // 拿在手上：選取框移到這一格
            RenderSystem.enableBlend();
            g.blit(WIDGETS, x - 1, y - 1, 0, 22, 24, 24);
            RenderSystem.disableBlend();
        }
        String key = ClientSpecial.USE_KEY.getTranslatedKeyMessage().getString();
        String hint = null;
        Use icon = null;
        if (holding != null) {
            String use = mc.options.keyUse.getTranslatedKeyMessage().getString();
            hint = !SpecialPreviewSpec.isThrowable(holding) ? "[" + use + "] " + (SpecialPreviewSpec.isPlacement(holding) ? "放置" : "施放") + "　[" + key + "] 收起"
                : SpecialPreviewClient.pinPulled() ? "放開丟出　[" + key + "] 收起" : "按住 [" + use + "] 預備　左鍵 " + (com.provinggrounds.ui.ClientGrenadeMode.low() ? "低拋" : "高拋") + "　[" + key + "] 收起";
        }
        else if (com.provinggrounds.special.ActionLock.piloting(p)) hint = "[" + key + "] 引爆";
        else if (holdingShield(p)) hint = "[" + key + "] 衝撞";
        else if (pearlFlying) hint = "[" + key + "] 傳送";
        else if (bombReady(stack)) hint = "[" + key + "] 引爆";
        else if (cd == 1) hint = "下回合可用";
        else if (cd > 1) hint = "冷卻剩 " + cd + " 回合";
        else if (!stack.isEmpty()) {
            Use use = useOf(stack);
            noteAcquire(stack);
            boolean full = System.currentTimeMillis() - acquiredAt < FULL_HINT_MS;
            if (use == null) hint = "[" + key + "] 拿起"; // 認不得種類（整場特殊物品等）：維持舊提示
            else if (full) { hint = "[" + key + "] " + use.text; icon = use; }
            else cornerIcon(g, x, y, use);
        } else noteAcquire(stack);
        drawCharge(g, x, y);
        if (hint == null) return;
        g.pose().pushPose();
        float s = 0.75f;
        g.pose().scale(s, s, 1);
        int iw = icon == null ? 0 : 9; // 圖示寬 7 + 間隔 2
        int tw = font.width(hint) + iw;
        float cx = (x + 11) / s, ty = (y - 9) / s;
        int tx = Math.round(cx - tw / 2f);
        g.fill(tx - 2, Math.round(ty) - 1, tx + tw + 2, Math.round(ty) + 9, 0x80000000);
        if (icon != null) drawIcon(g, icon, tx, Math.round(ty) + 1, icon.color);
        g.drawString(font, hint, tx + iw, Math.round(ty), icon != null ? icon.color : 0xFFFFE070, false);
        g.pose().popPose();
    }

    // ── 使用方式提示（取得時完整顯示 3 秒，之後只留角落圖示）────────────────────────────────

    /** 三種使用方式：按下即用、拿出再投擲、拿出再瞄準施放／放置。 */
    enum Use {
        INSTANT("立即使用", 0xFFFFD84A, new String[] {
            "...##", "..##.", ".##..", "#####", "..##.", ".##..", ".#..."}),
        THROW("拿出，再投擲", 0xFF7FD8FF, new String[] {
            "..###..", ".#...#.", "#..#..#", "#.###.#", "#..#..#", ".#...#.", "..###.."}),
        PLACE("拿出，再瞄準施放", 0xFF8CFF9A, new String[] {
            "...#...", "...#...", "#..#..#", ".#####.", "..###..", "...#...", "#######"}),
        /** 放置類（地雷、假箱、掩體、空橋、鷹架）：拿出後預覽實際放下的樣子，確認才放。圖示同「施放」，文字不同。 */
        SET("拿出，預覽後放置", 0xFF8CFF9A, new String[] {
            "...#...", "...#...", "#..#..#", ".#####.", "..###..", "...#...", "#######"});

        final String text; final int color; final String[] px;
        Use(String text, int color, String[] px) { this.text = text; this.color = color; this.px = px; }
    }

    private static final long FULL_HINT_MS = 3000L;
    private static SpecialType lastType;
    private static long acquiredAt;

    /** 這個特殊道具要怎麼用：需要瞄準的分「投擲」與「瞄準施放」，其餘按下即用（炸彈包按一下就丟，也算即用）；認不得回 null。 */
    static Use useOf(ItemStack stack) {
        SpecialType t = com.provinggrounds.special.SpecialItem.typeOf(stack);
        if (t == null) return null;
        if (!SpecialPreviewSpec.needsAim(t)) return Use.INSTANT;
        return SpecialPreviewSpec.isThrowable(t) ? Use.THROW : SpecialPreviewSpec.isPlacement(t) ? Use.SET : Use.PLACE;
    }

    /** 特殊物品欄換成另一種道具（或從空變有）就重新計 3 秒。 */
    private static void noteAcquire(ItemStack stack) {
        SpecialType t = stack.isEmpty() ? null : com.provinggrounds.special.SpecialItem.typeOf(stack);
        if (t != lastType) {
            lastType = t;
            if (t != null) acquiredAt = System.currentTimeMillis();
        }
    }

    private static void drawIcon(GuiGraphics g, Use u, int x, int y, int color) {
        for (int r = 0; r < u.px.length; r++) {
            String row = u.px[r];
            for (int c = 0; c < row.length(); c++) if (row.charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, color);
        }
    }

    /** 格子右上角的小圖示（黑色描邊墊底，疊在道具圖上也看得清楚）。 */
    private static void cornerIcon(GuiGraphics g, int x, int y, Use u) {
        int ix = x + 21 - u.px[0].length() - 1, iy = y + 1;
        drawIcon(g, u, ix + 1, iy + 1, 0xC0000000);
        drawIcon(g, u, ix, iy, u.color);
    }

    // ── 團隊死鬥特殊道具充能（能量球）────────────────────────────────────────────────────────

    /** 能量球顆數（半格為單位：擊殺 +2、助攻 +1）。 */
    private static final int ORBS = 4;
    private static int charge = -1;
    private static int flashFrom = -1;
    private static long chargeAt, chargeChangedAt;

    /** 伺服器送來的充能；-1 = 不顯示。 */
    static void applyCharge(int half) {
        if (half != charge) {
            if (half > charge && charge >= 0) { flashFrom = charge; chargeChangedAt = System.currentTimeMillis(); }
            charge = half;
        }
        chargeAt = System.currentTimeMillis();
    }

    /** 特殊物品格右側一排菱形能量球：亮起＝已取得，剛亮起的閃一下。 */
    private static void drawCharge(GuiGraphics g, int x, int y) {
        if (charge < 0 || System.currentTimeMillis() - chargeAt > 3000L) return;
        long since = System.currentTimeMillis() - chargeChangedAt;
        int bx = x + 26, by = y + 7; // 格子右側，垂直置中
        for (int i = 0; i < ORBS; i++) {
            boolean lit = i < charge;
            boolean fresh = lit && flashFrom >= 0 && i >= flashFrom && since < 600L;
            drawOrb(g, bx + i * 9, by, lit, fresh, since);
        }
    }

    /** 7×7 菱形：暗（空）、亮（青色帶白芯）；剛點亮時外圈多一圈光暈。 */
    private static void drawOrb(GuiGraphics g, int x, int y, boolean lit, boolean fresh, long since) {
        int[] w = {1, 3, 5, 7, 5, 3, 1};
        int rim = lit ? 0xFF3FE0E8 : 0xFF5A5F66;
        int body = lit ? 0xFF18A8C8 : 0xFF23262B;
        if (fresh) { // 光暈：比本體大一圈，隨時間淡出
            int a = (int) (0x90 * (1f - since / 600f)) & 0xFF;
            for (int r = 0; r < 7; r++) {
                int hw = w[r] / 2 + 1;
                g.fill(x + 3 - hw, y + r, x + 4 + hw, y + r + 1, (a << 24) | 0x7FF4FF);
            }
        }
        for (int r = 0; r < 7; r++) {
            int hw = w[r] / 2;
            g.fill(x + 3 - hw, y + r, x + 4 + hw, y + r + 1, rim);
            if (hw >= 1) g.fill(x + 4 - hw, y + r, x + 3 + hw, y + r + 1, body);
        }
        if (lit) g.fill(x + 3, y + 3, x + 4, y + 4, 0xFFFFFFFF); // 亮起的白色芯
    }

    static boolean holdingShield(LocalPlayer p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(SpecialRegistry.SHIELD_HELD.get())) return true;
        return false;
    }
}
