package com.provinggrounds.data;

import com.provinggrounds.modes.br.ai.AiDifficultyResolver;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 檔案: AiTierStore.java
 * 目的: 記住管理員設定的「全場 AI 強度」，伺服器重啟後還原（單獨設定仍在對局結束時清除，不存檔）。
 */
public final class AiTierStore extends SavedData {

    public static final String FILE = "provinggrounds_ai_tier";

    private int tier = AiDifficultyResolver.Tier.MEDIUM.ordinal();

    private static AiTierStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(AiTierStore::load, AiTierStore::new, FILE);
    }

    private static AiTierStore load(CompoundTag tag) {
        AiTierStore s = new AiTierStore();
        s.tier = tag.contains("tier") ? tag.getInt("tier") : s.tier;
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("tier", tier);
        return tag;
    }

    /** 伺服器啟動：把存下的全場強度套回去。 */
    public static void restore(MinecraftServer server) {
        AiDifficultyResolver.setGlobal(AiDifficultyResolver.Tier.byOrdinal(get(server).tier));
    }

    /** 管理員改了全場強度：存起來。 */
    public static void save(MinecraftServer server, AiDifficultyResolver.Tier value) {
        AiTierStore s = get(server);
        s.tier = value.ordinal();
        s.setDirty();
    }
}
