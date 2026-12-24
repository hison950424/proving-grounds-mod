package com.provinggrounds.client;

import com.provinggrounds.admin.AdminTools;
import com.provinggrounds.modes.arena.ArenaMapRegistry;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 檔案: ArenaCampPreview.java
 * 目的: 客戶端「團隊死鬥重生點保護區」即時預覽與尺寸計算快取。
 *   - 保存目前選中團隊場地的伺服器已儲存設定與所有紅藍重生點座標。
 *   - 讓管理員在「管理員控制台 → 團隊場地」調整期間即時預覽未儲存草稿，
 *     也可開啟「世界紅藍框」在關閉選單後繼續於 3D 場景內查看範圍與尺寸標示。
 */
public final class ArenaCampPreview {

    public record BoundsBox(double minX, double maxX, double minZ, double maxZ, double minY, double maxY) {
        public double width() { return Math.max(0, maxX - minX); }
        public double depth() { return Math.max(0, maxZ - minZ); }
        public double centerX() { return (minX + maxX) * 0.5; }
        public double centerZ() { return (minZ + maxZ) * 0.5; }
    }

    public record SideTarget(int team, int sideIdx, int distance) {}

    private static volatile boolean pinnedInWorld = false;
    private static volatile boolean screenEditing = false;

    private static volatile String mapId = ArenaMapRegistry.DEFAULT_ID;
    private static volatile String mapName = "經典場地（設定檔）";
    private static volatile boolean savedSquare = false;
    private static volatile int savedRadius = 25;
    private static final int[] savedRed = { 25, 25, 25, 25 };
    private static final int[] savedBlue = { 25, 25, 25, 25 };
    private static volatile List<Vec3> redSpawns = List.of();
    private static volatile List<Vec3> blueSpawns = List.of();

    private static volatile boolean draftSquare = false;
    private static volatile int draftRadius = 25;
    private static final int[] draftRed = { 25, 25, 25, 25 };
    private static final int[] draftBlue = { 25, 25, 25, 25 };

    private ArenaCampPreview() {}

    public static boolean isPinnedInWorld() { return pinnedInWorld; }

    public static void setPinnedInWorld(boolean on) { pinnedInWorld = on; }

    public static boolean togglePinnedInWorld() {
        pinnedInWorld = !pinnedInWorld;
        return pinnedInWorld;
    }

    /** 目前是否應該在世界內繪製紅藍保護區預覽框（非對戰期間且為管理員）。 */
    public static boolean shouldRenderWorld(@Nullable Player player) {
        if (player == null || !AdminTools.allowed(player)) return false;
        if (!screenEditing && !pinnedInWorld) return false;
        return !redSpawns.isEmpty() || !blueSpawns.isEmpty();
    }

    public static void setDraft(boolean square, int radius, int[] red, int[] blue) {
        screenEditing = true;
        draftSquare = square;
        draftRadius = clampRadius(radius);
        for (int i = 0; i < 4; i++) {
            draftRed[i] = clampSide(red[i]);
            draftBlue[i] = clampSide(blue[i]);
        }
    }

    public static void clearDraft() {
        screenEditing = false;
        syncDraftFromSaved();
    }

    private static synchronized void syncDraftFromSaved() {
        draftSquare = savedSquare;
        draftRadius = savedRadius;
        System.arraycopy(savedRed, 0, draftRed, 0, 4);
        System.arraycopy(savedBlue, 0, draftBlue, 0, 4);
    }

    /**
     * 解析伺服器回傳的場地保護設定與重生點清單：
     * 格式：<c|s>:<radius>:<rN,rS,rW,rE>:<bN,bS,bW,bE>[|<mapName>|<rx,ry,rz;...>|<bx,by,bz;...>]
     */
    public static synchronized void applyServerSync(String activeArenaId, @Nullable String payload) {
        if (activeArenaId != null && !activeArenaId.isBlank()) {
            mapId = activeArenaId.trim();
        }
        if (payload == null || payload.isBlank()) return;
        String[] sections = payload.split("\\|", -1);
        String campPart = sections[0];
        if (campPart.contains(":")) {
            String[] p = campPart.split(":", -1);
            String sh = p[0].trim();
            savedSquare = "s".equalsIgnoreCase(sh) || "square".equalsIgnoreCase(sh);
            if (p.length >= 2) {
                try { savedRadius = clampRadius(Integer.parseInt(p[1].trim())); } catch (NumberFormatException ignored) {}
            }
            parseSideCsv(p.length >= 3 ? p[2] : "", savedRed, savedRadius);
            parseSideCsv(p.length >= 4 ? p[3] : "", savedBlue, savedRadius);
        }
        if (sections.length >= 2 && !sections[1].isBlank()) {
            mapName = sections[1].trim();
        }
        if (sections.length >= 3) {
            redSpawns = parseSpawns(sections[2]);
        }
        if (sections.length >= 4) {
            blueSpawns = parseSpawns(sections[3]);
        }
        if (!screenEditing) {
            syncDraftFromSaved();
        }
    }

