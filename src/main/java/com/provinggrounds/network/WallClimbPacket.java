package com.provinggrounds.network;

import com.provinggrounds.core.WallClimb;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: WallClimbPacket.java
 * 目的: 客戶端 → 伺服器：窺探（AT-01）、攀爬（AT-02）、貼牆滑行（AT-03）請求與結束同步封包。
 */
public record WallClimbPacket(BlockPos wallPos, float yaw, byte action) {

    public static final byte ACTION_START       = 0;
    public static final byte ACTION_CANCEL      = 1;
    public static final byte ACTION_DROP        = 2;
    public static final byte ACTION_START_SLIDE = 3;
    public static final byte ACTION_END_SLIDE   = 4;

    /** 主動取消窺探／攀爬並彈離牆面（A/S/D）。 */
    public static WallClimbPacket cancel() {
        return new WallClimbPacket(BlockPos.ZERO, Float.NaN, ACTION_CANCEL);
    }

    /** AT-01 / AT-03：窺探或貼牆滑行中按跳躍鍵鬆手（或 60 ticks 超時）進入自由落體鎖定。 */
    public static WallClimbPacket drop() {
        return new WallClimbPacket(BlockPos.ZERO, Float.NaN, ACTION_DROP);
    }

    /** AT-03：貼近 >= 3.5 格高牆進入貼牆滑行。 */
    public static WallClimbPacket slide(BlockPos wallPos, float yaw) {
        return new WallClimbPacket(wallPos, yaw, ACTION_START_SLIDE);
    }

    /** AT-03：貼牆滑行因觸地或滑離牆體自然結束（無自由落體鎖）。 */
    public static WallClimbPacket slideStop() {
        return new WallClimbPacket(BlockPos.ZERO, Float.NaN, ACTION_END_SLIDE);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(wallPos);
        buf.writeFloat(yaw);
        buf.writeByte(action);
    }

    public static WallClimbPacket decode(FriendlyByteBuf buf) {
        return new WallClimbPacket(buf.readBlockPos(), buf.readFloat(), buf.readByte());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer sender = ctx.get().getSender();
            if (sender != null) {
                switch (action) {
                    case ACTION_DROP -> WallClimb.dropWithFreeFallLock(sender);
                    case ACTION_CANCEL -> WallClimb.cancelServerByInput(sender);
                    case ACTION_START_SLIDE -> WallClimb.startSlideServer(sender, wallPos, yaw);
                    case ACTION_END_SLIDE -> WallClimb.endSlideClean(sender);
                    default -> WallClimb.startServer(sender, wallPos, yaw);
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
