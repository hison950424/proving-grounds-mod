package com.provinggrounds.mixin;

import com.provinggrounds.core.WallClimb;
import com.provinggrounds.ui.ClientSkydive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: EntityTurnMixin.java
 * 目的: 在滑鼠轉動套用到鏡頭的當下直接夾限（只在客戶端）：
 *   1. 窺探／攀爬／貼牆滑行期間限制水平視角（以牆面法線反方向為中心，左右各 72.5°、總廣角 145°）。
 *   2. 跳傘鞘翅滑翔期間限制最大抬頭角度（glide_pitch_up_max）。
 *   3. 高敏手感好：轉動量放大到「靈敏度 100%」（不改玩家設定）；看地板：俯仰角鎖在正下方。
 *   因為是在 Entity.turn 輸入層直接擋住超出的角度變化量，玩家感受到的是乾脆的卡住感，不會有橡皮筋拉回感。
 */
@Mixin(Entity.class)
public abstract class EntityTurnMixin {

    @Inject(method = { "turn(DD)V", "m_19884_(DD)V" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$clampCameraTurn(double yRotDelta, double xRotDelta, CallbackInfo ci) {
        LocalPlayer local = Minecraft.getInstance().player;
        if ((Object) this != local || local == null) return;
        if (com.provinggrounds.special.ActionLock.lagged(local)) { // 欸伺服器卡了：視角也不能動
            ci.cancel();
            return;
        }

        float minPitch = ClientSkydive.glideMinPitch(local);
        float baseYaw = WallClimb.climbBaseYaw(local);
        float scale = com.provinggrounds.special.client.ClientPlan15.turnScale(local);
        boolean floorLock = local.hasEffect(com.provinggrounds.special.SpecialRegistry.FLOOR_LOCK.get());
        if (Float.isNaN(minPitch) && Float.isNaN(baseYaw) && scale == 1f && !floorLock) return;

        float dPitch = (float) xRotDelta * 0.15f * scale;
        float dYaw = (float) yRotDelta * 0.15f * scale;

        float pitchMin = floorLock ? 90.0f : Float.isNaN(minPitch) ? -90.0f : minPitch;
        float curPitch = local.getXRot();
        float newPitch = Mth.clamp(curPitch + dPitch, pitchMin, 90.0f);
        float appliedPitch = newPitch - curPitch;
        local.setXRot(newPitch);
        local.xRotO = Mth.clamp(local.xRotO + appliedPitch, pitchMin, 90.0f);

        if (!Float.isNaN(baseYaw)) {
            float halfCone = com.provinggrounds.core.WallMovementMath.WALL_VIEW_HALF_ANGLE_DEG;
            float curOff = Mth.wrapDegrees(local.getYRot() - baseYaw);
            float newOff = Mth.clamp(curOff + dYaw, -halfCone, halfCone);
            float appliedYaw = newOff - curOff;
            local.setYRot(local.getYRot() + appliedYaw);
            local.yRotO += appliedYaw;
        } else {
            local.setYRot(local.getYRot() + dYaw);
            local.yRotO += dYaw;
        }

        if (local.getVehicle() != null) {
            local.getVehicle().onPassengerTurned(local);
        }
        ci.cancel();
    }
}
