package com.provinggrounds.mixin;

import com.provinggrounds.client.PossessClientState;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 檔案: GameRendererPossessMixin.java
 * 目的: 附身觀戰時（計畫書 Y-01-EXT）讓第一人稱手臂與手持物照常渲染。
 *   原版 GameRenderer.renderItemInHand（m_109120_）在「旁觀者模式」時整段跳過手臂；這裡把那一次 getPlayerMode 的
 *   結果在附身中改成「生存」，手臂就會畫出來。畫的是本地玩家的手，而手持物由 PossessClientState.tickProxy 換成對方的。
 *   註：mojmap 與 SRG 兩種名稱各寫一個重導，哪個對得上就生效（injectors.defaultRequire = 0，對不上不會當機）。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererPossessMixin {

    @Redirect(method = { "renderItemInHand", "m_109120_" }, remap = false,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;getPlayerMode()Lnet/minecraft/world/level/GameType;", remap = false))
    private GameType provinggrounds$possessHandsMojmap(MultiPlayerGameMode gm) {
        return PossessClientState.isPossessing() ? GameType.SURVIVAL : gm.getPlayerMode();
    }

    @Redirect(method = { "renderItemInHand", "m_109120_" }, remap = false,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;m_105295_()Lnet/minecraft/world/level/GameType;", remap = false))
    private GameType provinggrounds$possessHandsSrg(MultiPlayerGameMode gm) {
        return PossessClientState.isPossessing() ? GameType.SURVIVAL : gm.getPlayerMode();
    }
}
