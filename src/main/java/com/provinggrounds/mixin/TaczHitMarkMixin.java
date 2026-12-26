package com.provinggrounds.mixin;

import com.provinggrounds.core.HitVisibility;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: TaczHitMarkMixin.java（客戶端）
 * 目的: 沒有視野時打中敵人，不顯示擊中提示（準星打叉）、不播擊中音效、不累加傷害數字；擊殺提示（onEntityKill）不動。
 *   「看不到」的判定在 HitVisibility（閃盲、被方塊或煙擋住）。沒裝 TACZ 或方法對不上時略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.event.ClientHitMark", remap = false)
public abstract class TaczHitMarkMixin {

    @Inject(method = "onEntityHurt(Lcom/tacz/guns/api/event/common/EntityHurtByGunEvent$Post;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$hideBlindHit(@org.spongepowered.asm.mixin.injection.Coerce Object event, CallbackInfo ci) {
        try {
            Entity hurt = (Entity) event.getClass().getMethod("getHurtEntity").invoke(event);
            var me = Minecraft.getInstance().player;
            if (me == null || hurt == null || hurt.level() != me.level()) return;
            // 只處理「自己打中別人」的情況（TACZ 自己也只處理這種）
            if (!HitVisibility.canSee(me.level(), me, hurt)) ci.cancel();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 取不到資料就照原本顯示
        }
    }
}
