package com.provinggrounds.modes.br.ai;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.special.SpecialType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * 檔案: AiKite.java
 * 目的: 邊打邊退與換點反打。
 *   拉扯：血量低於設定 [battle_royale.ai] kite_hp_threshold_ratio（預設 50%）且有藥時，盯著敵人頭部持續開火、
 *         往後方／側方退到擋得住視線的掩體；完全躲好後把血補滿，再換一個角度（繞側翼、另一側掩體）打回去。
 *   撤離：同時被兩個以上方向打中，或隊友陣亡只剩自己面對多人時，在敵我之間放煙幕／雪牆／毒氣，邊打邊脫離戰場。
 */
final class AiKite implements IAiTacticalModule {

    private enum Phase { NONE, RETREAT, HEAL, REPEEK, FLEE }

    /** 雙人模式提早拉扯的幅度。 */
    private static final double DUO_BONUS = 0.10;

    private final AiBrain brain;
    private final AiPlayer self;
    private Phase phase = Phase.NONE;
    private long until, nextKite, nextFlee;
    @Nullable private Vec3 cover;
    @Nullable private Vec3 flank;
    private Vec3 enemy = Vec3.ZERO;
    /** 撤退前自己相對敵人的方位（反打時避開同一個角度）。 */
    private double bearing;
    private boolean smokePending;
    /** 撤退掩體自己的分幀搜尋進度（不跟一般搜尋互相蓋掉）。 */
    private final AiSupport.CoverScan scan = new AiSupport.CoverScan();

    @Override
    public boolean canExecute(Context ctx) { return wants(ctx.target()); }

    @Override
    public boolean tickExecute(Context ctx) { return tick(ctx.target()); }

    /** 被換掉：結束這一輪拉扯／撤離。 */
    @Override
    public void onAbort(Context ctx) {
        if (phase == Phase.NONE) return;
        if (phase == Phase.FLEE) nextFlee = ctx.now() + 100;
        smokePending = false;
        end(ctx.now(), 40);
        brain.nav.stop();
    }

