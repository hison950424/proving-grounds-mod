package com.provinggrounds.mixin;

import com.provinggrounds.core.DiveLock;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 檔案: TaczDiveClientShootMixin.java
 * 目的: 計畫書 AN-01：飛撲滯空時在 TACZ 客戶端開火流程最前面擋掉，連空槍音效、自動拉栓、動畫與後座力都不會發生。
 *   因為沒有記成「射擊成功」，按住開火鍵不放時（含半自動）落地當 tick 就會擊發。
 *   伺服器端另外由 GunShootEvent 阻擋器攔（GunCompat）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerShoot", remap = false)
public abstract class TaczDiveClientShootMixin {

    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noShootWhileDiving(CallbackInfoReturnable<Object> cir) {
        if (!DiveLock.fireLocked(Minecraft.getInstance().player)) return;
        try {
            Class<?> result = Class.forName("com.tacz.guns.api.entity.ShootResult");
            for (Object r : result.getEnumConstants()) {
                if (((Enum<?>) r).name().equals("FORGE_EVENT_CANCEL")) {
                    cir.setReturnValue(r);
                    return;
                }
            }
        } catch (ClassNotFoundException ignored) {
            // 對不上就交給事件阻擋器
        }
    }

    @Inject(method = "chargeShoot", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noChargeWhileDiving(boolean keyDown, CallbackInfoReturnable<Boolean> cir) {
        if (DiveLock.fireLocked(Minecraft.getInstance().player)) cir.setReturnValue(false);
    }
}
