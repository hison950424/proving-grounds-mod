package com.provinggrounds.mixin;

import com.provinggrounds.core.DiveLock;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * 檔案: LrDiveMeleeMixin.java
 * 目的: 計畫書 AN-01：伺服器端丟掉飛撲滯空中、以及取出動畫還沒播完時的 lrtactical 近戰封包。沒裝 lrtactical 或對不上時略過。
 */
@Pseudo
@Mixin(targets = { "me.xjqsh.lrtactical.network.message.CPrepareMeleeAttack",
    "me.xjqsh.lrtactical.network.message.CMeleeAttackRequest" }, remap = false)
public abstract class LrDiveMeleeMixin {

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void provinggrounds$noMeleeWhileDiving(@Coerce Object message, Supplier<NetworkEvent.Context> context, CallbackInfo ci) {
        NetworkEvent.Context ctx = context.get();
        // 網路執行緒上只讀旗標與玩家狀態，不改任何東西
        if (ctx.getSender() != null && (DiveLock.fireLocked(ctx.getSender()) || com.provinggrounds.core.EquipLock.blocked(ctx.getSender()))) { // 取出刀的動畫中也不能揮（0.81.4）
            ctx.setPacketHandled(true);
            ci.cancel();
        }
    }
}
