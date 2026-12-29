package com.provinggrounds.core;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** AI 騎乘滑索的位置：從起跳點出發、到落腳點結束，途中沒有瞬移。 */
class ZiplineAiRideTest {

    @Test
    void 兩個方向都平順() {
        Zipline.Line line = new Zipline.Line(new BlockPos(0, 104, 0), new BlockPos(60, 74, 20));
        double len = line.length();
        for (boolean toB : new boolean[] { true, false }) {
            Vec3 from = toB ? new Vec3(-0.5, 102, 0.5) : new Vec3(61.5, 72, 20.5), land = toB ? new Vec3(59.5, 71, 20.5) : new Vec3(-2.5, 101, 0.5);
            double t = toB ? 1 : len - 1;
            Vec3 last = from;
            for (int age = 1; ; age++) {
                t += toB ? 0.6 : -0.6;
                boolean end = t <= 0 || t >= len;
                t = Math.max(0, Math.min(len, t));
                Vec3 at = Zipline.driven(line, t, toB ? len - t : t, age, from, land);
                assertTrue(at.distanceTo(last) < 1.6, "第 " + age + " tick 移動 " + at.distanceTo(last));
                last = at;
                if (end) break;
            }
            assertEquals(0, last.distanceTo(land), 1e-6);
        }
    }
}
