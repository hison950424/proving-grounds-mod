package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientBRState;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.WheelSelectPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: ClientWheel.java
 * 目的: 補品／投擲物快捷輪盤（計畫書 B2，只在客戶端）。
 *   長按「快捷欄 4」開補品輪盤、長按「快捷欄 5」或 G 鍵開投擲物輪盤（跟著玩家的按鍵設定，不寫死數字鍵）；
 *   G 鍵短按＝切到第 5 格（與數字鍵 5 同效）；
 *   長按門檻 wheel_hold_seconds（預設 0.25 秒），短按維持原版選格。
 *   輪盤列出身上（快捷欄與背包）該類別的每一種物品與總數。按住時用滑鼠指向，放開按鍵就選取，
 *   送 WheelSelectPacket 給伺服器，由伺服器驗證並搬到第 4／5 格。
 *   輪盤是疊在遊戲畫面上的 HUD，不是畫面（Screen），所以按住時仍可用 WASD 移動；
 *   開啟時放開滑鼠游標（視角不會轉），關閉時再鎖回去。倒地、沒有該類物品、開著其他畫面時不開。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientWheel {

    private static final int RADIUS = 52;

    /** 輪盤上的一種物品：代表的那一疊在第幾格、總數。 */
    private record Entry(ItemStack stack, int slot, int total) {}

    /** G 鍵（使用者指定）：短按＝切到第 5 格（投擲物），長按＝開投擲物輪盤，與數字鍵 5 完全同效。 */
    public static final KeyMapping THROW_KEY = new KeyMapping("key.provinggrounds.throw_slot", KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.provinggrounds");

    private static final int[] holdTicks = new int[6];
    private static int holdThrowKey;
    private static boolean openedByThrowKey; // 這次輪盤是 G 開的（放開 G 才關）
    private static int openTarget = -1; // 3～8（第 4～9 格）；-1 = 沒開
    private static List<Entry> entries = List.of();
    private static int hovered = -1;

    private ClientWheel() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) { close(false); return; }

        tickPending(mc);
        // G 短按：同數字鍵 5 切到第 5 格（開畫面、旁觀時不動；洗腦與跳傘鎖由各自的 START 事件先吃掉按鍵）
        while (THROW_KEY.consumeClick()) {
            if (mc.screen == null && !mc.player.isSpectator()) mc.player.getInventory().selected = HotbarRules.THROW;
        }
        if (openTarget >= 0) {
            KeyMapping key = openedByThrowKey ? THROW_KEY : mc.options.keyHotbarSlots[openTarget];
            if (mc.screen != null || !allowed(mc, openTarget) || mc.mouseHandler.isMouseGrabbed()) { close(false); return; }
            // 輪盤開著時不能使用物品（不能邊選邊吃補品、邊丟投擲物）
            while (mc.options.keyUse.consumeClick()) { /* 丟掉 */ }
            mc.options.keyUse.setDown(false);
            if (mc.player.isUsingItem() && !usingHealing(mc)) mc.player.stopUsingItem();
            entries = collect(mc.player.getInventory(), predOf(openTarget), openTarget);
            if (entries.isEmpty()) { close(false); return; }
            if (!key.isDown()) close(true);
            return;
        }

        int threshold = Math.max(1, (int) Math.round(holdSeconds() * 20));
        for (int i = 0; i < 6; i++) {
            int target = HotbarRules.HEAL + i;
            if (!mc.options.keyHotbarSlots[target].isDown()) { holdTicks[i] = 0; continue; }
            holdTicks[i]++;
            if (holdTicks[i] == threshold) tryOpen(mc, target, false);
        }
        // G 長按：開投擲物輪盤（按著 G 時數字鍵 5 的輪盤已經開了就不重複）
        if (!THROW_KEY.isDown()) holdThrowKey = 0;
        else if (++holdThrowKey == threshold) tryOpen(mc, HotbarRules.THROW, true);
    }

    private static void tryOpen(Minecraft mc, int target, boolean byThrowKey) {
        if (openTarget >= 0 || mc.screen != null || !allowed(mc, target)) return;
        List<Entry> list = collect(mc.player.getInventory(), predOf(target), target);
        if (list.isEmpty()) return;
        entries = list;
        openTarget = target;
        openedByThrowKey = byThrowKey;
        hovered = -1;
        mc.mouseHandler.releaseMouse(); // 游標放開（回到畫面中央），用來指向扇形
        // 長按開輪盤時，取消手上正在使用的補品／投擲物（客戶端停止動作，伺服器也中斷，不會觸發丟出）
        // 正在使用醫療品／電池時不中斷：選好的物品等用完或取消才換（pending）
        if (!usingHealing(mc)) {
            mc.player.stopUsingItem();
            PGNetwork.sendToServer(new WheelSelectPacket(target, WheelSelectPacket.OPENED));
        }
    }

    /** 同 {@link #allowed(Minecraft)}；另外在迷你死鬥與訓練場（沒有大逃殺／團隊規則）只開投擲物輪盤，其餘輪盤不開。 */
    private static boolean allowed(Minecraft mc, int target) {
        if (allowed(mc)) return true;
        if (target != HotbarRules.THROW || mc.player.isCreative() || mc.player.isSpectator() || !mc.player.isAlive()) return false;
        if (com.provinggrounds.special.ActionLock.brainwashed(mc.player)) return false;
        return com.provinggrounds.client.ClientTrainingState.deathmatch() || com.provinggrounds.client.ClientTrainingState.in();
    }

    /** BR 進行中自己存活（含倒地），或團隊模式中（計畫書 6 C2），而且不是創造／旁觀模式時能開。 */
    private static boolean allowed(Minecraft mc) {
        if (mc.player.isCreative() || mc.player.isSpectator()) return false;
        if (com.provinggrounds.special.ActionLock.brainwashed(mc.player)) return false; // 洗腦中不能切換（計畫書 6 E1）
        byte st = ClientBRState.get().selfState();
        return st == ClientBRState.SELF_ALIVE || st == ClientBRState.SELF_DOWNED // 0.72.12：倒地也能開輪盤換格（物品照樣不能用，DownedEvents 擋）
            || (com.provinggrounds.client.ClientArenaState.active() && mc.player.isAlive());
    }

    private static int pendingTarget = -1;
    private static ItemStack pendingStack = ItemStack.EMPTY;

    /** 手上正在使用的是醫療品、護甲電池或進化核心。 */
    private static boolean usingHealing(Minecraft mc) {
        if (mc.player == null || !mc.player.isUsingItem()) return false;
        ItemStack u = mc.player.getUseItem();
        return u.is(HotbarRules.HEALING) || u.getItem() instanceof com.provinggrounds.item.ArmorBatteryItem
            || u.getItem() instanceof com.provinggrounds.item.EvolutionCoreItem;
    }

    /** 輪盤選好但還在使用醫療品：用完或取消後才送出更換（重新找那種物品目前在哪一格）。 */
    private static void tickPending(Minecraft mc) {
        if (pendingTarget < 0) return;
        if (mc.player == null) { pendingTarget = -1; return; }
        if (usingHealing(mc)) return;
        int target = pendingTarget;
        ItemStack want = pendingStack;
        pendingTarget = -1;
        pendingStack = ItemStack.EMPTY;
        if (!allowed(mc, target)) return;
        for (Entry e : collect(mc.player.getInventory(), predOf(target), target)) {
            if (ItemStack.isSameItemSameTags(e.stack(), want)) {
                PGNetwork.sendToServer(new WheelSelectPacket(target, e.slot()));
                return;
            }
        }
    }

    private static void close(boolean select) {
        if (openTarget < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (select && hovered >= 0 && hovered < entries.size()) {
            if (mc.player != null && usingHealing(mc)) {
                pendingTarget = openTarget;
                pendingStack = entries.get(hovered).stack().copy();
            } else {
                PGNetwork.sendToServer(new WheelSelectPacket(openTarget, entries.get(hovered).slot()));
            }
        }
        openTarget = -1;
        openedByThrowKey = false;
        entries = List.of();
        hovered = -1;
        java.util.Arrays.fill(holdTicks, 0);
        if (mc.screen == null && !mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.grabMouse();
    }

    private static java.util.function.Predicate<ItemStack> predOf(int target) {
        if (target == HotbarRules.HEAL) return st -> st.is(HotbarRules.HEALING);
        if (target == HotbarRules.THROW) return st -> st.is(HotbarRules.THROWABLE);
        return HotbarRules::wheelOther; // 第 6～9 格：其他能用的雜項
    }

    /** 身上第 0～35 格裡這一類的每一種物品（同物品同 NBT 算一種）。代表格優先用專用格本身。 */
    private static List<Entry> collect(Inventory inv, java.util.function.Predicate<ItemStack> tag, int target) {
        List<ItemStack> kinds = new ArrayList<>();
        List<int[]> info = new ArrayList<>(); // [代表格, 總數]
        for (int i = 0; i <= 35; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !tag.test(s)) continue;
            int k = -1;
            for (int j = 0; j < kinds.size(); j++) if (ItemStack.isSameItemSameTags(kinds.get(j), s)) { k = j; break; }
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

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, width, height) -> render(g, width, height);

    private static void render(GuiGraphics g, int width, int height) {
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
            g.renderItem(e.stack(), x, y);
            g.renderItemDecorations(mc.font, e.stack(), x, y, String.valueOf(e.total()));
        }
        String title = openTarget >= 5 ? "其他物品" : Tr.t(openTarget == HotbarRules.HEAL ? "wheel.healing" : "wheel.throwable");
        g.drawCenteredString(mc.font, title, cx, cy - 4, 0xFFFFFF);
        if (hovered >= 0) {
            g.drawCenteredString(mc.font, entries.get(hovered).stack().getHoverName(), cx, cy + RADIUS + 26, 0xFFFF80);
        }
    }
}
