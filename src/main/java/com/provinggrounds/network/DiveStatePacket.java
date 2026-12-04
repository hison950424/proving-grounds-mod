package com.provinggrounds.network;

import com.provinggrounds.client.ClientDiveData;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: DiveStatePacket.java
 * 目的: 伺服器 → 客戶端（只送本人）。計畫書 AM：開始／結束空中趴下的移動規則，由客戶端自己逐 tick 套用（玩家移動以客戶端為準，不會被回拉）。
 */
public record DiveStatePacket(boolean active, boolean dive, double dx, double dz, double base) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeBoolean(dive);
        buf.writeDouble(dx);
        buf.writeDouble(dz);
        buf.writeDouble(base);
    }

    public static DiveStatePacket decode(FriendlyByteBuf buf) {
        return new DiveStatePacket(buf.readBoolean(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            if (active) ClientDiveData.start(new ClientDiveData.State(dive, dx, dz, base));
            else ClientDiveData.stop();
        });
        ctx.get().setPacketHandled(true);
    }
}
