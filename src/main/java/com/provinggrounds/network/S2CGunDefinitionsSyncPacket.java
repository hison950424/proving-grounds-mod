package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.WeaponDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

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
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CGunDefinitionsSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "s2_c_gun_definitions_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, S2CGunDefinitionsSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec(S2CGunDefinitionsSyncPacket::encode, S2CGunDefinitionsSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(S2CGunDefinitionsSyncPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(pkt.weapons.size());
        for (WeaponDefinition w : pkt.weapons.values()) {
            w.toBuffer(buf);
        }
        buf.writeVarInt(pkt.attachments.size());
        for (AttachmentDefinition a : pkt.attachments.values()) {
            a.toBuffer(buf);
        }
    }

    public static S2CGunDefinitionsSyncPacket decode(RegistryFriendlyByteBuf buf) {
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

    public static void handle(S2CGunDefinitionsSyncPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GunDefinitionRegistry.applySync(pkt.weapons(), pkt.attachments()));
}
}
