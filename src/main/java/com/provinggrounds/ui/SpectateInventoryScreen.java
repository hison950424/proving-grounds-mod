package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpectateInvPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * 檔案: SpectateInventoryScreen.java
 * 目的: 觀戰附身在某人（真人或 AI）身上時按背包鍵：改開這個唯讀畫面，顯示對方的防具、背包、特殊物品、
 *       背包清單、裝備、容量、武器與配件（版面同大逃殺背包 PackScreen）。每 0.5 秒向伺服器要一次最新內容；只能看，不能拿或丟。
 */
public class SpectateInventoryScreen extends Screen {

    @Nullable private SpectateInvPacket data;
    private int ticks;

    private SpectateInventoryScreen() {
        super(Component.literal("觀戰：查看背包"));
    }

    /** 旁觀者附身別人時，把原版的空物品欄換成這個畫面。 */
    @Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
    public static final class Opener {

        private Opener() {}

        @SubscribeEvent
        public static void onOpening(ScreenEvent.Opening event) {
            if (!(event.getNewScreen() instanceof InventoryScreen)) return;
            if (watching() != null) {
                event.setNewScreen(new SpectateInventoryScreen());
            } else {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null && mc.player.isSpectator()) { // 自由旁觀：請伺服器附身下一位，不開空的物品欄
                    PGNetwork.sendToServer(SpectateInvPacket.request());
                    event.setCanceled(true);
                }
            }
        }
    }

    @Nullable
    private static Player watching() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isSpectator()) return null;
        return mc.getCameraEntity() instanceof Player p && p != mc.player ? p : null;
    }

    public static void apply(SpectateInvPacket packet) {
        if (Minecraft.getInstance().screen instanceof SpectateInventoryScreen screen) screen.data = packet;
    }

    @Override
    protected void init() {
        PGNetwork.sendToServer(SpectateInvPacket.request());
    }

    @Override
    public void tick() {
        if (watching() == null) { // 離開附身、目標消失
            onClose();
            return;
        }
        if (++ticks % 10 == 0) PGNetwork.sendToServer(SpectateInvPacket.request());
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (minecraft != null && minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private static final int BG = 0xF00A0E16, EDGE = 0xFF2A3344, HEAD = 0xFFE8D060, DIM = 0xFFA0A8B8, ROWBG = 0x30FFFFFF;
    private static final int W = 440, H = 210, ROW = 18, TOP = 26;
    private static final int BX = 4, BW = 150, CX = 160, CW = 130, EX = 296, EW = 140;
    private static final String[] ATT_TYPES = { "SCOPE", "MUZZLE", "GRIP", "LASER", "STOCK", "EXTENDED_MAG" };
    private static final String[] ATT_NAMES = { "瞄準鏡", "槍口", "握把", "雷射", "槍托", "擴容彈匣" };
    private int scroll;

    /** 背包列：同種可堆疊物品合成一列（與 PackScreen 同規則）。 */
    private static java.util.List<java.util.List<ItemStack>> rows(SpectateInvPacket d) {
        java.util.List<java.util.List<ItemStack>> out = new java.util.ArrayList<>();
        int[] idx = new int[29];
        for (int i = 0; i < 27; i++) idx[i] = 9 + i;
        idx[27] = 3;
        idx[28] = 4;
        for (int i : idx) {
            ItemStack st = d.items().get(i);
            if (st.isEmpty()) continue;
            java.util.List<ItemStack> into = null;
            if (st.getMaxStackSize() > 1) {
                for (java.util.List<ItemStack> g : out) if (g.get(0).getMaxStackSize() > 1 && ItemStack.isSameItemSameTags(g.get(0), st)) { into = g; break; }
            }
            if (into == null) { into = new java.util.ArrayList<>(); out.add(into); }
            into.add(st);
        }
        return out;
    }

    private int visibleRows() { return (H - 8 - TOP - 4) / ROW; }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        SpectateInvPacket d = data;
        if (d != null && d.items().size() >= SpectateInvPacket.SIZE) {
            int max = Math.max(0, rows(d).size() - visibleRows());
            scroll = Math.max(0, Math.min(max, scroll + (delta > 0 ? -1 : 1)));
        }
        return true;
    }

    /** 跟大逃殺背包畫面（PackScreen）同版面：左＝背包清單，中＝裝備與快捷 6～9 與容量，右＝武器與配件。全部唯讀。 */
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        int x = (width - W) / 2, y = (height - H) / 2;
        g.fill(x - 4, y - 4, x + W + 4, y + H + 4, EDGE);
        g.fill(x - 3, y - 3, x + W + 3, y + H + 3, BG);
        SpectateInvPacket d = data;
        if (d == null || d.items().size() < SpectateInvPacket.SIZE) {
            g.drawString(font, "讀取中…", x + 8, y + 8, HEAD, false);
            return;
        }
        ItemStack hover = ItemStack.EMPTY;
        g.drawString(font, d.name() + "（唯讀）", x + 6, y + 5, HEAD, false);
        panel(g, x + BX, y, BW, "背包");
        panel(g, x + CX, y, CW, "裝備");
        panel(g, x + EX, y, EW, "武器");
        // 左：背包清單
        java.util.List<java.util.List<ItemStack>> rows = rows(d);
        scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), scroll));
        for (int i = 0; i < visibleRows() && scroll + i < rows.size(); i++) {
            java.util.List<ItemStack> grp = rows.get(scroll + i);
            ItemStack st = grp.get(0);
            int ry = y + TOP + i * ROW, rx = x + BX;
            boolean over = mouseX >= rx && mouseX < rx + BW && mouseY >= ry && mouseY < ry + ROW - 1;
            g.fill(rx, ry, rx + BW, ry + ROW - 1, over ? 0x60FFFFFF : ROWBG);
            int tot = 0;
            for (ItemStack q : grp) tot += q.getCount();
            g.renderItem(st, rx + 1, ry + 1);
            String wt = (int) Math.ceil(com.provinggrounds.modes.br.Capacity.weightOf(st) * tot) + "";
            String cnt = tot > 1 ? "×" + tot : "";
            int right = rx + BW - 3;
            g.drawString(font, wt, right - font.width(wt), ry + 5, DIM, false);
            if (!cnt.isEmpty()) g.drawString(font, cnt, right - font.width(wt) - 4 - font.width(cnt), ry + 5, 0xFFFFFFFF, false);
            int nameW = BW - 20 - font.width(wt) - font.width(cnt) - 10;
            g.drawString(font, font.plainSubstrByWidth(st.getHoverName().getString(), Math.max(10, nameW)), rx + 20, ry + 5, 0xFFFFFFFF, false);
            if (over) hover = st;
        }
        if (rows.isEmpty()) g.drawString(font, "（背包是空的）", x + BX + 4, y + TOP + 5, DIM, false);
        // 中：裝備（胸甲、背包、特殊道具、頭盔護腿靴子）
        ItemStack t;
        String[] lab = { "頭", "甲", "腿", "靴" };
        for (int i = 0; i < 4; i++) {
            t = slot(g, d.items().get(39 - i), x + CX + 6 + i * 26, y + TOP + 4, lab[i], mouseX, mouseY);
            if (!t.isEmpty()) hover = t;
        }
        t = slot(g, d.backpack(), x + CX + 6, y + TOP + 34, "包", mouseX, mouseY);
        if (!t.isEmpty()) hover = t;
        t = slot(g, d.special(), x + CX + 32, y + TOP + 34, "特", mouseX, mouseY);
        if (!t.isEmpty()) hover = t;
        t = slot(g, d.items().get(40), x + CX + 58, y + TOP + 34, "副", mouseX, mouseY);
        if (!t.isEmpty()) hover = t;
        g.drawString(font, "快捷欄 6～9", x + CX + 6, y + TOP + 64, DIM, false);
        for (int i = 5; i < 9; i++) {
            t = slot(g, d.items().get(i), x + CX + 6 + (i - 5) * 26, y + TOP + 76, String.valueOf(i + 1), mouseX, mouseY);
            if (!t.isEmpty()) hover = t;
        }
        // 容量條
        double used = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = d.items().get(i);
            if (com.provinggrounds.modes.br.Capacity.counted(i, st)) used += com.provinggrounds.modes.br.Capacity.weightOf(st) * st.getCount();
        }
        int cap = com.provinggrounds.modes.br.Capacity.capacityFor(com.provinggrounds.modes.br.Backpack.level(d.backpack()));
        int by = y + H - 16;
        g.fill(x + CX + 4, by, x + CX + CW - 4, by + 5, 0xFF303844);
        g.fill(x + CX + 4, by, x + CX + 4 + (int) ((CW - 8) * Math.min(1.0, used / cap)), by + 5, used > cap ? 0xFFE04040 : 0xFF4CC864);
        g.drawString(font, String.format("容量 %d／%d", (int) Math.ceil(used), cap), x + CX + 4, by - 10, used > cap ? 0xFFFF5555 : 0xFFFFFFFF, false);
        // 右：武器 1、2（下面一排配件）與近戰
        for (int i = 0; i < 2; i++) {
            int wy = y + TOP + i * 60;
            ItemStack gun = d.items().get(i);
            g.fill(x + EX, wy, x + EX + EW, wy + 34, ROWBG);
            g.drawString(font, (i + 1) + "  主武器", x + EX + 3, wy + 13, gun.isEmpty() ? DIM : 0xFF707888, false);
            if (!gun.isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(x + EX + EW - 40, wy + 1, 0);
                g.pose().scale(2f, 2f, 1f);
                g.renderItem(gun, 0, 0);
                g.pose().popPose();
                if (mouseX >= x + EX && mouseX < x + EX + EW && mouseY >= wy && mouseY < wy + 34) hover = gun;
                java.util.List<String> allowed = com.provinggrounds.compat.GunCompat.allowedAttachmentTypes(gun);
                for (int a = 0; a < ATT_TYPES.length; a++) {
                    int ax = x + EX + a * 23, ay = wy + 36;
                    boolean ok = allowed.contains(ATT_TYPES[a]);
                    ItemStack inst = com.provinggrounds.compat.GunCompat.installedAttachmentStack(gun, ATT_TYPES[a]);
                    g.fill(ax, ay, ax + 22, ay + 21, ok ? ROWBG : 0x10FFFFFF);
                    if (inst.isEmpty()) {
                        String nm = ATT_NAMES[a];
                        int col = ok ? DIM : 0xFF505868;
                        if (nm.length() <= 2) g.drawCenteredString(font, nm, ax + 11, ay + 7, col);
                        else {
                            int cut = nm.length() / 2;
                            g.drawCenteredString(font, nm.substring(0, cut), ax + 11, ay + 2, col);
                            g.drawCenteredString(font, nm.substring(cut), ax + 11, ay + 11, col);
                        }
                    } else {
                        g.renderItem(inst, ax + 3, ay + 3);
                        if (mouseX >= ax && mouseX < ax + 22 && mouseY >= ay && mouseY < ay + 21) hover = inst;
                    }
                }
            }
        }
        int my2 = y + TOP + 126;
        g.fill(x + EX, my2, x + EX + EW, my2 + 24, ROWBG);
        ItemStack melee = d.items().get(2);
        g.drawString(font, "3  近戰", x + EX + 3, my2 + 8, melee.isEmpty() ? DIM : 0xFF707888, false);
        if (!melee.isEmpty()) {
            g.renderItem(melee, x + EX + EW - 20, my2 + 4);
            if (mouseX >= x + EX && mouseX < x + EX + EW && mouseY >= my2 && mouseY < my2 + 24) hover = melee;
        }
        g.drawString(font, "唯讀　滾輪捲動背包清單　背包鍵關閉", x + BX, y + H + 6, DIM, false);
        if (!hover.isEmpty()) g.renderTooltip(font, hover, mouseX, mouseY);
    }

    private void panel(GuiGraphics g, int px, int y, int w, String title) {
        g.fill(px, y + 18, px + w, y + H - 4, 0x30000000);
        g.drawString(font, title, px + 3, y + 17 - 8 + 4, HEAD, false);
    }

    /** 畫一個方格（空的顯示小標籤）；滑鼠在上面時回傳裡面的物品。 */
    private ItemStack slot(GuiGraphics g, ItemStack s, int x, int y, String label, int mx, int my) {
        g.fill(x, y, x + 24, y + 24, ROWBG);
        if (s.isEmpty()) g.drawCenteredString(font, label, x + 12, y + 8, DIM);
        else {
            g.renderItem(s, x + 4, y + 4);
            g.renderItemDecorations(font, s, x + 4, y + 4);
        }
        return mx >= x && mx < x + 24 && my >= y && my < y + 24 ? s : ItemStack.EMPTY;
    }
}
