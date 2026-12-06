package com.provinggrounds.mixin;

import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.PgMedkitItem;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: MultiPlayerGameModeMixin.java
 * 目的: 計畫書 AU-01：醫療用品與護甲電池單擊右鍵自動讀條機制（只在客戶端）：
 *   點擊一下右鍵啟動 [護甲電池] 或原生醫療用品讀條後，放開滑鼠右鍵不會觸發 releaseUsingItem() 中斷；
 *   僅於再次點擊右鍵、按下數字鍵 1～9／滾輪切槽或主動取消時放行中斷。
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {

    @Inject(method = {
        "releaseUsingItem(Lnet/minecraft/world/entity/player/Player;)V",
        "m_105277_(Lnet/minecraft/world/entity/player/Player;)V"
    }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$keepBatteryAutoChanneling(Player player, CallbackInfo ci) {
        if (player == null || !player.isUsingItem()) return;
        var used = player.getUseItem().getItem();
        if (!(used instanceof ArmorBatteryItem) && !(used instanceof PgMedkitItem)) return;
        if (!ArmorBatteryItem.consumeAllowNextRelease()) {
            ci.cancel();
        }
    }
}
