package com.provinggrounds.mixin;

import com.provinggrounds.item.ArmorBatteryItem;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: MultiPlayerGameModeMixin.java
 * 目的: 計畫書 AU-01：對齊 lrtactical 醫療用品 UseMode.TOGGLE 單擊自動讀條機制（只在客戶端）：
 *   點擊一下右鍵啟動 [護甲電池] 讀條後，放開滑鼠右鍵不會觸發 releaseUsingItem() 中斷充能；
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
        if (!(player.getUseItem().getItem() instanceof ArmorBatteryItem) && !(player.getUseItem().getItem() instanceof com.provinggrounds.item.EvolutionCoreItem)) return;
        if (!ArmorBatteryItem.consumeAllowNextRelease()) {
            ci.cancel();
        }
    }
}
