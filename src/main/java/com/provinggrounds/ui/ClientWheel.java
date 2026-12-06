package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.ItemUsageStateHelper;
import com.provinggrounds.core.PendingWheelSwitchManager;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WheelSelectPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: ClientWheel.java
 * 目的: 補品／投擲物快捷輪盤與 AU-02 ～ AU-04 延遲切換機制（只在客戶端）：
 *   1. 長按「快捷欄 4／5」開啟補品或投擲物輪盤；若正處於醫療／護甲電池單擊讀條、投擲物蓄力、槍械換彈或連射中，
 *      開啟輪盤絕不打斷當前動作，並將目標寫入 PendingWheelSwitchManager 待使用完成後同 tick 切換。
 *   2. 讀條／蓄力期間再次點擊右鍵（ArmorBatteryItem）或直接按數字鍵 1～9／滾輪切槽時，立即取消延遲切換並切槽。
 *   3. AU-04：於快捷欄上方渲染半透明「16×16 圖示 ＋ 使用後切換：[物品名稱]」角標，執行或取消當 tick 立即淡出。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientWheel {

    private static final int RADIUS = 52;
    private static final long FADE_OUT_MS = 180L;

    /** 輪盤上的一種物品：代表的那一疊在第幾格、總數。 */
    private record Entry(ItemStack stack, int slot, int total) {}

    private static final int[] holdTicks = new int[2];
    private static int openTarget = -1; // 3 或 4；-1 = 沒開
    private static List<Entry> entries = List.of();
    private static int hovered = -1;
    /** 正在使用物品時短按 4/5：暫緩切格以區分「短按切槽（取消動作）」與「長按開輪盤（不打斷）」。 */
    private static int deferredTapSlot = -1;
    private static boolean wasClientActivelyUsing;

    private ClientWheel() {}

    public static boolean isOpen() {
        return openTarget >= 0;
    }

    /** 通知客戶端與伺服器立即取消待切換佇列（手動切槽／滾輪／介面開啟）。 */
    public static void cancelPendingFromClient() {
        if (PendingWheelSwitchManager.hasClientPending()) {
            PendingWheelSwitchManager.applyClientSync(false, -1, -1, ItemStack.EMPTY);
            if (Minecraft.getInstance().getConnection() != null) {
                PGNetwork.sendToServer(WheelSelectPacket.cancelPending());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseButtonPre(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.player == null || event.getAction() != InputConstants.PRESS) return;

        // AU-01：護甲電池單擊右鍵自動讀條中，再次點擊右鍵主動取消充能
        if (PgClientCompat.matchesMouse(mc.options.keyUse, event.getButton()) && cancelBatteryBySecondPress(mc)) {
            event.setCanceled(true);
            return;
        }
        for (int i = 0; i < 9; i++) {
            if (PgClientCompat.matchesMouse(mc.options.keyHotbarSlots[i], event.getButton())) {
                handleHotbarKeyPress(mc, i);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKeyInput(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.player == null || event.getAction() != InputConstants.PRESS) return;

        if (mc.options.keyUse.matches(event.getKeyEvent()) && cancelBatteryBySecondPress(mc)) {
            mc.options.keyUse.setDown(false);
            return;
        }
        for (int i = 0; i < 9; i++) {
            if (mc.options.keyHotbarSlots[i].matches(event.getKeyEvent())) {
                handleHotbarKeyPress(mc, i);
            }
        }
    }

    private static boolean isAutoChannelItem(net.minecraft.world.item.ItemStack s) {
        return !s.isEmpty() && (s.getItem() instanceof ArmorBatteryItem || s.getItem() instanceof com.provinggrounds.item.PgMedkitItem);
    }

    private static boolean cancelBatteryBySecondPress(Minecraft mc) {
        if (!mc.player.isUsingItem() || !isAutoChannelItem(mc.player.getUseItem())) {
            return false;
        }
        ArmorBatteryItem.allowNextRelease();
        if (mc.gameMode != null) mc.gameMode.releaseUsingItem(mc.player);
        while (mc.options.keyUse.consumeClick()) { /* 避免同一下立即重開 */ }
        return true;
    }

    private static void handleHotbarKeyPress(Minecraft mc, int slot) {
        if (slot == HotbarRules.HEAL || slot == HotbarRules.THROW) {
            if (openTarget < 0 && ItemUsageStateHelper.isActivelyUsingItem(mc.player)) {
                deferredTapSlot = slot;
                while (mc.options.keyHotbarSlots[slot].consumeClick()) { /* 長按結束或達長按門檻前阻擋切槽 */ }
                return;
            }
        } else {
            deferredTapSlot = -1;
            cancelPendingFromClient();
            if (mc.player.isUsingItem() && isAutoChannelItem(mc.player.getUseItem())) {
                ArmorBatteryItem.allowNextRelease();
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (openTarget >= 0) {
            event.setCanceled(true);
            return;
        }
        if (mc.gui.screen() != null || mc.player == null) return;
        cancelPendingFromClient();
        if (mc.player.isUsingItem() && isAutoChannelItem(mc.player.getUseItem())) {
            ArmorBatteryItem.allowNextRelease();
        }
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (openTarget >= 0) close(false);
        deferredTapSlot = -1;
        cancelPendingFromClient();
    }

    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && deferredTapSlot >= 0 && ItemUsageStateHelper.isActivelyUsingItem(mc.player)) {
            while (mc.options.keyHotbarSlots[deferredTapSlot].consumeClick()) { /* 長按判定完成前阻擋切槽 */ }
        }
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            close(false);
            deferredTapSlot = -1;
            wasClientActivelyUsing = false;
            return;
        }

        // AU-02：偵測客戶端使用／射擊結束瞬間，立即通知伺服器結算待切換佇列
        boolean nowUsing = ItemUsageStateHelper.isActivelyUsingItem(mc.player);
        if (PendingWheelSwitchManager.hasClientPending() && wasClientActivelyUsing && !nowUsing) {
            PGNetwork.sendToServer(WheelSelectPacket.clientReady());
        }
        wasClientActivelyUsing = nowUsing;

        // 處理 4/5 短按釋放（取消動作並手動切格）
        if (deferredTapSlot >= 0 && (!mc.options.keyHotbarSlots[deferredTapSlot].isDown() || mc.gui.screen() != null)) {
            int tapSlot = deferredTapSlot;
            deferredTapSlot = -1;
            if (mc.gui.screen() == null && openTarget < 0) {
                cancelPendingFromClient();
                if (mc.player.isUsingItem() && isAutoChannelItem(mc.player.getUseItem())) {
                    ArmorBatteryItem.allowNextRelease();
                }
                mc.player.getInventory().setSelectedSlot(tapSlot);
            }
        }

        if (openTarget >= 0) {
            KeyMapping key = mc.options.keyHotbarSlots[openTarget];
            if (mc.gui.screen() != null || !allowed(mc) || mc.mouseHandler.isMouseGrabbed()) { close(false); return; }
            // AU-02：若非正在持續使用／蓄力中，輪盤開啟時不誤觸新使用；使用／蓄力中則保持不中斷
            if (!nowUsing) {
                while (mc.options.keyUse.consumeClick()) { /* 丟掉 */ }
                mc.options.keyUse.setDown(false);
            }
            entries = collect(mc.player.getInventory(), tagOf(openTarget), openTarget);
            if (entries.isEmpty()) { close(false); return; }
            if (!key.isDown()) close(true);
            return;
        }

        int threshold = Math.max(1, (int) Math.round(holdSeconds() * 20));
        for (int i = 0; i < 2; i++) {
            int target = HotbarRules.HEAL + i;
            if (!mc.options.keyHotbarSlots[target].isDown()) { holdTicks[i] = 0; continue; }
            holdTicks[i]++;
            if (holdTicks[i] == threshold && mc.gui.screen() == null && allowed(mc)) {
                deferredTapSlot = -1;
                List<Entry> list = collect(mc.player.getInventory(), tagOf(target), target);
                if (!list.isEmpty()) {
                    entries = list;
                    openTarget = target;
                    hovered = -1;
                    mc.mouseHandler.releaseMouse(); // 游標放開（回到畫面中央），用來指向扇形
                    // AU-02：絕不中斷當前使用／換彈／開火中的物品，等待選擇後決定即時或延遲切換
                }
            }
        }
    }

    /** BR 進行中自己在地面存活（沒倒地），或團隊模式中（計畫書 6 C2），而且不是創造／旁觀模式時能開。 */
    private static boolean allowed(Minecraft mc) {
        if (mc.player.isCreative() || mc.player.isSpectator()) return false;
        if (com.provinggrounds.special.ActionLock.brainwashed(mc.player)) return false; // 洗腦中不能切換（計畫書 6 E1）
        return ClientBRState.get().selfState() == ClientBRState.SELF_ALIVE
            || (com.provinggrounds.client.ClientArenaState.active() && mc.player.isAlive());
    }

    private static void close(boolean select) {
        if (openTarget < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (select && hovered >= 0 && hovered < entries.size() && mc.player != null) {
            Entry chosen = entries.get(hovered);
            if (ItemUsageStateHelper.isSameAsActiveItem(mc.player, openTarget, chosen.slot())) {
                cancelPendingFromClient();
            } else {
                PGNetwork.sendToServer(new WheelSelectPacket(openTarget, chosen.slot()));
                if (ItemUsageStateHelper.isActivelyUsingItem(mc.player)) {
                    PendingWheelSwitchManager.applyClientSync(true, openTarget, chosen.slot(), chosen.stack().copy());
                }
            }
        }
        openTarget = -1;
        entries = List.of();
        hovered = -1;
        holdTicks[0] = holdTicks[1] = 0;
        if (mc.gui.screen() == null && !mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.grabMouse();
    }

    private static TagKey<Item> tagOf(int target) {
        return target == HotbarRules.HEAL ? HotbarRules.HEALING : HotbarRules.THROWABLE;
    }

    /** 身上第 0～35 格裡這一類的每一種物品（同物品同 NBT 算一種）。代表格優先用專用格本身。 */
    private static List<Entry> collect(Inventory inv, TagKey<Item> tag, int target) {
        List<ItemStack> kinds = new ArrayList<>();
        List<int[]> info = new ArrayList<>(); // [代表格, 總數]
        for (int i = 0; i <= 35; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !s.is(tag)) continue;
            int k = -1;
            for (int j = 0; j < kinds.size(); j++) if (ItemStack.isSameItemSameComponents(kinds.get(j), s)) { k = j; break; }
            if (k < 0) { kinds.add(s); info.add(new int[] { i, s.getCount() }); }
            else {
                info.get(k)[1] += s.getCount();
                if (i == target) info.get(k)[0] = i;
            }
        }
        List<Entry> out = new ArrayList<>();
        for (int j = 0; j < kinds.size(); j++) out.add(new Entry(kinds.get(j), info.get(j)[0], info.get(j)[1]));
        return out;
    }

    private static double holdSeconds() {
        try {
            return PGConfig.SERVER.wheelHoldSeconds.get();
        } catch (IllegalStateException e) {
            return 0.25;
        }
    }

    // ── 畫面 ────────────────────────────────────────────────────────────────

    public static final GuiLayer OVERLAY = (g, delta) -> {
        int width = g.guiWidth(), height = g.guiHeight();
        render(g, width, height);
        renderQueuedBadge(g, width, height);
    };

    private static void render(GuiGraphicsExtractor g, int width, int height) {
        if (openTarget < 0 || entries.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        int cx = width / 2, cy = height / 2;
        double mx = mc.mouseHandler.xpos() * width / mc.getWindow().getScreenWidth();
        double my = mc.mouseHandler.ypos() * height / mc.getWindow().getScreenHeight();

        int n = entries.size();
        double step = Math.PI * 2 / n;
        double dx = mx - cx, dy = my - cy;
        if (dx * dx + dy * dy < 14 * 14) {
            hovered = -1;
        } else {
            double a = Math.atan2(dy, dx) + Math.PI / 2 + step / 2; // 第 0 個在正上方
            a = ((a % (Math.PI * 2)) + Math.PI * 2) % (Math.PI * 2);
            hovered = Math.min(n - 1, (int) (a / step));
        }

        g.fill(cx - RADIUS - 22, cy - RADIUS - 22, cx + RADIUS + 22, cy + RADIUS + 22, 0x70000000);
        for (int i = 0; i < n; i++) {
            double ang = -Math.PI / 2 + step * i;
            int x = cx + (int) Math.round(Math.cos(ang) * RADIUS) - 8;
            int y = cy + (int) Math.round(Math.sin(ang) * RADIUS) - 8;
            boolean hot = i == hovered;
            g.fill(x - 4, y - 4, x + 20, y + 20, hot ? 0xC0FFFFFF : 0x90303030);
            Entry e = entries.get(i);
            g.item(e.stack(), x, y);
            g.itemDecorations(mc.font, e.stack(), x, y, String.valueOf(e.total()));
        }
        String title = Tr.t(openTarget == HotbarRules.HEAL ? "wheel.healing" : "wheel.throwable");
        g.centeredText(mc.font, title, cx, cy - 4, 0xFFFFFF);
        if (hovered >= 0) {
            g.centeredText(mc.font, entries.get(hovered).stack().getHoverName(), cx, cy + RADIUS + 26, 0xFFFF80);
        }
    }

    /** AU-04：快捷欄上方半透明「16×16 目標物品圖示 ＋ 使用後切換：[物品名稱]」提示角標（執行或取消當 tick 立即淡出）。 */
    private static void renderQueuedBadge(GuiGraphicsExtractor g, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.hud.isHidden() || mc.player.isSpectator()) return;
        PendingWheelSwitchManager.ClientPendingView view = PendingWheelSwitchManager.clientView();
        if (view == null || view.previewStack().isEmpty()) return;

        float alpha;
        if (view.active()) {
            alpha = 1.0f;
        } else {
            long elapsed = System.currentTimeMillis() - view.changedAtMs();
            if (elapsed >= FADE_OUT_MS) {
                PendingWheelSwitchManager.clearClient();
                return;
            }
            alpha = Math.max(0.0f, 1.0f - (elapsed / (float) FADE_OUT_MS));
        }

        String label = "使用後切換：" + view.previewStack().getHoverName().getString();
        int textW = mc.font.width(label);
        int boxW = 6 + 16 + 4 + textW + 6;
        int boxH = 20;
        int x = (width - boxW) / 2;
        int y = height - 62;

        int bgAlpha = Math.round(0x88 * alpha);
        int borderAlpha = Math.round(0xB0 * alpha);
        int textAlpha = Math.round(0xFF * alpha);
        if (textAlpha <= 4) return;

        int bg = (bgAlpha << 24) | 0x101824;
        int border = (borderAlpha << 24) | 0x38D9F5;
        int textColor = (textAlpha << 24) | 0xF0F6FC;

        g.fill(x, y, x + boxW, y + boxH, bg);
        g.fill(x, y, x + boxW, y + 1, border);
        g.fill(x, y + boxH - 1, x + boxW, y + boxH, border);
        if (alpha > 0.35f) {
            g.item(view.previewStack(), x + 5, y + 2);
        }
        g.text(mc.font, label, x + 25, y + 6, textColor, true);
    }
}
