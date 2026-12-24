package com.provinggrounds.mixin;

import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: TaczUnloadDropMixin.java
 * 目的: 在 TACZ 改裝畫面取下配件時，背包滿了就把配件掉在腳邊，而不是取不下來（伺服器端）。
 *   原版 TACZ：Inventory.add 失敗就整個不處理；這裡讓它「失敗時掉在腳邊並視為成功」。
 *   開發名與 SRG 名各一個 Redirect；沒裝 TACZ 或對不上時略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.network.message.ClientMessageUnloadAttachment", remap = false)
public abstract class TaczUnloadDropMixin {

    @Redirect(method = "lambda$handle$0", remap = false, require = 0,
        at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/entity/player/Inventory;m_36054_(Lnet/minecraft/world/item/ItemStack;)Z"))
    private static boolean provinggrounds$addOrDropSrg(Inventory inv, ItemStack stack) {
        return addOrDrop(inv, stack);
    }

    @Redirect(method = "lambda$handle$0", remap = false, require = 0,
        at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private static boolean provinggrounds$addOrDropDev(Inventory inv, ItemStack stack) {
        return addOrDrop(inv, stack);
    }

    private static boolean addOrDrop(Inventory inv, ItemStack stack) {
        if (inv.add(stack)) return true;
        if (inv.player instanceof ServerPlayer sp && !stack.isEmpty()) {
            HotbarRules.dropAtFeet(sp, stack.copy());
            return true;
        }
        return false;
    }
}
