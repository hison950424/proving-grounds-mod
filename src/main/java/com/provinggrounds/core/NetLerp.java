package com.provinggrounds.core;

import net.minecraft.world.entity.Entity;

/**
 * 檔案: NetLerp.java
 * 目的: 飛行物（手榴彈、特殊道具丟出物）的客戶端位置平滑。客戶端不再自己模擬飛行與反彈（伺服器才有完整碰撞與反彈判定），
 *   只把伺服器送來的位置逐步靠過去；以前客戶端自己預測、與伺服器不一致時，會在某個時間點被突然拉回而瞬移。
 */
public final class NetLerp {
    private double tx, ty, tz;
    private int steps;

    /** 收到伺服器位置（Entity.lerpTo 呼叫）。 */
    public void target(double x, double y, double z, int s) { tx = x; ty = y; tz = z; steps = Math.max(1, s); }

    /** 每個客戶端 tick 往目標靠近一步。 */
    public void step(Entity e) {
        if (steps <= 0) return;
        double k = 1.0 / steps;
        e.setPos(e.getX() + (tx - e.getX()) * k, e.getY() + (ty - e.getY()) * k, e.getZ() + (tz - e.getZ()) * k);
        steps--;
    }
}
