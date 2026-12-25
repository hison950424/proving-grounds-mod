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
 *       快捷欄 1～9 與背包格（鎖住的格子打叉變暗）。每 0.5 秒向伺服器要一次最新內容；只能看，不能拿或丟。
 */
public class SpectateInventoryScreen extends Screen {

    private static final int W = 176, H = 156;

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

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        int x = (width - W) / 2, y = (height - H) / 2;
        ChestSideLayout.panel(g, x, y, W, H);
        SpectateInvPacket d = data;
        if (d == null || d.items().size() < SpectateInvPacket.SIZE) {
            g.drawString(font, "讀取中…", x + 8, y + 8, 0xFF303030, false);
            return;
        }
        ItemStack hover = ItemStack.EMPTY;
        g.drawString(font, d.name() + "（唯讀）", x + 8, y + 6, 0xFF303030, false);
        g.drawString(font, "頭胸腿腳　副手　背包　特殊", x + 8, y + 18, 0xFF404040, false);
        int row = y + 28;
        ItemStack h;
        for (int i = 0; i < 4; i++) { // 36 腳、37 腿、38 胸、39 頭
            h = slot(g, d.items().get(39 - i), x + 8 + i * 18, row, false, mouseX, mouseY);
            if (!h.isEmpty()) hover = h;
        }
        h = slot(g, d.items().get(40), x + 88, row, false, mouseX, mouseY);
        if (!h.isEmpty()) hover = h;
        h = slot(g, d.backpack(), x + 116, row, false, mouseX, mouseY);
        if (!h.isEmpty()) hover = h;
        h = slot(g, d.special(), x + 144, row, false, mouseX, mouseY);
        if (!h.isEmpty()) hover = h;
        g.drawString(font, "背包", x + 8, y + 50, 0xFF404040, false);
        for (int i = 9; i <= 35; i++) {
            h = slot(g, d.items().get(i), x + 8 + ((i - 9) % 9) * 18, y + 60 + ((i - 9) / 9) * 18, (d.lockedMask() & (1L << i)) != 0, mouseX, mouseY);
            if (!h.isEmpty()) hover = h;
        }
        g.drawString(font, "快捷欄 1～9（槍、槍、近戰、補品、投擲物…）", x + 8, y + 118, 0xFF404040, false);
        for (int i = 0; i < 9; i++) {
            int sx = x + 8 + i * 18;
            h = slot(g, d.items().get(i), sx, y + 130, false, mouseX, mouseY);
            if (!h.isEmpty()) hover = h;
            g.drawCenteredString(font, String.valueOf(i + 1), sx + 8, y + 147, 0xFFFFFFFF);
        }
        if (!hover.isEmpty()) g.renderTooltip(font, hover, mouseX, mouseY);
    }

    /** 畫一格；滑鼠在上面時回傳裡面的物品。 */
    private ItemStack slot(GuiGraphics g, ItemStack s, int x, int y, boolean locked, int mx, int my) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF555555);
        g.fill(x, y, x + 16, y + 16, locked ? 0xFF505050 : 0xFF8B8B8B);
        if (!s.isEmpty()) {
            g.renderItem(s, x, y);
            g.renderItemDecorations(font, s, x, y);
        } else if (locked) {
            g.drawCenteredString(font, "×", x + 8, y + 4, 0xFF909090);
        }
        return mx >= x && mx < x + 16 && my >= y && my < y + 16 ? s : ItemStack.EMPTY;
    }
}
