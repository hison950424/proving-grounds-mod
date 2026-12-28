package com.provinggrounds.mixin;

import net.minecraftforge.common.ForgeConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: TaczBulletHoleRangeMixin.java（伺服器端）
 * 目的: 讓子彈彈孔與命中特效不受距離限制。
 *   TACZ 1.2.0 起，子彈命中方塊改由伺服器送 ServerMessageBulletHitBlock 封包給玩家（EntityKineticBullet.sendBulletHitBlockEffect），
 *   只送給 [SyncConfig.BulletHitBlockEffectSendDistance]（預設 128 格）內的玩家（射擊者本人一律送）；客戶端收到後用
 *   addParticle(force＝true) 畫彈孔，不受「粒子」設定與 32 格相機距離限制。
 *   這裡把那個距離設定讀成 0（＝不限距離），不必改 TACZ 的設定檔。
 *   （1.1.x 時代改的是 sendParticles 彈孔那次呼叫，1.2.0 已不存在，所以整個改寫。）
 *   沒裝 TACZ 或方法對不上時略過（@Pseudo、require = 0）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczBulletHoleRangeMixin {

    @Redirect(method = "sendBulletHitBlockEffect",
        at = @At(value = "INVOKE", target = "Lnet/minecraftforge/common/ForgeConfigSpec$IntValue;get()Ljava/lang/Object;", remap = false),
        remap = false, require = 0)
    private static Object provinggrounds$unlimitedHitEffectRange(ForgeConfigSpec.IntValue distance) {
        return 0; // 0＝不限距離
    }
}
