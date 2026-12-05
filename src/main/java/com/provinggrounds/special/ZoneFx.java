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

    /** BURST = 由小變大並淡出的球（爆炸、傳送閃光）；RING = 由小變大並淡出的地面環（衝擊波）；SOLID_* = 幾乎不透明（煙霧、黑霧）。 */
    public static final int CYLINDER = 0, SPHERE = 1, DISC = 2, BURST = 3, RING = 4, SOLID_CYL = 5, SOLID_SPHERE = 6;
    public static final int CYAN = 0x6FF, PURPLE = 0x84A, BLUE_ICE = 0x9DF, GREEN = 0x4C4, BLUE = 0x58F, YELLOW = 0xFD3,
        ORANGE = 0xF82, RED = 0xE33, OLIVE = 0x8A3, WHITE = 0xEEF, DARK = 0x213, GRAY = 0x889;

    private ZoneFx() {}

    private static int pack(int shape, double radius, double height, int rgb12) {
        int r = Math.max(0, Math.min(255, (int) Math.round(radius * 4)));
        int h = Math.max(0, Math.min(63, (int) Math.round(height * 2)));
        return (shape & 7) | (r << 3) | (h << 11) | ((rgb12 & 0xFFF) << 17);
    }

    /** 在 center 畫一個持續 ticks 的區域外觀（附近 128 格的玩家都收到）。 */
    public static void zone(ServerLevel level, Vec3 center, int shape, double radius, double height, int rgb12, int ticks) {
        SpecialFxPacket pk = new SpecialFxPacket(SpecialFxPacket.ZONE, pack(shape, radius, height, rgb12), ticks, center.x, center.y, center.z);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(center) <= 128.0 * 128.0) PGNetwork.sendTo(p, pk);
        }
    }

    /** 爆發：由小變大並淡出的球，ticks 內結束。 */
    public static void burst(ServerLevel level, Vec3 center, double radius, int rgb12, int ticks) {
        zone(level, center, BURST, radius, 0, rgb12, ticks);
    }

    /** 衝擊波環：由小變大並淡出的地面環。 */
    public static void ring(ServerLevel level, Vec3 center, double radius, int rgb12, int ticks) {
        zone(level, center, RING, radius, 0, rgb12, ticks);
    }

    /** （已停用）原本是包住某個生物身體的半透明外殼；現在什麼都不畫。 */
    public static void body(ServerLevel level, net.minecraft.world.entity.Entity e, int rgb12, int ticks) {
        // 特殊道具修復計畫 06：跟隨玩家本體移動的貼身圓形光環會遮擋視野，一律不再畫（保留方法讓呼叫端不用改）
    }

    /** LINE_A 封包裡「畫成正長方體」的旗標位元（低 16 位元是時間、16～27 是顏色）。 */
    public static final int LINE_BOX = 1 << 28;

    /** 兩點之間畫一條截面 0.08 × 0.08 格的封閉 3D 長方體光束（鉤索繩、脫線毛線等），只送給指定觀看者。id 要兩端一致。 */
    public static void line(ServerPlayer viewer, int id, Vec3 a, Vec3 b, int rgb12, int ticks) {
        send(viewer, id, a, b, ticks | (rgb12 << 16) | LINE_BOX);
    }

    /** 兩點之間畫一根正長方體光束（絆線雷射）。 */
    public static void beam(ServerPlayer viewer, int id, Vec3 a, Vec3 b, int rgb12, int ticks) {
        send(viewer, id, a, b, ticks | (rgb12 << 16) | LINE_BOX);
    }

    private static void send(ServerPlayer viewer, int id, Vec3 a, Vec3 b, int packed) {
        PGNetwork.sendTo(viewer, new SpecialFxPacket(SpecialFxPacket.LINE_A, id, packed, a.x, a.y, a.z));
        PGNetwork.sendTo(viewer, new SpecialFxPacket(SpecialFxPacket.LINE_B, id, 0, b.x, b.y, b.z));
    }
}
