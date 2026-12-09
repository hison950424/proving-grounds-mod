package com.provinggrounds.gun;

import com.provinggrounds.block.RopeLadderDamage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V067EmptyDrawLadderMedkitTest.java  目的: 戰術拋繩梯受擊、滿血可用醫療用品。 */
class V067EmptyDrawLadderMedkitTest {

    private static String source(String relative) throws IOException {
        return Files.readString(Path.of("src/main/java/com/provinggrounds/" + relative));
    }

    // ── 2. 戰術拋繩梯 ──

    @Test
    void ladderBreaksAfterFourBulletsOrTwoMeleeSwings() {
        int hp = RopeLadderDamage.MAX_HP;
        for (int i = 0; i < 3; i++) hp = RopeLadderDamage.remainingHp(hp, RopeLadderDamage.BULLET_DAMAGE);
        assertEquals(1, hp);
        assertEquals(0, RopeLadderDamage.remainingHp(hp, RopeLadderDamage.BULLET_DAMAGE));
        int afterOneSwing = RopeLadderDamage.remainingHp(RopeLadderDamage.MAX_HP, RopeLadderDamage.MELEE_DAMAGE);
        assertTrue(afterOneSwing > 0);
        assertEquals(0, RopeLadderDamage.remainingHp(afterOneSwing, RopeLadderDamage.MELEE_DAMAGE));
        assertEquals(0, RopeLadderDamage.remainingHp(1, 4), "耐久不會變負數");
    }

    @Test
    void hitOnAnyRungResolvesToItsOwnAnchor() {
        assertEquals(0, RopeLadderDamage.anchorOffset(n -> true, n -> n == 0, 10), "直接打中鉤爪");
        assertEquals(10, RopeLadderDamage.anchorOffset(n -> n <= 10, n -> n == 10, 10), "最底下那一節");
        assertEquals(-1, RopeLadderDamage.anchorOffset(n -> n < 3, n -> n == 5, 10), "中間斷開就不跨到上面那條");
        assertEquals(-1, RopeLadderDamage.anchorOffset(n -> false, n -> { throw new AssertionError("非繩梯不讀狀態"); }, 10));
    }

    @Test
    void bulletsAndMeleeAreWiredToTheLadder() throws IOException {
        String ballistics = source("gun/PgBulletBallistics.java");
        assertTrue(ballistics.contains("RopeLadderDamage.BULLET_DAMAGE"));
        assertTrue(ballistics.contains("laddersHit.add(anchor)"), "一顆子彈對同一條梯子只扣一次");
        assertTrue(source("network/MeleeGlassPacket.java").contains("RopeLadderDamage.MELEE_DAMAGE"));
        assertTrue(source("ui/ClientMeleeGlass.java").contains("RopeLadderBlock"));
    }

    // ── 3. 醫療用品 ──

    @Test
    void medkitUseDoesNotCheckHealth() throws IOException {
        String medkit = source("item/PgMedkitItem.java");
        assertFalse(medkit.contains("getHealth()"));
        assertFalse(medkit.contains("getMaxHealth()"));
        assertTrue(medkit.contains("player.startUsingItem(hand)"));
        assertTrue(medkit.contains("stack.shrink(1)"), "照樣消耗");
    }
}
