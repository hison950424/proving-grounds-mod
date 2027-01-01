package com.provinggrounds.modes.br.ai;

import com.provinggrounds.special.NewSpecials;
import com.provinggrounds.special.PlanGSpecials;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialPreviewSpec;
import com.provinggrounds.special.SpecialSlot;
import com.provinggrounds.special.SpecialType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * 檔案: AiGadgets.java
 * 目的: AI 使用特殊道具的判斷：投擲類照拋物線抬高角度、範圍效果會波及自己或隊友就不用、
 *       撤退時的脫身道具（DASH、彈簧鞋、斗篷、靜音靴、分身、回溯點、穿牆術）與被困時開牆。
 * 執行者：伺服器。AiSupport.useSpecial 施放前問 pitch／safe；AiArbitrator 撤退時呼叫 tryEscape；AiBreach 被困時呼叫 tryTunnelOut。
 */
final class AiGadgets {

    /** 投擲物每 tick 的重力（與手榴彈同，core/ThrowPhysics）。 */
    private static final double GRAVITY = com.provinggrounds.core.ThrowPhysics.GRAVITY;
    /** 穿牆術：牆要在這個距離內、厚度上限（同 PlanGSpecials.tunnel）。 */
    private static final double TUNNEL_NEAR = 2.8, TUNNEL_THICK = 12;
    /** 通道只開 8 秒：最多花這麼久穿過去。 */
    private static final int TUNNEL_TICKS = 100;
    private static final double DASH_DISTANCE = 10, SPRING_DISTANCE = 6;

    private final AiBrain brain;
    private final AiPlayer self;
    @Nullable private Vec3 tunnelExit;
    private long tunnelUntil, nextEscape;

