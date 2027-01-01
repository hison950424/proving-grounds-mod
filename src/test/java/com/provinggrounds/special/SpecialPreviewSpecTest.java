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
    void thrownItemsFlyLikeGrenadesExceptTheWeightlessOnes() {
        for (SpecialType t : SpecialType.values()) {
            boolean weightless = t == SpecialType.WARP_PEARL || t == SpecialType.FIRE_DRILL || t == SpecialType.BLACK_HOLE;
            assertEquals(SpecialPreviewSpec.isThrowable(t) && !weightless, SpecialPreviewSpec.grenadeFlight(t), t.id);
        }
        assertFalse(SpecialPreviewSpec.grenadeFlight(null));
    }

    @Test
    void throwPhysicsMatchesTheGrenadeNumbers() {
        assertEquals(2.0f, com.provinggrounds.core.ThrowPhysics.speed(false));
        assertEquals(1.54f * 0.65f, com.provinggrounds.core.ThrowPhysics.speed(true), 1e-6);
        var v = com.provinggrounds.core.ThrowPhysics.velocity(new net.minecraft.world.phys.Vec3(1, 0, 0), false);
        assertEquals(2.0, v.x, 1e-6);
        assertEquals(0.08, v.y, 1e-6);
        assertEquals(0.20, com.provinggrounds.core.ThrowPhysics.velocity(new net.minecraft.world.phys.Vec3(0, 0, 1), true).y, 1e-6);
        // 反彈：撞到的那一軸反向剩 60%，其餘兩軸剩 75%
        var b = com.provinggrounds.core.ThrowPhysics.bounce(new net.minecraft.world.phys.Vec3(1, -1, 2), net.minecraft.core.Direction.UP);
        assertEquals(0.75, b.x, 1e-9);
        assertEquals(0.6, b.y, 1e-9);
        assertEquals(1.5, b.z, 1e-9);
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

    @Test
    void placementItemsAreHeldAndConfirmedNotInstant() {
        for (SpecialType t : new SpecialType[] { SpecialType.LAND_MINE, SpecialType.FIRE_MINE, SpecialType.SHOCK_MINE, SpecialType.RECON_MINE,
            SpecialType.FAKE_CRATE_LOW, SpecialType.FAKE_CRATE_MID, SpecialType.FAKE_CRATE_HIGH, SpecialType.QUICK_TOWER,
            SpecialType.FOLD_COVER, SpecialType.SKY_BRIDGE }) {
            assertTrue(SpecialPreviewSpec.isPlacement(t), t.id);
            assertTrue(SpecialPreviewSpec.needsAim(t), t.id); // 先拿出、預覽，右鍵確認才放
            assertFalse(SpecialPreviewSpec.isThrowable(t), t.id);
        }
        // 方塊輪廓：掩體、空橋、鷹架、假箱與投擲結構；地雷、絆線、線圈、跳板畫放置點加範圍
        for (SpecialType t : new SpecialType[] { SpecialType.FOLD_COVER, SpecialType.SKY_BRIDGE, SpecialType.QUICK_TOWER, SpecialType.FAKE_CRATE_HIGH,
            SpecialType.STRUCTURAL_FOAM, SpecialType.BLAST_BUNKER, SpecialType.ILLEGAL_SHACK, SpecialType.GROUND_PILLAR, SpecialType.ROADWORKS,
            SpecialType.HOGWARTS_STAIRS, SpecialType.QUICK_CEMENT }) assertTrue(SpecialPreviewSpec.placesBlocks(t), t.id);
        for (SpecialType t : new SpecialType[] { SpecialType.LAND_MINE, SpecialType.FLASH_TRIPWIRE, SpecialType.STATIC_COIL, SpecialType.SPRING_PAD }) {
            assertTrue(SpecialPreviewSpec.isDevicePlacement(t), t.id);
            assertFalse(SpecialPreviewSpec.placesBlocks(t), t.id);
        }
        // 丟出去才放的本來就走投擲流程，不算站著放的放置類
        assertFalse(SpecialPreviewSpec.isPlacement(SpecialType.STRUCTURAL_FOAM));
        // 自己身上的效果維持按下即用
        assertFalse(SpecialPreviewSpec.needsAim(SpecialType.SMOKE_BURST));
        assertFalse(SpecialPreviewSpec.needsAim(SpecialType.FAKE_SOUND));
        assertFalse(SpecialPreviewSpec.isPlacement(null));
    }
}
