package com.provinggrounds.mixin;

import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: TaczUnloadClientMixin.java
 * 目的: TACZ 改裝畫面按「取下配件」時，背包沒空格就直接擋掉並提示。這裡讓它照常送出封包
 *   （伺服器端 TaczUnloadDropMixin 會把配件掉在腳邊）。沒裝 TACZ 或對不上時略過。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.GunRefitScreen", remap = false)
public abstract class TaczUnloadClientMixin {

    @Redirect(method = "lambda$addAttachmentTypeButtons$14", remap = false, require = 0,
        at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/entity/player/Inventory;m_36062_()I"))
    private static int provinggrounds$freeSlotSrg(Inventory inv) {
        int s = inv.getFreeSlot();
        return s == -1 ? 0 : s;
    }

    @Redirect(method = "lambda$addAttachmentTypeButtons$14", remap = false, require = 0,
        at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/entity/player/Inventory;getFreeSlot()I"))
    private static int provinggrounds$freeSlotDev(Inventory inv) {
        int s = inv.getFreeSlot();
        return s == -1 ? 0 : s;
    }
}
