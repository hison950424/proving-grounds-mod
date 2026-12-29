package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: AchievementUnlockPacket.java　目的: 伺服器 → 客戶端（只給本人）。解鎖一個成就，客戶端跳出通知（第 35 批）。只用來顯示。 */
public record AchievementUnlockPacket(String id) {

    public void encode(FriendlyByteBuf buf) { buf.writeUtf(id, 64); }

    public static AchievementUnlockPacket decode(FriendlyByteBuf buf) { return new AchievementUnlockPacket(buf.readUtf(64)); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.ui.ClientAchievementToast.push(id)));
        ctx.get().setPacketHandled(true);
    }
}
