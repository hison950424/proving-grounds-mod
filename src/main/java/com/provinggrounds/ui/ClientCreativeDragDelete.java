package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * 檔案: ClientCreativeDragDelete.java
 * 目的: 把 CreativeDragDelete 手勢接到創造模式畫面（只在客戶端）。只作用在清單／搜尋分頁（那裡只看得到快捷欄 9 格）。
 *   清空格子走原版同一條路：改客戶端格子後 inventoryMenu.broadcastChanges()，由原版監聽器送創造模式封包給伺服器。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientCreativeDragDelete {

    private static final CreativeDragDelete GESTURE = new CreativeDragDelete();

    private ClientCreativeDragDelete() {}

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != InputConstants.MOUSE_BUTTON_LEFT) return;
        CreativeModeInventoryScreen screen = listScreen(event.getScreen());
        if (screen == null) { GESTURE.release(); return; }
        Slot slot = hotbarSlotAt(screen, event.getMouseX(), event.getMouseY());
        GESTURE.press(slot == null ? -1 : slot.getContainerSlot(),
            screen.getMenu().getCarried().isEmpty(), Minecraft.getInstance().hasShiftDown());
    }

    @SubscribeEvent
    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (event.getMouseButton() != InputConstants.MOUSE_BUTTON_LEFT || !GESTURE.active()) return;
        CreativeModeInventoryScreen screen = listScreen(event.getScreen());
        if (screen == null) { GESTURE.release(); return; }
        double mx = event.getMouseX(), my = event.getMouseY();
        Slot slot = hotbarSlotAt(screen, mx, my);
        if (slot != null) {
            GESTURE.over(slot.getContainerSlot(), slot.hasItem());
        } else if (CreativeDragDelete.insideItemList(mx - screen.getLeftPos(), my - screen.getTopPos())) {
            delete(screen);
        }
    }

    @SubscribeEvent
    public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getButton() == InputConstants.MOUSE_BUTTON_LEFT) GESTURE.release();
    }

    /** 保險：沒收到放開事件（切視窗、畫面關掉）時結束手勢。 */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.mouseHandler.isLeftPressed() || listScreen(mc.gui.screen()) == null) GESTURE.release();
    }

    /** 做了記號、放進清單區就會刪掉的格子蓋一層紅色。 */
    @SubscribeEvent
    public static void onForeground(ScreenEvent.Render.Foreground event) {
        CreativeModeInventoryScreen screen = listScreen(event.getScreen());
        if (screen == null || !GESTURE.active()) return;
        var g = event.getGuiGraphics();
        g.nextStratum();
        for (Slot s : screen.getMenu().slots) {
            if (!isHotbar(s) || !GESTURE.isMarked(s.getContainerSlot())) continue;
            int x = screen.getLeftPos() + s.x, y = screen.getTopPos() + s.y;
            g.fill(x, y, x + 16, y + 16, 0x80FF3030);
        }
    }

    private static void delete(CreativeModeInventoryScreen screen) {
        Minecraft mc = Minecraft.getInstance();
        var marked = GESTURE.enterList();
        for (Slot s : screen.getMenu().slots) {
            if (isHotbar(s) && marked.contains(s.getContainerSlot())) s.set(ItemStack.EMPTY);
        }
        screen.getMenu().setCarried(ItemStack.EMPTY); // 手勢開始時游標是空的，所以這一定是這次拿起的東西
        if (!marked.isEmpty() && mc.player != null) mc.player.inventoryMenu.broadcastChanges();
    }

    /** 創造模式畫面且不是「物品欄」分頁；其他情況回傳 null。 */
    private static CreativeModeInventoryScreen listScreen(Object screen) {
        return screen instanceof CreativeModeInventoryScreen cs && !cs.isInventoryOpen() ? cs : null;
    }

    private static boolean isHotbar(Slot s) {
        var player = Minecraft.getInstance().player;
        return player != null && s.container == player.getInventory() && s.getContainerSlot() >= 0 && s.getContainerSlot() < 9;
    }

    private static Slot hotbarSlotAt(CreativeModeInventoryScreen screen, double mx, double my) {
        for (Slot s : screen.getMenu().slots) {
            if (!isHotbar(s)) continue;
            int x = screen.getLeftPos() + s.x, y = screen.getTopPos() + s.y;
            if (mx >= x - 1 && mx < x + 17 && my >= y - 1 && my < y + 17) return s;
        }
        return null;
    }
}
