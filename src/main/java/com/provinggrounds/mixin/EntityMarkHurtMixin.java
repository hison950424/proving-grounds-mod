package com.provinggrounds.mixin;

import com.provinggrounds.events.BulletHitEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: EntityMarkHurtMixin.java
 * 目的: 計劃書 12：玩家（含 AI）受傷時原版會呼叫 Entity.markHurt()（把伺服器速度送回客戶端，看起來像被彈起）。
 *   設定 attack_knockback=false 時，不在本 tick 允許名單內的玩家一律取消，不分事件發生的時序。
 *   特殊道具推人是直接設 hurtMarked=true，或先呼叫 BulletHitEvents.allow，不受影響。
 *   方法名稱同時寫開發名（markHurt）與 SRG 名（m_5834_），不需要 refmap；require=0 套不上也不會崩潰。
 */
@Mixin(Entity.class)
public abstract class EntityMarkHurtMixin {

    @Inject(method = { "markHurt", "m_5834_" }, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void provinggrounds$noMarkHurt(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self instanceof ServerPlayer && BulletHitEvents.noKnockback() && !BulletHitEvents.isAllowed(self)) ci.cancel();
    }
}
