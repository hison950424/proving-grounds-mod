package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: SpectateFollow.java
 * 目的: 計劃書 9：旁觀者附身的可靠流程。先把觀察者傳到目標旁邊（讓客戶端載入並追蹤到該實體），
 *   立刻 setCamera 一次，2 tick 後若鏡頭不是目標再送一次；目標死亡或消失就放回自由視角。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class SpectateFollow {

    private record Job(UUID target, long retryAt) {}

    private static final Map<ServerPlayer, Job> JOBS = new HashMap<>();

    private SpectateFollow() {}

    public static void attach(ServerPlayer spec, ServerPlayer target) {
        if (spec.level() != target.level() || spec.distanceToSqr(target) > 64 * 64) {
            spec.teleportTo((net.minecraft.server.level.ServerLevel) target.level(), target.getX(), target.getY() + 2, target.getZ(), spec.getYRot(), spec.getXRot());
        }
        spec.setCamera(target);
        JOBS.put(spec, new Job(target.getUUID(), spec.server.getTickCount() + 2));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || JOBS.isEmpty()) return;
        var it = JOBS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ServerPlayer spec = e.getKey();
            ServerPlayer target = spec.server.getPlayerList().getPlayer(e.getValue().target());
            if (spec.hasDisconnected() || !spec.isSpectator() || target == null || !target.isAlive()) {
                if (!spec.hasDisconnected() && spec.getCamera() != spec) spec.setCamera(spec); // 目標不在了：放回自由視角
                it.remove();
                continue;
            }
            if (spec.server.getTickCount() >= e.getValue().retryAt()) {
                if (spec.getCamera() != target) spec.setCamera(target);
                it.remove();
            }
        }
    }
}
