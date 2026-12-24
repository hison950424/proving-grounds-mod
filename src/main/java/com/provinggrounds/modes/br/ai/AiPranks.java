package com.provinggrounds.modes.br.ai;

import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.PrankSpecials;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.world.effect.MobEffect;

/**
 * 檔案: AiPranks.java
 * 目的: 干擾類道具對 AI 的影響。真人靠客戶端產生效果，AI 沒有客戶端，在這裡照做：
 *   斷線（停止思考、照最後方向滑行）、看地板、按鍵反轉、昏睡、高敏（轉頭過衝、準心抖）、視角互換（看不遠、打不準）。
 */
final class AiPranks {

    private final AiPlayer self;

    AiPranks(AiPlayer self) { this.self = self; }

    private boolean has(MobEffect e) { return self.hasEffect(e); }

    boolean lagged() { return ActionLock.lagged(self); }

    boolean floorLocked() { return has(SpecialRegistry.FLOOR_LOCK.get()); }

    boolean keysInverted() { return has(SpecialRegistry.KEY_INVERT.get()); }

    boolean oversensitive() { return has(SpecialRegistry.HYPERSENSE.get()); }

    private boolean swapped() { return has(SpecialRegistry.VIEW_SWAP.get()); }

    /** 看得到多遠：看地板時看不到人，昏睡只剩四成，視角被換走只認得出貼身的人。 */
    double viewRange(double range) {
        if (floorLocked()) return 0;
        if (ActionLock.sleepy(self)) range *= 0.4;
        return swapped() ? Math.min(range, 8) : range;
    }

    /** 斷線的這一 tick：什麼都不做。 */
    void coast() {
        self.zza = 0;
        self.xxa = 0;
        self.setJumping(false);
        self.setSprinting(false);
        self.setShiftKeyDown(false);
        PrankSpecials.coast(self);
    }

    /** 高敏：轉頭過衝幾度。 */
    float overshoot(long now) { return oversensitive() ? (float) (Math.sin(now * 0.7 + self.getId()) * 35) : 0; }

    /** 開槍時準心隨機偏幾度（水平；上下約一半）。 */
    float aimError() {
        double spread = (oversensitive() ? 16 : 0) + (swapped() ? 20 : 0);
        return spread == 0 ? 0 : (float) ((self.getRandom().nextDouble() - 0.5) * spread);
    }
}
