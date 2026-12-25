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

    private static final int W = 460, H = 224, ROW = 18, TOP = 26;
    private static final int AX = 0, AW = 132, BX = 136, BW = 132, CX = 272, CW = 94;
    private static final int DX = 370, DW = 90; // 第四欄：配件（0.69.0）
    private static final String[] ATT_TYPES = { "SCOPE", "MUZZLE", "GRIP", "LASER", "STOCK", "EXTENDED_MAG" };
    private static final String[] ATT_NAMES = { "瞄準鏡", "槍口", "握把", "雷射", "槍托", "擴容彈匣" };
    private static final int PANEL_NEAR = 0, PANEL_PACK = 1, PANEL_EQUIP = 2;
    private static final int BG = 0xD0101620, HEAD = 0xFFE8D060, DIM = 0xFFA0A8B8, HOVER = 0x40FFFFFF, ROWBG = 0x30FFFFFF;

    /** 一個可點的格子或群組標題（slot 為 null 就是標題）。 */
    private record Cell(@Nullable Slot slot, int x, int y, int w, int h, int panel, String label) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private int scrollA, scrollB, countA, countB;
    @Nullable private Cell dragCell;
    private double dragX, dragY;
    @Nullable private Slot attachGun; // 配件欄目前顯示哪把槍（滑過或點到槍就換）
    private long lastClickAt;
    @Nullable private Slot lastClickSlot;

    public PackScreen(PackMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = W;
        this.imageHeight = H;
    }

    // ── 排版 ────────────────────────────────────────────────────────────────

    private int visibleRows() { return (H - 8 - TOP) / ROW; }

    private List<Cell> cells() {
        List<Cell> out = new ArrayList<>();
        PackMenu m = menu;
        // 左：附近
        List<Cell> a = new ArrayList<>();
        for (int g = 0; g < m.groups.size(); g++) {
            int start = m.groupStart(g);
            boolean any = false;
            List<Cell> items = new ArrayList<>();
            for (int i = 0; i < m.groups.get(g).size(); i++) {
                Slot s = m.slots.get(start + i);
                if (s.hasItem()) items.add(new Cell(s, 0, 0, AW, ROW, PANEL_NEAR, ""));
            }
            a.add(new Cell(null, 0, 0, AW, ROW, PANEL_NEAR, m.groups.get(g).title() + (items.isEmpty() ? "（空）" : "")));
            a.addAll(items);
        }
        countA = a.size();
        place(out, a, leftPos + AX, scrollA);
        // 中：背包（主背包＋快捷欄 3～8；1、2 槍與近戰顯示在裝備欄）
        List<Cell> b = new ArrayList<>();
        for (int i = 0; i < 27; i++) if (m.slots.get(PackMenu.MAIN + i).hasItem()) b.add(new Cell(m.slots.get(PackMenu.MAIN + i), 0, 0, BW, ROW, PANEL_PACK, ""));
        for (int i = 3; i < 9; i++) if (m.slots.get(PackMenu.HOTBAR + i).hasItem()) b.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), 0, 0, BW, ROW, PANEL_PACK, ""));
        countB = b.size();
        place(out, b, leftPos + BX, scrollB);
        // 右：裝備
        int y = topPos + TOP;
        String[] armorNames = { "頭盔", "胸甲", "護腿", "靴子" };
        for (int i = 0; i < 4; i++, y += ROW) out.add(new Cell(m.slots.get(PackMenu.ARMOR + i), leftPos + CX, y, CW, ROW - 1, PANEL_EQUIP, armorNames[i]));
        y += 4;
        String[] wn = { "主武器 1", "主武器 2", "近戰" };
        for (int i = 0; i < 3; i++, y += ROW + 2) out.add(new Cell(m.slots.get(PackMenu.HOTBAR + i), leftPos + CX, y, CW, ROW + 1, PANEL_EQUIP, wn[i]));
        y += 4;
        out.add(new Cell(m.slots.get(PackMenu.BACKPACK), leftPos + CX, y, CW, ROW - 1, PANEL_EQUIP, "背包"));
        y += ROW;
        out.add(new Cell(m.slots.get(PackMenu.SPECIAL), leftPos + CX, y, CW, ROW - 1, PANEL_EQUIP, "特殊道具"));
        return out;
    }

    private void place(List<Cell> out, List<Cell> list, int x, int scroll) {
        int vis = visibleRows();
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

    // ── 配件欄 ──────────────────────────────────────────────────────────────

    private boolean isMyGun(@Nullable Slot s) {
        return s != null && s.hasItem() && s.container == minecraft.player.getInventory() && GunCompat.classify(s.getItem()) != GunClass.NONE;
    }

    /** 目前顯示配件的槍：滑過或點過的；沒有就取主武器 1、2。 */
    @Nullable
    private Slot shownGun() {
        if (isMyGun(attachGun)) return attachGun;
        for (int i = 0; i < 2; i++) {
            Slot s = menu.slots.get(PackMenu.HOTBAR + i);
            if (isMyGun(s)) return s;
        }
        for (int i = 3; i < 9; i++) {
            Slot s = menu.slots.get(PackMenu.HOTBAR + i);
            if (isMyGun(s)) return s;
        }
        return null;
    }

    /** 配件欄一列的位置；不能裝的部位不列。 */
    private int attachRowY(int index) { return topPos + TOP + 20 + index * (ROW + 3); }

    private List<Integer> attachRows(@Nullable Slot gun) {
        List<Integer> out = new ArrayList<>();
        if (gun == null) return out;
        List<String> allowed = GunCompat.allowedAttachmentTypes(gun.getItem());
        for (int i = 0; i < ATT_TYPES.length; i++) if (allowed.contains(ATT_TYPES[i])) out.add(i);
        return out;
    }

    /** 滑鼠在配件欄的第幾個部位（0～5），沒有回 -1。 */
    private int attachTypeAt(double mx, double my) {
        Slot gun = shownGun();
        if (gun == null || mx < leftPos + DX || mx >= leftPos + DX + DW) return -1;
        List<Integer> rows = attachRows(gun);
        for (int r = 0; r < rows.size(); r++) {
            int y = attachRowY(r);
            if (my >= y && my < y + ROW + 1) return rows.get(r);
        }
        return -1;
    }

    private void drawAttachPanel(GuiGraphics g, int mx, int my) {
        panel(g, DX, DW, "配件");
        Slot gun = shownGun();
        if (gun == null) {
            g.drawString(font, "沒有槍", leftPos + DX + 4, topPos + TOP + 4, DIM, false);
            return;
        }
        g.drawString(font, font.plainSubstrByWidth(gun.getItem().getHoverName().getString(), DW - 8), leftPos + DX + 4, topPos + TOP + 4, 0xFFFFFFFF, false);
        ItemStack held = menu.getCarried().isEmpty() && dragCell != null && dragCell.slot != null ? dragCell.slot.getItem() : menu.getCarried();
        boolean holdingAtt = !held.isEmpty() && GunCompat.isAttachment(held);
        String heldType = holdingAtt ? GunCompat.attachmentType(held) : null;
        boolean fits = holdingAtt && GunCompat.canAttach(gun.getItem(), held);
        List<Integer> rows = attachRows(gun);
        for (int r = 0; r < rows.size(); r++) {
            int t = rows.get(r);
            int y = attachRowY(r), x = leftPos + DX + 2;
            ItemStack inst = GunCompat.installedAttachmentStack(gun.getItem(), ATT_TYPES[t]);
            boolean hover = mx >= x && mx < x + DW - 4 && my >= y && my < y + ROW + 1;
            int bg = hover ? 0x60FFFFFF : ROWBG;
            if (holdingAtt) bg = fits && ATT_TYPES[t].equals(heldType) ? 0x8040C060 : 0x20FFFFFF; // 拖著配件：能裝的部位亮綠
            g.fill(x, y, x + DW - 4, y + ROW + 1, bg);
            g.drawString(font, ATT_NAMES[t], x + 3, y + 5, inst.isEmpty() ? DIM : 0xFF707888, false);
            if (!inst.isEmpty()) g.renderItem(inst, x + DW - 22, y + 1);
        }
        if (!holdingAtt) g.drawString(font, "點配件欄拆下", leftPos + DX + 4, topPos + H - 22, DIM, false);
        else g.drawString(font, fits ? "放開即裝上" : "這把槍不能裝", leftPos + DX + 4, topPos + H - 22, fits ? 0xFF60E080 : 0xFFFF6060, false);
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
        click(src, ClickType.PICKUP); // 游標上剩下的（多的配件或換下的舊配件）放回原格
        attachGun = gun;
    }

    // ── 繪製 ────────────────────────────────────────────────────────────────

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.fill(leftPos - 4, topPos - 4, leftPos + W + 4, topPos + H + 4, 0xFF2A3344);
        g.fill(leftPos - 3, topPos - 3, leftPos + W + 3, topPos + H + 3, 0xF00A0E16);
        panel(g, AX, AW, "附近");
        panel(g, BX, BW, "背包");
        panel(g, CX, CW, "裝備");
        drawAttachPanel(g, mx, my);
        for (Cell c : cells()) {
            boolean hover = c.has(mx, my);
            if (c.slot == null) { // 群組標題
                g.drawString(font, c.label, c.x + 3, c.y + 5, HEAD, false);
                continue;
            }
            ItemStack st = c.slot.getItem();
            g.fill(c.x, c.y, c.x + c.w, c.y + c.h, hover ? 0x60FFFFFF : ROWBG);
            if (c.panel == PANEL_EQUIP) {
                g.drawString(font, c.label, c.x + 3, c.y + (c.h - 8) / 2, st.isEmpty() ? DIM : 0xFF707888, false);
                if (!st.isEmpty()) {
                    g.renderItem(st, c.x + c.w - 17, c.y + (c.h - 16) / 2);
                    g.renderItemDecorations(font, st, c.x + c.w - 17, c.y + (c.h - 16) / 2);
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
        g.fill(leftPos + CX, by, leftPos + CX + CW, by + 5, 0xFF303844);
        g.fill(leftPos + CX, by, leftPos + CX + (int) (CW * Math.min(1.0, used / cap)), by + 5, used > cap ? 0xFFE04040 : 0xFF4CC864);
        g.drawString(font, String.format("容量 %d／%d", (int) Math.ceil(used), cap), leftPos + CX, by - 10, used > cap ? 0xFFFF5555 : 0xFFFFFFFF, false);
        if (countA > visibleRows() || countB > visibleRows()) g.drawString(font, "滾輪捲動　拖曳或雙擊移動　右鍵丟棄", leftPos + AX, topPos + H - 4 + 2, DIM, false);
    }

    private void panel(GuiGraphics g, int x, int w, String title) {
        g.fill(leftPos + x, topPos, leftPos + x + w, topPos + H - 6, BG);
        g.drawString(font, title, leftPos + x + 4, topPos + 8, HEAD, false);
        g.fill(leftPos + x + 2, topPos + 20, leftPos + x + w - 2, topPos + 21, 0xFF2A3344);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {}

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        if (dragCell != null && dragCell.slot != null && Math.hypot(mx - dragX, my - dragY) > 5) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.renderItem(dragCell.slot.getItem(), mx - 8, my - 8);
            g.pose().popPose();
        } else {
            Cell c = cellAt(mx, my);
            hoveredSlot = c == null ? null : c.slot; // 原版的 findSlot 是 private，這裡自己設定懸停格再畫提示
            if (c != null && isMyGun(c.slot)) attachGun = c.slot;
            int at = attachTypeAt(mx, my);
            ItemStack inst = at >= 0 && shownGun() != null ? GunCompat.installedAttachmentStack(shownGun().getItem(), ATT_TYPES[at]) : ItemStack.EMPTY;
            if (!inst.isEmpty()) g.renderTooltip(font, inst, mx, my);
            else renderTooltip(g, mx, my);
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
        int at = attachTypeAt(mx, my);
        if (at >= 0 && button == 0) { // 點配件欄：拆下那個部位的配件放進背包
            Slot gun = shownGun();
            if (gun != null && !GunCompat.installedAttachmentStack(gun.getItem(), ATT_TYPES[at]).isEmpty()) {
                PGNetwork.sendToServer(new DetachAttachmentPacket(menu.containerId, gun.index, ATT_TYPES[at]));
            }
            return true;
        }
        Cell c = cellAt(mx, my);
        if (c != null && isMyGun(c.slot)) attachGun = c.slot;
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
        return dragCell != null || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        Cell src = dragCell;
        dragCell = null;
        if (src == null || button != 0 || src.slot == null) return super.mouseReleased(mx, my, button);
        if (Math.hypot(mx - dragX, my - dragY) <= 5) return true; // 只是點一下（雙擊在按下時處理）
        if (!src.slot.hasItem()) return true;
        if (GunCompat.isAttachment(src.slot.getItem())) { // 配件拖到槍或配件欄：裝上去
            Slot gun = null;
            if (attachTypeAt(mx, my) >= 0 || (mx >= leftPos + DX && mx < leftPos + DX + DW)) gun = shownGun();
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
        int vis = visibleRows();
        int d = delta > 0 ? -1 : 1;
        if (panelAt(mx) == PANEL_NEAR) scrollA = Math.max(0, Math.min(Math.max(0, countA - vis), scrollA + d));
        else if (panelAt(mx) == PANEL_PACK) scrollB = Math.max(0, Math.min(Math.max(0, countB - vis), scrollB + d));
        return true;
    }
}
