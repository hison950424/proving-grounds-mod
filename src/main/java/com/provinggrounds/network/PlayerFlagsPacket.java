package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: PlayerFlagsPacket.java
 * 目的: 伺服器 → 客戶端。每位玩家（含 AI）身上的特殊道具外觀旗標（位元），別人身上的效果客戶端本來看不到：
 *   1 = 大頭模式；之後的道具（全反擊護盾等）接著用 2、4、8…。沒有旗標的人不在清單裡。
 */
public record PlayerFlagsPacket(Map<UUID, Integer> flags) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(flags.size());
        flags.forEach((id, f) -> {
            buf.writeUUID(id);
            buf.writeVarInt(f);
        });
    }

    public static PlayerFlagsPacket decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        Map<UUID, Integer> map = new HashMap<>();
        for (int i = 0; i < n; i++) {
            UUID id = buf.readUUID();
            map.put(id, buf.readVarInt());
        }
        return new PlayerFlagsPacket(map);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.special.SpecialHooks.setClientFlags(this.flags)));
        ctx.get().setPacketHandled(true);
    }
}
