package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: CommandStatePacket.java
 * 目的: 伺服器 → 客戶端（團隊死鬥、佔點）：自己現在指揮哪些 AI、手上的指令、可以把 AI 交給哪些隊友，
 *   以及場地範圍（團隊模式大地圖用；不在團隊模式時整包是空的）。畫面在 ui/ClientCommandRender、ui/CommandWheelScreen。
 *   只有變化時才送（CommandControl 每 10 tick 比對）。
 */
public record CommandStatePacket(boolean active, boolean canCommand, List<Ai> ais, List<Mate> mates, List<Double> bounds) {

    public static final CommandStatePacket NONE = new CommandStatePacket(false, false, List.of(), List.of(), List.of());

    /** number＝指揮編號（1 起，頭上顯示）；order＝目前指令的編號（-1 沒有）；hasPoint 時 x,y,z 是指令的目標位置。 */
    public record Ai(UUID id, int number, String name, byte order, boolean hasPoint, double x, double y, double z) {}

    /** 可以接手 AI 的隊友（同隊真人）。 */
    public record Mate(UUID id, String name) {}

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(active);
        buf.writeBoolean(canCommand);
        buf.writeVarInt(ais.size());
        for (Ai a : ais) {
            buf.writeUUID(a.id());
            buf.writeVarInt(a.number());
            buf.writeUtf(a.name(), 32);
            buf.writeByte(a.order());
            buf.writeBoolean(a.hasPoint());
            buf.writeDouble(a.x());
            buf.writeDouble(a.y());
            buf.writeDouble(a.z());
        }
        buf.writeVarInt(mates.size());
        for (Mate m : mates) {
            buf.writeUUID(m.id());
            buf.writeUtf(m.name(), 32);
        }
        buf.writeVarInt(bounds.size());
        for (double d : bounds) buf.writeDouble(d);
    }

    public static CommandStatePacket decode(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean(), can = buf.readBoolean();
        int n = Math.min(buf.readVarInt(), 64);
        List<Ai> ais = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ais.add(new Ai(buf.readUUID(), buf.readVarInt(), buf.readUtf(32), buf.readByte(), buf.readBoolean(),
                buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        int m = Math.min(buf.readVarInt(), 64);
        List<Mate> mates = new ArrayList<>(m);
        for (int i = 0; i < m; i++) mates.add(new Mate(buf.readUUID(), buf.readUtf(32)));
        int b = Math.min(buf.readVarInt(), 8);
        List<Double> bounds = new ArrayList<>(b);
        for (int i = 0; i < b; i++) bounds.add(buf.readDouble());
        return new CommandStatePacket(active, can, ais, mates, bounds);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.provinggrounds.client.ClientCommandState.receive(this)));
        ctx.get().setPacketHandled(true);
    }
}
