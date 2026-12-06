package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: KillNoticePacket.java
 * 目的: 伺服器 → 客戶端。擊殺提示與詳細擊殺名單封包：
 *   - feed = true：顯示於右上角詳細擊殺名單（含具體武器／致死來源名稱、爆頭準星、[擊倒]/[擊殺] 標籤）
 *   - mine = true：畫面中下方原生擊殺旗幟（1～5+ 連殺階級 ＋ 爆頭／近戰／投擲物／特殊道具標記）與調音回饋
 */
public record KillNoticePacket(boolean feed, boolean mine, String killer, int killerColor, String victim, int victimColor,
                               ItemStack weapon, String weaponLabel, int flags, int streak) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<KillNoticePacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "kill_notice"));
    public static final StreamCodec<RegistryFriendlyByteBuf, KillNoticePacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), KillNoticePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    public static final int HEADSHOT = 1, KNOCK = 4, ASSIST = 8, MELEE = 16, THROWABLE = 32, SPECIAL = 64;

    public KillNoticePacket(boolean feed, boolean mine, String killer, int killerColor, String victim, int victimColor,
                            ItemStack weapon, int flags, int streak) {
        this(feed, mine, killer, killerColor, victim, victimColor, weapon, "", flags, streak);
    }

    public static int flags(boolean headshot) { return headshot ? HEADSHOT : 0; }

    public boolean headshot() { return (flags & HEADSHOT) != 0; }

    public boolean knock() { return (flags & KNOCK) != 0; }

    public boolean assist() { return (flags & ASSIST) != 0; }

    public boolean melee() { return (flags & MELEE) != 0; }

    public boolean throwable() { return (flags & THROWABLE) != 0; }

    public boolean special() { return (flags & SPECIAL) != 0; }

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(feed);
        buf.writeBoolean(mine);
        buf.writeUtf(killer, 64);
        buf.writeInt(killerColor);
        buf.writeUtf(victim, 64);
        buf.writeInt(victimColor);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, weapon);
        buf.writeUtf(weaponLabel != null ? weaponLabel : "", 64);
        buf.writeByte(flags);
        buf.writeVarInt(streak);
    }

    public static KillNoticePacket decode(RegistryFriendlyByteBuf buf) {
        return new KillNoticePacket(
            buf.readBoolean(), buf.readBoolean(),
            buf.readUtf(64), buf.readInt(),
            buf.readUtf(64), buf.readInt(),
            ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readUtf(64),
            buf.readByte() & 0xFF, buf.readVarInt());
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () -> com.provinggrounds.ui.KillHud.receive(this)));
}

    public static void handle(KillNoticePacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
