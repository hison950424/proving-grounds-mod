package com.provinggrounds.modes.br.ai;

import com.provinggrounds.special.SpecialPreviewSpec;
import com.provinggrounds.special.SpecialType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 批 7：爬進矮開口、連續蹬牆往上、特殊道具的拋物線與不波及隊友。 */
class AiNewMovesRulesTest {

    @Test
    void lowOpeningsFollowTheClimbLimit() {
        assertTrue(AiPathfinder.lowClimb(1.0, 3.0), "一格高的矮洞");
        assertTrue(AiPathfinder.lowClimb(3.0, 3.0));
        assertFalse(AiPathfinder.lowClimb(0.5, 3.0), "半格用走的");
        assertFalse(AiPathfinder.lowClimb(3.1, 3.0));
        assertFalse(AiPathfinder.lowClimb(3.0, AiMovementTacticsEvaluator.WEAK_CLIMB), "弱級只到兩格");
        assertFalse(AiPathfinder.lowClimb(1.0, 0), "冷卻中不爬");
    }

    @Test
    void chainReachShrinksWithEachJump() {
        double last = Double.MAX_VALUE, gain = Double.MAX_VALUE;
        for (int used = 0; used <= 5; used++) {
            double reach = AiMovementTacticsEvaluator.chainReach(used);
            assertTrue(reach < last);
            if (used > 0) {
                assertTrue(last - reach < gain, "一次比一次矮");
                gain = last - reach;
            }
            last = reach;
        }
        assertEquals(5.05, AiMovementTacticsEvaluator.chainReach(0), 1e-6);
        assertEquals(1.8, AiMovementTacticsEvaluator.chainReach(5), 1e-6);
    }

    @Test
    void chainOnlyWhenTheGoalIsAboveAndReachable() {
        assertTrue(AiMovementTacticsEvaluator.chainWorth(0, 1, 5, 5));
        assertFalse(AiMovementTacticsEvaluator.chainWorth(0, 1, 5, 1), "目的地在下面就不爬");
        assertFalse(AiMovementTacticsEvaluator.chainWorth(0, 1, 6.2, 6), "太高");
        assertFalse(AiMovementTacticsEvaluator.chainWorth(4, 1, 5, 5), "剩一次不夠");
        assertFalse(AiMovementTacticsEvaluator.chainWorth(5, 1, 2, 5), "五次用完");
        assertFalse(AiMovementTacticsEvaluator.chainWorth(0, 1, 5.5, 2.9), "牆頂比目的地高太多");
    }

    @Test
    void thrownGadgetsLandOnTheTarget() {
        for (SpecialType type : SpecialType.values()) {
            if (!AiGadgets.lobbed(type)) continue;
            // 與手榴彈同一套出手（ThrowPhysics）：高拋初速、出手時往上多 0.08、重力 0.07
            double speed = com.provinggrounds.core.ThrowPhysics.HIGH_SPEED, dy = -1.2;
            for (double h = 4; h <= 28; h += 4) {
                double a = -Math.toRadians(AiGadgets.pitch(type, h, dy));
                double x = 0, y = 0, vx = Math.cos(a) * speed, vy = Math.sin(a) * speed + 0.08;
                while (x + vx < h && y > -40) {
                    x += vx;
                    y += vy;
                    vx *= com.provinggrounds.core.ThrowPhysics.DRAG;
                    vy = vy * com.provinggrounds.core.ThrowPhysics.DRAG - com.provinggrounds.core.ThrowPhysics.GRAVITY;
                }
                assertEquals(dy, y + vy * ((h - x) / vx), 0.5, type + " " + h + " 格");
            }
        }
    }

    @Test
    void weightlessAndAimedGadgetsGoStraight() {
        for (SpecialType type : new SpecialType[] { SpecialType.BLACK_HOLE, SpecialType.FIRE_DRILL, SpecialType.GRAPPLE_HOOK, SpecialType.DASH }) {
            assertFalse(AiGadgets.lobbed(type));
            assertEquals(45f, AiGadgets.pitch(type, 5, -5), 1e-3);
        }
    }

    @Test
    void areaGadgetsSpareTheTeam() {
        assertFalse(AiGadgets.impactSafe(SpecialType.THOR_HAMMER, 10.5, 50), "會打到自己");
        assertFalse(AiGadgets.impactSafe(SpecialType.ROOT_ORB, 20, 4), "隊友在旁邊");
        assertTrue(AiGadgets.impactSafe(SpecialType.ROOT_ORB, 20, 6));
        assertTrue(AiGadgets.impactSafe(SpecialType.GAS_GRENADE, 1, 1), "毒氣只影響敵人");
        assertTrue(AiGadgets.auraWorth(1, 0));
        assertFalse(AiGadgets.auraWorth(1, 1));
        assertTrue(AiGadgets.auraWorth(3, 2));
    }

    @Test
    void recallWaitsUntilItHelps() {
        assertFalse(AiGadgets.recallNow(false, 0.5, 30), "血還多");
        assertFalse(AiGadgets.recallNow(false, 0.3, 4), "回去的地方太近");
        assertTrue(AiGadgets.recallNow(false, 0.3, 8));
        assertTrue(AiGadgets.recallNow(true, 0.3, 0), "加強版會補血");
    }

    @Test
    void picksUpTheGadgetsItCanNowUse() {
        for (SpecialType type : new SpecialType[] { SpecialType.PHASE_TUNNEL, SpecialType.INVIS_CLOAK, SpecialType.SILENT_BOOTS,
            SpecialType.SPRING_SHOES, SpecialType.DECOY, SpecialType.RECALL, SpecialType.RECALL_PLUS, SpecialType.COCKROACH,
            SpecialType.LOOK_UP_ONE, SpecialType.FAKE_CRATE_LOW }) assertTrue(AiSupport.canUse(type), type.toString());
        assertFalse(AiSupport.canUse(SpecialType.GAMBLER_ROD));
        assertFalse(AiSupport.canUse(null));
    }
}
