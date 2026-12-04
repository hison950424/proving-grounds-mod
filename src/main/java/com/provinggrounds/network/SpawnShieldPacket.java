package com.provinggrounds.network;

import com.provinggrounds.client.ClientSpawnShield;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: SpawnShieldPacket.java
 * 目的: 計畫書 AP-08：伺服器告訴玩家自己的重生區保護開／關。
 */
public record SpawnShieldPacket(boolean active) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(active);
    }

    public static SpawnShieldPacket decode(FriendlyByteBuf buf) {
        return new SpawnShieldPacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> ClientSpawnShield.set(active));
        ctx.get().setPacketHandled(true);
    }
}
