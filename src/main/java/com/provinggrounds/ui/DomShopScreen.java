package com.provinggrounds.ui;

import com.provinggrounds.client.ClientArenaState;
import com.provinggrounds.client.ClientDomShop;
import com.provinggrounds.modes.arena.DomShop;
import com.provinggrounds.network.ArenaActionPacket;
import com.provinggrounds.network.ArenaStatePacket;
import com.provinggrounds.network.DomShopStatePacket;
import com.provinggrounds.network.MenuRequestPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: DomShopScreen.java
 * 目的: 佔點的商店畫面（M 開啟）。分頁：護甲、投擲物、電池、補品、轉帳。
 *   左鍵購買、右鍵退款；每個商品顯示「本回合買了幾個」，下方顯示持有量／攜帶上限。
 *   上方有「更改配槍」與「準備／取消準備」。只有準備階段能買；陣亡旁觀時下的單，下回合準備才發。
 */
public final class DomShopScreen extends Screen {

    private static final int BG = 0xEB0F141E, BORDER = 0xFF2A3344, ACCENT = 0xFFE8D060, TEXT = 0xFFFFFFFF,
        DIM = 0xFFA0A8B8, GOOD = 0xFF4CC864, BAD = 0xFFE04848, HOVER = 0x30FFFFFF, ROW = 0x14FFFFFF;
    private static final int ROW_H = 30;

    private static final String T_ARMOR = "護甲", T_THROW = "投擲物", T_BATTERY = "電池", T_HEAL = "補品", T_TRANSFER = "轉帳";
    private static final List<String> TABS = List.of(T_ARMOR, T_THROW, T_BATTERY, T_HEAL, T_TRANSFER);
    private static String tab = T_ARMOR;
    private static int amount = 50;
    private static final Map<String, ItemStack> ICONS = new java.util.HashMap<>();

    private int panelW, panelH, left, top, listX, listY, listW, listH, scroll, seen = -1;

    public DomShopScreen() {
        super(Component.literal("商店"));
    }

    @Override
    protected void init() {
        panelW = Math.min(440, width - 16);
        panelH = Math.min(290, height - 16);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        seen = ClientDomShop.version();
        DomShopStatePacket d = ClientDomShop.get();
        int by = top + panelH - 23;
        addRenderableWidget(new PGButton(left + 10, by, 52, 16, Component.literal("選單"), false, false, () -> {
            MainMenuScreen.openLobbyView();
            PGNetwork.sendToServer(new MenuRequestPacket());
            minecraft.setScreen(new MainMenuScreen());
        }));
        addRenderableWidget(new PGButton(left + 66, by, 62, 16, Component.literal("HUD 設定"), false, false,
            () -> minecraft.setScreen(new HudEditScreen(this))));
        addRenderableWidget(new PGButton(left + panelW - 60, by, 50, 16, Component.literal("關閉"), false, false, this::onClose));
        // 更改配槍：準備階段才會套用
        addRenderableWidget(new PGButton(left + panelW - 150, top + 5, 84, 16, Component.literal("更改配槍"), false, false,
            () -> minecraft.setScreen(new GunLoadoutScreen(GunLoadoutScreen.Mode.MATCH, this))));
        PGButton ready = new PGButton(left + panelW - 242, top + 5, 88, 16,
            Component.literal(d.ready() ? "取消準備" : "準備（" + d.readyCount() + "/" + d.readyTotal() + "）"), !d.ready(), false,
            () -> PGNetwork.sendToServer(new ArenaActionPacket(ArenaActionPacket.Action.DOM_READY, 0)));
        ready.active = d.phase() == 1 && d.readyAllowed();
        addRenderableWidget(ready);

        int ty = top + 30;
        for (String t : TABS) {
            final String name = t;
            addRenderableWidget(new PGButton(left + 10, ty, 66, 14, Component.literal(t), t.equals(tab), false, () -> {
                tab = name;
                scroll = 0;
                rebuildWidgets();
            }));
            ty += 18;
        }
        listX = left + 86;
        listY = top + 52;
        listW = panelW - 96;
        listH = top + panelH - 30 - listY;
        if (tab.equals(T_TRANSFER)) initTransfer();
    }

