package com.provinggrounds.special;

import com.provinggrounds.network.SpecialUsePacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: SpecialPreviewSpecTest.java  目的: 特殊道具「拿起 → 右鍵施放」的規格表；之後新增的球類道具漏補初速或範圍會在這裡失敗。 */
class SpecialPreviewSpecTest {

    @Test
    void everyBounceBallIsThrownWithASpeedAndShowsItsRange() {
        for (SpecialType t : SpecialType.values()) {
            if (!t.isBounceBall()) continue;
            assertTrue(SpecialPreviewSpec.isThrowable(t), t.id);
            assertTrue(SpecialPreviewSpec.throwSpeed(t) > 0, t.id + " 沒有初速，會丟在腳邊");
            assertNotNull(SpecialPreviewSpec.profileOf(t), t.id);
        }
    }

    @Test
    void throwSpeedsStayTheSameAsBefore() {
        assertEquals(1.5f, SpecialPreviewSpec.throwSpeed(SpecialType.SNOW_WALL));
        assertEquals(1.4f, SpecialPreviewSpec.throwSpeed(SpecialType.WIND_BOMB));
        assertEquals(1.35f, SpecialPreviewSpec.throwSpeed(SpecialType.MAGNET_GRENADE));
        assertEquals(1.3f, SpecialPreviewSpec.throwSpeed(SpecialType.ROOT_ORB));
        assertEquals(1.3f, SpecialPreviewSpec.throwSpeed(SpecialType.UPDRAFT));
        assertEquals(1.3f, SpecialPreviewSpec.throwSpeed(SpecialType.SPRING_PAD));
        assertEquals(1.2f, SpecialPreviewSpec.throwSpeed(SpecialType.GAS_GRENADE));
        assertEquals(1.2f, SpecialPreviewSpec.throwSpeed(SpecialType.FIRE_DRILL));
    }

    @Test
    void clickItemsAreNotThrowableAndSelfBuffsHaveNoRange() {
        for (SpecialType t : new SpecialType[] { SpecialType.ADRENALINE, SpecialType.DASH, SpecialType.FIRST_AID_SHOT, SpecialType.ENEMY_SCANNER, SpecialType.RECALL }) {
            assertFalse(SpecialPreviewSpec.isThrowable(t), t.id);
            assertNull(SpecialPreviewSpec.profileOf(t), t.id);
        }
        for (SpecialType t : new SpecialType[] { SpecialType.THOR_HAMMER, SpecialType.PHASE_TUNNEL, SpecialType.GRAPPLE_HOOK, SpecialType.LAND_MINE, SpecialType.FAKE_CRATE_LOW }) {
            assertFalse(SpecialPreviewSpec.isThrowable(t), t.id);
            assertNotNull(SpecialPreviewSpec.profileOf(t), t.id);
        }
        assertFalse(SpecialPreviewSpec.isThrowable(null));
        assertNull(SpecialPreviewSpec.profileOf(null));
    }

    @Test
    void syncCodeRoundTrips() {
        for (SpecialType t : SpecialType.values()) assertEquals(t, SpecialPreviewSpec.decodeSyncCode(SpecialPreviewSpec.encodeSyncCode(t)));
        assertEquals(0, SpecialPreviewSpec.encodeSyncCode(null));
        assertNull(SpecialPreviewSpec.decodeSyncCode(0));
        assertNull(SpecialPreviewSpec.decodeSyncCode(SpecialType.values().length + 1));
    }

    @Test
    void usePacketKeepsItsAction() {
        for (byte a : new byte[] { SpecialUsePacket.KEY, SpecialUsePacket.HOLD, SpecialUsePacket.CANCEL, SpecialUsePacket.CONFIRM }) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            new SpecialUsePacket(a).encode(buf);
            assertEquals(a, SpecialUsePacket.decode(buf).action());
        }
    }
}
