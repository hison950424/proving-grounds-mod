package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientBRState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: KillFeedPacket.java
 * 目的: 大逃殺右上角詳細擊殺資訊封包（Phase 4 [P4-02] 補齊武器圖示、具體武器／致死來源名稱與爆頭／狀態標籤）。
 */
public record KillFeedPacket(String killer, int killerColor, String victim, int victimColor,
                             boolean knock, int flags, String weaponLabel, ItemStack weapon) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<KillFeedPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "kill_feed"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KillFeedPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), KillFeedPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public KillFeedPacket(String killer, int killerColor, String victim, int victimColor, boolean knock) {
        this(killer, killerColor, victim, victimColor, knock, 0, "", ItemStack.EMPTY);
    }

    public KillFeedPacket(String killer, int killerColor, String victim, int victimColor, boolean knock, int flags) {
        this(killer, killerColor, victim, victimColor, knock, flags, "", ItemStack.EMPTY);
    }

    public boolean headshot() { return (flags & KillNoticePacket.HEADSHOT) != 0; }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(killer, 64);
        buf.writeInt(killerColor);
        buf.writeUtf(victim, 64);
        buf.writeInt(victimColor);
        buf.writeBoolean(knock);
        buf.writeByte(flags);
        buf.writeUtf(weaponLabel != null ? weaponLabel : "", 64);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, weapon != null ? weapon : ItemStack.EMPTY);
    }

    public static KillFeedPacket decode(RegistryFriendlyByteBuf buf) {
        return new KillFeedPacket(
            buf.readUtf(64), buf.readInt(),
            buf.readUtf(64), buf.readInt(),
            buf.readBoolean(), buf.readByte() & 0xFF,
            buf.readUtf(64), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () -> ClientBRState.addKill(this)));
}

    public static void handle(KillFeedPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
