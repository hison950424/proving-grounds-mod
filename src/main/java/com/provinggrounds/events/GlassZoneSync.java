package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.network.GlassZonePacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: GlassZoneSync.java（伺服器端）
 * 目的: 每 10 tick 檢查每位玩家腳下「玻璃能不能被子彈打破穿過」（BlockProtection.allowsGlassDamage），值變了才送 GlassZonePacket。
 *   客戶端用來決定子彈軌跡遇到玻璃要不要截斷（0.86.5 的軌跡截斷以前一律當玻璃會被穿過，在大廳等地方軌跡會穿過其實擋住子彈的玻璃）。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class GlassZoneSync {
    private static final Map<UUID, Boolean> LAST = new HashMap<>();

    private GlassZoneSync() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.getServer().getTickCount() % 10 != 0) return;
        for (ServerPlayer p : e.getServer().getPlayerList().getPlayers()) {
            boolean now = BlockProtection.allowsGlassDamage(p.level(), p.blockPosition());
            Boolean was = LAST.put(p.getUUID(), now);
            if (was == null || was != now) PGNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new GlassZonePacket(now));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        LAST.remove(e.getEntity().getUUID());
    }
}
