package com.provinggrounds.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 檔案: PossessMenuPacket.java
 * 目的: 大逃殺跑酷塔的隊友觀戰選單（計畫書 Y-03，雙向）。
 *   客戶端 → 伺服器：REQUEST（要名單）、PICK（選某位隊友，target）、EXIT（結束觀戰回跑酷塔）。
 *   伺服器 → 客戶端：LIST（state：0 無、1 正在附身隊友、2 在跑酷塔；加上可觀戰的同隊存活隊友清單，狀態改變時主動送）。
 */
public record PossessMenuPacket(byte action, List<Entry> entries, UUID target, byte state) {

    public static final byte REQUEST = 0, LIST = 1, PICK = 2, EXIT = 3; // EXIT = 前往跑酷塔
    private static final UUID NONE = new UUID(0, 0);

    public record Entry(UUID id, String name) {}

    public static PossessMenuPacket request() { return new PossessMenuPacket(REQUEST, List.of(), NONE, (byte) 0); }
    public static PossessMenuPacket pick(UUID id) { return new PossessMenuPacket(PICK, List.of(), id, (byte) 0); }
    public static PossessMenuPacket exit() { return new PossessMenuPacket(EXIT, List.of(), NONE, (byte) 0); }
    public static PossessMenuPacket list(byte state, List<Entry> entries) { return new PossessMenuPacket(LIST, entries, NONE, state); }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(action);
        buf.writeUUID(target);
        buf.writeByte(state);
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            buf.writeUUID(e.id());
            buf.writeUtf(e.name(), 32);
        }
    }

    public static PossessMenuPacket decode(FriendlyByteBuf buf) {
        byte action = buf.readByte();
        UUID target = buf.readUUID();
        byte state = buf.readByte();
        int n = Math.min(buf.readVarInt(), 64);
        List<Entry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(new Entry(buf.readUUID(), buf.readUtf(32)));
        return new PossessMenuPacket(action, list, target, state);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context c = ctx.get();
        if (c.getDirection().getReceptionSide().isServer()) {
            ServerPlayer sender = c.getSender();
            c.enqueueWork(() -> com.provinggrounds.core.SpectatorPossessManager.onMenuPacket(sender, this));
        } else {
            c.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.provinggrounds.ui.PossessMenuScreen.receive(this)));
        }
        c.setPacketHandled(true);
    }
}
