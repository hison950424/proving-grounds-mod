package com.provinggrounds.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 測試管理員控制台「重生點保護區」預覽解析與站位邊界／尺寸計算。
 */
class ArenaCampPreviewTest {

    @AfterEach
    void cleanup() {
        ArenaCampPreview.clear();
    }

    @Test
    void parsesPayloadAndComputesMultiSpawnBoundingBoxAndSize() {
        String payload = "s:14:10,12,8,16:12,10,16,8|黑曜地堡|6.50,1.00,32.50;4.50,1.00,27.50;4.50,1.00,37.50|78.50,1.00,32.50;80.50,1.00,27.50;80.50,1.00,37.50";
        ArenaCampPreview.applyServerSync("obsidian_bunker", payload);

        assertEquals("obsidian_bunker", ArenaCampPreview.mapId());
        assertEquals("黑曜地堡", ArenaCampPreview.mapName());
        assertTrue(ArenaCampPreview.savedSquare());
        assertEquals(3, ArenaCampPreview.redSpawns().size());
        assertEquals(3, ArenaCampPreview.blueSpawns().size());

        // Red x: min 4.5 - 8 = -3.5 .. max 6.5 + 16 = 22.5 -> width = 26
        // Red z: min 27.5 - 10 = 17.5 .. max 37.5 + 12 = 49.5 -> depth = 32
        var rb = ArenaCampPreview.teamBoundsBox(ArenaCampPreview.redSpawns(), true, 14, ArenaCampPreview.savedRedCopy());
        assertNotNull(rb);
        assertEquals(26.0, rb.width(), 0.01);
        assertEquals(32.0, rb.depth(), 0.01);
        assertEquals("總寬 26 × 深 32 格",
            ArenaCampPreview.formatSizeSummary(ArenaCampPreview.redSpawns(), true, 14, ArenaCampPreview.savedRedCopy()));
    }

    @Test
    void computesPlayerSideAndNearestTarget() {
        String payload = "s:14:14,14,14,14:14,14,14,14|黑曜地堡|6.50,1.00,32.50;4.50,1.00,27.50;4.50,1.00,37.50|78.50,1.00,32.50";
        ArenaCampPreview.applyServerSync("obsidian_bunker", payload);

        // 站在北出口 z=24.5 對應北邊界：minZ(27.5) - 24.5 = 3
        assertEquals(3, ArenaCampPreview.computeSideFromPlayer(ArenaCampPreview.redSpawns(), 7.0, 24.5, 0));
        // 站在東出口 x=13.5 對應東邊界：13.5 - maxX(6.5) = 7
        assertEquals(7, ArenaCampPreview.computeSideFromPlayer(ArenaCampPreview.redSpawns(), 13.5, 32.5, 3));

        var st = ArenaCampPreview.detectPlayerSideTarget(13.5, 32.5);
        assertNotNull(st);
        assertEquals(0, st.team());
        assertEquals(3, st.sideIdx());
        assertEquals(7, st.distance());

        // 圓形半徑抓取：距離 (78.5, 32.5) 向西 11 格為 11
        assertEquals(11, ArenaCampPreview.computeCircleFromPlayer(ArenaCampPreview.blueSpawns(), 67.5, 32.5));
    }
}
