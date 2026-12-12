package com.provinggrounds.gun;

import com.provinggrounds.registry.PgDataComponents;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * 檔案: RecoilAccumulation.java
 * 目的: 每把槍獨立的後座力累積（0.0～1.0）與腰射散射。
 *   - 每發增加；距上一發在冷卻時間內視為連續射擊（半自動快速點射也一樣），超過後線性衰減歸零。
 *   - 腰射散射隨累積值由小放大（上下左右同步，圓錐散布）；開鏡不吃這套懲罰。
 *   - 狙擊槍例外：腰射永遠是最大散射。
 *   累積值存在槍的資料元件上，時間用遊戲刻（雙端一致）。
 */
public final class RecoilAccumulation {

    private static final long MS_PER_TICK = 50L;

    /** 腰射隨機散射半徑倍率（全武器共用）：彈道軌跡與開鏡相同，腰射只是散得更開（2026-12 由 1.35 收斂三分之一）。 */
    public static final float HIP_SPREAD_MULTIPLIER = 0.90f;

    private RecoilAccumulation() {}

    /** 冷卻衰減後的累積值。 */
    public static float cooled(@Nullable PgDataComponents.RecoilHeat state, long gameTick,
                               WeaponDefinition.RecoilTracks tracks) {
        if (state == null || gameTick < state.lastShotTick()) return 0.0f; // 沒射過，或換了世界
        long idleMs = (gameTick - state.lastShotTick()) * MS_PER_TICK - tracks.cooldownMs();
        float lost = Math.max(0L, idleMs) / 1000.0f * tracks.decayPerSec();
        return Math.max(0.0f, state.value() - lost);
    }

    /** 擊發一次之後的新狀態。perShotScale 是配件與姿勢的後座倍率。 */
    public static PgDataComponents.RecoilHeat afterShot(@Nullable PgDataComponents.RecoilHeat state, long gameTick,
                                                        WeaponDefinition.RecoilTracks tracks, float perShotScale) {
        float next = cooled(state, gameTick, tracks) + tracks.perShot() * Math.max(0.0f, perShotScale);
        return new PgDataComponents.RecoilHeat(Math.min(1.0f, next), gameTick);
    }

    public static float current(@Nullable ItemStack stack, WeaponDefinition def, long gameTick) {
        if (stack == null || stack.isEmpty()) return 0.0f;
        return cooled(stack.get(PgDataComponents.RECOIL_HEAT.get()), gameTick, def.ballisticsProfile().recoil());
    }

    public static void addShot(ItemStack stack, WeaponDefinition def, long gameTick, float perShotScale) {
        stack.set(PgDataComponents.RECOIL_HEAT.get(), afterShot(stack.get(PgDataComponents.RECOIL_HEAT.get()),
            gameTick, def.ballisticsProfile().recoil(), perShotScale));
    }

    /**
     * 腰射散射角（度）。
     * @param postureSpreadDeg computeSpreadDeg 算出的值（腰射基準 × 姿勢／移動倍率）
     * @param accumulation     這一發擊發前的累積值
     */
    public static double hipSpreadDeg(WeaponDefinition def, WeaponDefinition.EffectiveStats stats,
                                      double postureSpreadDeg, float accumulation) {
        WeaponDefinition.RecoilTracks t = def.ballisticsProfile().recoil();
        if (def.category() == WeaponCategory.SR) {
            // 禁止盲狙：固定最大值，蹲／趴也不能縮小（跳躍等懲罰照算）
            return Math.max(stats.hipSpread(), postureSpreadDeg) * t.hipMaxScale() * HIP_SPREAD_MULTIPLIER;
        }
        float a = Math.max(0.0f, Math.min(1.0f, accumulation));
        return postureSpreadDeg * (t.hipColdScale() + (t.hipMaxScale() - t.hipColdScale()) * a) * HIP_SPREAD_MULTIPLIER;
    }
}
