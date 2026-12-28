package com.provinggrounds.network;

import com.provinggrounds.client.ClientGunLoadout;
import com.provinggrounds.modes.arena.GunLoadout;
import com.provinggrounds.modes.arena.GunLoadouts;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: GunLoadoutPacket.java
 * 目的: 團隊死鬥配槍（雙向）。客戶端 → 伺服器：玩家改了配法；伺服器 → 客戶端：檢查後實際存下來的配法。
 *   heavy：這個伺服器開不開放重武器（只有伺服器 → 客戶端有意義）。
 */
public record GunLoadoutPacket(CompoundTag loadout, boolean heavy) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeNbt(loadout);
        buf.writeBoolean(heavy);
    }

    public static GunLoadoutPacket decode(FriendlyByteBuf buf) {
        CompoundTag t = buf.readNbt();
        return new GunLoadoutPacket(t == null ? new CompoundTag() : t, buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) {
                ClientGunLoadout.set(GunLoadout.fromTag(loadout), heavy);
                return;
            }
            GunLoadouts.set(p, GunLoadout.fromTag(loadout));
            GunLoadouts.sync(p);
        });
        ctx.get().setPacketHandled(true);
    }
}
