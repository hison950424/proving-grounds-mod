package com.provinggrounds.ui;

import com.provinggrounds.block.PackMenu;
import com.provinggrounds.compat.GunClass;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.network.DetachAttachmentPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.modes.br.Capacity;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: PackScreen.java（只在客戶端）
 * 目的: 仿 PUBG 的背包畫面（計劃書 34，0.68.0）。三欄：左＝附近（所有物資箱與地面物品，依群組分段）、中＝自己的背包清單、
 *   右＝裝備（防具 4、主武器 2、近戰、背包欄、特殊道具欄）與容量條。
 *   操作：拖曳一列到另一欄＝移動整疊（附近↔背包自動找位置；到裝備格＝放進該格）；雙擊一列＝移到另一欄；
 *   右鍵一列（背包或裝備）＝丟到地上；拖出視窗外＝丟棄；滾輪捲動清單；滑過顯示原版物品提示；數字鍵照原版換到快捷欄。
 *   所有操作都送一般的 clicked（PICKUP／QUICK_MOVE），規則與容量由伺服器判定。格子在選單裡都放在畫面外，這裡自己排版。
 */
public class PackScreen extends AbstractContainerScreen<PackMenu> {

    private static final int W = 558, H = 224, ROW = 18, TOP = 26;
    private static final int AX = 0, AW = 118, BX = 122, BW = 118, CX = 244, CW = 156, EX = 404, EW = 150, WH = 34;
    private static final String[] ATT_TYPES = { "SCOPE", "MUZZLE", "GRIP", "LASER", "STOCK", "EXTENDED_MAG" };
    private static final String[] ATT_NAMES = { "瞄準鏡", "槍口", "握把", "雷射", "槍托", "擴容彈匣" };
    private static final int PANEL_NEAR = 0, PANEL_PACK = 1, PANEL_EQUIP = 2;
    private static final int BG = 0xC0101620, HEAD = 0xFFE8D060, DIM = 0xFFA0A8B8, HOVER = 0x40FFFFFF, ROWBG = 0x30FFFFFF;

    /** 一個可點的格子或群組標題（slot 為 null 就是標題）。 */
    private record Cell(@Nullable Slot slot, int x, int y, int w, int h, int panel, String label) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private int scrollA, scrollB, countA, countB;
    @Nullable private Cell dragCell;
    private double dragX, dragY;
    private long lastClickAt;
    @Nullable private Slot lastClickSlot;

    public PackScreen(PackMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = W;
        this.imageHeight = H;
    }

    // ── 排版 ────────────────────────────────────────────────────────────────

    private int visibleRows() { return (H - 8 - TOP - 32) / ROW; }

    /** 左側「附近」整個高度都能用。 */
    private int visibleRowsA() { return (H - 8 - TOP) / ROW; }

