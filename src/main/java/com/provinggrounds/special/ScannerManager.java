package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.ScanSyncPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * 檔案: ScannerManager.java
 * 目的: 敵人偵測器（6 種）：不再讓敵人發光，改成在 HUD 顯示指向「距離使用者最近的一名敵人」的方位與距離，持續 5 秒。
 *   一般系列只有使用者看得到；爆破系列全場存活玩家（含自己與隊友）都看得到指向同一名目標的提示。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ScannerManager {

    private static final int DURATION_TICKS = 100;

    private record Scan(UUID user, UUID target, int tier, boolean blast, long endTick) {}

    private static final List<Scan> SCANS = new ArrayList<>();
    private static final Set<UUID> SENT = new HashSet<>();

    private ScannerManager() {}

    /** 使用偵測器：鎖定最近的敵人。沒有敵人也算用掉（不提示有沒有掃到）。 */
    public static void use(ServerPlayer user, int tier, boolean blast) {
        ServerPlayer nearest = null;
        double best = Double.MAX_VALUE;
        for (ServerPlayer p : GlowManager.enemies(user)) {
            if (p.level() != user.level() || !p.isAlive()) continue;
            double d = p.distanceToSqr(user);
            if (d < best) { best = d; nearest = p; }
        }
        if (nearest == null) return;
        SCANS.add(new Scan(user.getUUID(), nearest.getUUID(), tier, blast, user.server.getTickCount() + DURATION_TICKS));
        if (blast) {
            nearest.displayClientMessage(Component.literal("⚠ 你被爆破偵測器鎖定了：所有人都知道你的方向（5 秒）").withStyle(ChatFormatting.GOLD), true);
        }
    }

    /**
     * viewer 的偵測器提示（AI 用）。只給玩家 HUD 看得到的資訊：一律有方位；
     * horizontal（水平距離）2 級以上才有、dy（高度差）3 級才有，沒有時是 NaN。
     */
    public record Reading(UUID target, double dirX, double dirZ, double horizontal, double dy) {}

    public static List<Reading> readings(ServerPlayer viewer) {
        if (SCANS.isEmpty()) return List.of();
        List<Reading> out = new ArrayList<>();
        for (Scan s : SCANS) {
            if (!s.blast() && !viewer.getUUID().equals(s.user())) continue;
            ServerPlayer t = viewer.server.getPlayerList().getPlayer(s.target());
            if (t == null || t == viewer || !t.isAlive() || t.isSpectator() || t.level() != viewer.level()) continue;
            double dx = t.getX() - viewer.getX(), dz = t.getZ() - viewer.getZ();
            double h = Math.sqrt(dx * dx + dz * dz);
            if (h < 0.1) continue;
            out.add(new Reading(s.target(), dx / h, dz / h, s.tier() >= 2 ? h : Double.NaN,
                s.tier() >= 3 ? t.getY() - viewer.getY() : Double.NaN));
        }
        return out;
    }

    public static void clearAll(MinecraftServer server) {
        SCANS.clear();
        send(server);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if ((SCANS.isEmpty() && SENT.isEmpty()) || server.getTickCount() % 2 != 0) return;
        SCANS.removeIf(s -> s.endTick() <= server.getTickCount());
        send(server);
    }

    private static void send(MinecraftServer server) {
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            List<ScanSyncPacket.Entry> list = new ArrayList<>();
            for (Scan s : SCANS) {
                if (!s.blast() && !viewer.getUUID().equals(s.user())) continue;
                if (s.blast() && viewer.isSpectator()) continue;
                ServerPlayer t = server.getPlayerList().getPlayer(s.target());
                if (t == null || !t.isAlive() || t.isSpectator() || t.level() != viewer.level()) continue;
                list.add(new ScanSyncPacket.Entry(t.getX(), t.getY(), t.getZ(), s.tier(), s.blast()));
            }
            if (!list.isEmpty()) {
                SENT.add(viewer.getUUID());
                PGNetwork.sendTo(viewer, new ScanSyncPacket(list));
            } else if (SENT.remove(viewer.getUUID())) {
                PGNetwork.sendTo(viewer, new ScanSyncPacket(list));
            }
        }
        SENT.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }
}
