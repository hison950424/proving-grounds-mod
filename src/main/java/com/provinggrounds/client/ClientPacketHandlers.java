package com.provinggrounds.client;

import com.provinggrounds.core.WallClimb;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: ClientPacketHandlers.java
 * 目的: 供雙端網路封包透過 DistExecutor 安全委派之客戶端處理常式，確保 network/ 套件零客戶端匯入。
 */
public final class ClientPacketHandlers {

    private ClientPacketHandlers() {}

    public static void handleAdminPanelClient(boolean open, String activeArenaId, String action, String arg,
                                              com.provinggrounds.network.AdminPanelPacket pkt) {
        ArenaCampPreview.applyServerSync(activeArenaId, arg);
        if (open) {
            com.provinggrounds.ui.AdminPanelScreen.open(pkt);
        } else if ("camp_sync".equals(action)) {
            com.provinggrounds.ui.AdminPanelScreen.onCampSynced(activeArenaId, arg);
        } else if ("camp_toggle".equals(action)) {
            boolean on = ArenaCampPreview.togglePinnedInWorld();
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.sendSystemMessage(Component.literal(
                    on ? "[團隊場地] 已開啟重生點保護區世界 3D 預覽框（再輸入一次隱藏）"
                        : "[團隊場地] 已關閉重生點保護區世界預覽框")
                    .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            }
        }
    }

    public static void handleWallClimbSync(int entityId, Vec3 start, Vec3 target, float yaw, int stowTicks, int duration, int kind) {
        Minecraft mc = Minecraft.getInstance();
        int localId = mc.player != null ? mc.player.getId() : -1;
        WallClimb.applyClientSync(entityId, localId, start, target, yaw, stowTicks, duration, kind);
    }

    public static void handleTacticalPoseSync(int entityId,
                                              com.provinggrounds.core.TacticalThirdPersonPose.PoseKind kind,
                                              float aimProgress, float actionProgress) {
        ClientTacticalPoseSync.applyRemoteSync(entityId, kind, aimProgress, actionProgress);
    }
}
