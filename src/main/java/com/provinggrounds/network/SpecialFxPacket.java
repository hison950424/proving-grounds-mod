package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: SpecialFxPacket.java
 * 目的: 伺服器 → 客戶端。特殊物品的客戶端效果：
 *   COUGH       咳嗽（視角先上揚再往下）；
 *   DISORIENT   失去方向感：a = 方向（0 前、1 後、2 左、3 右），b = 持續 tick；
 *   RADAR       雷達脈衝：在 (x, y, z) 畫一圈往外擴散的環，a = 半徑；
 *   SELF_REVIVE 自救讀條：a = 剩下 tick、b = 總 tick（a = 0 代表結束）；
 *   AIM_TARGET  自瞄目標：a = 實體編號 + 1（0 代表沒有目標）。
 */
public record SpecialFxPacket(byte kind, int a, int b, double x, double y, double z) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SpecialFxPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "special_fx"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpecialFxPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), SpecialFxPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final byte COUGH = 0, DISORIENT = 1, RADAR = 2, SELF_REVIVE = 3, PEARL = 4, FORCE_LOOK_UP = 5; // PEARL：a = 1 傳送珠飛行中、0 結束；FORCE_LOOK_UP：強制看向正上方

    public static final byte AIM_TARGET = 6;
    /** 攝影機改看某個實體：a = 實體編號 + 1（0 = 還原）。視角互換與無人機用。 */
    public static final byte CAMERA = 7;
    /** 火牆新增一個牆點：a = 牆編號、b = 剩餘 tick、(x, y, z) = 牆點（客戶端 ClientFireWall 畫牆）。 */
    public static final byte WALL = 8;
    /** 區域外觀（special/ZoneFx）：a = 打包的形狀／半徑／高度／顏色、b = 持續 tick、(x, y, z) = 中心。 */
    public static final byte ZONE = 9;
    /** 雷射線：LINE_A = 起點（a = 線編號、b = 持續 tick | 顏色 << 16），LINE_B = 終點（a = 線編號）。 */
    public static final byte LINE_A = 10, LINE_B = 11;
    /** 螢幕震盪（a = 持續 tick）。 */
    public static final byte SHAKE = 12;
    /** AX-03 特殊道具二段式預瞄手持同步：a = 玩家 entityId，b = SpecialType.ordinal()+1（0 = 取消／結束預瞄）。 */
    public static final byte PREVIEW_SYNC = 13;

    public static SpecialFxPacket of(byte kind, int a, int b) { return new SpecialFxPacket(kind, a, b, 0, 0, 0); }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeVarInt(a);
        buf.writeVarInt(b);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static SpecialFxPacket decode(RegistryFriendlyByteBuf buf) {
        return new SpecialFxPacket(buf.readByte(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient(
            () -> () -> com.provinggrounds.special.client.ClientSpecial.applyFx(this)));
}

    public static void handle(SpecialFxPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
