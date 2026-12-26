package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: GlassZonePacket.java
 * 目的: 伺服器 → 客戶端。告訴這位玩家「他現在所在的位置，子彈能不能打破並穿過一般玻璃」
 *   （大逃殺範圍內、團隊死鬥／佔點中才能；大廳等其他地方玻璃會擋子彈）。客戶端的子彈軌跡截斷（ClientBulletPath）用它判斷玻璃擋不擋。
 *   只在值改變時才送（GlassZoneSync）。
 */
public record GlassZonePacket(boolean breakable) {
    public void encode(FriendlyByteBuf buf) { buf.writeBoolean(breakable); }
    public static GlassZonePacket decode(FriendlyByteBuf buf) { return new GlassZonePacket(buf.readBoolean()); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.core.ClientBulletPath.glassBreakable = this.breakable));
        ctx.get().setPacketHandled(true);
    }
}
