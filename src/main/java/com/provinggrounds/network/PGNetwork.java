package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 檔案: PGNetwork.java
 * 目的: 計畫書 v0.49.0 (49-05) NeoForge 26.3 CustomPacketPayload 雙向網路註冊與分發通道。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PGNetwork {

    /** 封包協議版本；雙端必須一致。 */
    private static final String VERSION = "61";

    private PGNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(VERSION);
        registrar.playToClient(BRStatePacket.TYPE, BRStatePacket.STREAM_CODEC, BRStatePacket::handle);
        registrar.playToClient(KillFeedPacket.TYPE, KillFeedPacket.STREAM_CODEC, KillFeedPacket::handle);
        registrar.playToClient(MenuDataPacket.TYPE, MenuDataPacket.STREAM_CODEC, MenuDataPacket::handle);
        registrar.playToServer(MenuRequestPacket.TYPE, MenuRequestPacket.STREAM_CODEC, MenuRequestPacket::handle);
        registrar.playToClient(LobbyStatePacket.TYPE, LobbyStatePacket.STREAM_CODEC, LobbyStatePacket::handle);
        registrar.playToServer(LobbyActionPacket.TYPE, LobbyActionPacket.STREAM_CODEC, LobbyActionPacket::handle);
        registrar.playToClient(MapImagePacket.TYPE, MapImagePacket.STREAM_CODEC, MapImagePacket::handle);
        registrar.playToClient(MapMarkersPacket.TYPE, MapMarkersPacket.STREAM_CODEC, MapMarkersPacket::handle);
        registrar.playToClient(ProneSyncPacket.TYPE, ProneSyncPacket.STREAM_CODEC, ProneSyncPacket::handle);
        registrar.playToServer(ProneTogglePacket.TYPE, ProneTogglePacket.STREAM_CODEC, ProneTogglePacket::handle);
        registrar.playToServer(SkydiveKeyPacket.TYPE, SkydiveKeyPacket.STREAM_CODEC, SkydiveKeyPacket::handle);
        registrar.playToServer(WheelSelectPacket.TYPE, WheelSelectPacket.STREAM_CODEC, WheelSelectPacket::handle);
        registrar.playToClient(MatchResultPacket.TYPE, MatchResultPacket.STREAM_CODEC, MatchResultPacket::handle);
        registrar.playToClient(StatsPersonalPacket.TYPE, StatsPersonalPacket.STREAM_CODEC, StatsPersonalPacket::handle);
        registrar.playToClient(StatsLeaderboardPacket.TYPE, StatsLeaderboardPacket.STREAM_CODEC, StatsLeaderboardPacket::handle);
        registrar.playToClient(SpawnPointsPacket.TYPE, SpawnPointsPacket.STREAM_CODEC, SpawnPointsPacket::handle);
        registrar.playBidirectional(FloatTextPacket.TYPE, FloatTextPacket.STREAM_CODEC, FloatTextPacket::handle, FloatTextPacket::handle);
        registrar.playToClient(BackpackSyncPacket.TYPE, BackpackSyncPacket.STREAM_CODEC, BackpackSyncPacket::handle);
        registrar.playToClient(SpawnPointFlashPacket.TYPE, SpawnPointFlashPacket.STREAM_CODEC, SpawnPointFlashPacket::handle);
        registrar.playBidirectional(MapPickPacket.TYPE, MapPickPacket.STREAM_CODEC, MapPickPacket::handle, MapPickPacket::handle);
        registrar.playToClient(SpecialSlotSyncPacket.TYPE, SpecialSlotSyncPacket.STREAM_CODEC, SpecialSlotSyncPacket::handle);
        registrar.playToServer(SpecialUsePacket.TYPE, SpecialUsePacket.STREAM_CODEC, SpecialUsePacket::handle);
        registrar.playToClient(GlowSyncPacket.TYPE, GlowSyncPacket.STREAM_CODEC, GlowSyncPacket::handle);
        registrar.playToServer(QuietWalkPacket.TYPE, QuietWalkPacket.STREAM_CODEC, QuietWalkPacket::handle);
        registrar.playToClient(SpecialFxPacket.TYPE, SpecialFxPacket.STREAM_CODEC, SpecialFxPacket::handle);
        registrar.playToClient(ArenaStatePacket.TYPE, ArenaStatePacket.STREAM_CODEC, ArenaStatePacket::handle);
        registrar.playToServer(ArenaActionPacket.TYPE, ArenaActionPacket.STREAM_CODEC, ArenaActionPacket::handle);
        registrar.playToClient(KillNoticePacket.TYPE, KillNoticePacket.STREAM_CODEC, KillNoticePacket::handle);
        registrar.playToServer(InteractKeyPacket.TYPE, InteractKeyPacket.STREAM_CODEC, InteractKeyPacket::handle);
        registrar.playToClient(ChuteSyncPacket.TYPE, ChuteSyncPacket.STREAM_CODEC, ChuteSyncPacket::handle);
        registrar.playToClient(BRBoardPacket.TYPE, BRBoardPacket.STREAM_CODEC, BRBoardPacket::handle);
        registrar.playToServer(MeleeGlassPacket.TYPE, MeleeGlassPacket.STREAM_CODEC, MeleeGlassPacket::handle);
        registrar.playToServer(ElevatorPacket.TYPE, ElevatorPacket.STREAM_CODEC, ElevatorPacket::handle);
        registrar.playToServer(PingPacket.TYPE, PingPacket.STREAM_CODEC, PingPacket::handle);
        registrar.playToClient(PingSyncPacket.TYPE, PingSyncPacket.STREAM_CODEC, PingSyncPacket::handle);
        registrar.playToClient(MapMarkSyncPacket.TYPE, MapMarkSyncPacket.STREAM_CODEC, MapMarkSyncPacket::handle);
        registrar.playToServer(MapPreviewPacket.TYPE, MapPreviewPacket.STREAM_CODEC, MapPreviewPacket::handle);
        registrar.playToClient(DomGearPacket.TYPE, DomGearPacket.STREAM_CODEC, DomGearPacket::handle);
        registrar.playToServer(DomGearActionPacket.TYPE, DomGearActionPacket.STREAM_CODEC, DomGearActionPacket::handle);
        registrar.playToClient(Plan9SyncPacket.TYPE, Plan9SyncPacket.STREAM_CODEC, Plan9SyncPacket::handle);
        registrar.playToServer(IceSkateCrashPacket.TYPE, IceSkateCrashPacket.STREAM_CODEC, IceSkateCrashPacket::handle);
        registrar.playToClient(SizeSyncPacket.TYPE, SizeSyncPacket.STREAM_CODEC, SizeSyncPacket::handle);
        registrar.playToClient(PlayerFlagsPacket.TYPE, PlayerFlagsPacket.STREAM_CODEC, PlayerFlagsPacket::handle);
        registrar.playToServer(DroneInputPacket.TYPE, DroneInputPacket.STREAM_CODEC, DroneInputPacket::handle);
        registrar.playBidirectional(BuildingPacket.TYPE, BuildingPacket.STREAM_CODEC, BuildingPacket::handle, BuildingPacket::handle);
        registrar.playToServer(ServerStatsRequestPacket.TYPE, ServerStatsRequestPacket.STREAM_CODEC, ServerStatsRequestPacket::handle);
        registrar.playToClient(ServerStatsPacket.TYPE, ServerStatsPacket.STREAM_CODEC, ServerStatsPacket::handle);
        registrar.playToServer(ActionSoundPacket.TYPE, ActionSoundPacket.STREAM_CODEC, ActionSoundPacket::handle);
        registrar.playToClient(ActionSoundSyncPacket.TYPE, ActionSoundSyncPacket.STREAM_CODEC, ActionSoundSyncPacket::handle);
        registrar.playToClient(ScanSyncPacket.TYPE, ScanSyncPacket.STREAM_CODEC, ScanSyncPacket::handle);
        registrar.playToServer(WallClimbPacket.TYPE, WallClimbPacket.STREAM_CODEC, WallClimbPacket::handle);
        registrar.playToClient(WallClimbSyncPacket.TYPE, WallClimbSyncPacket.STREAM_CODEC, WallClimbSyncPacket::handle);
        registrar.playToServer(MapTeleportPacket.TYPE, MapTeleportPacket.STREAM_CODEC, MapTeleportPacket::handle);
        registrar.playToClient(TaskProgressPacket.TYPE, TaskProgressPacket.STREAM_CODEC, TaskProgressPacket::handle);
        registrar.playToClient(MapLabelsPacket.TYPE, MapLabelsPacket.STREAM_CODEC, MapLabelsPacket::handle);
        registrar.playToServer(MapLabelActionPacket.TYPE, MapLabelActionPacket.STREAM_CODEC, MapLabelActionPacket::handle);
        registrar.playBidirectional(AdminPanelPacket.TYPE, AdminPanelPacket.STREAM_CODEC, AdminPanelPacket::handle, AdminPanelPacket::handle);
        registrar.playBidirectional(SpectateInvPacket.TYPE, SpectateInvPacket.STREAM_CODEC, SpectateInvPacket::handle, SpectateInvPacket::handle);
        registrar.playToClient(AiDebugPacket.TYPE, AiDebugPacket.STREAM_CODEC, AiDebugPacket::handle);
        registrar.playToClient(ReviveProgressPacket.TYPE, ReviveProgressPacket.STREAM_CODEC, ReviveProgressPacket::handle);
        registrar.playToClient(MapDeathMarkSyncPacket.TYPE, MapDeathMarkSyncPacket.STREAM_CODEC, MapDeathMarkSyncPacket::handle);
        registrar.playToClient(SyncPossessedTargetPacket.TYPE, SyncPossessedTargetPacket.STREAM_CODEC, SyncPossessedTargetPacket::handle);
        registrar.playBidirectional(PossessMenuPacket.TYPE, PossessMenuPacket.STREAM_CODEC, PossessMenuPacket::handle, PossessMenuPacket::handle);
        registrar.playToClient(DiveStatePacket.TYPE, DiveStatePacket.STREAM_CODEC, DiveStatePacket::handle);
        registrar.playToClient(SpawnShieldPacket.TYPE, SpawnShieldPacket.STREAM_CODEC, SpawnShieldPacket::handle);
        registrar.playToServer(AirStrafeSyncPacket.TYPE, AirStrafeSyncPacket.STREAM_CODEC, AirStrafeSyncPacket::handle);
        registrar.playToClient(ArmorShieldSyncPacket.TYPE, ArmorShieldSyncPacket.STREAM_CODEC, ArmorShieldSyncPacket::handle);
        registrar.playToClient(TacticalStepPacket.TYPE, TacticalStepPacket.STREAM_CODEC, TacticalStepPacket::handle);
        registrar.playToClient(TacticalAudioPacket.TYPE, TacticalAudioPacket.STREAM_CODEC, TacticalAudioPacket::handle);
        registrar.playToClient(PendingWheelSwitchSyncPacket.TYPE, PendingWheelSwitchSyncPacket.STREAM_CODEC, PendingWheelSwitchSyncPacket::handle);
        registrar.playToClient(S2CGunDefinitionsSyncPacket.TYPE, S2CGunDefinitionsSyncPacket.STREAM_CODEC, S2CGunDefinitionsSyncPacket::handle);
        registrar.playToServer(C2SFireWeaponPacket.TYPE, C2SFireWeaponPacket.STREAM_CODEC, C2SFireWeaponPacket::handle);
        registrar.playToServer(C2SCycleFireModePacket.TYPE, C2SCycleFireModePacket.STREAM_CODEC, C2SCycleFireModePacket::handle);
        registrar.playToClient(S2CHitMarkerPacket.TYPE, S2CHitMarkerPacket.STREAM_CODEC, S2CHitMarkerPacket::handle);
        registrar.playToServer(C2SStartReloadPacket.TYPE, C2SStartReloadPacket.STREAM_CODEC, C2SStartReloadPacket::handle);
        registrar.playToServer(C2SStartUnloadPacket.TYPE, C2SStartUnloadPacket.STREAM_CODEC, C2SStartUnloadPacket::handle);
        registrar.playToServer(C2SSetAdsPacket.TYPE, C2SSetAdsPacket.STREAM_CODEC, C2SSetAdsPacket::handle);
        registrar.playToServer(C2SAttachActionPacket.TYPE, C2SAttachActionPacket.STREAM_CODEC, C2SAttachActionPacket::handle);
        registrar.playToServer(C2SToggleLaserPacket.TYPE, C2SToggleLaserPacket.STREAM_CODEC, C2SToggleLaserPacket::handle);
        registrar.playToClient(S2CBulletTracePacket.TYPE, S2CBulletTracePacket.STREAM_CODEC, S2CBulletTracePacket::handle);
        registrar.playToClient(S2CImpactDecalPacket.TYPE, S2CImpactDecalPacket.STREAM_CODEC, S2CImpactDecalPacket::handle);
        registrar.playToClient(S2CLocalGunshotAudioPacket.TYPE, S2CLocalGunshotAudioPacket.STREAM_CODEC, S2CLocalGunshotAudioPacket::handle);
        registrar.playToServer(C2STacticalPosePacket.TYPE, C2STacticalPosePacket.STREAM_CODEC, C2STacticalPosePacket::handle);
        registrar.playToClient(S2CTacticalPosePacket.TYPE, S2CTacticalPosePacket.STREAM_CODEC, S2CTacticalPosePacket::handle);
    }

    /** 客戶端 → 伺服器。 */
    public static void sendToServer(CustomPacketPayload packet) {
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            com.provinggrounds.client.ClientNetworkSender.sendToServer(packet);
        }
    }

    public static void sendTo(ServerPlayer player, CustomPacketPayload packet) {
        PacketDistributor.sendToPlayer(player, packet);
    }

    public static void sendToAll(CustomPacketPayload packet) {
        PacketDistributor.sendToAllPlayers(packet);
    }
}
