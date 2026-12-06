package com.provinggrounds.gun;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 計畫書 v0.47.0 Stage 3：驗證雙軌換彈決策（戰術 vs 空倉）、備彈消耗上限與卸下擴容彈匣的子彈退回算式。 */
final class GunEngineStage3Test {

    @Test
    void dualTrackReloadDistinguishesTacticalVsEmptyAndRejectsInvalidStates() {
        var tac = PgReloadManager.decideReload(12, 30, 60, 36, 52);
        assertTrue(tac.allowed());
        assertFalse(tac.emptyReload());
        assertEquals(36, tac.totalTicks());
        assertEquals(18, tac.neededAmmo());

        var empty = PgReloadManager.decideReload(0, 30, 60, 36, 52);
        assertTrue(empty.allowed());
        assertTrue(empty.emptyReload());
        assertEquals(52, empty.totalTicks());
        assertEquals(30, empty.neededAmmo());

        // 滿匣與無備彈皆不得觸發換彈
        assertFalse(PgReloadManager.decideReload(30, 30, 60, 36, 52).allowed());
        assertFalse(PgReloadManager.decideReload(0, 30, 0, 36, 52).allowed());

        // 備彈不足一整個彈匣時僅消耗現有備彈
        var partial = PgReloadManager.computeReloadFill(10, 30, 7);
        assertEquals(17, partial.newAmmo());
        assertEquals(7, partial.consumedReserve());
    }

    @Test
    void detachingExtendedMagazineRefundsOverflowBulletsWithoutLoss() {
        var same = PgAttachmentService.computeMagAdjust(25, 30);
        assertEquals(25, same.clampedAmmo());
        assertEquals(0, same.refundedBullets());

        // 50 發滿彈鼓拆回 30 發基礎彈匣 -> 彈匣維持 30、退回 20 發備彈
        var overflow = PgAttachmentService.computeMagAdjust(50, 30);
        assertEquals(30, overflow.clampedAmmo());
        assertEquals(20, overflow.refundedBullets());
    }
}
