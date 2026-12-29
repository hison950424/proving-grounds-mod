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
    /** 預設：每個 AI 單獨設定。 */
    private boolean perAi = true;

    private static AiTierStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(AiTierStore::load, AiTierStore::new, FILE);
    }

    private static AiTierStore load(CompoundTag tag) {
        AiTierStore s = new AiTierStore();
        s.tier = tag.contains("tier") ? tag.getInt("tier") : s.tier;
        s.perAi = !tag.contains("perAi") || tag.getBoolean("perAi"); // 舊存檔沒有這欄：改成預設的單獨設定（原本的全場強度仍保留在 tier）
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("tier", tier);
        tag.putBoolean("perAi", perAi);
        return tag;
    }

    /** 伺服器啟動：把存下的全場強度套回去。 */
    public static void restore(MinecraftServer server) {
        AiTierStore s = get(server);
        AiDifficultyResolver.setGlobal(AiDifficultyResolver.Tier.byOrdinal(s.tier));
        AiDifficultyResolver.setPerAi(s.perAi);
    }

    /** 管理員改了全場強度：存起來。 */
    public static void save(MinecraftServer server, boolean perAi, AiDifficultyResolver.Tier value) {
        AiTierStore s = get(server);
        s.perAi = perAi;
        s.tier = value.ordinal();
        s.setDirty();
    }
}
