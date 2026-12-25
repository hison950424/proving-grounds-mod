package com.provinggrounds.core;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 檔案: HitboxBigHead.java  目的: 讓其他套件的測試叫得到 Hitbox 的大頭判定。 */
public final class HitboxBigHead {
    private HitboxBigHead() {}
    public static AABB mob(Vec3 feet, double width, double height) { return Hitbox.mobHead(feet, width, height); }
}
