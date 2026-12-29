package com.provinggrounds.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: AchievementDataPacket.java　目的: 伺服器 → 客戶端（只給本人）。自己的成就進度（AchProgress 的存檔格式，加上等級與經驗；第 35 批）。 */
public record AchievementDataPacket(CompoundTag data) {

    public void encode(FriendlyByteBuf buf) { buf.writeNbt(data); }

    public static AchievementDataPacket decode(FriendlyByteBuf buf) {
        CompoundTag t = buf.readAnySizeNbt();
        return new AchievementDataPacket(t == null ? new CompoundTag() : t);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.ui.AchievementScreen.receive(data)));
        ctx.get().setPacketHandled(true);
    }
}
