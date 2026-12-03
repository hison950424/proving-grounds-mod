package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PossessClientState;
import com.provinggrounds.network.SyncPossessedTargetPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: PossessHud.java
 * 目的: 附身觀戰時的畫面（計畫書 Y-02）：用 PossessClientState 的唯讀快照畫出被附身者的 9 格快捷欄、副手、選中格、
 *       血量／護甲、槍膛／備彈與「正在觀看」提示；同時隱藏原版旁觀者的快捷欄／選單。
 *       完全唯讀：沒有任何輸入會送回伺服器。解除附身後快照清空，畫面立刻還原。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class PossessHud {

    private static final int SLOT = 20, BG = 0xB0101418, BORDER = 0xFF3A4458, SELECT = 0xFFFFD040, TEXT = 0xFFFFFFFF;

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, w, h) -> render(g, w, h);

    private PossessHud() {}

    private static SyncPossessedTargetPacket active() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !mc.player.isSpectator()) return null;
        return PossessClientState.current();
    }

    /** 附身時不畫原版（旁觀者）快捷欄。 */
    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (event.getOverlay() == VanillaGuiOverlay.HOTBAR.type() && active() != null) event.setCanceled(true);
    }

    private static void render(GuiGraphics g, int w, int h) {
        SyncPossessedTargetPacket s = active();
        if (s == null) return;
        Font font = Minecraft.getInstance().font;
        int x0 = (w - SLOT * 9) / 2, y0 = h - SLOT - 4;

        // 提示
        String hint = Tr.t("possess.hint", s.name());
        g.drawString(font, hint, (w - font.width(hint)) / 2, y0 - 44, TEXT, true);

        // 血量／護甲／彈藥
        String vitals = String.format("♥ %.0f/%.0f   ⛨ %d", s.health(), s.maxHealth(), s.armor());
        g.drawString(font, vitals, x0, y0 - 14, 0xFFFF6060, true);
        if (s.loaded() >= 0) {
            String ammo = s.loaded() + " / " + Math.max(0, s.reserve());
            g.drawString(font, ammo, x0 + SLOT * 9 - font.width(ammo), y0 - 14, 0xFFFFE070, true);
        }

        // 快捷欄
        g.fill(x0 - 1, y0 - 1, x0 + SLOT * 9 + 1, y0 + SLOT + 1, BORDER);
        for (int i = 0; i < 9; i++) {
            int x = x0 + i * SLOT;
            g.fill(x, y0, x + SLOT - 1, y0 + SLOT, BG);
            ItemStack st = i < s.hotbar().size() ? s.hotbar().get(i) : ItemStack.EMPTY;
            if (!st.isEmpty()) {
                g.renderItem(st, x + 2, y0 + 2);
                g.renderItemDecorations(font, st, x + 2, y0 + 2);
            }
            if (i == s.selected()) {
                g.fill(x - 1, y0 - 1, x + SLOT, y0, SELECT);
                g.fill(x - 1, y0 + SLOT, x + SLOT, y0 + SLOT + 1, SELECT);
                g.fill(x - 1, y0, x, y0 + SLOT, SELECT);
                g.fill(x + SLOT - 1, y0, x + SLOT, y0 + SLOT, SELECT);
            }
        }
        // 副手
        int ox = x0 - SLOT - 6;
        g.fill(ox - 1, y0 - 1, ox + SLOT, y0 + SLOT + 1, BORDER);
        g.fill(ox, y0, ox + SLOT - 1, y0 + SLOT, BG);
        if (!s.offhand().isEmpty()) {
            g.renderItem(s.offhand(), ox + 2, y0 + 2);
            g.renderItemDecorations(font, s.offhand(), ox + 2, y0 + 2);
        }
        // 手持物放大預覽（右下；第一人稱手臂本身的渲染見 HANDOFF）
        ItemStack held = s.selected() >= 0 && s.selected() < s.hotbar().size() ? s.hotbar().get(s.selected()) : ItemStack.EMPTY;
        if (!held.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(w - 70, h - 70, 0);
            g.pose().scale(3f, 3f, 1f);
            g.renderItem(held, 0, 0);
            g.pose().popPose();
        }
    }
}
