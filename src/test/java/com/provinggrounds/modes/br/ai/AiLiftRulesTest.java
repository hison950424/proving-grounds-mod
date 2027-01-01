package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** AI 搭電梯的純規則：划不划算、找哪一層。 */
class AiLiftRulesTest {

    @Test
    void 只差一兩層樓不搭_差很多層才搭() {
        Vec3 me = new Vec3(0, 10, 0), goal = new Vec3(0, 18, 0);
        assertTrue(AiLift.gain(me, new Vec3(3, 10, 0), new Vec3(3, 18, 0), goal) < AiLift.GAIN, "兩層樓（8 格）叫車等門比爬樓梯慢");
        Vec3 high = new Vec3(0, 55, 0);
        assertTrue(AiLift.gain(me, new Vec3(3, 10, 0), new Vec3(3, 55, 0), high) > AiLift.GAIN, "十幾層樓應該搭電梯");
    }

    @Test
    void 走去門口太遠就不划算() {
        Vec3 me = new Vec3(0, 10, 0), goal = new Vec3(0, 40, 0);
        double near = AiLift.gain(me, new Vec3(3, 10, 0), new Vec3(3, 40, 0), goal);
        double far = AiLift.gain(me, new Vec3(90, 10, 0), new Vec3(90, 40, 0), goal);
        assertTrue(near > far);
        assertTrue(far < AiLift.GAIN);
    }

    @Test
    void 出電梯後離目標很遠也要算進去() {
        Vec3 me = new Vec3(0, 10, 0), goal = new Vec3(0, 40, 0);
        double close = AiLift.gain(me, new Vec3(2, 10, 0), new Vec3(2, 40, 0), goal);
        double off = AiLift.gain(me, new Vec3(2, 10, 0), new Vec3(2, 40, 60), goal);
        assertTrue(close > off);
    }

    @Test
    void 找最近的停靠層() {
        int[] stops = {4, 9, 14, 19};
        assertEquals(9, AiLift.nearestStop(stops, 9.0, AiLift.FLOOR_TOL));
        assertEquals(9, AiLift.nearestStop(stops, 9.9, AiLift.FLOOR_TOL));
        assertEquals(Integer.MIN_VALUE, AiLift.nearestStop(stops, 11.5, AiLift.FLOOR_TOL), "兩層中間（1.4 格外）不算站在某一層");
        assertEquals(14, AiLift.nearestStop(stops, 15.5, AiLift.GOAL_TOL));
        assertEquals(Integer.MIN_VALUE, AiLift.nearestStop(stops, 30, AiLift.GOAL_TOL));
        assertEquals(Integer.MIN_VALUE, AiLift.nearestStop(new int[0], 5, AiLift.GOAL_TOL));
    }
}
