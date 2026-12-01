package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: AiDebugPacket.java
 * 目的: 伺服器 → 管理員客戶端。AI 行為監控：附近每位 AI 的狀態文字、路線節點與目前盯著的目標。
 *   只送給開啟監控（或觀戰附身 AI）的 OP；清單是空的代表關閉。
 */
public record AiDebugPacket(List<Entry> entries) {

    /** focusKind：0 沒有、1 交戰中的敵人（紅線）、2 箱子或掉落物（黃線）。 */
    public record Entry(int entityId, Vec3 pos, String line1, String line2, String line3, List<Vec3> path,
                        int focusKind, Vec3 focus, boolean stuck) {}

    public static final int MAX_PATH = 48;
    /** 第一列含狀態與戰鬥三段式標籤（以換行分開）。 */
    private static final int LINE1_MAX = 400;

    private static String clip(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    /** line2 結尾可以附上「指揮官的實體編號」，用這個字元隔開（客戶端畫編隊連線，不顯示文字）。 */
    public static final char LINK = '\u0001';

    public static String visible(String line) {
        int at = line.indexOf(LINK);
        return at < 0 ? line : line.substring(0, at);
    }

    private static void writeVec(FriendlyByteBuf buf, Vec3 v) {
        buf.writeFloat((float) v.x);
        buf.writeFloat((float) v.y);
        buf.writeFloat((float) v.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            buf.writeVarInt(e.entityId());
            writeVec(buf, e.pos());
            // 超過長度會讓封包編碼失敗，一律先裁短
            buf.writeUtf(clip(e.line1(), LINE1_MAX), LINE1_MAX);
            buf.writeUtf(clip(e.line2(), 128), 128);
            buf.writeUtf(clip(e.line3(), 128), 128);
            int n = Math.min(e.path().size(), MAX_PATH);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) writeVec(buf, e.path().get(i));
            buf.writeVarInt(e.focusKind());
            writeVec(buf, e.focus());
            buf.writeBoolean(e.stuck());
        }
    }

    public static AiDebugPacket decode(FriendlyByteBuf buf) {
        int count = Math.min(buf.readVarInt(), 64);
        List<Entry> list = new ArrayList<>(count);
        for (int k = 0; k < count; k++) {
            int id = buf.readVarInt();
            Vec3 pos = readVec(buf);
            String a = buf.readUtf(LINE1_MAX), b = buf.readUtf(128), c = buf.readUtf(128);
            int n = Math.min(buf.readVarInt(), MAX_PATH);
            List<Vec3> path = new ArrayList<>(n);
            for (int i = 0; i < n; i++) path.add(readVec(buf));
            list.add(new Entry(id, pos, a, b, c, path, buf.readVarInt(), readVec(buf), buf.readBoolean()));
        }
        return new AiDebugPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
            () -> () -> com.provinggrounds.ui.AiDebugRenderer.set(entries)));
        ctx.get().setPacketHandled(true);
    }
}
