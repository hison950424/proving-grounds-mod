package com.provinggrounds.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.TacticalThirdPersonPose;
import com.provinggrounds.core.ThirdPersonFire;
import com.provinggrounds.core.TacticalThirdPersonPose.PoseKind;
import com.provinggrounds.core.TacticalThirdPersonPose.PoseSnapshot;
import com.provinggrounds.item.PgMeleeItem;
import com.provinggrounds.item.PgThrowableItem;
import com.provinggrounds.network.C2STacticalPosePacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.ui.ClientMeleeAnim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ClientTacticalPoseSync.java
 * 目的: 第三人稱戰術動作與姿勢輕量同步客戶端橋接：
 *   1. 本地玩家於姿勢或開鏡／投擲／近戰進度變動時回報 C2STacticalPosePacket。
 *   2. 接收遠端 S2CTacticalPosePacket 快取並合併實體原版狀態，確保 F5 與遠端玩家第三人稱完全同步。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientTacticalPoseSync {

    private static final long REMOTE_TTL_MS = 1800L;
    private static final long THROW_WHIP_DURATION_MS = 260L;

    private static final Map<Integer, PoseSnapshot> REMOTE_STATES = new ConcurrentHashMap<>();
    private static final Map<Integer, ThirdPersonFire.Shot> SHOTS = new ConcurrentHashMap<>();

    private static boolean wasUsingThrowable;
    private static int lastThrowableUseTicks;
    private static long throwWhipStartMs;

    private static PoseKind lastSentKind = PoseKind.NONE;
    private static float lastSentAim = -1.0f;
    private static float lastSentAction = -1.0f;
    private static int heartbeatTicks;

    private ClientTacticalPoseSync() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            REMOTE_STATES.clear();
            SHOTS.clear();
            wasUsingThrowable = false;
            lastThrowableUseTicks = 0;
            throwWhipStartMs = 0L;
            lastSentKind = PoseKind.NONE;
            lastSentAim = -1.0f;
            lastSentAction = -1.0f;
            heartbeatTicks = 0;
            return;
        }

        long now = System.currentTimeMillis();
        boolean usingThrowable = p.isUsingItem() && p.getUseItem().getItem() instanceof PgThrowableItem;
        if (usingThrowable) {
            ItemStack use = p.getUseItem();
            lastThrowableUseTicks = Math.max(0, use.getUseDuration(p) - p.getUseItemRemainingTicks());
            wasUsingThrowable = true;
        } else if (wasUsingThrowable) {
            wasUsingThrowable = false;
            if (lastThrowableUseTicks >= PgThrowableItem.PREPARE_TICKS) {
                throwWhipStartMs = now;
            }
            lastThrowableUseTicks = 0;
        }

        PoseSnapshot local = computeLocalSnapshot(p, now);
        boolean changed = local.kind() != lastSentKind
            || Math.abs(local.aimProgress() - lastSentAim) >= 0.04f
            || Math.abs(local.actionProgress() - lastSentAction) >= 0.04f
            || (local.kind() != PoseKind.NONE && ++heartbeatTicks >= 20);
        if (changed) {
            heartbeatTicks = 0;
            lastSentKind = local.kind();
            lastSentAim = local.aimProgress();
            lastSentAction = local.actionProgress();
            PGNetwork.sendToServer(new C2STacticalPosePacket(
                (byte) local.kind().ordinal(),
                local.aimProgress(),
                local.actionProgress()));
        }
    }

    public static void applyRemoteSync(int entityId, PoseKind kind, float aimProgress, float actionProgress) {
        REMOTE_STATES.put(entityId, new PoseSnapshot(
            kind,
            Mth.clamp(aimProgress, 0.0f, 1.0f),
            Mth.clamp(actionProgress, 0.0f, 1.0f),
            System.currentTimeMillis()));
    }

    /** 伺服器彈道封包到達時記一發（本人 F5 與別人共用），驅動第三人稱開火後座。 */
    public static void markShot(int entityId) {
        long now = System.currentTimeMillis();
        SHOTS.compute(entityId, (id, previous) -> ThirdPersonFire.next(previous, now));
    }

    @Nullable
    public static ThirdPersonFire.Shot lastShot(int entityId) {
        return SHOTS.get(entityId);
    }

    public static PoseSnapshot resolveForRender(Player p, float partialTick) {
        if (p == null) return PoseSnapshot.EMPTY;
        long now = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && p.getId() == mc.player.getId()) {
            return computeLocalSnapshot(p, now);
        }

        PoseSnapshot cached = REMOTE_STATES.get(p.getId());
        boolean fresh = cached != null && (now - cached.updatedMs()) <= REMOTE_TTL_MS && cached.kind() != PoseKind.NONE;
        if (fresh) {
            float action = cached.actionProgress();
            if (cached.kind() == PoseKind.MELEE && action <= 0.001f && p.getSwingAnimation(partialTick) > 0.001f) {
                action = p.getSwingAnimation(partialTick);
            }
            return new PoseSnapshot(cached.kind(), cached.aimProgress(), action, cached.updatedMs());
        }

        // 未收到近期封包時的遠端／Bot 自動回退分類
        PoseKind fallback = TacticalThirdPersonPose.classifyPlayer(p, 0.0f, false);
        float aim = GunCompat.holdsGun(p) ? TacticalThirdPersonPose.ownAimProgress(p) : 0.0f;
        float action = (fallback == PoseKind.MELEE && p.getMainHandItem().getItem() instanceof PgMeleeItem)
            ? p.getSwingAnimation(partialTick)
            : 0.0f;
        return new PoseSnapshot(fallback, aim, action, now);
    }

    private static PoseSnapshot computeLocalSnapshot(Player p, long nowMs) {
        long whipElapsed = nowMs - throwWhipStartMs;
        boolean throwWhipActive = throwWhipStartMs > 0L && whipElapsed >= 0L && whipElapsed < THROW_WHIP_DURATION_MS;
        float whipProgress = throwWhipActive
            ? Mth.clamp(whipElapsed / (float) THROW_WHIP_DURATION_MS, 0.02f, 1.0f)
            : 0.0f;

        float aim = GunCompat.holdsGun(p) ? GunCompat.aimProgress(p) : 0.0f;
        PoseKind kind = TacticalThirdPersonPose.classifyPlayer(p, aim, throwWhipActive);
        float action = switch (kind) {
            case THROW_READY -> whipProgress;
            case MELEE -> {
                float swing = ClientMeleeAnim.currentSwingProgress();
                yield swing > 0.001f ? swing : p.getSwingAnimation(1.0f);
            }
            default -> 0.0f;
        };
        return new PoseSnapshot(kind, aim, action, nowMs);
    }
}
