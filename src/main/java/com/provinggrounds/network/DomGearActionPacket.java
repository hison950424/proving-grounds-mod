package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.special.DomGear;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: DomGearActionPacket.java
 * 目的: 客戶端 → 伺服器。大廳選佔點的整場特殊物品（type = SpecialType 的順序；計畫書 8）。規則在 DomGear 檢查。
 */
public record DomGearActionPacket(int actionType) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<DomGearActionPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "dom_gear_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DomGearActionPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), DomGearActionPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(actionType);
    }

    public static DomGearActionPacket decode(RegistryFriendlyByteBuf buf) {
        return new DomGearActionPacket(buf.readVarInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p != null) DomGear.setChoice(p, actionType);
        });
}

    public static void handle(DomGearActionPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
