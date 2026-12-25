package com.provinggrounds.network;

import com.provinggrounds.modes.BattleRoyaleMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: SpectateCyclePacket.java　目的: 計劃書 9：旁觀時按鍵切換到下一位／上一位（不依賴準心點選）。dir = +1 下一位、-1 上一位。 */
public record SpectateCyclePacket(int dir) {

    public void encode(FriendlyByteBuf buf) { buf.writeByte(dir); }

    public static SpectateCyclePacket decode(FriendlyByteBuf buf) { return new SpectateCyclePacket(buf.readByte()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null && p.isSpectator()) BattleRoyaleMode.get().cycleSpectate(p, dir >= 0 ? 1 : -1);
        });
        ctx.get().setPacketHandled(true);
    }
}
