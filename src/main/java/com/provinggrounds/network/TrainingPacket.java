package com.provinggrounds.network;

import com.provinggrounds.client.ClientTrainingState;
import com.provinggrounds.venue.VenueCombat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: TrainingPacket.java
 * 目的: 訓練場選槍（雙向）。
 *   伺服器 → 客戶端：value＝自己現在是不是在訓練場、dm＝自己現在是不是在迷你死鬥（兩個任一變動時才送；m40 加 dm）。
 *   客戶端 → 伺服器：「領取配槍」，伺服器確認人真的在訓練場才把目前配法的槍與投擲物發到身上（value 不用）。
 */
public record TrainingPacket(boolean value, boolean dm) {

    public void encode(FriendlyByteBuf buf) { buf.writeBoolean(value); buf.writeBoolean(dm); }

    public static TrainingPacket decode(FriendlyByteBuf buf) { return new TrainingPacket(buf.readBoolean(), buf.readBoolean()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) { ClientTrainingState.set(value); ClientTrainingState.setDeathmatch(dm); }
            else VenueCombat.claimTrainingGear(p);
        });
        ctx.get().setPacketHandled(true);
    }
}
