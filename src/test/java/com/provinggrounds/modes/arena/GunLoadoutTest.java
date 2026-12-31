package com.provinggrounds.modes.arena;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 團隊死鬥配槍的規則：電池數量、投擲物不重複、不合法內容換回預設、存檔來回一致。 */
final class GunLoadoutTest {

    private static final GunLoadout.Arsenal ARSENAL = new GunLoadout.Arsenal() {
        @Override public boolean large(String gun) { return Set.of("t:ak", "t:awp").contains(gun); }
        @Override public boolean small(String gun) { return gun.equals("t:glock"); }
        @Override public boolean fits(String gun, String type, String a) { return type.equals("SCOPE") ? a.startsWith("t:scope") : type.equals("MUZZLE") && a.equals("t:brake"); }
        @Override public Map<String, String> defaults(String gun) { return Map.of("SCOPE", "t:scope_dot", "MUZZLE", "t:brake"); }
        @Override public String defaultLarge() { return "t:ak"; }
        @Override public String defaultSmall() { return "t:glock"; }
    };

    @Test
    void batteriesFollowArmorLevel() {
        int[][] want = { { 0, 0 }, { 0, 1 }, { 1, 1 }, { 1, 2 }, { 2, 2 } };
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i][0], GunLoadout.largeBatteries(i));
            assertEquals(want[i][1], GunLoadout.smallBatteries(i));
        }
    }

    @Test
    void emptyLoadoutGetsDefaults() {
        GunLoadout l = new GunLoadout().sanitize(ARSENAL);
        assertEquals("t:ak", l.large);
        assertEquals("t:glock", l.small);
        assertNotEquals(l.throwA, l.throwB);
        assertEquals("t:scope_dot", l.attachments("t:ak", ARSENAL).get("SCOPE"));
    }

    @Test
    void throwablesMayRepeat() {
        GunLoadout l = new GunLoadout();
        String a = l.throwA, b = l.throwB;
        l.setThrowable(true, b); // 兩格可以選一樣的：不互換、不改另一格
        assertEquals(b, l.throwA);
        assertEquals(b, l.throwB);
        l.setThrowable(false, a);
        assertEquals(b, l.throwA);
        assertEquals(a, l.throwB);
        for (String x : GunLoadout.THROWABLES) for (String y : GunLoadout.THROWABLES) {
            l.throwA = x;
            l.throwB = y;
            l.sanitize(ARSENAL);
            assertEquals(x, l.throwA); // 合法的兩個都原樣保留，包含一樣的
            assertEquals(y, l.throwB);
        }
        l.throwA = "minecraft:tnt";
        l.throwB = "provinggrounds:frag_grenade";
        l.sanitize(ARSENAL);
        assertTrue(GunLoadout.THROWABLES.contains(l.throwA)); // 不合法的退回預設
        assertEquals("provinggrounds:frag_grenade", l.throwB);
    }

    @Test
    void illegalContentIsReplaced() {
        GunLoadout l = new GunLoadout();
        l.large = "t:glock"; // 小槍放到大槍
        l.small = "t:none";
        l.setAttachment("t:ak", "SCOPE", "x:cheat", ARSENAL);
        l.setAttachment("t:none", "SCOPE", "t:scope_dot", ARSENAL);
        l.sanitize(ARSENAL);
        assertEquals("t:ak", l.large);
        assertEquals("t:glock", l.small);
        assertEquals(Map.of("MUZZLE", "t:brake"), l.attachments("t:ak", ARSENAL));
        assertFalse(l.customized("t:none"));
    }

    @Test
    void savedLoadoutRoundTripsIncludingEmptyAttachments() {
        GunLoadout l = new GunLoadout().sanitize(ARSENAL);
        l.large = "t:awp";
        l.setAttachment("t:awp", "SCOPE", "t:scope_8x", ARSENAL);
        l.setAttachment("t:glock", "SCOPE", "", ARSENAL);
        l.setAttachment("t:glock", "MUZZLE", "", ARSENAL); // 全部拆掉也要記住，不能變回預設
        l.setThrowable(false, "provinggrounds:flash_grenade");
        GunLoadout r = GunLoadout.fromTag(l.toTag()).sanitize(ARSENAL);
        assertEquals("t:awp", r.large);
        assertEquals("t:scope_8x", r.attachments("t:awp", ARSENAL).get("SCOPE"));
        assertTrue(r.attachments("t:glock", ARSENAL).isEmpty());
        assertEquals("provinggrounds:flash_grenade", r.throwB);
        assertEquals(l.toTag(), r.toTag());
        r.resetAttachments("t:glock");
        assertEquals(2, r.attachments("t:glock", ARSENAL).size());
    }
}
