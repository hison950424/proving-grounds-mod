package com.provinggrounds.mixin;

import com.provinggrounds.block.ChestExtraSlots;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.BackpackSlot;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.SpecialSlot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: ContainerMenuMixin.java
 * 目的: 快捷欄規則、配件直接點擊安裝、護甲電池與原版 QUICK_CRAFT 拖曳分配兼容處理：
 *   1. 確保 canDragTo 在自訂與原版容器畫面只排除鎖定/專用單格（背包/特殊/副手/防具），
 *      使左鍵／右鍵按住拖曳（QUICK_CRAFT）在所有介面皆可正常分配或拿取物品。
 *   2. 支援背包與創造模式雙向左／右鍵點擊槍械與配件直接安裝。
 */
@Mixin(AbstractContainerMenu.class)
public abstract class ContainerMenuMixin {

    private static final ThreadLocal<HotbarRules.Snapshot> provinggrounds$snapshot = new ThreadLocal<>();

    @Inject(method = "canDragTo", at = @At("HEAD"), cancellable = true)
    private void provinggrounds$canDragTo(Slot slot, CallbackInfoReturnable<Boolean> cir) {
        if (slot == null) {
            cir.setReturnValue(false);
            return;
        }
        if (slot instanceof BackpackSlot || slot instanceof SpecialSlot.MenuSlot) {
            cir.setReturnValue(false);
            return;
        }
        if (slot.container instanceof Inventory inv) {
            int cs = slot.getContainerSlot();
            if (cs >= 36 && cs <= 40) {
                cir.setReturnValue(false);
                return;
            }
            if (!inv.player.isCreative() && Backpack.locked(inv.player, cs)) {
                cir.setReturnValue(false);
                return;
            }
            if (inv.player instanceof ServerPlayer sp && HotbarRules.active(sp)) {
                ItemStack carried = ((AbstractContainerMenu) (Object) this).getCarried();
                if (!carried.isEmpty() && !HotbarRules.allowedAt(sp, cs, carried)) {
                    cir.setReturnValue(false);
                    return;
                }
            }
        }
    }

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void provinggrounds$beforeClick(int slotId, int button, ContainerInput type, Player player, CallbackInfo ci) {
        provinggrounds$snapshot.remove();
        if (type == ContainerInput.SWAP && button == 40) { ci.cancel(); return; }

        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        if (type == ContainerInput.QUICK_CRAFT) {
            if (player instanceof ServerPlayer sp && HotbarRules.active(sp)) {
                HotbarRules.Snapshot[] out = new HotbarRules.Snapshot[1];
                HotbarRules.beforeClick(self, slotId, type, sp, out);
                provinggrounds$snapshot.set(out[0]);
            }
            return;
        }

        boolean adminOrLobby = player.isCreative()
            || (player instanceof ServerPlayer spAdmin && com.provinggrounds.core.PgServerCompat.hasOp(spAdmin) && !HotbarRules.active(spAdmin))
            || !(player instanceof ServerPlayer);
        if (adminOrLobby && SpecialSlot.handleQuickMove(self, slotId, type, player)) {
            ci.cancel();
            return;
        }
        // 雙向配件安裝（游標配件點槍 OR 游標槍點配件，支援左鍵／右鍵及創造模式）
        if (type == ContainerInput.PICKUP && (button == 0 || button == 1)
                && com.provinggrounds.modes.br.AttachmentClick.handle(self, slotId, button, player)) {
            ci.cancel();
            return;
        }
        if (com.provinggrounds.item.ArmorBatteryItem.handleMenuClick(self, slotId, button, type, player)) {
            ci.cancel();
            return;
        }
        if (player instanceof ServerPlayer sp
                && Backpack.handleContainerClick(self, slotId, button, type, sp)) {
            ci.cancel();
            return;
        }
        if (!(player instanceof ServerPlayer sp) || !HotbarRules.active(sp)) return;
        HotbarRules.Snapshot[] out = new HotbarRules.Snapshot[1];
        if (HotbarRules.beforeClick(self, slotId, type, sp, out)) {
            ci.cancel();
            return;
        }
        provinggrounds$snapshot.set(out[0]);
    }

    @Inject(method = "clicked", at = @At("RETURN"))
    private void provinggrounds$afterClick(int slotId, int button, ContainerInput type, Player player, CallbackInfo ci) {
        HotbarRules.Snapshot snap = provinggrounds$snapshot.get();
        provinggrounds$snapshot.remove();
        if (snap != null && player instanceof ServerPlayer sp) {
            HotbarRules.afterClick((AbstractContainerMenu) (Object) this, slotId, sp, snap);
        }
    }
}
