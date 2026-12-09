package com.provinggrounds.mixin;

import com.provinggrounds.ui.ClientCreativeSlots;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: CreativePickerMenuMixin.java
 * 目的: 創造模式畫面「能不能拖曳分堆到這格」要跟物品欄選單一致（只在客戶端）。
 *   原版創造畫面的選單自己覆寫了 canDragTo，不經過 ContainerMenuMixin。結果拿著物品點特殊物品欄時只要滑鼠
 *   稍微移動，畫面就當成拖曳分堆，物品欄選單卻拒收那一格 → 整次點擊沒有任何效果（放不進去）。
 *   這裡讓畫面同樣回「不能拖曳」，放開時就走一般點擊（放入／替換）。背包欄、副手、防具格同理。
 */
@Mixin(targets = "net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen$ItemPickerMenu")
public abstract class CreativePickerMenuMixin {

    @Inject(method = "canDragTo", at = @At("HEAD"), cancellable = true)
    private void provinggrounds$sameDragRulesAsInventory(Slot slot, CallbackInfoReturnable<Boolean> cir) {
        Player player = Minecraft.getInstance().player;
        Slot target = ClientCreativeSlots.target(slot);
        if (player != null && target != null && !player.inventoryMenu.canDragTo(target)) cir.setReturnValue(false);
    }
}
