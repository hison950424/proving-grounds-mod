package com.provinggrounds.network;

import com.provinggrounds.modes.br.RankSystem;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: RankResultPacket.java
 * 目的: 伺服器 → 客戶端（只給本人）。競技結算前後的 RP，客戶端播放排位結算動畫（ui/ClientRankResult）。只用來顯示。
 *   大逃殺四種排位、團隊死鬥競技、佔點競技共用；也用於 /pg rank preview。
 */
public record RankResultPacket(String label, int beforeRp, int afterRp, boolean shieldUsed) {

    /** 競技結算後呼叫。整場不計分（只有 1 隊）就不播。 */
    public static void send(ServerPlayer p, RankSystem.MatchDelta d) {
        if (d.teamScale() <= 0) return;
        PGNetwork.sendTo(p, new RankResultPacket(d.label(), d.beforeRp(), d.afterRp(), d.shieldUsed()));
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(label, 64);
        buf.writeVarInt(beforeRp);
        buf.writeVarInt(afterRp);
        buf.writeBoolean(shieldUsed);
    }

    public static RankResultPacket decode(FriendlyByteBuf buf) {
        return new RankResultPacket(buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.ui.ClientRankResult.play(label, beforeRp, afterRp, shieldUsed)));
        ctx.get().setPacketHandled(true);
    }
}