    public static synchronized void clear() {
        pinnedInWorld = false;
        screenEditing = false;
        mapId = ArenaMapRegistry.DEFAULT_ID;
        mapName = "經典場地（設定檔）";
        savedSquare = false;
        savedRadius = 25;
        Arrays.fill(savedRed, 25);
        Arrays.fill(savedBlue, 25);
        redSpawns = List.of();
        blueSpawns = List.of();
        syncDraftFromSaved();
    }

    public static String mapId() { return mapId; }
    public static String mapName() { return mapName; }
    public static boolean savedSquare() { return savedSquare; }
    public static int savedRadius() { return savedRadius; }
    public static int[] savedRedCopy() { return Arrays.copyOf(savedRed, 4); }
    public static int[] savedBlueCopy() { return Arrays.copyOf(savedBlue, 4); }
    public static List<Vec3> redSpawns() { return redSpawns; }
    public static List<Vec3> blueSpawns() { return blueSpawns; }

    public static boolean effectiveSquare() { return screenEditing ? draftSquare : savedSquare; }
    public static int effectiveRadius() { return screenEditing ? draftRadius : savedRadius; }
    public static int[] effectiveRedCopy() { return Arrays.copyOf(screenEditing ? draftRed : savedRed, 4); }
    public static int[] effectiveBlueCopy() { return Arrays.copyOf(screenEditing ? draftBlue : savedBlue, 4); }

    public static boolean isDirty() {
        if (!screenEditing) return false;
        if (draftSquare != savedSquare) return true;
        if (!draftSquare) return draftRadius != savedRadius;
        return !Arrays.equals(draftRed, savedRed) || !Arrays.equals(draftBlue, savedBlue);
    }

    public static int clampRadius(int v) { return Math.max(2, Math.min(128, v)); }
    public static int clampSide(int v) { return Math.max(1, Math.min(128, v)); }

    public static void parseSideCsv(String csv, int[] dst, int fallback) {
        int fb = clampSide(fallback);
        for (int i = 0; i < 4; i++) dst[i] = fb;
        if (csv == null || csv.isBlank()) return;
        String[] s = csv.split(",");
        if (s.length < 4) return;
        for (int i = 0; i < 4; i++) {
            try { dst[i] = clampSide(Integer.parseInt(s[i].trim())); } catch (NumberFormatException ignored) {}
        }
    }

    private static List<Vec3> parseSpawns(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<Vec3> out = new ArrayList<>();
        for (String entry : raw.split(";")) {
            String[] xyz = entry.trim().split(",");
            if (xyz.length < 3) continue;
            try {
                out.add(new Vec3(
                    Double.parseDouble(xyz[0].trim()),
                    Double.parseDouble(xyz[1].trim()),
                    Double.parseDouble(xyz[2].trim())
                ));
            } catch (NumberFormatException ignored) {}
        }
        return List.copyOf(out);
    }

    /** 計算該隊重生點群包絡出的保護區外框（對齊 ArenaMode.inSpawnZone 邏輯）。 */
    @Nullable
    public static BoundsBox teamBoundsBox(List<Vec3> spawns, boolean square, int radius, int[] sides) {
        if (spawns == null || spawns.isEmpty()) return null;
        double minSX = Double.POSITIVE_INFINITY, maxSX = Double.NEGATIVE_INFINITY;
        double minSZ = Double.POSITIVE_INFINITY, maxSZ = Double.NEGATIVE_INFINITY;
        double minSY = Double.POSITIVE_INFINITY, maxSY = Double.NEGATIVE_INFINITY;
        for (Vec3 s : spawns) {
            minSX = Math.min(minSX, s.x);
            maxSX = Math.max(maxSX, s.x);
            minSZ = Math.min(minSZ, s.z);
            maxSZ = Math.max(maxSZ, s.z);
            minSY = Math.min(minSY, s.y);
            maxSY = Math.max(maxSY, s.y);
        }
        if (!square) {
            return new BoundsBox(minSX - radius, maxSX + radius, minSZ - radius, maxSZ + radius, minSY, maxSY);
        }
        return new BoundsBox(minSX - sides[2], maxSX + sides[3], minSZ - sides[0], maxSZ + sides[1], minSY, maxSY);
    }