    private void initTransfer() {
        ArenaStatePacket s = ClientArenaState.get();
        int x = listX, y = listY;
        int[] steps = { -500, -50, -5, 5, 50, 500 };
        for (int i = 0; i < steps.length; i++) {
            final int d = steps[i];
            int bx = i < 3 ? x + i * 34 : x + 160 + (i - 3) * 34;
            addRenderableWidget(new PGButton(bx, y, 32, 16, Component.literal((d > 0 ? "+" : "") + d), false, false, () -> {
                amount = Math.max(0, amount + d);
                rebuildWidgets();
            }));
        }
        addRenderableWidget(new PGButton(x + 266, y, 44, 16, Component.literal("全部"), amount == 0, false, () -> {
            amount = 0;
            rebuildWidgets();
        }));
        y += 26;
        for (ArenaStatePacket.Mate m : s.mates()) {
            PGButton b = new PGButton(x + listW - 70, y, 64, 16, Component.literal("轉帳"), true, false,
                () -> PGNetwork.sendToServer(new ArenaActionPacket(ArenaActionPacket.Action.TRANSFER, amount, m.id())));
            b.active = s.transferCooldown() <= 0 && s.money() > 0;
            addRenderableWidget(b);
            y += 20;
        }
    }

    @Override
    public void tick() {
        if (!ClientDomShop.active()) { onClose(); return; }
        if (seen != ClientDomShop.version()) {
            int keep = scroll;
            rebuildWidgets();
            scroll = keep;
        }
    }

    // ── 資料 ────────────────────────────────────────────────────────────────

    private static List<DomShop.Product> productsOf(String t) {
        DomShop.Cat cat = switch (t) {
            case T_THROW -> DomShop.Cat.THROW;
            case T_BATTERY -> DomShop.Cat.BATTERY;
            case T_HEAL -> DomShop.Cat.HEAL;
            default -> null;
        };
        List<DomShop.Product> out = new ArrayList<>();
        if (cat != null) for (DomShop.Product p : DomShop.Product.values()) if (p.cat == cat) out.add(p);
        return out;
    }

