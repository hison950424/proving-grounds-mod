package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * 檔案: ShiftDragMove.java
 * 目的: 容器畫面中按住 Shift ＋ 滑鼠左鍵掃過格子，游標經過的每一格物品都會快速移動（計畫書 A12，只在客戶端）。
 *   等同於對每一格做一次 Shift＋左鍵；同一次拖移中同一格只處理一次；每 tick 最多處理 4 格，避免大量封包。
 *   游標上拿著物品時不作用（那是原版的拖曳分堆）；不按 Shift 時完全是原版行為。
 *   搬移結果一律由伺服器照原本的規則決定（容器、背包鎖定格、快捷欄規則都照常生效）。
 *   創造模式例外：清單分頁掃過快捷欄是清掉物品（同原版 Shift＋左鍵）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ShiftDragMove {

    private static final int MAX_PER_TICK = 4;
    private static final Set<Integer> visited = new HashSet<>();
    private static int budget = MAX_PER_TICK;
    private static boolean dragging;

    private ShiftDragMove() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        budget = MAX_PER_TICK;
        Minecraft mc = Minecraft.getInstance();
        boolean left = mc.mouseHandler.isLeftPressed();
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?>) || !left || !mc.hasShiftDown()) {
            dragging = false;
            visited.clear();
        }
    }

    /** 按下的那一格由原版 Shift＋左鍵處理，這裡只記下來，拖移時不再重複搬。 */
    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getButton() != InputConstants.MOUSE_BUTTON_LEFT || !mc.hasShiftDown()) return;
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        visited.clear();
        dragging = true;
        Slot slot = slotAt(screen, event.getMouseX(), event.getMouseY());
        if (slot != null) visited.add(slot.index);
    }

    @SubscribeEvent
    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!dragging || event.getMouseButton() != InputConstants.MOUSE_BUTTON_LEFT || !mc.hasShiftDown()) return;
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        if (mc.player == null || mc.gameMode == null || !screen.getMenu().getCarried().isEmpty()) return;
        Slot slot = slotAt(screen, event.getMouseX(), event.getMouseY());
        if (slot == null || !slot.hasItem() || !slot.mayPickup(mc.player) || !visited.add(slot.index)) return;
        if (budget <= 0) { visited.remove(slot.index); return; } // 這個 tick 額度用完，下次經過再處理
        budget--;
        if (screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen cs) {
            if (cs.isInventoryOpen()) {
                // 物品欄分頁：每格都是包裝，要用原本那一格在物品欄選單裡的編號
                Slot target = ClientCreativeSlots.target(slot);
                if (target == null) return; // 刪除格
                mc.player.inventoryMenu.clicked(target.index, 0, ContainerInput.QUICK_MOVE, mc.player);
            } else if (slot.container == mc.player.getInventory()) {
                // 清單分頁：跟原版 Shift＋左鍵點快捷欄一樣，直接清掉
                slot.set(net.minecraft.world.item.ItemStack.EMPTY);
            } else {
                return; // 清單裡的物品不處理
            }
            mc.player.inventoryMenu.broadcastChanges();
            return;
        }
        mc.gameMode.handleContainerInput(screen.getMenu().containerId, slot.index, 0, ContainerInput.QUICK_MOVE, mc.player);
    }

    private static Slot slotAt(AbstractContainerScreen<?> screen, double mx, double my) {
        int left = screen.getLeftPos(), top = screen.getTopPos();
        for (Slot s : screen.getMenu().slots) {
            if (!s.isActive()) continue;
            int x = left + s.x, y = top + s.y;
            if (mx >= x - 1 && mx < x + 17 && my >= y - 1 && my < y + 17) return s;
        }
        return null;
    }
}
