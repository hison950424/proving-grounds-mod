package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.TeamManager;
import com.provinggrounds.modes.br.ai.AiPlayer;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.network.ScanSyncPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * 檔案: ScannerManager.java
 * 目的: 敵人偵測器（6 種）：不再讓敵人發光，改成在 HUD 顯示指向「距離使用者最近的一名敵人」的方位與距離，持續 5 秒。
 *   一般系列只有使用者看得到；爆破系列全場存活玩家都看得到，但「被偵測者的整支小隊」除外。
 *   被偵測者整隊（不論哪個型號）只收到一則不含座標與方向的警告文字。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ScannerManager {

    private static final int DURATION_TICKS = 100;

    private record Scan(UUID user, UUID target, int tier, boolean blast, long endTick) {}

    private static final List<Scan> SCANS = new ArrayList<>();
    private static final Set<UUID> SENT = new HashSet<>();
    /** 每位玩家下次可以再收到偵測警告的時間（伺服器 tick），避免同隊連續被掃時洗版。 */
    private static final Map<UUID, Integer> WARNED = new HashMap<>();
    private static final int WARN_COOLDOWN = 100;

    private ScannerManager() {}

    /** 使用偵測器：鎖定最近的敵人。沒有敵人也算用掉（不提示有沒有掃到）。 */
    public static void use(ServerPlayer user, int tier, boolean blast) {
        LivingEntity nearest = null;
        double best = Double.MAX_VALUE;
        List<LivingEntity> candidates = new ArrayList<>(GlowManager.enemies(user));
        for (LivingEntity t : Targets.all(user.serverLevel())) if (t instanceof AbstractVillager) candidates.add(t);
        for (LivingEntity p : candidates) {
            if (p.level() != user.level() || !p.isAlive()) continue;
            double d = p.distanceToSqr(user);
            if (d < best) { best = d; nearest = p; }
        }
        if (nearest == null) return;
        SCANS.add(new Scan(user.getUUID(), nearest.getUUID(), tier, blast, user.server.getTickCount() + DURATION_TICKS));
        if (nearest instanceof ServerPlayer sp) warnSquad(sp, blast);
    }

    /** 被偵測者整隊：只送警告文字，不含任何位置或方向。 */
    private static void warnSquad(ServerPlayer target, boolean blast) {
        Component text = Component.literal("警告：有隊友已被" + (blast ? "爆破偵測器" : "敵人偵測器") + "偵測！")
            .withStyle(ChatFormatting.GOLD);
        int now = target.server.getTickCount();
        for (ServerPlayer p : target.server.getPlayerList().getPlayers()) {
            if (!sameSquad(p, target) || p.isSpectator()) continue;
            if (p instanceof AiPlayer ai) { // AI 只知道小隊暴露了、提高警覺
                ai.scanAlert();
                continue;
            }
            Integer until = WARNED.get(p.getUUID());
            if (until != null && now < until && until - now <= WARN_COOLDOWN) continue;
            WARNED.put(p.getUUID(), now + WARN_COOLDOWN);
            p.displayClientMessage(text, true);
        }
    }

    private static boolean sameSquad(ServerPlayer a, ServerPlayer b) {
        return TeamManager.get().isSameTeam(a.getUUID(), b.getUUID()); // 自己也算同隊
    }

    /** 這筆偵測 viewer 看不看得到方向。 */
    private static boolean visibleTo(Scan s, ServerPlayer viewer, LivingEntity target) {
        if (!s.blast()) return viewer.getUUID().equals(s.user());
        return !viewer.isSpectator() && !(target instanceof ServerPlayer sp && sameSquad(viewer, sp));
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
            LivingEntity t = Targets.find(viewer.serverLevel(), s.target());
            if (t == null || !visibleTo(s, viewer, t) || t == viewer || !t.isAlive() || t.isSpectator() || t.level() != viewer.level()) continue;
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
        WARNED.clear();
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
                LivingEntity t = Targets.find(viewer.serverLevel(), s.target());
                if (t == null || !visibleTo(s, viewer, t) || !t.isAlive() || t.isSpectator() || t.level() != viewer.level()) continue;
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
