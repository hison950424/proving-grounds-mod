package com.provinggrounds.network;

import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.WeaponDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 檔案: S2CGunDefinitionsSyncPacket.java
 * 目的: 計畫書 47-02 伺服器端在玩家登入及 /reload 時同步所有武器與配件 JSON 定義給客戶端。
 */
public record S2CGunDefinitionsSyncPacket(
    Map<String, WeaponDefinition> weapons,
    Map<String, AttachmentDefinition> attachments
) {

    public static void encode(S2CGunDefinitionsSyncPacket pkt, FriendlyByteBuf buf) {
        buf.writeVarInt(pkt.weapons.size());
        for (WeaponDefinition w : pkt.weapons.values()) {
            w.toBuffer(buf);
        }
        buf.writeVarInt(pkt.attachments.size());
        for (AttachmentDefinition a : pkt.attachments.values()) {
            a.toBuffer(buf);
        }
    }

    public static S2CGunDefinitionsSyncPacket decode(FriendlyByteBuf buf) {
        int wc = buf.readVarInt();
        Map<String, WeaponDefinition> weapons = new LinkedHashMap<>(wc);
        for (int i = 0; i < wc; i++) {
            WeaponDefinition w = WeaponDefinition.fromBuffer(buf);
            weapons.put(w.id(), w);
        }
        int ac = buf.readVarInt();
        Map<String, AttachmentDefinition> attachments = new LinkedHashMap<>(ac);
        for (int i = 0; i < ac; i++) {
            AttachmentDefinition a = AttachmentDefinition.fromBuffer(buf);
            attachments.put(a.id(), a);
        }
        return new S2CGunDefinitionsSyncPacket(weapons, attachments);
    }

    public static void handle(S2CGunDefinitionsSyncPacket pkt, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> GunDefinitionRegistry.applySync(pkt.weapons(), pkt.attachments()));
        ctx.get().setPacketHandled(true);
    }
}