    private List<Cell> cells() {
        List<Cell> out = new ArrayList<>();
        PackMenu m = menu;
        // 左：附近
        List<Cell> a = new ArrayList<>();
        int crateN = 0;
        for (int g = 0; g < m.groups.size(); g++) {
            int start = m.groupStart(g);
            boolean ground = m.groups.get(g).ground();
            int kind = ground ? 3 : m.kind(g);
            if (kind == 0) continue; // 沒綁到箱子的欄位不顯示
            List<Cell> items = new ArrayList<>();
            for (int i = 0; i < m.groups.get(g).size(); i++) {
                Slot s = m.slots.get(start + i);
                if (s.hasItem()) items.add(new Cell(s, 0, 0, AW, ROW, PANEL_NEAR, ""));
            }
            String title = ground ? "地面物品" : kind == 1 ? "物資箱 " + (++crateN) : "墓碑";
            a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, title + (items.isEmpty() ? "（空）" : "")));
            a.addAll(items);
        }
        if (m.groups.isEmpty()) a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, "附近沒有東西"));
        countA = a.size();
        place(out, a, leftPos + AX, scrollA, visibleRowsA());
        // 中：背包（主背包＋快捷欄 3～8；1、2 槍與近戰顯示在裝備欄）
        List<Cell> b = new ArrayList<>();
        for (int i = 0; i < 27; i++) if (m.slots.get(PackMenu.MAIN + i).hasItem()) b.add(new Cell(m.slots.get(PackMenu.MAIN + i), 0, 0, BW, ROW, PANEL_PACK, ""));
        for (int i = 3; i < 5; i++) if (m.slots.get(PackMenu.HOTBAR + i).hasItem()) b.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), 0, 0, BW, ROW, PANEL_PACK, ""));
        countB = b.size();
        place(out, b, leftPos + BX, scrollB, visibleRows());
        // 背包欄底下：快捷欄 6～9 四格（可拖進來；停在背包物品上按 6～9 也能直接放進去）
        for (int i = 5; i < 9; i++) {
            out.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), leftPos + BX + 4 + (i - 5) * 28, topPos + H - 6 - 29, 24, 24, PANEL_EQUIP, String.valueOf(i + 1)));
        }
        // 中：角色預覽左側由上到下＝頭盔、背包、防彈背心；右側＝特殊道具在上、護腿與靴子在下（仿 PUBG 截圖）
        int cy = topPos + TOP + 4, lx = leftPos + CX + 3, rx = leftPos + CX + CW - 25;
        out.add(new Cell(m.slots.get(PackMenu.ARMOR), lx, cy, 22, 22, PANEL_EQUIP, "盔"));
        out.add(new Cell(m.slots.get(PackMenu.BACKPACK), lx, cy + 52, 22, 22, PANEL_EQUIP, "包"));
        out.add(new Cell(m.slots.get(PackMenu.ARMOR + 1), lx, cy + 78, 22, 22, PANEL_EQUIP, "甲"));
        out.add(new Cell(m.slots.get(PackMenu.ARMOR + 2), rx, cy + 96, 22, 22, PANEL_EQUIP, "腿"));
        out.add(new Cell(m.slots.get(PackMenu.ARMOR + 3), rx, cy + 128, 22, 22, PANEL_EQUIP, "靴"));
        // 右：主武器 1、2（高格，下面一排配件格）、近戰在最下
        for (int i = 0; i < 2; i++) {
            out.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), leftPos + EX, topPos + TOP + i * (WH + 26), EW, WH, PANEL_EQUIP, (i + 1) + "  主武器"));
        }
        out.add(new Cell(m.slots.get(PackMenu.HOTBAR + 2), leftPos + EX, topPos + TOP + 2 * (WH + 26) + 6, EW / 2 - 2, ROW + 6, PANEL_EQUIP, "3  近戰"));
        out.add(new Cell(m.slots.get(PackMenu.SPECIAL), leftPos + EX + EW / 2 + 2, topPos + TOP + 2 * (WH + 26) + 6, EW / 2 - 2, ROW + 6, PANEL_EQUIP, "特殊道具"));
        return out;
    }

    private void place(List<Cell> out, List<Cell> list, int x, int scroll, int vis) {
        for (int i = 0; i < vis && scroll + i < list.size(); i++) {
            Cell c = list.get(scroll + i);
            out.add(new Cell(c.slot, x, topPos + TOP + i * ROW, c.w, c.h - 1, c.panel, c.label));
        }
    }

    @Nullable
    private Cell cellAt(double mx, double my) {
        for (Cell c : cells()) if (c.has(mx, my)) return c;
        return null;
    }

    private int panelAt(double mx) {
        if (mx < leftPos + BX - 2) return PANEL_NEAR;
        if (mx < leftPos + CX - 2) return PANEL_PACK;
        return PANEL_EQUIP;
    }

    // ── 配件格（每把槍下面一排，仿 PUBG）──────────────────────────────────────

    private boolean isMyGun(@Nullable Slot s) {
        return s != null && s.hasItem() && s.container == minecraft.player.getInventory() && GunCompat.classify(s.getItem()) != GunClass.NONE;
    }

    /** 一個配件格：哪把槍、哪個部位、位置。 */
    private record Box(Slot gun, int type, int x, int y) {
        boolean has(double mx, double my) { return mx >= x && mx < x + 23 && my >= y && my < y + 22; }
    }

    private List<Box> boxes() {
        List<Box> out = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            int y = topPos + TOP + i * (WH + 26) + WH + 2;
            Slot gun = menu.slots.get(PackMenu.HOTBAR + i);
            if (!isMyGun(gun)) continue;
            for (int t = 0; t < ATT_TYPES.length; t++) out.add(new Box(gun, t, leftPos + EX + t * 24, y + 1));
        }
        return out;
    }

    @Nullable
    private Box boxAt(double mx, double my) {
        for (Box b : boxes()) if (b.has(mx, my)) return b;
        return null;
    }

    /** 拖著（或拿著）的配件；沒有回空。 */
    private ItemStack heldAttachment() {
        ItemStack held = menu.getCarried().isEmpty() && dragCell != null && dragCell.slot != null ? dragCell.slot.getItem() : menu.getCarried();
        return !held.isEmpty() && GunCompat.isAttachment(held) ? held : ItemStack.EMPTY;
    }

    private void drawBoxes(GuiGraphics g, int mx, int my) {
        ItemStack held = heldAttachment();
        String heldType = held.isEmpty() ? null : GunCompat.attachmentType(held);
        for (Box b : boxes()) {
            ItemStack gun = b.gun.getItem();
            boolean allowed = GunCompat.allowedAttachmentTypes(gun).contains(ATT_TYPES[b.type]);
            ItemStack inst = GunCompat.installedAttachmentStack(gun, ATT_TYPES[b.type]);
            int bg = allowed ? (b.has(mx, my) ? 0x60FFFFFF : ROWBG) : 0x10FFFFFF;
            if (!held.isEmpty() && allowed && ATT_TYPES[b.type].equals(heldType)) bg = GunCompat.canAttach(gun, held) ? 0x9040C060 : 0x60C04040;
            g.fill(b.x, b.y, b.x + 22, b.y + 21, bg);
            if (b.has(mx, my) && allowed) glow(g, b.x, b.y, 22, 21, true);
            if (inst.isEmpty()) g.drawCenteredString(font, ATT_NAMES[b.type].substring(0, 1), b.x + 11, b.y + 7, allowed ? DIM : 0xFF505868);
            else g.renderItem(inst, b.x + 3, b.y + 3);
        }
    }

    /** 把背包或附近的配件裝到槍上：拿起 → 右鍵點槍（伺服器處理，換下的舊配件在游標上）→ 剩下的放回原格。 */
    private void installTo(Slot src, Slot gun) {
        ItemStack att = src.getItem();
        if (!isMyGun(gun)) return;
        if (!GunCompat.canAttach(gun.getItem(), att)) {
            if (minecraft.player != null) minecraft.player.displayClientMessage(Component.literal("這把槍不能裝這個配件").withStyle(net.minecraft.ChatFormatting.RED), true);
            return;
        }
        click(src, ClickType.PICKUP);
        slotClicked(gun, gun.index, 1, ClickType.PICKUP);
        click(src, ClickType.PICKUP);
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.fill(leftPos - 4, topPos - 4, leftPos + W + 4, topPos + H + 4, 0xFF2A3344);
        g.fill(leftPos - 3, topPos - 3, leftPos + W + 3, topPos + H + 3, 0xF00A0E16);
        panel(g, AX, AW, "附近");
        panel(g, BX, BW, "背包");
        panel(g, CX, CW, "裝備");
        panel(g, EX, EW, "武器");
        drawPreview(g, mx, my);
        drawBoxes(g, mx, my);
        for (Cell c : cells()) {
            boolean hover = c.has(mx, my);
            if (c.slot == null) { // 群組標題
                g.drawString(font, c.label, c.x + 3, c.y + 5, HEAD, false);
                continue;
            }
            ItemStack st = c.slot.getItem();
            g.fill(c.x, c.y, c.x + c.w, c.y + c.h, hover ? 0x60FFFFFF : ROWBG);
            if (hover && !st.isEmpty()) glow(g, c.x, c.y, c.w, c.h, isGunOrAtt(st));
            if (c.panel == PANEL_EQUIP && c.w < 30) { // 只有圖示的方格
                if (st.isEmpty()) g.drawCenteredString(font, c.label, c.x + c.w / 2, c.y + 7, DIM);
                else g.renderItem(st, c.x + 3, c.y + 3);
            } else if (c.panel == PANEL_EQUIP) {
                g.drawString(font, c.label, c.x + 3, c.y + (c.h - 8) / 2, st.isEmpty() ? DIM : 0xFF707888, false);
                if (!st.isEmpty()) {
                    if (c.h >= 30) { // 主武器大格：圖示放大
                        g.pose().pushPose();
                        g.pose().translate(c.x + c.w - 40, c.y + 1, 0);
                        g.pose().scale(2f, 2f, 1f);
                        g.renderItem(st, 0, 0);
                        g.pose().popPose();
                    } else {
                        g.renderItem(st, c.x + c.w - 18, c.y + (c.h - 16) / 2);
                        g.renderItemDecorations(font, st, c.x + c.w - 18, c.y + (c.h - 16) / 2);
                    }
                }
            } else {
                g.renderItem(st, c.x + 1, c.y + 1);
                String cnt = st.getCount() > 1 ? "×" + st.getCount() : "";
                double w = Capacity.weightOf(st) * st.getCount();
                String wt = (int) Math.ceil(w) + "";
                int right = c.x + c.w - 3;
                g.drawString(font, wt, right - font.width(wt), c.y + 5, DIM, false);
                if (!cnt.isEmpty()) g.drawString(font, cnt, right - font.width(wt) - 4 - font.width(cnt), c.y + 5, 0xFFFFFFFF, false);
                int nameW = c.w - 20 - font.width(wt) - font.width(cnt) - 10;
                g.drawString(font, font.plainSubstrByWidth(st.getHoverName().getString(), Math.max(10, nameW)), c.x + 20, c.y + 5, 0xFFFFFFFF, false);
            }
        }
        // 容量條
        double used = Capacity.used(minecraft.player);
        int cap = Capacity.capacity(minecraft.player);
        int by = topPos + H - 14;
        g.fill(leftPos + CX + 4, by, leftPos + CX + CW - 4, by + 5, 0xFF303844);
        g.fill(leftPos + CX + 4, by, leftPos + CX + 4 + (int) ((CW - 8) * Math.min(1.0, used / cap)), by + 5, used > cap ? 0xFFE04040 : 0xFF4CC864);
        g.drawString(font, String.format("容量 %d／%d", (int) Math.ceil(used), cap), leftPos + CX + 4, by - 10, used > cap ? 0xFFFF5555 : 0xFFFFFFFF, false);
        g.drawString(font, "拖曳或雙擊移動　右鍵丟棄　滾輪捲動清單　停在物品上按 6～9 放入快捷欄　背包鍵關閉", leftPos + AX, topPos + H, DIM, false);
    }

    private boolean isGunOrAtt(ItemStack st) {
        return GunCompat.classify(st) != GunClass.NONE || GunCompat.isAttachment(st);
    }

    /** 滑鼠停在上面時發光：外圈金色邊框＋內側亮光；槍與配件更亮。 */
    private void glow(GuiGraphics g, int x, int y, int w, int h, boolean strong) {
        int edge = strong ? 0xFFFFE070 : 0xB0FFFFFF;
        g.fill(x, y, x + w, y + h, strong ? 0x40FFE070 : 0x20FFFFFF);
        g.fill(x - 1, y - 1, x + w + 1, y, edge);
        g.fill(x - 1, y + h, x + w + 1, y + h + 1, edge);
        g.fill(x - 1, y, x, y + h, edge);
        g.fill(x + w, y, x + w + 1, y + h, edge);
    }

    private void drawPreview(GuiGraphics g, int mx, int my) {
        int cx = leftPos + CX + CW / 2, base = topPos + TOP + 140;
        g.fill(leftPos + CX + 28, topPos + TOP + 2, leftPos + CX + CW - 28, topPos + TOP + 150, 0x30000000);
        net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(g, cx, base, 58, cx - mx, base - 52 - my, minecraft.player);
    }

    /** 不要原版的變暗背景：半透明面板直接蓋在遊戲畫面上（遊戲不暫停）。 */
    @Override
    public void renderBackground(GuiGraphics g) {}

    private void panel(GuiGraphics g, int x, int w, String title) {
        g.fill(leftPos + x, topPos, leftPos + x + w, topPos + H - 6, BG);
        g.drawString(font, title, leftPos + x + 4, topPos + 8, HEAD, false);
        g.fill(leftPos + x + 2, topPos + 20, leftPos + x + w - 2, topPos + 21, 0xFF2A3344);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {}

    // ── 全螢幕縮放：版面用固定的設計座標（W×H），畫面依視窗大小整體放大或縮小並置中 ──
    private float sc = 1f, ox, oy;

    private void fitScale() {
        sc = Math.max(0.5f, Math.min(2.6f, Math.min(width / (float) (W + 16), height / (float) (H + 24))));
        ox = (width - W * sc) / 2f;
        oy = (height - H * sc) / 2f;
    }

    @Override
    protected void init() {
        super.init();
        leftPos = 0;
        topPos = 0;
        fitScale();
    }

    @Override
    public void render(GuiGraphics g, int rmx, int rmy, float partial) {
        fitScale();
        g.fill(0, 0, width, height, 0x99060A12); // 全螢幕半透明深色底（仍看得到外面）
        int mx = (int) ((rmx - ox) / sc), my = (int) ((rmy - oy) / sc);
        hoveredSlot = null;
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(sc, sc, 1f);
        super.render(g, mx, my, partial);
        boolean dragging = dragCell != null && dragCell.slot != null && Math.hypot(mx - dragX, my - dragY) > 5;
        if (dragging) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.renderItem(dragCell.slot.getItem(), mx - 8, my - 8);
            g.pose().popPose();
        }
        g.pose().popPose();
        if (!dragging) {
            Cell c = cellAt(mx, my);
            hoveredSlot = c == null ? null : c.slot; // 原版的 findSlot 是 private，這裡自己設定懸停格再畫提示（提示用真實座標，才不會超出畫面）
            Box bx = boxAt(mx, my);
            ItemStack inst = bx != null ? GunCompat.installedAttachmentStack(bx.gun.getItem(), ATT_TYPES[bx.type]) : ItemStack.EMPTY;
            if (!inst.isEmpty()) g.renderTooltip(font, inst, rmx, rmy);
            else renderTooltip(g, rmx, rmy);
        }
    }

    // ── 操作 ────────────────────────────────────────────────────────────────

    private void click(Slot s, ClickType t) {
        slotClicked(s, s.index, 0, t);
    }

    private void moveBetween(Slot from, Slot to) {
        click(from, ClickType.PICKUP);
        click(to, ClickType.PICKUP);
        if (!menu.getCarried().isEmpty()) click(from, ClickType.PICKUP); // 放不進去：放回原格
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        Box bx = boxAt(mx, my);
        if (bx != null && button == 0) { // 點配件格：拆下那個部位的配件放進背包
            if (!GunCompat.installedAttachmentStack(bx.gun.getItem(), ATT_TYPES[bx.type]).isEmpty()) {
                PGNetwork.sendToServer(new DetachAttachmentPacket(menu.containerId, bx.gun.index, ATT_TYPES[bx.type]));
            }
            return true;
        }
        Cell c = cellAt(mx, my);
        if (c == null || c.slot == null || !c.slot.hasItem()) return false;
        if (button == 1) { // 右鍵丟棄（附近清單的不丟）
            if (c.panel == PANEL_NEAR) return true;
            click(c.slot, ClickType.PICKUP);
            slotClicked(null, -999, 0, ClickType.PICKUP);
            return true;
        }
        if (button != 0) return false;
        long now = Util.getMillis();
        if (lastClickSlot == c.slot && now - lastClickAt < 300) { // 雙擊：移到另一欄
            lastClickSlot = null;
            dragCell = null;
            quickMove(c);
            return true;
        }
        lastClickSlot = c.slot;
        lastClickAt = now;
        dragCell = c;
        dragX = mx;
        dragY = my;
        return true;
    }

    private void quickMove(Cell c) {
        if (c.panel == PANEL_EQUIP) { // 脫下：放到背包空格
            Slot e = firstEmpty(PackMenu.MAIN, PackMenu.MAIN + 27, c.slot.getItem());
            if (e != null) moveBetween(c.slot, e);
        } else {
            click(c.slot, ClickType.QUICK_MOVE);
        }
    }

    @Nullable
    private Slot firstEmpty(int from, int to, ItemStack stack) {
        for (int i = from; i < to; i++) {
            Slot s = menu.slots.get(i);
            if (!s.hasItem() && s.mayPlace(stack)) return s;
        }
        return null;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        dx /= sc;
        dy /= sc;
        return dragCell != null || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        Cell src = dragCell;
        dragCell = null;
        if (src == null || button != 0 || src.slot == null) return super.mouseReleased(mx, my, button);
        if (Math.hypot(mx - dragX, my - dragY) <= 5) return true; // 只是點一下（雙擊在按下時處理）
        if (!src.slot.hasItem()) return true;
        if (GunCompat.isAttachment(src.slot.getItem())) { // 配件拖到槍或配件欄：裝上去
            Slot gun = null;
            Box bx = boxAt(mx, my);
            if (bx != null) gun = bx.gun;
            else { Cell tc = cellAt(mx, my); if (tc != null && isMyGun(tc.slot)) gun = tc.slot; }
            if (gun != null) { installTo(src.slot, gun); return true; }
        }
        boolean outside = mx < leftPos - 4 || mx > leftPos + W + 4 || my < topPos - 4 || my > topPos + H + 4;
        if (outside) {
            if (src.panel != PANEL_NEAR) {
                click(src.slot, ClickType.PICKUP);
                slotClicked(null, -999, 0, ClickType.PICKUP);
            }
            return true;
        }
        Cell t = cellAt(mx, my);
        if (t != null && t.slot != null && t.slot.index >= PackMenu.HOTBAR + 5 && t.slot.index <= PackMenu.HOTBAR + 8
            && !com.provinggrounds.modes.br.HotbarRules.wheelOther(src.slot.getItem())) {
            if (minecraft.player != null) minecraft.player.displayClientMessage(Component.literal("快捷欄 6～9 只能放雜項（不含槍、補品、投擲物、配件、彈藥、防具）").withStyle(net.minecraft.ChatFormatting.RED), true);
            return true;
        }
        if (t != null && t.panel == PANEL_EQUIP && t.slot != null) {
            if (t.slot != src.slot) moveBetween(src.slot, t.slot);
            return true;
        }
        int panel = t != null ? t.panel : panelAt(mx);
        if (panel == src.panel || panel == PANEL_EQUIP) return true;
        if (panel == PANEL_NEAR) {
            if (src.panel == PANEL_PACK) click(src.slot, ClickType.QUICK_MOVE); // 背包 → 附近的箱子
            else {
                Slot e = firstEmpty(PackMenu.NEARBY, menu.slots.size(), src.slot.getItem());
                if (e != null) moveBetween(src.slot, e);
            }
        } else { // 到背包欄
            if (src.panel == PANEL_NEAR) click(src.slot, ClickType.QUICK_MOVE);
            else {
                Slot e = firstEmpty(PackMenu.MAIN, PackMenu.MAIN + 27, src.slot.getItem());
                if (e != null) moveBetween(src.slot, e);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        mx = (mx - ox) / sc;
        my = (my - oy) / sc;
        int vis = visibleRows();
        int d = delta > 0 ? -1 : 1;
        if (panelAt(mx) == PANEL_NEAR) scrollA = Math.max(0, Math.min(Math.max(0, countA - visibleRowsA()), scrollA + d));
        else if (panelAt(mx) == PANEL_PACK) scrollB = Math.max(0, Math.min(Math.max(0, countB - vis), scrollB + d));
        return true;
    }
}
