package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.core.WallClimb;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: WallClimbPacket.java
 * 目的: 客戶端 → 伺服器：窺探（AT-01）、攀爬（AT-02）、貼牆滑行（AT-03）、蹬牆跳（AT-04）請求與結束同步封包。
 */
public record WallClimbPacket(BlockPos wallPos, float yaw, byte action, float strafe, float fwd) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<WallClimbPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "wall_climb"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WallClimbPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), WallClimbPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final byte ACTION_START       = 0;
    public static final byte ACTION_CANCEL      = 1;
    public static final byte ACTION_DROP        = 2;
    public static final byte ACTION_START_SLIDE = 3;
    public static final byte ACTION_END_SLIDE   = 4;
    public static final byte ACTION_WALL_JUMP    = 5;
    public static final byte ACTION_SLIDE_CONVERT = 6;
    public static final byte ACTION_PEEK = 7;

    public WallClimbPacket(BlockPos wallPos, float yaw, byte action) {
        this(wallPos, yaw, action, 0.0f, 0.0f);
    }

    /** 主動取消（保留舊路徑備援）。 */
    public static WallClimbPacket cancel() {
        return new WallClimbPacket(BlockPos.ZERO, Float.NaN, ACTION_CANCEL, 0.0f, 0.0f);
    }

    /** AT-01 / AT-03：窺探或貼牆滑行中按跳躍鍵鬆手（或 60 ticks 超時）進入自由落體鎖定。 */
    public static WallClimbPacket drop() {
        return new WallClimbPacket(BlockPos.ZERO, Float.NaN, ACTION_DROP, 0.0f, 0.0f);
    }

    /** AT-03：貼近 >= 3.5 格高牆進入貼牆滑行。 */
    public static WallClimbPacket slide(BlockPos wallPos, float yaw) {
        return new WallClimbPacket(wallPos, yaw, ACTION_START_SLIDE, 0.0f, 0.0f);
    }

    /** AT-03：貼牆滑行因觸地或滑離牆體自然結束（無自由落體鎖）。 */
    public static WallClimbPacket slideStop() {
        return new WallClimbPacket(BlockPos.ZERO, Float.NaN, ACTION_END_SLIDE, 0.0f, 0.0f);
    }

    /** AY-02：貼牆滑行過程偵測到牆頂開口（0.5 格轉窺探／>= 1.0 格依模式轉攀爬或窺探）。 */
    public static WallClimbPacket slideConvert(BlockPos wallPos, float yaw) {
        return new WallClimbPacket(wallPos, yaw, ACTION_SLIDE_CONVERT, 0.0f, 0.0f);
    }

    /** AT-01：抓住牆緣進入窺探（與翻越請求分開，伺服器才能正確登記掛牆狀態）。 */
    public static WallClimbPacket peek(BlockPos wallPos, float yaw) {
        return new WallClimbPacket(wallPos, yaw, ACTION_PEEK, 0.0f, 0.0f);
    }

    /** AT-04：依當前 LookYaw 與方向鍵觸發蹬牆跳。 */
    public static WallClimbPacket wallJump(float lookYaw, float strafe, float fwd) {
        return new WallClimbPacket(BlockPos.ZERO, lookYaw, ACTION_WALL_JUMP, strafe, fwd);
    }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(wallPos);
        buf.writeFloat(yaw);
        buf.writeByte(action);
        buf.writeFloat(strafe);
        buf.writeFloat(fwd);
    }

    public static WallClimbPacket decode(RegistryFriendlyByteBuf buf) {
        return new WallClimbPacket(buf.readBlockPos(), buf.readFloat(), buf.readByte(), buf.readFloat(), buf.readFloat());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                switch (action) {
                    case ACTION_DROP -> WallClimb.dropWithFreeFallLock(sender);
                    case ACTION_CANCEL -> WallClimb.cancelServerByInput(sender);
                    case ACTION_START_SLIDE -> WallClimb.startSlideServer(sender, wallPos, yaw);
                    case ACTION_END_SLIDE -> WallClimb.endSlideClean(sender);
                    case ACTION_WALL_JUMP -> WallClimb.startWallJumpServer(sender, yaw, strafe, fwd);
                    case ACTION_SLIDE_CONVERT -> WallClimb.convertSlideServer(sender, wallPos, yaw);
                    case ACTION_PEEK -> WallClimb.startPeekFromClient(sender, wallPos, yaw);
                    default -> WallClimb.startServer(sender, wallPos, yaw);
                }
            }
        });
}

    public static void handle(WallClimbPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