    AiKite(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    static double threshold() {
        try {
            return PGConfig.SERVER.brAiKiteHpRatio.get();
        } catch (IllegalStateException e) {
            return 0.5;
        }
    }

    String describe() {
        return switch (phase) {
            case RETREAT -> "邊打邊退";
            case HEAL -> "掩體補血";
            case REPEEK -> "換角度反打";
            case FLEE -> "脫離戰場";
            case NONE -> "交火";
        };
    }

    boolean fleeing() { return phase == Phase.FLEE; }

    /** 拉扯或脫離戰場進行中。 */
    boolean active() { return phase != Phase.NONE; }

    /** 仲裁器用：現在是否該進入撤退狀態（進行中，或條件剛成立）。 */
    boolean wants(@Nullable AiSenses.Contact target) {
        if (phase != Phase.NONE) return true;
        long now = brain.now;
        boolean visible = target != null && target.visible;
        if (now >= nextFlee && ((visible && outnumbered()) || exposedAlone())) return true;
        double ratio = threshold() + (brain.mode() == SquadMode.DUO ? DUO_BONUS : 0);
        return visible && now >= nextKite && self.getHealth() < self.getMaxHealth() * ratio && AiItems.countMedical(self) > 0
            && brain.combat.bestGunSlot(20) >= 0;
    }

    boolean tick(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        boolean visible = target != null && target.visible;
        if (target != null) enemy = target.predicted(now);
        if (phase != Phase.FLEE && now >= nextFlee && ((visible && outnumbered()) || exposedAlone())) startFlee(now);
        switch (phase) {
            case NONE -> {
                double ratio = threshold() + (brain.mode() == SquadMode.DUO ? DUO_BONUS : 0);
                if (!visible || now < nextKite || self.getHealth() >= self.getMaxHealth() * ratio
                    || AiItems.countMedical(self) == 0 || brain.combat.bestGunSlot(self.position().distanceTo(enemy)) < 0) return false;
                cover = retreatCover();
                if (cover == null) { // 沒有掩體：交給一般的下煙補血／打到底
                    if (!scan.pending()) nextKite = now + 40; // 還在分幀找的話下一 tick 再看
                    return false;
                }
                bearing = Math.atan2(self.getZ() - enemy.z, self.getX() - enemy.x);
                phase = Phase.RETREAT;
                until = now + 140;
                markDanger(now);
                brain.combat.dropCover();
                brain.nav.stop();
                return tickRetreat(target);
            }
            case RETREAT -> {
                return tickRetreat(target);
            }
            case HEAL -> { // 打藥本身由 AiSupport 進行，走到這裡代表一輪打完或被打斷
                if (visible) {
                    end(now, 40);
                    return false;
                }
                if (self.getHealth() < self.getMaxHealth() * 0.95f && now < until && brain.support.startKiteHeal()) return true;
                phase = Phase.REPEEK;
                until = now + 140;
                flank = flankSpot();
                brain.combat.avoidBearing(bearing, now + 200);
                brain.nav.stop();
                return true;
            }
            case REPEEK -> {
                if (visible || flank == null || now > until || brain.nav.failed()) {
                    end(now, 60);
                    return false;
                }
                int gun = brain.combat.bestGunSlot(20);
                if (gun >= 0) brain.select(gun, AiBrain.Prio.COMBAT);
                boolean arrived = brain.walkTo(flank, 1.5);
                brain.sprint = false;
                brain.lookAt(enemy.add(0, 1.5, 0));
                if (arrived) end(now, 60);
                return true;
            }
            case FLEE -> {
                return tickFlee(target);
            }
        }
        return false;
    }

    private void end(long now, int cooldown) {
        phase = Phase.NONE;
        nextKite = now + cooldown;
        cover = null;
        flank = null;
    }

    private boolean tickRetreat(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        Vec3 spot = cover;
        if (spot == null || now > until || brain.nav.failed()) {
            end(now, 60);
            return false;
        }
        boolean arrived = brain.walkTo(spot, 0.6);
        brain.sprint = false;
        if (target != null && target.visible) brain.combat.suppress(target); // 邊退邊壓制
        else brain.lookAt(enemy.add(0, 1.5, 0));
        if ((arrived || self.position().distanceToSqr(spot) < 1) && (target == null || !target.visible)) {
            brain.nav.stop();
            if (brain.support.startKiteHeal()) {
                phase = Phase.HEAL;
                until = now + 500;
            } else {
                end(now, 100);
            }
        } else if (arrived) { // 到了還看得到：這個掩體沒用
            Vec3 better = retreatCover();
            if (!scan.pending()) cover = better;
        }
        return true;
    }

    /** 敵人打不到、而且不會更靠近敵人的掩體。 */
    @Nullable
    private Vec3 retreatCover() {
        double mine = self.position().distanceTo(enemy);
        return brain.support.findCover(scan, enemy, mine - 2);
    }

    /** 換到跟剛才差 60 度以上的位置。 */
    private Vec3 flankSpot() {
        double dist = Mth.clamp(self.position().distanceTo(enemy), 10, 30);
        double side = self.getRandom().nextBoolean() ? 1 : -1;
        double a = bearing + side * Math.PI / 3;
        double x = enemy.x + Math.cos(a) * dist, z = enemy.z + Math.sin(a) * dist;
        Vec3 safe = brain.zoneClamp(new Vec3(x, self.getY(), z));
        x = safe.x;
        z = safe.z;
        var p = AiNavigator.standPos(self.serverLevel(), x, self.getY(), z);
        return p != null ? Vec3.atBottomCenterOf(p) : new Vec3(x, self.getY(), z);
    }

    /** 兩個以上不同方向的火力打到自己，或隊友陣亡後只剩一人對兩人以上。 */
    private boolean outnumbered() {
        long now = brain.now;
        var hits = brain.senses.hits;
        for (int i = 0; i < hits.size(); i++) {
            for (int j = i + 1; j < hits.size(); j++) {
                if (now - hits.get(i).tick() < 60 && now - hits.get(j).tick() < 60 && hits.get(i).dir().dot(hits.get(j).dir()) < 0.6) return true;
            }
        }
        BattleRoyaleMode br = BattleRoyaleMode.get();
        long enemies = brain.senses.contacts.values().stream().filter(c -> now - c.seenTick < 100 && !c.rough
            && c.pos.distanceToSqr(self.position()) < 50 * 50).count();
        // 雙人在露天碰上三人以上：不硬拼
        if (brain.mode() == SquadMode.DUO && enemies >= 3 && self.serverLevel().canSeeSky(self.blockPosition().above())) return true;
        if (enemies < 2) return false;
        int standing = 0, dead = 0;
        for (var p : self.serverLevel().players()) {
            if (!com.provinggrounds.core.TeamManager.get().isSameTeam(p.getUUID(), self.getUUID()) || p == self
                || !br.isParticipant(p.getUUID())) continue;
            if (!br.isAliveParticipant(p.getUUID())) dead++;
            else if (!br.isDowned(p.getUUID())) standing++;
        }
        return dead > 0 && standing == 0;
    }

    /** 獨狼挨打時血量低於 65% 或附近有兩個以上敵人：立刻脫離。 */
    private boolean exposedAlone() {
        if (brain.mode() != SquadMode.SOLO || brain.senses.hits.isEmpty()) return false;
        long enemies = brain.senses.contacts.values().stream().filter(c -> brain.now - c.seenTick < 100 && !c.rough
            && c.pos.distanceToSqr(self.position()) < 50 * 50).count();
        return enemies >= 2 || self.getHealth() < self.getMaxHealth() * 0.65f;
    }

    /** 撤退時把交戰中心記成熱區。 */
    private void markDanger(long now) {
        Vec3 center = enemy.equals(Vec3.ZERO) ? self.position() : self.position().lerp(enemy, 0.5);
        TeamBlackboard.of(self.getUUID()).dangers.add(center, now);
    }

    private void startFlee(long now) {
        markDanger(now);
        phase = Phase.FLEE;
        until = now + 160;
        smokePending = true;
        brain.combat.dropCover();
        brain.nav.stop();
    }

    private boolean tickFlee(@Nullable AiSenses.Contact target) {
        long now = brain.now;
        if (now > until) {
            nextFlee = now + 300;
            end(now, 40);
            return false;
        }
        Vec3 away = new Vec3(self.getX() - enemy.x, 0, self.getZ() - enemy.z);
        away = away.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : away.normalize();
        TeamBlackboard squad = TeamBlackboard.of(self.getUUID());
        // 一次一人放煙：隊友剛丟過就先開火掩護
        boolean mateJustSmoked = now - squad.lastSmoke < 60 && !self.getUUID().equals(squad.lastSmoker);
        if (smokePending && !mateJustSmoked) { // 敵我之間放東西切斷視線
            smokePending = false;
            squad.lastSmoke = now;
            squad.lastSmoker = self.getUUID();
            Vec3 between = self.position().lerp(enemy, 0.35);
            if (!brain.support.useSpecial(Set.of(SpecialType.SMOKE_BURST, SpecialType.SNOW_WALL, SpecialType.GAS_GRENADE), between)
                && brain.combat.throwSmoke(brain.combat.selfScreen(enemy))) return true;
        }
        Circle circle = BattleRoyaleMode.get().circle();
        Vec3 dir = away;
        if (circle != null) { // 往安全區的方向偏（但不能朝著敵人跑）
            Vec3 zone = new Vec3(circle.nextX() - self.getX(), 0, circle.nextZ() - self.getZ());
            if (zone.lengthSqr() > 1 && zone.normalize().dot(away) > -0.3) dir = away.add(zone.normalize().scale(0.7)).normalize();
        }
        // 圈邊撤退：正後方出圈就改走切線或往圈內
        Vec3 goal = null;
        for (double turn : new double[] { 0, 1.2, -1.2, 1.9, -1.9, 2.6, -2.6 }) {
            Vec3 at = self.position().add(dir.yRot((float) turn).scale(14));
            if (brain.zoneSafe(at)) {
                goal = at;
                break;
            }
        }
        if (goal == null) goal = brain.zoneClamp(self.position().add(dir.scale(14)));
        brain.travelFlat(goal, 2);
        if (target != null && target.visible && target.predicted(now).distanceToSqr(self.position()) < 35 * 35
            && brain.combat.bestGunSlot(20) >= 0) {
            brain.combat.suppress(target);
            brain.sprint = false;
        }
        return true;
    }
}
