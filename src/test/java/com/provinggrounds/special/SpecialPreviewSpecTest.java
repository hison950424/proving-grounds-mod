package com.provinggrounds.special;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Step 2（AX-03）：準心指定類特殊道具預瞄規格與單向欄位安全鎖測試。 */
class SpecialPreviewSpecTest {

    @Test
    void crosshairTargetedSpecialItemsRequireTwoStepPreviewWhileInstantAndFollowupActionsBypass() {
        // 準心指定／部署／牆體類道具一律需要二段式預瞄
        SpecialType[] targeted = {
            SpecialType.CHICKEN_STRIKE, SpecialType.WARP_PEARL, SpecialType.QUICK_CEMENT,
            SpecialType.SNOW_WALL, SpecialType.UPDRAFT, SpecialType.SPRING_PAD,
            SpecialType.BLACK_HOLE, SpecialType.FREEZE_BOMB, SpecialType.GAS_GRENADE,
            SpecialType.DRAGON_BOMB, SpecialType.FIRE_WALL, SpecialType.STINK_BOMB,
            SpecialType.SLOW_BALL, SpecialType.FLASH_TRIPWIRE, SpecialType.QUAKE_TRIPWIRE,
            SpecialType.ROOT_TRIPWIRE, SpecialType.RECON_MINE, SpecialType.LAND_MINE,
            SpecialType.FIRE_MINE, SpecialType.SHOCK_MINE, SpecialType.THOR_HAMMER,
            SpecialType.GRAPPLE_HOOK, SpecialType.PHASE_TUNNEL, SpecialType.BOMB_PACK
        };
        for (SpecialType t : targeted) {
            assertTrue(SpecialPreviewSpec.requiresAimPreview(t, t.maxUses(), false, false, false),
                t.name() + " 應先進入手持預瞄狀態");
        }

        // 跟進觸發階段（傳送珠飛行中、炸彈包已黏貼奇數次待引爆、擊退盾已舉起、無人機遙控中）不進預瞄直接執行
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.WARP_PEARL, 1, true, false, false));
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.BOMB_PACK, 3, false, false, false));
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.KNOCKBACK_SHIELD, 1, false, true, false));
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.DRONE, 1, false, false, true));

        // 純自身增益／掃描道具直接施放
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.ADRENALINE, 1, false, false, false));
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.INVIS_CLOAK, 1, false, false, false));
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.SHIELD_BUBBLE, 1, false, false, false));
        assertFalse(SpecialPreviewSpec.requiresAimPreview(SpecialType.ENEMY_SCANNER, 1, false, false, false));
    }

    @Test
    void oneWayHotbarReturnAndSyncEncodingPreserveValidWeaponIndices() {
        assertTrue(SpecialPreviewSpec.isNormalHotbarSlot(0));
        assertTrue(SpecialPreviewSpec.isNormalHotbarSlot(8));
        assertFalse(SpecialPreviewSpec.isNormalHotbarSlot(-1));
        assertFalse(SpecialPreviewSpec.isNormalHotbarSlot(9));

        // 滾輪切回原本一般武器鄰近格位，永遠停在 0..8 安全區間
        assertEquals(8, SpecialPreviewSpec.resolveScrollReturnSlot(0, 1.0));
        assertEquals(1, SpecialPreviewSpec.resolveScrollReturnSlot(0, -1.0));
        assertEquals(4, SpecialPreviewSpec.resolveScrollReturnSlot(4, 0.0));

        // 封包編碼與還原
        for (SpecialType t : SpecialType.values()) {
            int code = SpecialPreviewSpec.encodeSyncCode(t);
            assertTrue(code > 0);
            assertEquals(t, SpecialPreviewSpec.decodeSyncCode(code));
        }
        assertNull(SpecialPreviewSpec.decodeSyncCode(0));
    }

    @Test
    void qKeyHoldsAllStandardSpecialsAndIdentifiesThrowablePinPullItems() {
        // AY-09：除傳送珠飛行中／擊退盾衝撞／無人機遙控引爆外，一般與瞬發道具皆可由 Q 拿取至特殊欄位手持再按右鍵使用
        assertTrue(SpecialPreviewSpec.canHoldWithUseKey(SpecialType.ADRENALINE, false, false, false));
        assertTrue(SpecialPreviewSpec.canHoldWithUseKey(SpecialType.CHICKEN_STRIKE, false, false, false));
        assertFalse(SpecialPreviewSpec.canHoldWithUseKey(SpecialType.WARP_PEARL, true, false, false));
        assertFalse(SpecialPreviewSpec.canHoldWithUseKey(SpecialType.KNOCKBACK_SHIELD, false, true, false));
        assertFalse(SpecialPreviewSpec.canHoldWithUseKey(SpecialType.DRONE, false, false, true));

        // 投擲型特殊道具支援長按右鍵拔銷預備＋鬆手丟出
        assertTrue(SpecialPreviewSpec.isThrowableSpecial(SpecialType.FREEZE_BOMB, 1, false));
        assertTrue(SpecialPreviewSpec.isThrowableSpecial(SpecialType.WARP_PEARL, 1, false));
        assertTrue(SpecialPreviewSpec.isThrowableSpecial(SpecialType.BOMB_PACK, 2, false));
        assertFalse(SpecialPreviewSpec.isThrowableSpecial(SpecialType.BOMB_PACK, 1, false)); // 奇數剩餘次數為引爆點擊
        assertFalse(SpecialPreviewSpec.isThrowableSpecial(SpecialType.WARP_PEARL, 1, true));
        assertFalse(SpecialPreviewSpec.isThrowableSpecial(SpecialType.ADRENALINE, 1, false));
    }
}
