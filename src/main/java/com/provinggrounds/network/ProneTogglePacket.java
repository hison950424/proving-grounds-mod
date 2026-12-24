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
public record ProneTogglePacket(boolean toCrouch, boolean moving, double dx, double dz, double speed) {

    /** 獨立趴下鍵（沒有移動資訊）。 */
    public ProneTogglePacket() { this(false, false, 0, 0, 0); }

    /** 趴著按蹲下鍵（AJ-02）。 */
    public ProneTogglePacket(boolean toCrouch) { this(toCrouch, false, 0, 0, 0); }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(toCrouch);
        buf.writeBoolean(moving);
        buf.writeDouble(dx);
        buf.writeDouble(dz);
        buf.writeDouble(speed);
    }

    public static ProneTogglePacket decode(FriendlyByteBuf buf) {
        return new ProneTogglePacket(buf.readBoolean(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) ProneManager.toggle(p, toCrouch, new ProneManager.MoveHint(moving, dx, dz, speed));
        });
        ctx.get().setPacketHandled(true);
    }
}