    /** 格式化總覆蓋尺寸文字，例如「寬 28 × 深 32 格」或「半徑 25 格」。 */
    public static String formatSizeSummary(List<Vec3> spawns, boolean square, int radius, int[] sides) {
        if (!square) {
            return String.format("半徑 %d 格（直徑 %d 格）", radius, radius * 2);
        }
        BoundsBox box = teamBoundsBox(spawns, true, radius, sides);
        if (box != null) {
            int w = (int) Math.round(box.width());
            int d = (int) Math.round(box.depth());
            return String.format("總寬 %d × 深 %d 格", w, d);
        }
        return String.format("寬 %d × 深 %d 格", sides[2] + sides[3], sides[0] + sides[1]);
    }

    /** 計算「以目前站位作為指定側（0北 1南 2西 3東）邊界」時應設定的格數；若無法計算或超出範圍回傳 -1。 */
    public static int computeSideFromPlayer(List<Vec3> spawns, double px, double pz, int sideIdx) {
        if (spawns == null || spawns.isEmpty()) return -1;
        double minSX = Double.POSITIVE_INFINITY, maxSX = Double.NEGATIVE_INFINITY;
        double minSZ = Double.POSITIVE_INFINITY, maxSZ = Double.NEGATIVE_INFINITY;
        for (Vec3 s : spawns) {
            minSX = Math.min(minSX, s.x);
            maxSX = Math.max(maxSX, s.x);
            minSZ = Math.min(minSZ, s.z);
            maxSZ = Math.max(maxSZ, s.z);
        }
        double raw = switch (sideIdx) {
            case 0 -> minSZ - pz; // 北 -Z
            case 1 -> pz - maxSZ; // 南 +Z
            case 2 -> minSX - px; // 西 -X
            case 3 -> px - maxSX; // 東 +X
            default -> -1;
        };
        if (raw < 0.5 || raw > 128.49) return -1;
        return clampSide((int) Math.round(raw));
    }

    /** 計算「以目前站位作為圓形半徑」時與該隊最近重生點的水平距離（格）；太遠回傳 -1。 */
    public static int computeCircleFromPlayer(List<Vec3> spawns, double px, double pz) {
        if (spawns == null || spawns.isEmpty()) return -1;
        double best = Double.POSITIVE_INFINITY;
        for (Vec3 s : spawns) {
            best = Math.min(best, Math.hypot(px - s.x, pz - s.z));
        }
        if (best < 1.5 || best > 128.49) return -1;
        return clampRadius((int) Math.round(best));
    }

    /** 依玩家站位，自動偵測最靠近哪一隊（0紅 1藍）與哪一個主方向（0北 1南 2西 3東）及對應格數。 */
    @Nullable
    public static SideTarget detectPlayerSideTarget(double px, double pz) {
        SideTarget r = bestSideForTeam(0, redSpawns, px, pz);
        SideTarget b = bestSideForTeam(1, blueSpawns, px, pz);
        if (r == null) return b;
        if (b == null) return r;
        double dr = minSpawnDist(redSpawns, px, pz);
        double db = minSpawnDist(blueSpawns, px, pz);
        return dr <= db ? r : b;
    }

    @Nullable
    private static SideTarget bestSideForTeam(int team, List<Vec3> spawns, double px, double pz) {
        if (spawns == null || spawns.isEmpty()) return null;
        double minSX = Double.POSITIVE_INFINITY, maxSX = Double.NEGATIVE_INFINITY;
        double minSZ = Double.POSITIVE_INFINITY, maxSZ = Double.NEGATIVE_INFINITY;
        for (Vec3 s : spawns) {
            minSX = Math.min(minSX, s.x);
            maxSX = Math.max(maxSX, s.x);
            minSZ = Math.min(minSZ, s.z);
            maxSZ = Math.max(maxSZ, s.z);
        }
        double[] outs = { minSZ - pz, pz - maxSZ, minSX - px, px - maxSX };
        int bestSide = -1;
        double bestVal = 0.5;
        for (int i = 0; i < 4; i++) {
            if (outs[i] >= bestVal && outs[i] <= 128.49) {
                bestVal = outs[i];
                bestSide = i;
            }
        }
        if (bestSide < 0) return null;
        return new SideTarget(team, bestSide, clampSide((int) Math.round(bestVal)));
    }

    private static double minSpawnDist(List<Vec3> spawns, double px, double pz) {
        double best = Double.POSITIVE_INFINITY;
        for (Vec3 s : spawns) {
            best = Math.min(best, Math.hypot(px - s.x, pz - s.z));
        }
        return best;
    }
}
