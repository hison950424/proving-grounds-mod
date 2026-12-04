package com.provinggrounds.network;

import com.provinggrounds.client.ClientBRState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: KillFeedPacket.java
 * 目的: 大逃殺右上角詳細擊殺資訊封包（Phase 4 [P4-02] 補齊武器圖示、具體武器／致死來源名稱與爆頭／狀態標籤）。
 */
public record KillFeedPacket(String killer, int killerColor, String victim, int victimColor,
                             boolean knock, int flags, String weaponLabel, ItemStack weapon) {

    public KillFeedPacket(String killer, int killerColor, String victim, int victimColor, boolean knock) {
        this(killer, killerColor, victim, victimColor, knock, 0, "", ItemStack.EMPTY);
    }

    public KillFeedPacket(String killer, int killerColor, String victim, int victimColor, boolean knock, int flags) {
        this(killer, killerColor, victim, victimColor, knock, flags, "", ItemStack.EMPTY);
    }

    public boolean headshot() { return (flags & KillNoticePacket.HEADSHOT) != 0; }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(killer, 64);
        buf.writeInt(killerColor);
        buf.writeUtf(victim, 64);
        buf.writeInt(victimColor);
        buf.writeBoolean(knock);
        buf.writeByte(flags);
        buf.writeUtf(weaponLabel != null ? weaponLabel : "", 64);
        buf.writeItem(weapon != null ? weapon : ItemStack.EMPTY);
    }

    public static KillFeedPacket decode(FriendlyByteBuf buf) {
        return new KillFeedPacket(
            buf.readUtf(64), buf.readInt(),
            buf.readUtf(64), buf.readInt(),
            buf.readBoolean(), buf.readByte() & 0xFF,
            buf.readUtf(64), buf.readItem());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientBRState.addKill(this)));
        ctx.get().setPacketHandled(true);
    }
}
