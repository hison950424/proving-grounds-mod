package com.provinggrounds.mixin;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: InteractSelfMixin.java
 * 目的: 計畫書 H 二-14：攻擊／互動封包的目標是玩家自己（視角互換時攝影機錯位會發生）時，伺服器直接忽略，
 *   避免原版以「試圖攻擊無效實體」把玩家踢出。handleInteract = m_6946_（開發名與 SRG 名並寫，不需 refmap）。
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class InteractSelfMixin {

    @Inject(method = { "handleInteract", "m_6946_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$ignoreSelfTarget(ServerboundInteractPacket packet, CallbackInfo ci) {
        var player = ((ServerGamePacketListenerImpl) (Object) this).player;
        if (!player.server.isSameThread()) return; // 原版會把封包排到伺服器執行緒再呼叫一次
        if (!(player.level() instanceof ServerLevel lv)) return;
        if (packet.getTarget(lv) == player) ci.cancel();
    }
}
