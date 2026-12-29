package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.br.ReconBalloons;
import com.provinggrounds.special.entity.ReconBalloonEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiBalloon.java
 * 目的: 萬象大陸偵查氣球的 AI 行為（第 29 批）：有槍有護甲、附近平靜時順路啟動氣球站；看得到敵方氣球而且沒有敵人要對付時把它打下來。
 *   氣球站位置本來就標在所有人的大地圖上；氣球要在視野內、沒被擋住才會打。
 */
final class AiBalloon {

    private static final double WALK = 48, SHOOT = 120;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private BlockPos station;
    private long nextSearch, giveUpAt, nextUse;
    @Nullable private ReconBalloonEntity seen;
    private long seenSince, shootUntil, nextShoot;
    /** 已經抬頭找過的氣球（實體編號）與這次找到什麼時候為止。 */
    private int glanced = -1;
    private long glanceUntil;

    AiBalloon(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    private boolean quiet() {
        return brain.senses.alert == null && !brain.closeThreat()
            && brain.senses.contacts.values().stream().noneMatch(c -> brain.now - c.seenTick < 100);
    }

    /** 走去啟動氣球站。回傳 true = 這 tick 在做這件事。 */
    boolean tickUse() {
        long now = brain.now;
        if (now < nextUse || brain.unarmed() || self.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty() || !quiet()) return false;
        if (station == null) {
            if (now < nextSearch) return false;
            nextSearch = now + 60 + self.getRandom().nextInt(40);
            station = ReconBalloons.nearestReady(self.position(), WALK);
            giveUpAt = now + 500;
        }
        BlockPos at = station;
        if (at == null) return false;
        Vec3 c = Vec3.atBottomCenterOf(at);
        if (now > giveUpAt || !ReconBalloons.ready(at) || !brain.zoneAllows(c)) {
            station = null;
            nextUse = now + 400;
            return false;
        }
        if (self.getEyePosition().distanceToSqr(Vec3.atCenterOf(at)) > 2.8 * 2.8) {
            brain.travel(c, 1.6);
            return true;
        }
        brain.nav.stop();
        brain.holdStill();
        brain.lookAt(Vec3.atCenterOf(at));
        if (brain.angleTo(Vec3.atCenterOf(at)) > 15) return true;
        self.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        ReconBalloons.use(self, at);
        station = null;
        nextUse = now + 1200;
        return true;
    }

    /** 打看得到的敵方氣球。 */
    boolean tickShoot() {
        long now = brain.now;
        if (now < nextShoot || brain.unarmed() || !quiet()) {
            seen = null;
            return false;
        }
        ReconBalloonEntity target = null;
        for (ReconBalloonEntity e : ReconBalloons.hostileTo(self)) {
            Vec3 mid = e.getBoundingBox().getCenter();
            if (mid.distanceToSqr(self.getEyePosition()) > SHOOT * SHOOT || !brain.senses.inView(mid) || !brain.senses.canSee(self.getEyePosition(), mid)) continue;
            target = e;
            break;
        }
        if (target == null) {
            seen = null;
            return glance();
        }
        if (seen != target) { // 剛看到：先抬頭看清楚
            seen = target;
            seenSince = now;
            shootUntil = now + 240;
        }
        if (now > shootUntil) { // 打了 12 秒還沒下來：先做別的事
            nextShoot = now + 200;
            return false;
        }
        Vec3 mid = target.getBoundingBox().getCenter();
        brain.nav.stop();
        brain.holdStill();
        brain.lookAt(mid);
        return now - seenSince < 15 || brain.combat.fireAtPoint(mid);
    }

    /**
     * 大地圖會對所有人標出哪一座站的氣球升空了，所以平靜的 AI 會朝那個方向抬頭看一眼（每顆氣球只看一次、約 1 秒）；
     * 看到了才會打，被擋住就算了。
     */
    private boolean glance() {
        for (ReconBalloonEntity e : ReconBalloons.hostileTo(self)) {
            Vec3 mid = e.getBoundingBox().getCenter();
            if (mid.distanceToSqr(self.getEyePosition()) > SHOOT * SHOOT || e.tickCount < 160) continue; // 還沒升高：等一下再看
            if (glanced != e.getId()) {
                glanced = e.getId();
                glanceUntil = brain.now + 25;
            }
            if (brain.now >= glanceUntil) continue;
            brain.nav.stop();
            brain.holdStill();
            brain.lookAt(mid);
            return true;
        }
        return false;
    }
}
