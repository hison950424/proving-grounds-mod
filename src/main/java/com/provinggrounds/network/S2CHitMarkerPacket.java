package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.ui.PgHitMarkerHud;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: S2CHitMarkerPacket.java
 * 目的: 計畫書 47-04 伺服器命中結算後回傳給射手客戶端的準心命中標記與音效（白標／護甲色標／碎甲／爆頭紅標）。
 */
public record S2CHitMarkerPacket(byte kind, int tierColor, boolean fatal) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CHitMarkerPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "s2_c_hit_marker"));
    public static final StreamCodec<RegistryFriendlyByteBuf, S2CHitMarkerPacket> STREAM_CODEC =
        CustomPacketPayload.codec(S2CHitMarkerPacket::encode, S2CHitMarkerPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final byte KIND_BODY = 0;
    public static final byte KIND_ARMOR = 1;
    public static final byte KIND_ARMOR_BREAK = 2;
    public static final byte KIND_HEADSHOT = 3;

    public static void encode(S2CHitMarkerPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeByte(pkt.kind);
        buf.writeInt(pkt.tierColor);
        buf.writeBoolean(pkt.fatal);
    }

    public static S2CHitMarkerPacket decode(RegistryFriendlyByteBuf buf) {
        return new S2CHitMarkerPacket(buf.readByte(), buf.readInt(), buf.readBoolean());
    }

    public static void handle(S2CHitMarkerPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgHitMarkerHud.trigger(pkt.kind, pkt.tierColor, pkt.fatal));
}
}
