package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 檔案: TeamStatusPacket.java
 * 目的: 伺服器 → 客戶端（大逃殺）：同隊隊友（不含自己）的血量與護甲，依隊內編號由小到大。
 *   畫面由 ui/ClientTeamStatus 處理（隊友血量護甲抬頭顯示）。
 */
public record TeamStatusPacket(List<Entry> mates) {

    public static final byte ALIVE = 0, DOWNED = 1, DEAD = 2, OFFLINE = 3;

    /** number＝隊內編號（0＝不顯示）；shield／shieldMax＝胸甲護盾（全身制一池）；tier＝護甲階級 0～4；cmd＝大於 0 表示這位 AI 是你指揮的（數字是指揮編號，團隊模式用）。 */
    public record Entry(int number, String name, float hp, float maxHp, float shield, float shieldMax, byte tier, byte state, int cmd) {}

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(mates.size());
        for (Entry e : mates) {
            buf.writeVarInt(e.number());
            buf.writeUtf(e.name(), 32);
            buf.writeFloat(e.hp());
            buf.writeFloat(e.maxHp());
            buf.writeFloat(e.shield());
            buf.writeFloat(e.shieldMax());
            buf.writeByte(e.tier());
            buf.writeByte(e.state());
            buf.writeVarInt(e.cmd());
        }
    }

    public static TeamStatusPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 64);
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Entry(buf.readVarInt(), buf.readUtf(32), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readByte(), buf.readByte(), buf.readVarInt()));
        }
        return new TeamStatusPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.provinggrounds.ui.ClientTeamStatus.receive(mates)));
        ctx.get().setPacketHandled(true);
    }
}
