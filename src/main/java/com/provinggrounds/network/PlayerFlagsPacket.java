package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: PlayerFlagsPacket.java
 * 目的: 伺服器 → 客戶端。每位玩家（含 AI）身上的特殊道具外觀旗標（位元），別人身上的效果客戶端本來看不到：
 *   1 = 大頭模式；之後的道具（全反擊護盾等）接著用 2、4、8…。沒有旗標的人不在清單裡。
 */
public record PlayerFlagsPacket(Map<UUID, Integer> flags) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<PlayerFlagsPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "player_flags"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerFlagsPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), PlayerFlagsPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(flags.size());
        flags.forEach((id, f) -> {
            buf.writeUUID(id);
            buf.writeVarInt(f);
        });
    }

    public static PlayerFlagsPacket decode(RegistryFriendlyByteBuf buf) {
        int n = buf.readVarInt();
        Map<UUID, Integer> map = new HashMap<>();
        for (int i = 0; i < n; i++) {
            UUID id = buf.readUUID();
            map.put(id, buf.readVarInt());
        }
        return new PlayerFlagsPacket(map);
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.special.SpecialHooks.setClientFlags(this.flags)));
}

    public static void handle(PlayerFlagsPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
