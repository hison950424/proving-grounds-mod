package com.provinggrounds.modes.br.ai;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.item.AdminToolItem;
import com.provinggrounds.network.AiDebugPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: AiDebug.java
 * 目的: 管理員的 AI 行為監控（伺服器端）。開關：手持「AI 行為除錯監控器」右鍵，或指令 /pg debug ai；
 *       OP 觀戰附身在 AI 身上時自動顯示。每 5 tick 把 64 格內 AI 的狀態送給開啟的 OP；
 *       準星對著某位 AI 右鍵 → 在聊天欄印出他的詳細決策資料。非 OP 收不到任何資料。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AiDebug {

    private static final double RANGE = 64;

    private static final Set<UUID> ENABLED = new HashSet<>();
    private static final Set<UUID> SHOWING = new HashSet<>();

    private AiDebug() {}

    public static void toggle(ServerPlayer p) {
        if (!PgServerCompat.hasOp(p)) {
            p.sendSystemMessage(Component.literal("[AI 監控] 只有 OP 能使用。").withStyle(ChatFormatting.RED));
            return;
        }
        boolean on = ENABLED.add(p.getUUID());
        if (!on) ENABLED.remove(p.getUUID());
        p.sendSystemMessage(Component.literal(on ? "[AI 監控] 已開啟（顯示 64 格內的 AI）。" : "[AI 監控] 已關閉。")
            .withStyle(ChatFormatting.AQUA));
    }

    /** 監控器右鍵：準星對著 AI 就印詳細資料，否則切換開關。 */
    public static void use(ServerPlayer p) {
        AiPlayer aimed = aimed(p);
        if (aimed != null && PgServerCompat.hasOp(p)) details(p, aimed);
        else toggle(p);
    }

    /** 準星 64 格內指到的 AI。 */
    @Nullable
    private static AiPlayer aimed(ServerPlayer p) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(Vec3.directionFromRotation(p.getXRot(), p.getYRot()).scale(RANGE));
        AiPlayer best = null;
        double bestDist = Double.MAX_VALUE;
        for (ServerPlayer o : p.level().players()) {
            if (!(o instanceof AiPlayer ai) || ai == p || ai.isSpectator()) continue;
            var hit = ai.getBoundingBox().inflate(0.3).clip(eye, end);
            if (hit.isPresent() && hit.get().distanceToSqr(eye) < bestDist) {
                bestDist = hit.get().distanceToSqr(eye);
                best = ai;
            }
        }
        return best;
    }

    private static void details(ServerPlayer p, AiPlayer ai) {
        p.sendSystemMessage(Component.literal("── AI 詳細資料：" + ai.getGameProfile().name() + " ──").withStyle(ChatFormatting.GOLD));
        for (String line : ai.debugDetails()) p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GRAY));
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getTarget() instanceof AiPlayer ai)) return;
        if (!event.getItemStack().is(PGBlocks.ADMIN_TOOLS.get(AdminToolItem.Tool.AI_DEBUG).get()) || !PgServerCompat.hasOp(p)) return;
        details(p, ai);
        p.getCooldowns().addCooldown(event.getItemStack(), 10);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("pg").then(Commands.literal("debug").requires(PgServerCompat::hasOp)
            .then(Commands.literal("ai").executes(c -> {
                toggle(c.getSource().getPlayerOrException());
                return 1;
            }))));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ENABLED.remove(event.getEntity().getUUID());
        SHOWING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 5 != 0) return;
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            if (viewer instanceof AiPlayer) continue;
            boolean attached = viewer.isSpectator() && viewer.getCamera() instanceof AiPlayer;
            boolean show = PgServerCompat.hasOp(viewer) && (ENABLED.contains(viewer.getUUID()) || attached);
            if (!show) {
                if (SHOWING.remove(viewer.getUUID())) PGNetwork.sendTo(viewer, new AiDebugPacket(List.of()));
                continue;
            }
            SHOWING.add(viewer.getUUID());
            Vec3 center = viewer.getCamera().position();
            List<AiDebugPacket.Entry> list = new ArrayList<>();
            for (ServerPlayer o : server.getPlayerList().getPlayers()) {
                if (!(o instanceof AiPlayer ai) || ai.level() != viewer.level() || ai.isSpectator()
                    || ai.position().distanceToSqr(center) > RANGE * RANGE || list.size() >= 64) continue;
                list.add(ai.debugEntry());
            }
            PGNetwork.sendTo(viewer, new AiDebugPacket(list));
        }
    }
}