    private static ItemStack icon(String itemId) {
        return ICONS.computeIfAbsent(itemId, k -> {
            Item it = ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(k));
            return it == null ? ItemStack.EMPTY : new ItemStack(it);
        });
    }

    /** 這個分類現在持有的單位數（含下單待發）。 */
    private static int heldUnits(DomShopStatePacket d, DomShop.Cat c) {
        int n = 0;
        for (DomShop.Product p : DomShop.Product.values()) if (p.cat == c) n += d.held()[p.ordinal()] * p.units;
        return n;
    }

    // ── 畫面 ────────────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        ArenaStatePacket s = ClientArenaState.get();
        DomShopStatePacket d = ClientDomShop.get();
        g.fill(left - 1, top - 1, left + panelW + 1, top + panelH + 1, BORDER);
        g.fill(left, top, left + panelW, top + panelH, BG);
        g.drawString(font, "商店", left + 10, top + 9, ACCENT, false);
        String money = "$" + s.money();
        g.drawString(font, money, left + 44, top + 9, GOOD, false);
        String state = d.phase() == 1 ? "準備階段：可以購買" : d.pending() ? "旁觀中：下的單下回合準備才發" : d.phase() == 2 ? "戰鬥中：不能購買" : "回合結算中：不能購買";
        g.drawString(font, state, left + 10, top + 21, d.canBuy() ? DIM : BAD, false);
        switch (tab) {
            case T_TRANSFER -> renderTransfer(g, s);
            case T_ARMOR -> renderArmor(g, d, mouseX, mouseY);
            default -> renderProducts(g, d, mouseX, mouseY);
        }
        g.drawString(font, "左鍵購買　右鍵退款（只能退本回合買、沒丟過的）", left + 136, top + panelH - 19, DIM, false);
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void renderProducts(GuiGraphics g, DomShopStatePacket d, int mx, int my) {
        List<DomShop.Product> list = productsOf(tab);
        if (list.isEmpty()) return;
        DomShop.Cat cat = list.get(0).cat;
        int cap = DomShop.cap(cat, d.armorLevel());
        String limit = switch (cat) {
            case THROW -> "投擲物 " + heldUnits(d, cat) + "／" + cap;
            case BATTERY -> cap == 0 ? "沒有護甲不能攜帶電池" : "電池 " + heldUnits(d, cat) + "／" + cap + "（大型算 2）";
            case HEAL -> "補品 " + heldUnits(d, cat) + "／" + cap + "（大型算 2）";
        };
        g.drawString(font, limit, listX, listY - 11, TEXT, false);
        int y = listY;
        for (DomShop.Product p : list) {
            rowBg(g, y, mx, my);
            ItemStack ic = icon(p.itemId);
            if (!ic.isEmpty()) g.renderItem(ic, listX + 5, y + 7);
            g.drawString(font, p.label, listX + 26, y + 5, TEXT, false);
            g.drawString(font, "$" + p.price, listX + 26, y + 17, GOOD, false);
            String r = "本回合買 " + d.bought()[p.ordinal()] + "　持有 " + d.held()[p.ordinal()];
            g.drawString(font, r, listX + listW - 8 - font.width(r), y + 11, d.refundable()[p.ordinal()] > 0 ? ACCENT : DIM, false);
            y += ROW_H;
        }
    }

    private void renderArmor(GuiGraphics g, DomShopStatePacket d, int mx, int my) {
        int lvl = d.armorLevel();
        String now = "目前護甲：" + DomShop.ARMOR_NAMES[Math.max(0, Math.min(4, lvl))];
        g.drawString(font, now, listX, listY - 11, TEXT, false);
        if (lvl > 0) {
            String loss = "耐久上限損耗 " + trim(d.capLoss()) + "／最多 " + trim(DomShop.lossLimit(lvl));
            g.drawString(font, loss, listX + listW - font.width(loss), listY - 11, d.capLoss() > 0 ? BAD : DIM, false);
        }
        int y = listY;
        for (int level = 1; level <= 4; level++) {
            rowBg(g, y, mx, my);
            g.drawString(font, DomShop.ARMOR_NAMES[level], listX + 8, y + 5, TEXT, false);
            int cost = DomShop.armorBuyCost(lvl, d.capLoss(), level);
            String price = cost >= 0 ? "$" + cost + (lvl > 0 && level > lvl ? "（補差價，含修理）" : lvl == level ? "（重買＝原價，含修理）" : "") : (lvl >= level ? "已擁有" : "—");
            g.drawString(font, price, listX + 8, y + 17, cost >= 0 ? GOOD : DIM, false);
            if (lvl == level && d.armorRefundable()) {
                String t = "本回合買過（右鍵退款）";
                g.drawString(font, t, listX + listW - 8 - font.width(t), y + 11, ACCENT, false);
            }
            y += ROW_H;
        }
        rowBg(g, y, mx, my);
        g.drawString(font, "修理護甲耐久上限", listX + 8, y + 5, TEXT, false);
        String rp = d.repairCost() > 0 ? "$" + d.repairCost() + "（每 15 點 $" + DomShop.REPAIR_PRICE + "）" : "沒有損耗";
        g.drawString(font, rp, listX + 8, y + 17, d.repairCost() > 0 ? GOOD : DIM, false);
        g.drawString(font, "護甲整場保留；陣亡後下回合換上同等級的新護甲，耐久上限每死一次 -15", listX, y + ROW_H + 6, DIM, false);
        g.drawString(font, "槍和配件免費（更改配槍），其他東西都要買", listX, y + ROW_H + 18, DIM, false);
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((int) v) : String.format("%.1f", v);
    }

    private void rowBg(GuiGraphics g, int y, int mx, int my) {
        boolean over = mx >= listX && mx < listX + listW && my >= y && my < y + ROW_H - 2;
        g.fill(listX, y, listX + listW, y + ROW_H - 2, over ? HOVER : ROW);
    }

    private void renderTransfer(GuiGraphics g, ArenaStatePacket s) {
        g.drawString(font, "轉帳金額：" + (amount == 0 ? "全部" : "$" + amount), listX, listY - 11, TEXT, false);
        int y = listY + 26;
        for (ArenaStatePacket.Mate m : s.mates()) {
            g.drawString(font, m.name() + "　$" + m.money(), listX + 4, y + 4, TEXT, false);
            y += 20;
        }
        if (s.mates().isEmpty()) g.drawString(font, "沒有隊友", listX + 4, y + 4, DIM, false);
    }

    // ── 輸入 ────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (button != 0 && button != 1) return false;
        if (tab.equals(T_TRANSFER) || mx < listX || mx >= listX + listW) return false;
        int row = (int) ((my - listY) / ROW_H);
        if (my < listY || row < 0) return false;
        boolean buy = button == 0;
        if (tab.equals(T_ARMOR)) {
            if (row >= 0 && row < 4) {
                PGNetwork.sendToServer(new ArenaActionPacket(buy ? ArenaActionPacket.Action.DOM_ARMOR_BUY : ArenaActionPacket.Action.DOM_ARMOR_REFUND, row + 1));
                PGButton.playClick(1.0f);
                return true;
            }
            if (row == 4 && buy) {
                PGNetwork.sendToServer(new ArenaActionPacket(ArenaActionPacket.Action.DOM_REPAIR, 0));
                PGButton.playClick(1.0f);
                return true;
            }
            if (row == 4) {
                PGNetwork.sendToServer(new ArenaActionPacket(ArenaActionPacket.Action.DOM_ARMOR_REFUND, 0));
                PGButton.playClick(1.0f);
                return true;
            }
            return false;
        }
        List<DomShop.Product> list = productsOf(tab);
        if (row >= list.size()) return false;
        PGNetwork.sendToServer(new ArenaActionPacket(buy ? ArenaActionPacket.Action.DOM_BUY : ArenaActionPacket.Action.DOM_REFUND, list.get(row).ordinal()));
        PGButton.playClick(1.0f);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (ClientModEvents.OPEN_MENU.matches(key, scan)) { onClose(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
