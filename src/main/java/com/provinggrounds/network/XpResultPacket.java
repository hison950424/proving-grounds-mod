package com.provinggrounds.network;

import com.provinggrounds.data.PlayerDataManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: XpResultPacket.java
 * 目的: 伺服器 → 客戶端（只給本人）。對局結束後的經驗值動畫（ui/ClientXpResult）：本場加了多少、加之前加之後的累計經驗，
 *   以及這段範圍內每一級的起點門檻（等級曲線改了客戶端也不用跟著改）。只用來顯示。
 *   一定要在排位結算封包（RankResultPacket）之後送，客戶端會等排位動畫播完才播這個。
 */
public record XpResultPacket(String label, long beforeXp, long afterXp, int startLevel, long[] thresholds) {

    /** 跨級過多時只保留最後這麼多級（動畫不用從好幾十級前開始播）。 */
    private static final int MAX_LEVELS = 24;

    /** 本場已經加進玩家身上的 gained 點經驗之後呼叫；gained <= 0 不送。 */
    public static void send(ServerPlayer p, String label, long gained) {
        if (gained <= 0 || com.provinggrounds.modes.br.ai.AiIds.isAi(p.getUUID())) return; // AI 沒有客戶端也沒有永久經驗
        long after = PlayerDataManager.get().getStats(p).xp;
        long before = Math.max(0, after - gained);
        int endLevel = PlayerDataManager.levelFor(after);
        int startLevel = Math.max(PlayerDataManager.levelFor(before), endLevel - MAX_LEVELS + 1);
        long[] thr = new long[endLevel - startLevel + 2];
        for (int i = 0; i < thr.length; i++) thr[i] = PlayerDataManager.levelStartXp(startLevel + i);
        PGNetwork.sendTo(p, new XpResultPacket(label, before, after, startLevel, thr));
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(label, 64);
        buf.writeVarLong(beforeXp);
        buf.writeVarLong(afterXp);
        buf.writeVarInt(startLevel);
        buf.writeVarInt(thresholds.length);
        for (long v : thresholds) buf.writeVarLong(v);
    }

    public static XpResultPacket decode(FriendlyByteBuf buf) {
        String label = buf.readUtf(64);
        long before = buf.readVarLong(), after = buf.readVarLong();
        int start = buf.readVarInt();
        int n = Math.max(2, Math.min(64, buf.readVarInt()));
        long[] thr = new long[n];
        for (int i = 0; i < n; i++) thr[i] = buf.readVarLong();
        return new XpResultPacket(label, before, after, start, thr);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.ui.ClientXpResult.play(label, beforeXp, afterXp, startLevel, thresholds)));
        ctx.get().setPacketHandled(true);
    }
}
