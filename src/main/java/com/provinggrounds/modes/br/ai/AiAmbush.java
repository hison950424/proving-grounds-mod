package com.provinggrounds.modes.br.ai;

import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.item.PgMeleeOps;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiAmbush.java
 * 目的: 突襲應急（落地就被打也一樣）：被敵人打中、16 格內沒有牆擋著的敵人、14 格內槍聲，立刻放下搜刮鎖定威脅。
 *   沒槍時三段反制：貼臉或被堵住 → 近戰繞圈揮擊；10 格內有槍或物資箱 → 蛇行衝過去搶；否則蛇行逃向掩體並呼叫隊友。
 *   有槍時把敵蹤交給小隊，開火交給交戰行為；只聽到槍聲時架槍朝聲源。
 */
final class AiAmbush implements IAiTacticalModule {

    private static final int HOLD = 60;
    private static final double NOTICE = 16, GUN_SOUND = 14, GRAB = 10, MELEE = 4;

    private final AiBrain brain;
    private final AiPlayer self;
    private long until, heardTick, nextReport, nextMelee, cornerSince;
    @Nullable private Vec3 threat;

    AiAmbush(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    boolean active() { return brain.now < until; }

    /** 每 tick 偵測。回傳 true = 剛發現新的威脅（要立刻重新決定戰術）。 */
    boolean sense(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        Vec3 at = null;
        if (target != null && target.visible && target.pos.distanceToSqr(self.position()) <= NOTICE * NOTICE) at = target.pos;
        if (at == null && now - brain.lastEnemyHit <= 2 && brain.senses.alert != null) {
            at = self.position().add(brain.senses.alert.dir().scale(10));
        }
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() != AISoundEventBus.Kind.GUNFIRE || h.tick() <= heardTick || now - h.tick() > 10
                || h.pos().distanceToSqr(self.position()) > GUN_SOUND * GUN_SOUND) continue;
            heardTick = h.tick();
            if (at == null) at = h.pos();
        }
        if (at == null) return false;
        boolean fresh = !active();
        threat = at;
        until = now + HOLD;
        if (now >= nextReport) { // 引導隊友夾擊
            nextReport = now + 20;
            TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
            if (target != null && target.visible) squad.report(self, target);
            squad.alert(self, at, now);
        }
        return fresh;
    }

    @Override
    public boolean canExecute(Context ctx) {
        return active() && threat != null && (ctx.target() == null || brain.combat.bestGunSlot(12) < 0);
    }

    @Override
    public boolean tickExecute(Context ctx) { return tick(ctx.target()); }

    /** 突襲威脅是感知結果，保留；清掉被堵牆角的計時。 */
    @Override
    public void onAbort(Context ctx) { cornerSince = 0; }

    /** 戰術行為：有需要接管回傳 true。 */
    boolean tick(@Nullable AiSenses.Contact target) {
        if (!active() || threat == null) return false;
        boolean armed = brain.combat.bestGunSlot(12) >= 0;
        Vec3 enemy = target != null && (target.visible || brain.now - target.seenTick < 40) ? target.predicted(brain.now) : threat;
        if (armed) {
            if (target != null) return false; // 看得到或剛看過：交給交戰行為
            int gun = brain.combat.bestGunSlot(self.position().distanceTo(enemy));
            if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
            PgGunOps.aim(self, true);
            brain.snapLook(enemy.add(0, 1.3, 0));
            brain.holdStill();
            brain.state = "突襲警戒：架槍";
            return true;
        }
        double dist = self.position().distanceTo(enemy);
        if (self.horizontalCollision) {
            if (cornerSince == 0) cornerSince = brain.now;
        } else {
            cornerSince = 0;
        }
        boolean cornered = cornerSince > 0 && brain.now - cornerSince > 12 && dist < 7;
        if (target != null && target.visible && (dist <= MELEE || cornered)) return fist(target, dist);
        if (grab(enemy)) return true;
        return flee(enemy);
    }

    /** 貼身肉搏：鎖定、繞圈側移、持續揮擊。 */
    boolean fist(AiSenses.Contact target, double dist) {
        boolean blade = self.getInventory().getItem(HotbarRules.PISTOL).is(GunCompat.MELEE);
        if (blade) brain.select(HotbarRules.PISTOL, AiBrain.Prio.COMBAT);
        Vec3 to = target.pos.subtract(self.position()).multiply(1, 0, 1);
        to = to.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : to.normalize();
        Vec3 side = new Vec3(-to.z, 0, to.x).scale((brain.now / 14) % 2 == 0 ? 1 : -1);
        brain.move = to.scale(dist > 1.8 ? 1 : 0).add(side.scale(0.7)).normalize();
        brain.snapLook(target.pos.add(target.aim));
        if (brain.now >= nextMelee && dist < 2.6) {
            Player enemy = self.level().getPlayerByUUID(target.id); // 正看著的敵人
            if (enemy != null && self.distanceToSqr(enemy) < 3.5 * 3.5) { // 本人真的在旁邊（看到的可能是分身）
                if (blade) {
                    PgMeleeOps.swing(self, enemy);
                } else {
                    self.attack(enemy);
                    self.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                }
            }
            nextMelee = brain.now + 12;
        }
        brain.holdStill();
        brain.state = "[落地無槍: 貼身肉搏]";
        return true;
    }

    /** 10 格內看得到的槍或物資箱：蛇行衝過去搶。 */
    private boolean grab(Vec3 enemy) {
        ItemEntity gun = null;
        for (ItemEntity e : self.level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(GRAB, 4, GRAB), ItemEntity::isAlive)) {
            if (!AiItems.isGun(e.getItem()) || !AiLoot.wants(self, e.getItem()) || brain.board.banned(e.getUUID(), brain.now)
                || !brain.senses.canSee(self.getEyePosition(), e.position().add(0, 0.25, 0))) continue;
            if (gun == null || e.distanceToSqr(self) < gun.distanceToSqr(self)) gun = e;
        }
        if (gun != null) {
            brain.loot.rushGround(gun);
        } else if (brain.loot.target() == null || brain.loot.target().distSqr(self.blockPosition()) > GRAB * GRAB) {
            MapRegistry.BRMap map = BattleRoyaleMode.get().getMap();
            BlockPos best = null;
            if (map != null) {
                for (BlockPos p : map.lootPoints) {
                    double d = p.distSqr(self.blockPosition());
                    if (d > GRAB * GRAB || (best != null && d >= best.distSqr(self.blockPosition())) || !self.level().isLoaded(p)
                        || !(self.level().getBlockState(p).getBlock() instanceof CrateBlock)
                        || !brain.senses.canSee(self.getEyePosition(), Vec3.atCenterOf(p).add(0, 0.6, 0))) continue;
                    best = p;
                }
            }
            if (best == null || !brain.loot.assign(best)) return false;
        }
        if (!brain.loot.tick(false)) return false;
        zigzag(enemy);
        brain.state = "[落地無槍: 搶槍]";
        return true;
    }

    /** 背離槍線蛇行衝向掩體。 */
    private boolean flee(Vec3 enemy) {
        brain.loot.interrupt();
        if (brain.support.moveToCover(enemy)) {
            zigzag(enemy);
        } else if (!brain.support.hasCover()) {
            Vec3 away = self.position().subtract(enemy).multiply(1, 0, 1);
            away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
            brain.travelFlat(brain.zoneClamp(self.position().add(away.scale(14))), 2);
            zigzag(enemy);
        } else { // 躲到掩體了：讓搜刮行為進屋找槍
            return false;
        }
        brain.acceptRefusal();
        brain.state = "[落地無槍: 逃逸]";
        return true;
    }

    /** 衝刺中不規則左右變向（保持大致朝前，才跑得起來）。撤退狀態中的蛇行由微操層做，這裡不重複。 */
    private void zigzag(Vec3 enemy) {
        brain.forceRun();
        if (brain.arbitrator.retreating() || brain.move.lengthSqr() < 0.01 || brain.nav.stairFooting()
            || self.position().distanceToSqr(enemy) > 40 * 40) return;
        Vec3 m = brain.move.normalize();
        long phase = (brain.now + self.getId()) / 7;
        double swing = (phase * 31 % 5 < 2 ? -0.45 : 0.45) * (phase % 2 == 0 ? 1 : -1);
        brain.move = m.add(new Vec3(-m.z, 0, m.x).scale(swing)).normalize();
    }
}
