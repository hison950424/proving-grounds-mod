package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: DomGearPacket.java
 * 目的: 伺服器 → 客戶端。佔點整場特殊物品的狀態（計畫書 8）：
 *   choice = 大廳選的那一種（SpecialType 的順序）；inMatch = 佔點進行中、而且有發特殊物品；
 *   gear = 比賽中的那一種（-1 = 沒有）；used = 這回合用過了。
 */
public record DomGearPacket(boolean inMatch, int choice, int gear, boolean used) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DomGearPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "dom_gear"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DomGearPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), DomGearPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(inMatch);
        buf.writeVarInt(choice);
        buf.writeVarInt(gear);
        buf.writeBoolean(used);
    }

    public static DomGearPacket decode(RegistryFriendlyByteBuf buf) {
        return new DomGearPacket(buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.client.ClientDomGear.set(this)));
}

    public static void handle(DomGearPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
