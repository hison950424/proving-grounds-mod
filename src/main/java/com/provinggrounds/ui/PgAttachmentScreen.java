package com.provinggrounds.ui;

import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.AttachmentSlot;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.PgAttachmentItem;
import com.provinggrounds.gun.PgAttachmentService;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.network.C2SAttachActionPacket;
import com.provinggrounds.network.C2SToggleLaserPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: PgAttachmentScreen.java
 * 目的: 計畫書 47-06 原生 Z 鍵五大配件槽位快速改裝選單：
 *   顯示手持槍械 SCOPE / MUZZLE / GRIP / MAGAZINE / STOCK 五個槽位與背包相容配件，點擊一鍵裝卸。
 */
public class PgAttachmentScreen extends Screen {

    private record InvCandidate(int invIndex, AttachmentSlot slot, String attachId, String label) {}

    private int left, top, guiW, guiH;

    public PgAttachmentScreen() {
        super(Component.literal("槍械配件改裝"));
    }

    @Override
    protected void init() {
        super.init();
        this.guiW = 360;
        this.guiH = 228;
        this.left = (this.width - this.guiW) / 2;
        this.top = (this.height - this.guiH) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (ClientGunHudAndAds.ATTACH_MENU_KEY.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gfx, int mouseX, int mouseY, float partialTick) {
        if (minecraft == null || minecraft.player == null) return;
        ItemStack gun = minecraft.player.getMainHandItem();
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null) {
            onClose();
            return;
        }
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(gun);
        if (stats == null) return;

        // 主框
        gfx.fill(left, top, left + guiW, top + guiH, 0xEE0F141E);
        gfx.fill(left, top, left + guiW, top + 2, 0xFF38BDF8);

        // 標題與即時數值預覽
        String title = gun.getHoverName().getString() + "｜配件改裝 [Z 關閉]";
        gfx.text(font, title, left + 10, top + 8, 0xFFFFFFFF, false);
        String statLine = String.format("彈匣 %d｜開鏡 %dt｜腰射 %.2f｜開鏡 %.2f｜後座 %.2f/%.2f",
            stats.magazineSize(), stats.adsTicks(), stats.hipSpread(), stats.adsSpread(),
            stats.recoilPitch(), stats.recoilYaw());
        gfx.text(font, statLine, left + 10, top + 20, 0xFF94A3B8, false);

        // 左側五大槽位卡片
        gfx.text(font, "已裝配槽位（點擊卸除）", left + 10, top + 36, 0xFF38BDF8, false);
        AttachmentSlot[] slots = AttachmentSlot.values();
        for (int i = 0; i < slots.length; i++) {
            AttachmentSlot slot = slots[i];
            int bx = left + 10;
            int by = top + 48 + i * 33;
            int bw = 160;
            int bh = 28;
            String installedId = GunDataHelper.getAttachment(gun, slot);
            boolean hover = inside(mouseX, mouseY, bx, by, bw, bh);
            int bg = installedId != null ? (hover ? 0xFF1E3A5F : 0xFF162538) : 0xFF121822;
            gfx.fill(bx, by, bx + bw, by + bh, bg);
            gfx.fill(bx, by, bx + 2, by + bh, installedId != null ? 0xFF22C55E : 0xFF475569);
            gfx.text(font, slot.zhLabel, bx + 6, by + 4, 0xFFCBD5E1, false);
            String valName = installedId != null
                ? Component.translatable("item.provinggrounds.attachment." + installedId).getString()
                : "空槽位";
            gfx.text(font, valName, bx + 6, by + 15, installedId != null ? 0xFF4ADE80 : 0xFF64748B, false);
            if (slot == AttachmentSlot.GRIP && "laser_sight".equals(installedId)) {
                boolean on = GunDataHelper.isLaserEnabled(gun);
                int tx = bx + bw - 54, ty = by + 4, tw = 50, th = 20;
                boolean tHover = inside(mouseX, mouseY, tx, ty, tw, th);
                gfx.fill(tx, ty, tx + tw, ty + th, on ? (tHover ? 0xFF7F1D1D : 0xFF991B1B) : (tHover ? 0xFF334155 : 0xFF1E293B));
                gfx.text(font, on ? "雷射 開" : "雷射 關", tx + 6, ty + 6, on ? 0xFFFCA5A5 : 0xFF94A3B8, false);
            }
        }

        // 右側背包相容配件清單
        gfx.text(font, "背包相容配件（點擊裝上）", left + 182, top + 36, 0xFFE8D060, false);
        List<InvCandidate> candidates = findCompatible(minecraft.player.getInventory(), def);
        if (candidates.isEmpty()) {
            gfx.text(font, "（背包內無相容可用配件）", left + 182, top + 52, 0xFF64748B, false);
        } else {
            int maxShow = Math.min(12, candidates.size());
            boolean twoCols = maxShow > 6;
            for (int i = 0; i < maxShow; i++) {
                InvCandidate c = candidates.get(i);
                int col = twoCols ? (i / 6) : 0;
                int row = i % 6;
                int bx = left + 182 + col * 86;
                int by = top + 48 + row * 28;
                int bw = twoCols ? 82 : 168;
                int bh = 24;
                boolean hover = inside(mouseX, mouseY, bx, by, bw, bh);
                gfx.fill(bx, by, bx + bw, by + bh, hover ? 0xFF283548 : 0xFF192230);
                gfx.fill(bx, by, bx + 2, by + bh, 0xFFE8D060);
                String text = twoCols ? c.label() : ("[" + c.slot().zhLabel + "] " + c.label());
                gfx.text(font, font.plainSubstrByWidth(text, bw - 10), bx + 6, by + 8, 0xFFF8FAFC, false);
            }
        }
        super.extractRenderState(gfx, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
                || minecraft == null || minecraft.player == null) {
            return super.mouseClicked(event, doubleClick);
        }
        double mouseX = event.x(), mouseY = event.y();
        ItemStack gun = minecraft.player.getMainHandItem();
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null) return false;

