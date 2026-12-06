package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.gun.PgWeaponFireService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: C2SFireWeaponPacket.java
 * 目的: 計畫書 47-03 客戶端開火請求封包（由伺服器進行 RPM 冷卻、持槍狀態與余彈量校驗後發射彈道）。
 */
public record C2SFireWeaponPacket(float yaw, float pitch, boolean ads) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<C2SFireWeaponPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "c2_s_fire_weapon"));
    public static final StreamCodec<RegistryFriendlyByteBuf, C2SFireWeaponPacket> STREAM_CODEC =
        CustomPacketPayload.codec(C2SFireWeaponPacket::encode, C2SFireWeaponPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static void encode(C2SFireWeaponPacket pkt, RegistryFriendlyByteBuf buf) {
        buf.writeFloat(pkt.yaw);
        buf.writeFloat(pkt.pitch);
        buf.writeBoolean(pkt.ads);
    }

    public static C2SFireWeaponPacket decode(RegistryFriendlyByteBuf buf) {
        return new C2SFireWeaponPacket(buf.readFloat(), buf.readFloat(), buf.readBoolean());
    }

    public static void handle(C2SFireWeaponPacket pkt, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer sender = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (sender != null) {
                PgWeaponFireService.tryFire(sender, pkt.yaw, pkt.pitch, pkt.ads);
            }
        });
}
}
