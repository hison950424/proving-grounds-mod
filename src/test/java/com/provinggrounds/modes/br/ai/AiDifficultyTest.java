package com.provinggrounds.modes.br.ai;

import com.provinggrounds.modes.arena.ArenaManager;
import com.provinggrounds.modes.br.ai.AiDifficultyResolver.Part;
import com.provinggrounds.modes.br.ai.AiDifficultyResolver.Tier;
import com.provinggrounds.network.LobbyStatePacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** AI 強度四級：機率、反應時間、單獨設定的優先順序與清除時機、大廳封包。 */
class AiDifficultyTest {

    @AfterEach
    void reset() {
        AiRoster.clear();
        AiDifficultyResolver.setGlobal(Tier.MEDIUM);
    }

    @Test
    void headChanceMatchesTier() {
        RandomSource random = RandomSource.create(7);
        for (Tier t : Tier.values()) {
            int heads = 0, n = 20000;
            for (int i = 0; i < n; i++) if (AiDifficultyResolver.roll(t, random) == Part.HEAD) heads++;
            assertEquals(t.headPct, heads * 100.0 / n, 1.5, t.name());
        }
        assertEquals(List.of(30, 60, 90, 100), java.util.Arrays.stream(Tier.values()).map(t -> t.headPct).toList());
    }

    @Test
    void reactionStaysInRangeAndGetsFaster() {
        RandomSource random = RandomSource.create(7);
        int slower = Integer.MAX_VALUE;
        for (Tier t : Tier.values()) {
            for (int i = 0; i < 500; i++) {
                int r = AiDifficultyResolver.sampleReactionTicks(t, random);
                assertTrue(r >= t.reactMin && r <= t.reactMax, t.name());
            }
            assertTrue(t.reactMax < slower, t.name());
            slower = t.reactMin;
        }
    }

    @Test
    void defaultIsMediumAndOverrideWins() {
        assertEquals(Tier.MEDIUM, AiDifficultyResolver.global());
        UUID id = UUID.randomUUID();
        AiDifficultyResolver.setOverride(id, Tier.NIGHTMARE);
        AiDifficultyResolver.setGlobal(Tier.WEAK);
        assertEquals(Tier.NIGHTMARE, AiDifficultyResolver.getEffectiveTier(id));
        AiDifficultyResolver.setOverride(id, null);
        assertEquals(Tier.WEAK, AiDifficultyResolver.getEffectiveTier(id));
    }

    /** 同名 AI 的 UUID 固定：移除後重新加入，不可以沿用上一位的單獨設定。 */
    @Test
    void removingAiClearsItsOverride() {
        assertEquals(2, AiRoster.newSquad(2));
        AiRoster.Entry a = AiRoster.entries().get(0), b = AiRoster.entries().get(1);
        AiDifficultyResolver.setOverride(a.id(), Tier.STRONG);
        AiDifficultyResolver.setOverride(b.id(), Tier.WEAK);
        assertTrue(AiDifficultyResolver.decorate(a.name()).contains("[強]"));
        assertEquals("真人", AiDifficultyResolver.decorate("真人"));
        AiRoster.remove(a.id(), false);
        assertNull(AiDifficultyResolver.override(a.id()));
        assertEquals(Tier.WEAK, AiDifficultyResolver.override(b.id()));
        AiRoster.removeTeam(b.team());
        assertNull(AiDifficultyResolver.override(b.id()));
    }

    @Test
    void lobbyPacketKeepsTiers() {
        LobbyStatePacket p = new LobbyStatePacket(true, 6, 0, 0, 0, 4, -1, 0, true, false, 1, 0, 0,
            new ArenaManager.Settings(100, 10, 1000, 1, false, 2), new int[] { 1, 2, 3, 4, 5, 6, 7 }, "default", 0, true, 2,
            List.of(new LobbyStatePacket.AiEntry(UUID.randomUUID(), "AI01", 1000, -1),
                new LobbyStatePacket.AiEntry(UUID.randomUUID(), "AI02", 0, Tier.NIGHTMARE.ordinal())),
            List.of(new LobbyStatePacket.Entry(UUID.randomUUID(), "真人", 1, true, false, false, true, 0, false)), Tier.STRONG.ordinal(), 1, true, 3, 5);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        p.encode(buf);
        LobbyStatePacket q = LobbyStatePacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(p.ais(), q.ais());
        assertEquals(p.players(), q.players());
        assertEquals(p.aiTier(), q.aiTier());
        assertEquals(p.arena(), q.arena());
        assertEquals(p.minidmArmor(), q.minidmArmor());
        assertEquals(5, q.minidmAi());
    }
}
