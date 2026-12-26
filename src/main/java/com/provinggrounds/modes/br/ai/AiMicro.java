package com.provinggrounds.modes.br.ai;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * 檔案: AiMicro.java
 * 目的: 微操副層。主狀態決定「去哪裡、打誰」之後，每 tick 在上面疊加身體動作：蛇行撤退、換彈規避、
 *   近戰弧形繞背與瞬蹲、閃身騙槍。這裡只改這一 tick 的移動方向與蹲跳，不改目的地、路徑或主狀態。
 *   秒切副武（AiCombat）與破窗突入（AiPlaybook）在各自的地方執行，只回報到這裡給監控器顯示。
 */
final class AiMicro {

    private final AiBrain brain;
    private final SideSwitch swReload = new SideSwitch(5);
    private final AiPlayer self;

    private String note = "";
    private long noteTick = -1000;
    // 閃身騙槍
    private Vec3 jiggleDir = Vec3.ZERO;
    private long jiggleStart, jiggleUntil, nextJiggle;
    // 弧形繞背
    private int side = 1;
    private long nextFlip, nextCrouch, crouchUntil, heardGrenade;

    /** 閃身露出去的時間（tick）；小於 0.25 秒。 */
    private static final int PEEK_TICKS = 4;

    AiMicro(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    void note(String text) {
        note = text;
        noteTick = brain.now;
    }

    /** 監控器文字。 */
    String label() { return brain.now - noteTick <= 10 ? note : "無"; }

    /** 戰鬥中跟隊友疊在一起時往側邊推開（掩體躲藏／探頭、扶人時不推）。 */
    private void spacing() {
        long now = brain.now;
        double min = AiConfig.spacingDistance();
        if (min <= 0 || brain.arbitrator.actedAt != now || brain.combat.throwing() || self.isUsingItem() || brain.nav.stairFooting()
            || brain.nav.forceYaw != null || (brain.arbitrator.state == AiArbitrator.State.COVER && brain.combat.coverHolding())
            || brain.arbitrator.retreating() // 撤退中不推，免得被擠離路線
            || com.provinggrounds.modes.BattleRoyaleMode.get().reviveTargetOf(self.getUUID()) != null
            || brain.antiSniper.active() // 躲狙中不被隊友間距推出掩體（S4）
            || narrowPassage()) return;
        for (AiPlayer m : TeamBlackboard.mates(self)) {
            if (m == self || m.distanceToSqr(self) >= min * min || com.provinggrounds.modes.BattleRoyaleMode.get().isDowned(m.getUUID())) continue;
            Vec3 away = self.position().subtract(m.position()).multiply(1, 0, 1);
            away = away.lengthSqr() < 0.01 ? new Vec3(self.getId() % 2 == 0 ? 1 : -1, 0, 0) : away.normalize();
            Vec3 want = brain.move.lengthSqr() > 0.01 ? brain.move.normalize().add(away.scale(0.5)) : away.scale(0.6);
            steer(want);
            return;
        }
    }

    /** 窄通道：前進方向的左右兩側 1.5 格內都有實心牆（側推只會把人推到牆上）。 */
    private boolean narrowPassage() {
        Vec3 ahead = brain.move.lengthSqr() > 0.01 ? brain.move.normalize()
            : Vec3.directionFromRotation(0, self.getYRot());
        Vec3 side = new Vec3(-ahead.z, 0, ahead.x).normalize();
        return wallWithin(side) && wallWithin(side.scale(-1));
    }

    private boolean wallWithin(Vec3 dir) {
        var level = self.serverLevel();
        for (double d = 0.5; d <= 1.5; d += 0.5) {
            var p = net.minecraft.core.BlockPos.containing(self.getX() + dir.x * d, self.getY() + 1.2, self.getZ() + dir.z * d);
            if (level.getBlockState(p).isCollisionShapeFullBlock(level, p)) return true;
        }
        return false;
    }

    void apply(@Nullable AiSenses.Contact target) {
        if (brain.precisionStep) return; // 正在踩進掩體：不改移動方向
        spacing();
        if (!AiConfig.microEnabled()) return;
        long now = brain.now;
        boolean retreating = brain.arbitrator.retreating() && brain.support.isHealing();
        if (brain.arbitrator.actedAt != now && !retreating) return;
        if (brain.combat.throwing() || self.isUsingItem() || brain.nav.forceYaw != null || brain.nav.breaking != null
            || brain.nav.stairFooting()) return;
        boolean moving = brain.move.lengthSqr() > 0.01;

        // 撤退：衝刺＋不規則蛇行
        if (brain.arbitrator.retreating()) {
            if (!moving) return;
            long phase = (now + self.getId()) / 6;
            double swing = (phase * 31 % 5 < 2 ? -0.45 : 0.45) * (phase % 2 == 0 ? 1 : -1);
            Vec3 m = brain.move.normalize();
            if (steer(m.add(new Vec3(-m.z, 0, m.x).scale(swing)))) {
                brain.forceRun();
                note("蛇行撤退");
            }
            return;
        }

        // 掩體循環的躲藏／探頭中：位置歸掩體控制，這裡最多原地瞬蹲
        boolean inCover = brain.arbitrator.state != AiArbitrator.State.PUSH && brain.combat.coverHolding();

        // 掩體架點時聽到近處拉插銷：換一側探頭
        for (AiHearing.Heard h : brain.hearing.recent()) {
            if (h.kind() == AISoundEventBus.Kind.THROW && h.tick() > heardGrenade && now - h.tick() < 10
                && h.pos().distanceToSqr(self.position()) < 12 * 12) {
                heardGrenade = h.tick();
                brain.combat.requestSwap();
            }
        }
        if (target == null) return;
        double dist = self.position().distanceTo(target.pos);
        ItemStack held = self.getMainHandItem();
        boolean reloading = AiItems.isGun(held) && TaczBot.isReloading(self);

        // 換彈規避：近距離被正面盯著就蛇行；躲好了就蹲低換
        if (reloading) {
            if (target.visible && !target.facingAway && dist <= AiConfig.reloadSwapRange() && brain.combat.coverPosition() == null) {
                if (steer(perpendicular(target.pos).scale(swReload.sign(now, brain.self.getRandom())))) note("換彈蛇行");
            } else if (!target.visible && brain.combat.coverPosition() != null && !moving) {
                brain.wantCrouch = true;
                note("掩體低頭換彈");
            }
            return;
        }

        // 近戰弧形繞背＋瞬蹲
        boolean armed = AiItems.isGun(held) || held.is(GunCompat.MELEE) && self.getInventory().selected == HotbarRules.PISTOL;
        if (target.visible && armed && dist <= AiConfig.closeArcRange() && inCover) {
            crouchNow(now);
            note("掩體瞬蹲");
            return;
        }
        if (target.visible && armed && dist <= AiConfig.closeArcRange()) {
            if (now >= nextFlip) { // 大角度單向繞一段，偶爾反向
                if (self.getRandom().nextInt(3) != 0) side = -side;
                nextFlip = now + 12 + self.getRandom().nextInt(13);
            }
            Vec3 to = target.pos.subtract(self.position()).multiply(1, 0, 1).normalize();
            Vec3 across = new Vec3(-to.z, 0, to.x).scale(side);
            Vec3 want;
            if (moving && brain.move == brain.nav.move) { // 正在走路線：保持前進，只加側移
                want = brain.move.normalize().add(across.scale(0.6));
            } else {
                double radial = held.is(GunCompat.MELEE) ? (dist > 1.8 ? 0.8 : 0) : dist > 5 ? 0.35 : dist < 3 ? -0.35 : 0;
                want = across.add(to.scale(radial));
            }
            if (!steer(want)) side = -side;
            crouchNow(now);
            note("近戰繞背");
            return;
        }

        if (!inCover && !brain.antiSniper.active()) jiggle(target, dist, moving); // 躲狙中不閃身騙槍（S4）
    }

    /** 瞬蹲 0.4～0.6 秒，間隔 1.5～2.5 秒（0.88.19 放慢：原 0.2～0.35 秒、間隔 0.6～1.3 秒會像連按）。 */
    private void crouchNow(long now) {
        if (now >= nextCrouch) {
            crouchUntil = now + 8 + self.getRandom().nextInt(5);
            nextCrouch = now + 30 + self.getRandom().nextInt(21);
        }
        brain.wantCombatDodgeCrouch = AiConfig.crouchSpam() && now < crouchUntil;
    }

    /** 閃身騙槍：對方架著這個轉角時，露肩看一眼立刻縮回（看到就刷新他的位置），之後才正式探頭。 */
    private void jiggle(AiSenses.Contact target, double dist, boolean moving) {
        long now = brain.now;
        if (now < jiggleUntil) {
            boolean out = now - jiggleStart < PEEK_TICKS;
            brain.move = out ? jiggleDir : jiggleDir.scale(-1);
            brain.wantCrouch = false;
            note("閃身騙槍");
            return;
        }
        AiArbitrator.State state = brain.arbitrator.state;
        long age = now - target.seenTick;
        if (now < nextJiggle || (state != AiArbitrator.State.COVER && state != AiArbitrator.State.SEARCH) || target.visible
            || target.rough || target.facingAway || age < 10 || age > 80 || dist < 5 || dist > 25 || moving || !brain.covered()) return;
        nextJiggle = now + 100;
        if (self.getRandom().nextDouble() >= AiConfig.jiggleChance()) return;
        Vec3 across = perpendicular(target.pos);
        Vec3 aim = target.pos.add(target.aim);
        for (int s : new int[] { 1, -1 }) {
            Vec3 dir = across.scale(s);
            // 往這一側挪 0.8 格看得到才有騙槍的意義
            if (brain.senses.canSee(self.getEyePosition().add(dir.scale(0.8)), aim) && brain.zoneSafe(self.position().add(dir))) {
                jiggleDir = dir;
                jiggleStart = now;
                jiggleUntil = now + PEEK_TICKS * 2;
                if (self.hurtTime <= 0 && self.tickCount - self.getLastHurtByMobTimestamp() > 20 && self.getRandom().nextInt(4) == 0) brain.jump = true;
                brain.move = dir;
                note("閃身騙槍");
                return;
            }
        }
    }

    private Vec3 perpendicular(Vec3 target) {
        Vec3 to = target.subtract(self.position()).multiply(1, 0, 1);
        to = to.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : to.normalize();
        return new Vec3(-to.z, 0, to.x);
    }

    /** 改這一 tick 的移動方向；會走出安全區就不改。 */
    private boolean steer(Vec3 want) {
        if (want.lengthSqr() < 0.01) return false;
        Vec3 m = want.normalize();
        if (!brain.zoneSafe(self.position().add(m.scale(1.5)))) return false;
        brain.move = m;
        return true;
    }
}