    AiGadgets(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    // ── 規則（純函式） ───────────────────────────────────────────────────────

    /** 會依重力下墜、需要抬高角度的投擲道具。 */
    static boolean lobbed(SpecialType type) {
        return SpecialPreviewSpec.grenadeFlight(type);
    }

    /**
     * 丟出類特殊道具出手時的速度＝視線方向×初速再往上加 0.08（ThrowPhysics.velocity，AI 一律高拋）。
     * 回傳要把視線抬到幾度（弧度，往上為正），讓整個速度向量剛好是打到目標所需的仰角。
     */
    static double launchAngle(double h, double dy) {
        double s = com.provinggrounds.core.ThrowPhysics.HIGH_SPEED, lift = 0.08;
        double phi = AiBallistics.angle(h, dy, s, GRAVITY);
        for (int i = 0; i < 6; i++) { // 不動點迭代：實際速度大小與仰角都會被上抬量改變
            double vx = s * Math.cos(phi), vy = s * Math.sin(phi) + lift;
            double need = AiBallistics.angle(h, dy, Math.sqrt(vx * vx + vy * vy), GRAVITY);
            phi += need - Math.atan2(vy, vx);
        }
        return phi;
    }

    /** 瞄向水平 h 格、高低差 dy 的俯仰角（度，往上為負）；投擲類照初速與重力抬高。 */
    static float pitch(SpecialType type, double h, double dy) {
        double straight = Math.atan2(dy, h);
        if (h < 1.5 || !lobbed(type)) return (float) -Math.toDegrees(straight);
        return (float) -Math.toDegrees(launchAngle(h, dy));
    }

    /** 落在目標點、不分敵我的效果半徑（格）；0＝不會傷到自己人。 */
    static double impactRadius(SpecialType type) {
        return switch (type) {
            case THOR_HAMMER, THOR_HAMMER_PLUS -> 10;
            case BLACK_HOLE -> 8.5;
            case SONIC_BOMB -> 8;
            case MAGNET_GRENADE, FREEZE_BOMB, SLOW_BALL, STINK_BOMB, DRAGON_BOMB -> 5;
            case ROOT_ORB -> 4.5;
            case WIND_BOMB -> 2.5;
            default -> 0;
        };
    }

    /** 以自己為中心、隊友也會中招的效果半徑（格）；0＝只影響敵人或自己。 */
    static double auraRadius(SpecialType type) {
        return switch (type) {
            case ACID_RAIN -> 35;
            case BRAINWASH -> 25;
            case OVERHEAT_CURSE, MISFIRE_CURSE, HIGH_SENSITIVITY, BIG_HEAD, SPACE_SWAPPER, CRUDE_SWAPPER -> 20;
            case BLIND_SNIPER -> 15;
            case GO_TO_SLEEP -> 8;
            default -> 0;
        };
    }

    /** 落點離自己與最近的隊友都夠遠（多留 1 格）才丟。 */
    static boolean impactSafe(SpecialType type, double toSelf, double toMate) {
        double r = impactRadius(type);
        return r <= 0 || Math.min(toSelf, toMate) > r + 1;
    }

    /** 全體詛咒：中招的敵人要比中招的隊友多才划算。 */
    static boolean auraWorth(int enemies, int mates) { return enemies > mates; }

    /** 回溯點要不要現在回去：血量低於四成，而且記錄點離得夠遠（加強版會補血，不看距離）。 */
    static boolean recallNow(boolean plus, double healthRatio, double distance) {
        return healthRatio < 0.4 && (plus || distance >= 8);
    }

    // ── 施放前檢查 ───────────────────────────────────────────────────────────

    /** 這樣用會不會害到自己人。target＝瞄準的位置。 */
    boolean safe(SpecialType type, @Nullable Vec3 target) {
        double impact = impactRadius(type), aura = auraRadius(type);
        if (target != null && impact > 0) {
            double mate = brain.combat.teammateNear(target, impact + 1) ? 0 : Double.MAX_VALUE;
            if (!impactSafe(type, target.distanceTo(self.position()), mate)) return false;
        }
        if (aura <= 0) return true;
        int enemies = 0, mates = 0;
        for (AiSenses.Contact c : brain.senses.contacts.values()) {
            if (!c.rough && brain.now - c.seenTick < 100 && c.pos.distanceToSqr(self.position()) <= aura * aura) enemies++;
        }
        for (var p : self.serverLevel().players()) {
            if (p != self && !p.isSpectator() && com.provinggrounds.core.TeamManager.get().isSameTeam(p.getUUID(), self.getUUID())
                && p.distanceToSqr(self) <= aura * aura) mates++;
        }
        return auraWorth(enemies, mates);
    }

    // ── 脫身 ─────────────────────────────────────────────────────────────────

    /** 撤退途中（被看著或剛中彈）用手上的脫身道具。回傳 true＝這 tick 已經決定好移動（正在穿過通道）。 */
    boolean tryEscape(@Nullable AiSenses.Contact target, Vec3 from, @Nullable Vec3 shelter) {
        long now = brain.now;
        if (tunnelExit != null) {
            if (now < tunnelUntil && self.position().distanceToSqr(tunnelExit) > 1) {
                brain.walkTo(tunnelExit, 0.8);
                brain.forceRun();
                brain.state = "穿牆脫身";
                return true;
            }
            tunnelExit = null;
        }
        SpecialType type = SpecialItem.typeOf(SpecialSlot.get(self));
        if (type == null || now < nextEscape || self.isUsingItem() || brain.support.isHealing() || brain.combat.throwing()) return false;
        if (!(target != null && target.visible) && !self.hitWithin(40)) return false;
        nextEscape = now + 5;
        Vec3 here = self.position();
        Vec3 away = here.subtract(from).multiply(1, 0, 1);
        Vec3 dir = shelter != null && shelter.distanceToSqr(here) > 4 * 4 ? shelter.subtract(here).multiply(1, 0, 1) : away;
        if (dir.lengthSqr() < 0.01) return false;
        dir = dir.normalize();
        boolean running = shelter == null || shelter.distanceToSqr(here) > 4 * 4; // 快到掩體就不浪費
        switch (type) {
            case RECALL, RECALL_PLUS -> {
                Vec3 back = NewSpecials.recallPoint(self);
                if (back != null && brain.zoneSafe(back)
                    && recallNow(type == SpecialType.RECALL_PLUS, self.getHealth() / self.getMaxHealth(), back.distanceTo(here))
                    && brain.support.useSpecial(Set.of(type), null)) brain.nav.hardReset(); // 換了位置：路線重算
            }
            case INVIS_CLOAK, SILENT_BOOTS -> {
                if (running) brain.support.useSpecial(Set.of(type), null);
            }
            case DECOY -> { // 分身往旁邊跑，把槍口引開
                Vec3 side = new Vec3(-dir.z, 0, dir.x).scale(self.getRandom().nextBoolean() ? 10 : -10);
                if (running) brain.support.useSpecial(Set.of(type), here.add(side));
            }
            case DASH -> leap(type, dir, DASH_DISTANCE);
            case SPRING_SHOES -> leap(type, dir, SPRING_DISTANCE);
            case PHASE_TUNNEL -> {
                return self.onGround() && tunnel(away.lengthSqr() < 0.01 ? dir : away.normalize());
            }
            default -> {}
        }
        return false;
    }

    private void leap(SpecialType type, Vec3 dir, double distance) {
        if (self.onGround() && brain.movement.safePath(self.position(), dir, distance, 4, 3)) {
            brain.support.useSpecial(Set.of(type), self.position().add(dir.scale(distance)));
        }
    }

    /** 即將交火（剛看過敵人、現在看不到、血還多）：先記下回溯點。 */
    void armRecall(AiSenses.Contact c) {
        SpecialType type = SpecialItem.typeOf(SpecialSlot.get(self));
        if ((type != SpecialType.RECALL && type != SpecialType.RECALL_PLUS) || c.visible || !self.onGround()
            || self.getHealth() < self.getMaxHealth() * 0.7f || NewSpecials.recallPoint(self) != null) return;
        brain.support.useSpecial(Set.of(type), null);
    }

    /** 被封在屋裡：朝目的地方向開一條通道走出去。 */
    boolean tryTunnelOut(Vec3 goal) {
        if (SpecialItem.typeOf(SpecialSlot.get(self)) != SpecialType.PHASE_TUNNEL || !self.onGround()) return false;
        Vec3 dir = goal.subtract(self.position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 0.01 || !tunnel(dir.normalize())) return false;
        brain.nav.hardReset(); // 通道開著的時候重新找路就會走過去
        return true;
    }

    /** 四個方向裡最接近 wanted、牆薄得穿得過、出口站得住的那一面開通道，並記下出口。 */
    private boolean tunnel(Vec3 wanted) {
        Vec3 eye = self.getEyePosition();
        Direction best = null;
        double bestDot = 0.3;
        Vec3 exit = null;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            double dot = d.getStepX() * wanted.x + d.getStepZ() * wanted.z;
            if (dot <= bestDot) continue;
            Vec3 dir = new Vec3(d.getStepX(), 0, d.getStepZ());
            double[] span = PlanGSpecials.tunnelSpan(self.serverLevel(), eye, dir);
            if (span[0] < 0 || span[0] > TUNNEL_NEAR || span[1] < 0 || span[1] - span[0] > TUNNEL_THICK) continue;
            Vec3 out = self.position().add(dir.scale(span[1] + 0.8));
            if (!brain.zoneSafe(out) || !AiMovementTacticsEvaluator.safeGround(self.serverLevel(), out, 3)) continue;
            best = d;
            bestDot = dot;
            exit = Vec3.atBottomCenterOf(BlockPos.containing(out.x, self.getY() + 0.1, out.z));
        }
        if (best == null) return false;
        // useSpecial 會瞄高 0.8 格，這裡要水平看出去
        Vec3 aim = eye.add(best.getStepX() * 5, -0.8, best.getStepZ() * 5);
        if (!brain.support.useSpecial(Set.of(SpecialType.PHASE_TUNNEL), aim)) return false;
        tunnelExit = exit;
        tunnelUntil = brain.now + TUNNEL_TICKS;
        brain.state = "穿牆脫身";
        return true;
    }

    void reset() {
        tunnelExit = null;
        nextEscape = 0;
    }
}
