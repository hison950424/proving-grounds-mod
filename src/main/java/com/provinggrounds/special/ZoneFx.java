package com.provinggrounds.special;

import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.SpecialFxPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: ZoneFx.java
 * 目的: 計畫書 H 一-1：伺服器端不再用粒子，改送「客戶端區域外觀」封包（SpecialFxPacket.ZONE／LINE），由 client/ClientZones 畫半透明幾何。
 *   shape: 0 = 直立光柱、1 = 球體、2 = 地面圓盤（含低矮外圈）。rgb12 = 4-4-4 位元顏色。
 */
public final class ZoneFx {

    public static final int CYLINDER = 0, SPHERE = 1, DISC = 2;
    public static final int CYAN = 0x6FF, PURPLE = 0x84A, BLUE_ICE = 0x9DF, GREEN = 0x4C4, BLUE = 0x58F, YELLOW = 0xFD3,
        ORANGE = 0xF82, RED = 0xE33, OLIVE = 0x8A3, WHITE = 0xEEF, DARK = 0x213, GRAY = 0x889;

    private ZoneFx() {}

    private static int pack(int shape, double radius, double height, int rgb12) {
        int r = Math.max(0, Math.min(255, (int) Math.round(radius * 4)));
        int h = Math.max(0, Math.min(63, (int) Math.round(height * 2)));
        return (shape & 3) | (r << 2) | (h << 10) | ((rgb12 & 0xFFF) << 16);
    }

    /** 在 center 畫一個持續 ticks 的區域外觀（附近 128 格的玩家都收到）。 */
    public static void zone(ServerLevel level, Vec3 center, int shape, double radius, double height, int rgb12, int ticks) {
        SpecialFxPacket pk = new SpecialFxPacket(SpecialFxPacket.ZONE, pack(shape, radius, height, rgb12), ticks, center.x, center.y, center.z);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(center) <= 128.0 * 128.0) PGNetwork.sendTo(p, pk);
        }
    }

    /** 兩點之間畫一條線（絆線雷射用），只送給指定觀看者。id 要兩端一致。 */
    public static void line(ServerPlayer viewer, int id, Vec3 a, Vec3 b, int rgb12, int ticks) {
        PGNetwork.sendTo(viewer, new SpecialFxPacket(SpecialFxPacket.LINE_A, id, ticks | (rgb12 << 16), a.x, a.y, a.z));
        PGNetwork.sendTo(viewer, new SpecialFxPacket(SpecialFxPacket.LINE_B, id, 0, b.x, b.y, b.z));
    }
}
