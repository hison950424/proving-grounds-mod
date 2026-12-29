package com.provinggrounds.modes.br;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RankSystemTest {

    @Test
    void fullLobbyFourOrMoreTeamsGivesFullPoints() {
        var d = RankSystem.calculate(RankSystem.Queue.DUO, 1000, true, 1, 4, 3, 2);
        // 吃雞 +80；戰鬥分 (3*12 + 2*6)=48, 吃雞 ×1.5 = 72；黃金門票 -20 → +132
        assertEquals(1.0, d.teamScale(), 1e-6);
        assertEquals(80, d.placementScore());
        assertEquals(72, d.combatScore());
        assertEquals(20, d.entryFee());
        assertEquals(132, d.delta());
        assertEquals(1132, d.afterRp());
    }

    @Test
    void fewerThanFourTeamsScalesDownProgressively() {
        var d3 = RankSystem.calculate(RankSystem.Queue.SOLO, 0, true, 1, 3, 0, 0);
        var d2 = RankSystem.calculate(RankSystem.Queue.SOLO, 0, true, 1, 2, 0, 0);
        var d1 = RankSystem.calculate(RankSystem.Queue.SOLO, 0, true, 1, 1, 5, 0);
        assertEquals(60, d3.delta()); // 80 * 0.75
        assertEquals(40, d2.delta()); // 80 * 0.50
        assertEquals(0, d1.delta());  // 1 隊不計分
    }

    @Test
    void demotionShieldProtectsOnceThenAllowsDemotion() {
        var shielded = RankSystem.calculate(RankSystem.Queue.SQUAD, 1005, true, 6, 8, 0, 0);
        assertEquals(1000, shielded.afterRp());
        assertTrue(shielded.shieldUsed());
        assertFalse(shielded.nextShield());
        assertEquals(RankSystem.Tier.GOLD, shielded.afterTier());

        var demoted = RankSystem.calculate(RankSystem.Queue.SQUAD, 1000, false, 6, 8, 0, 0);
        assertEquals(980, demoted.afterRp());
        assertFalse(demoted.shieldUsed());
        assertTrue(demoted.nextShield());
        assertEquals(RankSystem.Tier.SILVER, demoted.afterTier());
    }

    @Test
    void duelWinGivesPlacementAndMultipliedCombat() {
        // 青銅 0 RP、門票 0：勝 +60，戰鬥 (5*2+3)=13 ×1.25=16
        var d = RankSystem.calculateDuel(RankSystem.Track.TDM, 0, false, RankSystem.Result.WIN, 5, 3, false);
        assertEquals(60, d.placementScore());
        assertEquals(16, d.combatScore());
        assertEquals(76, d.delta());
    }

    @Test
    void duelDrawAndLossAndCombatCap() {
        var draw = RankSystem.calculateDuel(RankSystem.Track.DOM, 100, false, RankSystem.Result.DRAW, 0, 0, false);
        assertEquals(25, draw.delta());
        var loss = RankSystem.calculateDuel(RankSystem.Track.DOM, 100, false, RankSystem.Result.LOSS, 100, 0, false);
        assertEquals(RankSystem.DUEL_COMBAT_CAP, loss.combatScore()); // 戰鬥分上限
        assertEquals(0, loss.placementScore());
    }

    @Test
    void duelAbandonIsLossWithPenaltyAndNoCombat() {
        var d = RankSystem.calculateDuel(RankSystem.Track.TDM, 300, false, RankSystem.Result.WIN, 20, 5, true);
        assertEquals(0, d.placementScore());
        assertEquals(0, d.combatScore());
        assertEquals(RankSystem.ABANDON_PENALTY, d.abandonPenalty());
        assertEquals(280, d.afterRp());
    }

    @Test
    void duelDemotionShieldWorks() {
        var d = RankSystem.calculateDuel(RankSystem.Track.TDM, 1005, true, RankSystem.Result.LOSS, 0, 0, false);
        assertTrue(d.shieldUsed());
        assertEquals(1000, d.afterRp());
    }

    @Test
    void brAbandonIsLastPlaceNoCombat() {
        var d = RankSystem.calculate(RankSystem.Queue.SOLO, 100, false, 1, 8, 9, 9, true);
        assertEquals(0, d.placementScore());
        assertEquals(0, d.combatScore());
        assertEquals(RankSystem.ABANDON_PENALTY, d.abandonPenalty());
    }

    @Test
    void entryFeeAndDemotionShieldFollowEveryTierBoundary() {
        RankSystem.Tier[] all = RankSystem.Tier.values();
        for (int i = 0; i < all.length; i++) {
            assertEquals(i * 500, all[i].minRp);
            assertEquals(i * 10, RankSystem.calculateDuel(RankSystem.Track.DOM, all[i].minRp, true, RankSystem.Result.LOSS, 0, 0, false).entryFee());
            if (i == 0) continue;
            var kept = RankSystem.calculateDuel(RankSystem.Track.DOM, all[i].minRp + 5, true, RankSystem.Result.LOSS, 0, 0, false);
            assertTrue(kept.shieldUsed());
            assertEquals(all[i].minRp, kept.afterRp());
            var down = RankSystem.calculateDuel(RankSystem.Track.DOM, kept.afterRp(), kept.nextShield(), RankSystem.Result.LOSS, 0, 0, false);
            assertEquals(all[i - 1], down.afterTier());
            assertTrue(down.nextShield());
        }
    }
}
