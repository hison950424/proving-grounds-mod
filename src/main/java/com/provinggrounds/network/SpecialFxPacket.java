package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: SpecialFxPacket.java
 * 目的: 伺服器 → 客戶端。特殊物品的客戶端效果：
 *   COUGH       咳嗽（視角先上揚再往下）；
 *   DISORIENT   失去方向感：a = 方向（0 前、1 後、2 左、3 右），b = 持續 tick；
 *   RADAR       雷達脈衝：在 (x, y, z) 畫一圈往外擴散的環，a = 半徑；
 *   SELF_REVIVE 自救讀條：a = 剩下 tick、b = 總 tick（a = 0 代表結束）。
 */
public record SpecialFxPacket(byte kind, int a, int b, double x, double y, double z) {

    public static final byte COUGH = 0, DISORIENT = 1, RADAR = 2, SELF_REVIVE = 3, PEARL = 4, FORCE_LOOK_UP = 5; // PEARL：a = 1 傳送珠飛行中、0 結束；FORCE_LOOK_UP：強制看向正上方
    /** 「這不是外掛?」要鎖定的人：a = 實體編號 + 1（0 = 沒有目標）。 */
    public static final byte AIM_TARGET = 6;
    /** 鏡頭改看某個實體：a = 實體編號 + 1（0 = 回到自己）。遙控無人機用。 */
    public static final byte CAMERA = 7;
    /** 火牆新增一個牆點：a = 牆編號、b = 剩餘 tick、(x, y, z) = 牆點；b = 0 代表對局清場，畫面上的火牆與區域全部清掉。 */
    public static final byte WALL = 8;
    /** 區域外觀（special/ZoneFx）：a = 打包的形狀／半徑／高度／顏色、b = 持續 tick、(x, y, z) = 中心。編號沿用後續版本，中間空著的留給之後的批次。 */
    public static final byte ZONE = 9;
    /** 光束：LINE_A = 起點（a = 線編號、b = 持續 tick | 顏色 << 16），LINE_B = 終點（a = 線編號）。 */
    public static final byte LINE_A = 10, LINE_B = 11;
    /** 螢幕震盪：a = 持續 tick。 */
    public static final byte SHAKE = 12;
    /** 某人把特殊道具拿到手上：a = 實體編號、b = SpecialPreviewSpec 的種類代碼（0 = 收起；收到自己的 0 = 伺服器要你收起）。 */
    public static final byte PREVIEW_SYNC = 13;
    /** 自己正在 DASH：a = 剩餘 tick（0 = 提早結束）。 */
    public static final byte DASH = 14;
    /** 自己的炸彈包：a = 1 在場上（再按特殊道具鍵引爆）、0 = 沒有了。 */
    public static final byte BOMB = 15;
    /** 這不是我的視角：鏡頭改看 a = 實體編號 + 1（0 = 結束），本體照常操控。 */
    public static final byte VIEW_SWAP = 16;
    /** 團隊死鬥特殊道具充能進度（能量球）：a = 半格數 + 1（0 = 不顯示）。伺服器每 10 tick 送一次，客戶端 3 秒沒收到就自動隱藏。 */
    public static final byte CHARGE = 17;

    public static SpecialFxPacket of(byte kind, int a, int b) { return new SpecialFxPacket(kind, a, b, 0, 0, 0); }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeVarInt(a);
        buf.writeVarInt(b);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static SpecialFxPacket decode(FriendlyByteBuf buf) {
        return new SpecialFxPacket(buf.readByte(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.special.client.ClientSpecial.applyFx(this)));
        ctx.get().setPacketHandled(true);
    }
}
