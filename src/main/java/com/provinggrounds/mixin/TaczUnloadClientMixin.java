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
 *   lambda 編號會隨 TACZ 版本變動（1.1.8 是 $14、1.2.0 是 $17），而 Forge 47 內建的 Mixin 0.8.5 沒有正規式方法選擇器，
 *   所以把 $10～$30 全部列為候選（不存在的方法在 require = 0 下直接略過）；
 *   實際只有含 getFreeSlot 呼叫的那個 lambda 會被重導（其他 lambda 沒有這個呼叫，不受影響）。
 *   下次 TACZ 升級後要確認 GunRefitScreen 含 Inventory.getFreeSlot 的 lambda 編號仍在這個範圍內。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.GunRefitScreen", remap = false)
public abstract class TaczUnloadClientMixin {

    @Redirect(method = {
        "lambda$addAttachmentTypeButtons$10", "lambda$addAttachmentTypeButtons$11", "lambda$addAttachmentTypeButtons$12",
        "lambda$addAttachmentTypeButtons$13", "lambda$addAttachmentTypeButtons$14", "lambda$addAttachmentTypeButtons$15",
        "lambda$addAttachmentTypeButtons$16", "lambda$addAttachmentTypeButtons$17", "lambda$addAttachmentTypeButtons$18",
        "lambda$addAttachmentTypeButtons$19", "lambda$addAttachmentTypeButtons$20", "lambda$addAttachmentTypeButtons$21",
        "lambda$addAttachmentTypeButtons$22", "lambda$addAttachmentTypeButtons$23", "lambda$addAttachmentTypeButtons$24",
        "lambda$addAttachmentTypeButtons$25", "lambda$addAttachmentTypeButtons$26", "lambda$addAttachmentTypeButtons$27",
        "lambda$addAttachmentTypeButtons$28", "lambda$addAttachmentTypeButtons$29", "lambda$addAttachmentTypeButtons$30"
    }, remap = false, require = 0,
        at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/entity/player/Inventory;m_36062_()I"))
    private static int provinggrounds$freeSlotSrg(Inventory inv) {
        int s = inv.getFreeSlot();
        return s == -1 ? 0 : s;
    }

    @Redirect(method = {
        "lambda$addAttachmentTypeButtons$10", "lambda$addAttachmentTypeButtons$11", "lambda$addAttachmentTypeButtons$12",
        "lambda$addAttachmentTypeButtons$13", "lambda$addAttachmentTypeButtons$14", "lambda$addAttachmentTypeButtons$15",
        "lambda$addAttachmentTypeButtons$16", "lambda$addAttachmentTypeButtons$17", "lambda$addAttachmentTypeButtons$18",
        "lambda$addAttachmentTypeButtons$19", "lambda$addAttachmentTypeButtons$20", "lambda$addAttachmentTypeButtons$21",
        "lambda$addAttachmentTypeButtons$22", "lambda$addAttachmentTypeButtons$23", "lambda$addAttachmentTypeButtons$24",
        "lambda$addAttachmentTypeButtons$25", "lambda$addAttachmentTypeButtons$26", "lambda$addAttachmentTypeButtons$27",
        "lambda$addAttachmentTypeButtons$28", "lambda$addAttachmentTypeButtons$29", "lambda$addAttachmentTypeButtons$30"
    }, remap = false, require = 0,
        at = @At(value = "INVOKE", remap = false, target = "Lnet/minecraft/world/entity/player/Inventory;getFreeSlot()I"))
    private static int provinggrounds$freeSlotDev(Inventory inv) {
        int s = inv.getFreeSlot();
        return s == -1 ? 0 : s;
    }
}
