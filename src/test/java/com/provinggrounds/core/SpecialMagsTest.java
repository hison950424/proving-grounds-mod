package com.provinggrounds.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 特殊彈匣傷害規則（第 8 批）。數值是「乘在 TACZ 已套用傷害上」的換算結果。 */
class SpecialMagsTest {

    @Test
    void armorPiercingMoreShieldSameHpAsTaczAlreadyGives() {
        SpecialMags.Effect e = SpecialMags.effectOf("tacz:ammo_mod_fmj");
        assertNotNull(e);
        assertEquals(1.25 / 0.9, e.shield(), 1e-9);
        assertEquals(1.0, e.hp(), 1e-9); // TACZ 自己已經 ×0.9＝對血量 -10%
        assertFalse(e.burn());
        assertEquals(1.25, e.shield() * 0.9, 1e-9); // 換回相對普通子彈：護盾 +25%
        assertEquals(0.90, e.hp() * 0.9, 1e-9);     // 血量 -10%
    }

    @Test
    void hollowPointMoreHpLessShield() {
        SpecialMags.Effect e = SpecialMags.effectOf("tacz:ammo_mod_hp");
        assertNotNull(e);
        assertEquals(0.80, e.shield() * 1.3, 1e-9);
        assertEquals(1.20, e.hp() * 1.3, 1e-9);
    }

    @Test
    void incendiaryLosesBonusDamageAndBurns() {
        SpecialMags.Effect e = SpecialMags.effectOf("tacz:ammo_mod_i");
        assertNotNull(e);
        assertEquals(1.0, e.shield() * 1.1, 1e-9);
        assertEquals(1.0, e.hp() * 1.1, 1e-9);
        assertTrue(e.burn());
    }

    @Test
    void slugAndNormalMagsUnchanged() {
        assertNull(SpecialMags.effectOf("tacz:ammo_mod_slug"));
        assertNull(SpecialMags.effectOf("tacz:extended_mag_3"));
        assertNull(SpecialMags.effectOf(null));
    }

    @Test
    void specialMagIdsAreRecognized() {
        for (String id : new String[] { "tacz:ammo_mod_fmj", "tacz:ammo_mod_hp", "tacz:ammo_mod_i", "tacz:ammo_mod_slug",
                "tacz:ammo_mod_he", "tacz:ammo_mod_overpressure_recoil" }) {
            assertTrue(SpecialMags.isSpecial(id), id);
        }
        assertFalse(SpecialMags.isSpecial("tacz:extended_mag_3"));
        assertFalse(SpecialMags.isSpecial("tacz:sniper_extended_mag_2"));
        assertFalse(SpecialMags.isSpecial((String) null));
    }
}
