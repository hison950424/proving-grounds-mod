package com.provinggrounds.network;

import com.provinggrounds.ui.PgHitMarkerHud;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: S2CHitMarkerPacket.java
 * 目的: 計畫書 47-04 伺服器命中結算後回傳給射手客戶端的準心命中標記與音效（白標／護甲色標／碎甲／爆頭紅標）。
 */
public record S2CHitMarkerPacket(byte kind, int tierColor, boolean fatal) {

    public static final byte KIND_BODY = 0;
    public static final byte KIND_ARMOR = 1;
    public static final byte KIND_ARMOR_BREAK = 2;
    public static final byte KIND_HEADSHOT = 3;

    public static void encode(S2CHitMarkerPacket pkt, FriendlyByteBuf buf) {
        buf.writeByte(pkt.kind);
        buf.writeInt(pkt.tierColor);
        buf.writeBoolean(pkt.fatal);
    }

    public static S2CHitMarkerPacket decode(FriendlyByteBuf buf) {
        return new S2CHitMarkerPacket(buf.readByte(), buf.readInt(), buf.readBoolean());
    }

    public static void handle(S2CHitMarkerPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> PgHitMarkerHud.trigger(pkt.kind, pkt.tierColor, pkt.fatal));
        ctx.get().setPacketHandled(true);
    }
}