        AttachmentSlot[] slots = AttachmentSlot.values();
        for (int i = 0; i < slots.length; i++) {
            int bx = left + 10;
            int by = top + 48 + i * 33;
            String installed = GunDataHelper.getAttachment(gun, slots[i]);
            if (slots[i] == AttachmentSlot.GRIP && "laser_sight".equals(installed)
                    && inside(mouseX, mouseY, bx + 160 - 54, by + 4, 50, 20)) {
                PGNetwork.sendToServer(new C2SToggleLaserPacket());
                return true;
            }
            if (inside(mouseX, mouseY, bx, by, 160, 28)) {
                if (installed != null) {
                    PGNetwork.sendToServer(new C2SAttachActionPacket(PgAttachmentService.ACTION_DETACH, slots[i].ordinal(), -1));
                    return true;
                }
            }
        }

        List<InvCandidate> candidates = findCompatible(minecraft.player.getInventory(), def);
        int maxShow = Math.min(12, candidates.size());
        boolean twoCols = maxShow > 6;
        for (int i = 0; i < maxShow; i++) {
            int col = twoCols ? (i / 6) : 0;
            int row = i % 6;
            int bx = left + 182 + col * 86;
            int by = top + 48 + row * 28;
            int bw = twoCols ? 82 : 168;
            if (inside(mouseX, mouseY, bx, by, bw, 24)) {
                InvCandidate c = candidates.get(i);
                PGNetwork.sendToServer(new C2SAttachActionPacket(
                    PgAttachmentService.ACTION_INSTALL, c.slot().ordinal(), c.invIndex()));
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private static List<InvCandidate> findCompatible(Inventory inv, WeaponDefinition def) {
        List<InvCandidate> out = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            if (!(st.getItem() instanceof PgAttachmentItem pgAtt)) continue;
            String id = GunDataHelper.getAttachmentItemId(st);
            if (id == null) continue;
            AttachmentDefinition ad = GunDefinitionRegistry.getAttachment(id);
            if (ad == null || ad.slot() != pgAtt.slot()) continue;
            if (!def.isAttachmentAllowed(pgAtt.slot(), id)) continue;
            String name = Component.translatable("item.provinggrounds.attachment." + id).getString();
            out.add(new InvCandidate(i, pgAtt.slot(), id, name));
        }
        return out;
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
