package com.provinggrounds.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: AttachmentUnloadDropMixin.java
 * 目的: 計畫書 AG-03：背包滿格時仍可卸下槍械配件。
 *   TACZ 的 ClientMessageUnloadAttachment（改槍介面的卸除按鈕）在伺服器端先 Inventory.add(配件)，
 *   放不進去就整個動作取消。這裡把那一次 add 改成：放得進去照舊；放不進去（滿格、無法合併）就把剩下的配件
 *   生成在玩家腳下（Y + 0.1、水平速度 0），拾取冷卻 15 tick（0.75 秒），然後回報「成功」讓 TACZ 繼續把配件從槍上拆掉。
 *   放進背包與掉出去二選一，配件不會被吞也不會複製（拆槍動作在 add 之後才執行）。
 *   方法名稱同時寫 SRG（m_36054_）與 mojmap（add）；沒裝 TACZ 或對不上都不會報錯（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.network.message.ClientMessageUnloadAttachment", remap = false)
public abstract class AttachmentUnloadDropMixin {

    @Redirect(method = "lambda$handle$0", remap = false, require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;m_36054_(Lnet/minecraft/world/item/ItemStack;)Z", remap = false))
    private static boolean provinggrounds$addOrDropSrg(Inventory inv, ItemStack stack) {
        return provinggrounds$addOrDrop(inv, stack);
    }

    @Redirect(method = "lambda$handle$0", remap = false, require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z", remap = false))
    private static boolean provinggrounds$addOrDropMojmap(Inventory inv, ItemStack stack) {
        return provinggrounds$addOrDrop(inv, stack);
    }

    private static boolean provinggrounds$addOrDrop(Inventory inv, ItemStack stack) {
        if (inv.add(stack) || stack.isEmpty()) return true;
        net.minecraft.world.entity.player.Player p = inv.player;
        ItemEntity drop = new ItemEntity(p.level(), p.getX(), p.getY() + 0.1, p.getZ(), stack.copy());
        drop.setDeltaMovement(Vec3.ZERO);
        drop.setPickUpDelay(15);
        p.level().addFreshEntity(drop);
        stack.setCount(0);
        return true;
    }
}
