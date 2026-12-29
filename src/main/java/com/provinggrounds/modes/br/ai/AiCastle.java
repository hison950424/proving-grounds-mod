package com.provinggrounds.modes.br.ai;

import com.provinggrounds.data.BRMapPresets;
import com.provinggrounds.data.CastleRoutes;
import com.provinggrounds.modes.br.CastleMechanisms;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiCastle.java
 * 目的: 山吹城（機關城）的 AI 走法：目標在另一個區塊時，先走到橋、淺灘、山道或城門（CastleRoutes 依機關目前開或關選路），
 *   開局就關著的機關走到機關台拉開。機關狀態本來就標在所有人的大地圖上，這裡不碰敵人資訊。
 */
final class AiCastle {

    private final AiPlayer self;
    @Nullable private CastleRoutes.Step step;
    private Vec3 forGoal = Vec3.ZERO;
    private long nextCheck, nextPull;
    /** 正在通道口等機關打開（呼叫端要當成刻意停留）。 */
    boolean waiting;

    AiCastle(AiPlayer self) { this.self = self; }

    /** 要先去的中繼點；不需要就回 null。每 tick 可呼叫，內部每 10 tick 重算一次。 */
    @Nullable
    Vec3 via(Vec3 goal, long now) {
        waiting = false;
        BRMapPresets.Preset p = CastleMechanisms.preset();
        if (p == null || self.level() != self.getServer().overworld()) return null;
        int cx = CastleMechanisms.centerX(), cz = CastleMechanisms.centerZ();
        if (now >= nextCheck || forGoal.distanceToSqr(goal) > 9) {
            nextCheck = now + 10;
            forGoal = goal;
            step = CastleRoutes.next(p, self.getX() - 0.5 - cx, self.getY(), self.getZ() - 0.5 - cz, goal.x - 0.5 - cx, goal.z - 0.5 - cz,
                CastleMechanisms::routeCost);
        }
        if (step == null) return null;
        Vec3 at = new Vec3(cx + step.x(), step.y(), cz + step.z());
        if (step.mechanism() == CastleRoutes.FORD || !step.entering() || CastleMechanisms.passable(step.mechanism())) return at;
        // 站在關著的通道口
        BlockPos console = CastleMechanisms.console(step.mechanism(), self.position());
        if (console == null) return at;
        Vec3 c = Vec3.atBottomCenterOf(console);
        if (!CastleMechanisms.sealed(step.mechanism())) {
            waiting = true;
            return self.position();
        }
        if (self.position().distanceToSqr(c) <= 3.0 * 3.0) {
            waiting = true;
            if (now >= nextPull) {
                nextPull = now + 40;
                self.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                CastleMechanisms.use(self, console);
            }
            return self.position();
        }
        nextCheck = Math.max(nextCheck, now + 10); // 往機關台走的這段不要因為離開通道口而改回通道口
        return c;
    }
}
