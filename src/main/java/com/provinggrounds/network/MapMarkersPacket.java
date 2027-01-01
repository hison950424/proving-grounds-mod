package com.provinggrounds.network;

import com.provinggrounds.client.ClientMapData;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: MapMarkersPacket.java
 * 目的: 伺服器 → 客戶端（遊戲中每 5 tick）。地圖上要畫的標記：
 *       隊友（含倒地）、隊友視野內看到的敵人（最後看到的位置，保留幾秒）、空投。
 *       不屬於任何參賽隊伍的觀戰者會收到所有參賽者的位置。自己的位置客戶端自己知道，不在清單裡。
 */
public record MapMarkersPacket(List<Marker> markers) {

    public static final byte TEAMMATE = 0, TEAMMATE_DOWNED = 1, ENEMY = 2, AIRDROP = 3, AIRDROP_FALLING = 4, PLAYER = 5, ALTAR = 6, ALTAR_COOLDOWN = 7,
        /** 緋櫻古城鐘樓（第 25 批）：未敲、已敲響（損壞）。所有玩家都看得到。 */
        BELL = 8, BELL_RUNG = 9,
        /** 山吹城機關（第 27 批）：通行中、關閉中。所有玩家都看得到。 */
        GATE_OPEN = 10, GATE_CLOSED = 11,
        /** 鐵灣港城（第 29 批）：碼頭、貨輪進港或停靠中的碼頭、卸到碼頭的物資貨櫃。所有玩家都看得到。 */
        PORT = 12, PORT_BUSY = 13, CARGO = 14,
        /** 萬象大陸偵查氣球站（第 29 批）：可用、升空或冷卻中。所有玩家都看得到。 */
        BALLOON_READY = 15, BALLOON_BUSY = 16,
        /** 鐘樓正在敲響（敲響效果還沒結束；結束後改回 BELL_RUNG 灰色）。 */
        BELL_RINGING = 17;

    /** color：隊伍顏色（RGB）；yaw：面向（度）；age：敵人標記距離最後看到幾 tick。 */
    public record Marker(byte kind, float x, float z, float yaw, int color, String name, int age) {}

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(markers.size());
        for (Marker m : markers) {
            buf.writeByte(m.kind());
            buf.writeFloat(m.x());
            buf.writeFloat(m.z());
            buf.writeFloat(m.yaw());
            buf.writeInt(m.color());
            buf.writeUtf(m.name(), 32);
            buf.writeVarInt(m.age());
        }
    }

    public static MapMarkersPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 512);
        List<Marker> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Marker(buf.readByte(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readInt(),
                buf.readUtf(32), buf.readVarInt()));
        }
        return new MapMarkersPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> ClientMapData.setMarkers(this));
        ctx.get().setPacketHandled(true);
    }
}
