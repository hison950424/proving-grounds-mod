package com.provinggrounds.modes.br.ai;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: AiSuppression.java
 * 目的: 子彈掠過與消音冷槍的反應。
 *   沒消音：知道大概方位（±20 度），立刻放下搜刮找掩體、轉頭搜索。
 *   消音且 15 格外、不在視野裡：只知道被打（迷惘），蛇行衝向掩體再大幅度左右張望；不會拿到攻擊者座標。
 *   同一人連續消音命中 3 發以上，才把方向縮小到 ±25 度。
 */
final class AiSuppression implements IAiTacticalModule {

    static final double CONFUSE_RANGE = 15;

    private final AiBrain brain;
    private final AiPlayer self;
    private long confusedUntil, confusedSince, lockedUntil, lastTrigger;
    private float baseYaw;
    @Nullable private Vec3 retreat;
    @Nullable private UUID counting;
    private int silencedHits;
    private long lastHitTick;

    AiSuppression(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }


    /** 已經鎖定攻擊者：解除迷惘。 */
    void clear() { confusedUntil = 0; }

    boolean confused() { return brain.now < confusedUntil; }

    /** 迷惘時猜的威脅方向（隨便挑的一邊，不是敵人位置）。 */
    Vec3 guess() { return retreat != null ? retreat : self.position().add(20, 0, 0); }

    /** 這個攻擊者是不是「看不到來源的消音冷槍」。 */
    boolean hidden(ServerPlayer shooter, boolean silenced) {
        return silenced && shooter.distanceTo(self) > CONFUSE_RANGE && !brain.senses.sees(shooter.getUUID());
    }

    /** 子彈掠過（flight = 子彈飛行方向）。 */
    void whiz(ServerPlayer shooter, boolean silenced, Vec3 flight) {
        long now = self.level().getServer().getTickCount();
        if (brain.senses.sees(shooter.getUUID())) return;
        if (hidden(shooter, silenced)) confuse(now);
        else brain.senses.alertFrom(flight.scale(-1), 20, now);
    }

    /** 中彈。回傳 true = 消音冷槍，方向已由這裡處理（不要再寫入真實方向）。 */
    boolean hit(ServerPlayer shooter, boolean silenced) {
        long now = self.level().getServer().getTickCount();
        if (!hidden(shooter, silenced)) return false;
        if (!shooter.getUUID().equals(counting) || now - lastHitTick > 100) {
            counting = shooter.getUUID();
            silencedHits = 0;
        }
        if (now != lastHitTick) silencedHits++;
        lastHitTick = now;
        if (silencedHits >= 3) { // 彈道夠多：逐步鎖出大概方向
            brain.senses.alertFrom(shooter.position().subtract(self.position()), 25, now);
            lockedUntil = now + 60;
            confusedUntil = 0;
        } else {
            confuse(now);
        }
        return true;
    }

    private void confuse(long now) {
        if (now < lockedUntil || now - lastTrigger < 10) return;
        lastTrigger = now;
        if (now >= confusedUntil) {
            confusedSince = now;
            baseYaw = self.getYRot();
            double a = self.getRandom().nextDouble() * Math.PI * 2; // 不知道敵人在哪：隨便挑一邊找掩體
            retreat = self.position().add(Math.cos(a) * 20, 0, Math.sin(a) * 20);
        }
        confusedUntil = now + 80;
    }

    @Override
    public boolean canExecute(Context ctx) { return confused() && (ctx.target() == null || !ctx.target().visible); }

    @Override
    public boolean tickExecute(Context ctx) { return tick(ctx.target()); }

    /** 迷惘時間與猜測方向是感知結果，保留；這裡沒有私有的執行暫存。 */
    @Override
    public void onAbort(Context ctx) { }

    /** 迷惘求生。看得到敵人或沒在迷惘回傳 false。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (now >= confusedUntil || (target != null && target.visible)) return false;
        Vec3 from = retreat != null ? retreat : self.position().add(20, 0, 0);
        if (now - confusedSince < 3 && self.getHealth() < self.getMaxHealth() * 0.6f) {
            brain.combat.throwSmoke(brain.combat.selfScreen(null));
        }
        boolean moving = brain.support.moveToCover(from);
        if (!moving && !brain.support.hasCover()) {
            Vec3 away = self.position().subtract(from).multiply(1, 0, 1).normalize();
            brain.travelFlat(brain.zoneClamp(self.position().add(away.scale(12))), 2);
            moving = true;
        }
        brain.acceptRefusal();
        if (moving && now - confusedSince < 25) { // 先全速蛇行
            brain.forceRun();
            Vec3 m = brain.move.lengthSqr() < 0.01 ? Vec3.ZERO : brain.move.normalize();
            double swing = (now / 6) % 2 == 0 ? 0.45 : -0.45;
            if (m != Vec3.ZERO) brain.move = m.add(new Vec3(-m.z, 0, m.x).scale(swing)).normalize();
        } else { // 左右大幅度張望找槍線
            double phase = Math.sin((now - confusedSince) * 0.18);
            float turn = (float) (phase * (75 + 45 * Math.abs(phase)));
            brain.look(Mth.wrapDegrees(baseYaw + turn), 0);
        }
        brain.state = "[受擊: 消音迷惘掃視中]";
        return true;
    }
}
