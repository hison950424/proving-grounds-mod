package com.provinggrounds.network;

import com.provinggrounds.data.PlayerDataManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** 檔案: AchievementRequestPacket.java　目的: 客戶端 → 伺服器。成就畫面開啟時要自己的進度（第 35 批）；同一人 0.5 秒內只回一次。 */
public record AchievementRequestPacket() {

    private static final Map<UUID, Long> LAST = new HashMap<>();

    public void encode(FriendlyByteBuf buf) {}

    public static AchievementRequestPacket decode(FriendlyByteBuf buf) { return new AchievementRequestPacket(); }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) return;
            long now = System.currentTimeMillis();
            Long last = LAST.get(p.getUUID());
            if (last != null && now - last < 500) return;
            LAST.put(p.getUUID(), now);
            PlayerDataManager.PlayerStats s = PlayerDataManager.get().getStats(p);
            CompoundTag t = s.ach.save();
            t.putInt("level", s.getLevel());
            t.putLong("xp", s.xp);
            t.putLong("next", PlayerDataManager.xpForNextLevel(s.getLevel()));
            PGNetwork.sendTo(p, new AchievementDataPacket(t));
        });
        ctx.get().setPacketHandled(true);
    }
}
