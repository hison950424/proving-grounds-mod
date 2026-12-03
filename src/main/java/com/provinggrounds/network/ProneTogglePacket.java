package com.provinggrounds.network;

import com.provinggrounds.core.ProneManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: ProneTogglePacket.java
 * 目的: 客戶端 → 伺服器。玩家按下趴下鍵（切換趴下／站起）；toCrouch＝趴著按蹲下鍵（計畫書 AJ-02：只做趴下→蹲下，不會趴下）。能不能趴、冷卻都由伺服器判斷。
 */
public record ProneTogglePacket(boolean toCrouch) {

    /** 獨立趴下鍵。 */
    public ProneTogglePacket() { this(false); }

    public void encode(FriendlyByteBuf buf) { buf.writeBoolean(toCrouch); }

    public static ProneTogglePacket decode(FriendlyByteBuf buf) {
        return new ProneTogglePacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) ProneManager.toggle(p, toCrouch);
        });
        ctx.get().setPacketHandled(true);
    }
}
