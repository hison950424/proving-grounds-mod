package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.TeamManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: PingPacket.java
 * 目的: 標點（使用者回饋）。客戶端 → 伺服器：玩家按標點鍵（預設 X），準星指著的位置。
 *   伺服器檢查距離後轉給自己與同隊的人（PingSyncPacket）；不同隊看不到。旁觀者、太遠（超過 512 格）的不轉。
 *   mapOnly = true：在大地圖上左鍵點的標點（只有地圖標點，沒有畫面上的標點，也不受距離限制）。
 *   兩種都會更新自己的地圖標點（core/MapMarks，每人一個、不會過期）。
 */
public record PingPacket(double x, double y, double z, boolean mapOnly) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PingPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "ping"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PingPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), PingPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final double MAX_RANGE = 512;

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeBoolean(mapOnly);
    }

    public static PingPacket decode(RegistryFriendlyByteBuf buf) {
        return new PingPacket(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null || p.isSpectator()) return;
            if (!Double.isFinite(x) || !Double.isFinite(z)) return;
            if (mapOnly) {
                com.provinggrounds.core.MapMarks.set(p, x, z);
                return;
            }
            if (p.position().distanceToSqr(x, y, z) > MAX_RANGE * MAX_RANGE) return;
            com.provinggrounds.core.MapMarks.set(p, x, z);
            PingSyncPacket sync = new PingSyncPacket(p.getUUID(), p.getGameProfile().name(), x, y, z);
            for (ServerPlayer t : p.level().getServer().getPlayerList().getPlayers()) {
                if (t == p || (t.level() == p.level() && TeamManager.get().isSameTeam(t.getUUID(), p.getUUID()))) PGNetwork.sendTo(t, sync);
            }
        });
}

    public static void handle(PingPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
