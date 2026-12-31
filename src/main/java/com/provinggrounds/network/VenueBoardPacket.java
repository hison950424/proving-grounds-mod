package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: VenueBoardPacket.java
 * 目的: 伺服器 → 客戶端：迷你死鬥戰績面板的資料（殺／死／助）。原本用原版計分板側邊欄常駐顯示，
 *   改成與大逃殺、團隊模式一樣按住「戰績」鍵（預設 Caps Lock）才顯示（畫面由 ui/ScoreboardPanel 負責）。
 *   伺服器每秒送一次（資料有內容時），清空時送一次空清單；客戶端只保留最近一份。
 */
public record VenueBoardPacket(List<Row> rows) {

    public record Row(String name, int kills, int deaths, int assists) {}

    private static volatile List<Row> latest = List.of();

    public static List<Row> latest() { return latest; }

    public static void clear() { latest = List.of(); }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(rows.size());
        for (Row r : rows) {
            buf.writeUtf(r.name(), 32);
            buf.writeVarInt(r.kills());
            buf.writeVarInt(r.deaths());
            buf.writeVarInt(r.assists());
        }
    }

    public static VenueBoardPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 200);
        List<Row> rows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) rows.add(new Row(buf.readUtf(32), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
        return new VenueBoardPacket(rows);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> latest = List.copyOf(rows));
        ctx.get().setPacketHandled(true);
    }
}
