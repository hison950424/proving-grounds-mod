package com.provinggrounds.network;

import com.provinggrounds.events.ManualPickup;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: PickupItemPacket.java　目的: 客戶端對準心指著的地上掉落物按下撿取鍵（右鍵或 F），伺服器檢查後撿起（計劃書 38）。 */
public record PickupItemPacket(int entityId) {

    public void encode(FriendlyByteBuf buf) { buf.writeVarInt(entityId); }

    public static PickupItemPacket decode(FriendlyByteBuf buf) { return new PickupItemPacket(buf.readVarInt()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) ManualPickup.tryPickup(p, entityId);
        });
        ctx.get().setPacketHandled(true);
    }
}
