package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

/**
 * 檔案: PGNetwork.java
 * 目的: 伺服器 ↔ 客戶端封包通道。客戶端必須安裝同版本 Mod 才能連線。
 */
public final class PGNetwork {

    /** 封包格式改變時要加 1，舊版客戶端連線時會直接顯示版本不符（7 = 跳傘改版）。 */
    private static final String VERSION = "51"; // 51 = v0.47.0 Stage 3 Reload/ADS/Attach packets

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        new ResourceLocation(ProvingGroundsMod.MOD_ID, "main"),
        () -> VERSION, VERSION::equals, VERSION::equals);

    private PGNetwork() {}

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, BRStatePacket.class, BRStatePacket::encode, BRStatePacket::decode,
            BRStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, KillFeedPacket.class, KillFeedPacket::encode, KillFeedPacket::decode,
            KillFeedPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, MenuDataPacket.class, MenuDataPacket::encode, MenuDataPacket::decode,
            MenuDataPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, MenuRequestPacket.class, MenuRequestPacket::encode, MenuRequestPacket::decode,
            MenuRequestPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, LobbyStatePacket.class, LobbyStatePacket::encode, LobbyStatePacket::decode,
            LobbyStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, LobbyActionPacket.class, LobbyActionPacket::encode, LobbyActionPacket::decode,
            LobbyActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, MapImagePacket.class, MapImagePacket::encode, MapImagePacket::decode,
            MapImagePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, MapMarkersPacket.class, MapMarkersPacket::encode, MapMarkersPacket::decode,
            MapMarkersPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ProneSyncPacket.class, ProneSyncPacket::encode, ProneSyncPacket::decode,
            ProneSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ProneTogglePacket.class, ProneTogglePacket::encode, ProneTogglePacket::decode,
            ProneTogglePacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, SkydiveKeyPacket.class, SkydiveKeyPacket::encode, SkydiveKeyPacket::decode,
            SkydiveKeyPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, WheelSelectPacket.class, WheelSelectPacket::encode, WheelSelectPacket::decode,
            WheelSelectPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, MatchResultPacket.class, MatchResultPacket::encode, MatchResultPacket::decode,
            MatchResultPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, StatsPersonalPacket.class, StatsPersonalPacket::encode, StatsPersonalPacket::decode,
            StatsPersonalPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, StatsLeaderboardPacket.class, StatsLeaderboardPacket::encode, StatsLeaderboardPacket::decode,
            StatsLeaderboardPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SpawnPointsPacket.class, SpawnPointsPacket::encode, SpawnPointsPacket::decode,
            SpawnPointsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // 雙向：伺服器叫客戶端開輸入畫面、客戶端送回文字
        CHANNEL.registerMessage(id++, FloatTextPacket.class, FloatTextPacket::encode, FloatTextPacket::decode,
            FloatTextPacket::handle, Optional.empty());
        CHANNEL.registerMessage(id++, BackpackSyncPacket.class, BackpackSyncPacket::encode, BackpackSyncPacket::decode,
            BackpackSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SpawnPointFlashPacket.class, SpawnPointFlashPacket::encode, SpawnPointFlashPacket::decode,
            SpawnPointFlashPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        // 雙向：伺服器送地圖清單、客戶端送回選擇
        CHANNEL.registerMessage(id++, MapPickPacket.class, MapPickPacket::encode, MapPickPacket::decode,
            MapPickPacket::handle, Optional.empty());
        // 特殊物品（計畫書 4）
        CHANNEL.registerMessage(id++, SpecialSlotSyncPacket.class, SpecialSlotSyncPacket::encode, SpecialSlotSyncPacket::decode,
            SpecialSlotSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, SpecialUsePacket.class, SpecialUsePacket::encode, SpecialUsePacket::decode,
            SpecialUsePacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, GlowSyncPacket.class, GlowSyncPacket::encode, GlowSyncPacket::decode,
            GlowSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, QuietWalkPacket.class, QuietWalkPacket::encode, QuietWalkPacket::decode,
            QuietWalkPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, SpecialFxPacket.class, SpecialFxPacket::encode, SpecialFxPacket::decode,
            SpecialFxPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ArenaStatePacket.class, ArenaStatePacket::encode, ArenaStatePacket::decode,
            ArenaStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ArenaActionPacket.class, ArenaActionPacket::encode, ArenaActionPacket::decode,
            ArenaActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, KillNoticePacket.class, KillNoticePacket::encode, KillNoticePacket::decode,
            KillNoticePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, InteractKeyPacket.class, InteractKeyPacket::encode, InteractKeyPacket::decode,

            InteractKeyPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, ChuteSyncPacket.class, ChuteSyncPacket::encode, ChuteSyncPacket::decode,
            ChuteSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 開傘中的玩家（計畫書 6）
        CHANNEL.registerMessage(id++, BRBoardPacket.class, BRBoardPacket::encode, BRBoardPacket::decode,
            BRBoardPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 大逃殺戰績面板（計畫書 6）
        CHANNEL.registerMessage(id++, MeleeGlassPacket.class, MeleeGlassPacket::encode, MeleeGlassPacket::decode,
            MeleeGlassPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 近戰打破玻璃（計畫書 6）
        CHANNEL.registerMessage(id++, ElevatorPacket.class, ElevatorPacket::encode, ElevatorPacket::decode,
            ElevatorPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 電梯按鍵（計畫書 7 A5）
        CHANNEL.registerMessage(id++, PingPacket.class, PingPacket::encode, PingPacket::decode,
            PingPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 標點
        CHANNEL.registerMessage(id++, PingSyncPacket.class, PingSyncPacket::encode, PingSyncPacket::decode,
            PingSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 標點同步給隊友
        CHANNEL.registerMessage(id++, MapMarkSyncPacket.class, MapMarkSyncPacket::encode, MapMarkSyncPacket::decode,
            MapMarkSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 地圖標點
        CHANNEL.registerMessage(id++, MapPreviewPacket.class, MapPreviewPacket::encode, MapPreviewPacket::decode,
            MapPreviewPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 大地圖切換預覽地圖（所有玩家）
        CHANNEL.registerMessage(id++, DomGearPacket.class, DomGearPacket::encode, DomGearPacket::decode,
            DomGearPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 佔點特殊物品裝備（計畫書 8）
        CHANNEL.registerMessage(id++, DomGearActionPacket.class, DomGearActionPacket::encode, DomGearActionPacket::decode,
            DomGearActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, Plan9SyncPacket.class, Plan9SyncPacket::encode, Plan9SyncPacket::decode,
            Plan9SyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 計畫書 9 特殊道具狀態同步
        CHANNEL.registerMessage(id++, IceSkateCrashPacket.class, IceSkateCrashPacket::encode, IceSkateCrashPacket::decode,
            IceSkateCrashPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 計畫書 10：溜冰鞋撞牆速度傷害
        CHANNEL.registerMessage(id++, SizeSyncPacket.class, SizeSyncPacket::encode, SizeSyncPacket::decode,
            SizeSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 巨大化／縮小化的體型同步
        CHANNEL.registerMessage(id++, PlayerFlagsPacket.class, PlayerFlagsPacket::encode, PlayerFlagsPacket::decode,
            PlayerFlagsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 計畫書 G：外觀旗標（大頭等）
        CHANNEL.registerMessage(id++, DroneInputPacket.class, DroneInputPacket::encode, DroneInputPacket::decode,
            DroneInputPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 無人機遙控輸入
        CHANNEL.registerMessage(id++, BuildingPacket.class, BuildingPacket::encode, BuildingPacket::decode,
            BuildingPacket::handle, Optional.empty()); // 管理員大逃殺建築生成工具（雙向：開選單／選定建築／復原）
        CHANNEL.registerMessage(id++, ServerStatsRequestPacket.class, ServerStatsRequestPacket::encode, ServerStatsRequestPacket::decode,
            ServerStatsRequestPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 伺服器數據介面
        CHANNEL.registerMessage(id++, ServerStatsPacket.class, ServerStatsPacket::encode, ServerStatsPacket::decode,
            ServerStatsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ActionSoundPacket.class, ActionSoundPacket::encode, ActionSoundPacket::decode,
            ActionSoundPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 醫療品／投擲物預備聲音轉送
        CHANNEL.registerMessage(id++, ActionSoundSyncPacket.class, ActionSoundSyncPacket::encode, ActionSoundSyncPacket::decode,
            ActionSoundSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, ScanSyncPacket.class, ScanSyncPacket::encode, ScanSyncPacket::decode,
            ScanSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 敵人偵測器方位提示
        CHANNEL.registerMessage(id++, WallClimbPacket.class, WallClimbPacket::encode, WallClimbPacket::decode,
            WallClimbPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 跳躍後空白鍵翻爬方塊請求
        CHANNEL.registerMessage(id++, WallClimbSyncPacket.class, WallClimbSyncPacket::encode, WallClimbSyncPacket::decode,
            WallClimbSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 翻爬動畫與 Hitbox 同步
        CHANNEL.registerMessage(id++, MapTeleportPacket.class, MapTeleportPacket::encode, MapTeleportPacket::decode,
            MapTeleportPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 管理員右鍵地圖傳送
        CHANNEL.registerMessage(id++, TaskProgressPacket.class, TaskProgressPacket::encode, TaskProgressPacket::decode,
            TaskProgressPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 耗時生成／修復作業進度條
        CHANNEL.registerMessage(id++, MapLabelsPacket.class, MapLabelsPacket::encode, MapLabelsPacket::decode,
            MapLabelsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 大逃殺大地圖區域名稱標籤
        CHANNEL.registerMessage(id++, MapLabelActionPacket.class, MapLabelActionPacket::encode, MapLabelActionPacket::decode,
            MapLabelActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 管理員命名／刪除區域名稱
        CHANNEL.registerMessage(id++, AdminPanelPacket.class, AdminPanelPacket::encode, AdminPanelPacket::decode,
            AdminPanelPacket::handle, Optional.empty()); // 管理員控制台工具（雙向：開控制台／執行操作）
        CHANNEL.registerMessage(id++, SpectateInvPacket.class, SpectateInvPacket::encode, SpectateInvPacket::decode,
            SpectateInvPacket::handle, Optional.empty()); // 觀戰查看附身目標背包（雙向：請求／內容）
        CHANNEL.registerMessage(id++, AiDebugPacket.class, AiDebugPacket::encode, AiDebugPacket::decode,
            AiDebugPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 管理員 AI 行為監控
        CHANNEL.registerMessage(id++, ReviveProgressPacket.class, ReviveProgressPacket::encode, ReviveProgressPacket::decode,
            ReviveProgressPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 非大逃殺模式的扶起讀條（計畫書 V-04）
        CHANNEL.registerMessage(id++, MapDeathMarkSyncPacket.class, MapDeathMarkSyncPacket::encode, MapDeathMarkSyncPacket::decode,
            MapDeathMarkSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 同隊隊友死亡位置（計畫書 V-06）
        CHANNEL.registerMessage(id++, SyncPossessedTargetPacket.class, SyncPossessedTargetPacket::encode, SyncPossessedTargetPacket::decode,
            SyncPossessedTargetPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 附身目標的唯讀快照（計畫書 Y-01，單點定向）
        CHANNEL.registerMessage(id++, PossessMenuPacket.class, PossessMenuPacket::encode, PossessMenuPacket::decode,
            PossessMenuPacket::handle, Optional.empty()); // 跑酷塔隊友觀戰選單（計畫書 Y-03，雙向）
        CHANNEL.registerMessage(id++, DiveStatePacket.class, DiveStatePacket::encode, DiveStatePacket::decode,
            DiveStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 空中趴下移動規則（計畫書 AM）
        CHANNEL.registerMessage(id++, SpawnShieldPacket.class, SpawnShieldPacket::encode, SpawnShieldPacket::decode,
            SpawnShieldPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 團隊死鬥重生區保護（計畫書 AP-08）
        CHANNEL.registerMessage(id++, AirStrafeSyncPacket.class, AirStrafeSyncPacket::encode, AirStrafeSyncPacket::decode,
            AirStrafeSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // Phase 1 空中旋轉跳／stepHeight 雙端同步
        CHANNEL.registerMessage(id++, ArmorShieldSyncPacket.class, ArmorShieldSyncPacket::encode, ArmorShieldSyncPacket::decode,
            ArmorShieldSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // Phase 2 四部位進化護甲與碎甲遮罩同步
        CHANNEL.registerMessage(id++, TacticalStepPacket.class, TacticalStepPacket::encode, TacticalStepPacket::decode,
            TacticalStepPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // Phase 3 三段式空間腳步與落地音效同步
        CHANNEL.registerMessage(id++, TacticalAudioPacket.class, TacticalAudioPacket::encode, TacticalAudioPacket::decode,
            TacticalAudioPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // Phase 4 [P4-03] 升階／縮圈警報／結算音效統一控制
        CHANNEL.registerMessage(id++, PendingWheelSwitchSyncPacket.class, PendingWheelSwitchSyncPacket::encode, PendingWheelSwitchSyncPacket::decode,
            PendingWheelSwitchSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // Phase C [AU-02..04] 輪盤延遲切換佇列同步
        CHANNEL.registerMessage(id++, S2CGunDefinitionsSyncPacket.class, S2CGunDefinitionsSyncPacket::encode, S2CGunDefinitionsSyncPacket::decode,
            S2CGunDefinitionsSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // v0.47.0 Stage 1 JSON 武器／配件定義雙端同步
        CHANNEL.registerMessage(id++, C2SFireWeaponPacket.class, C2SFireWeaponPacket::encode, C2SFireWeaponPacket::decode,
            C2SFireWeaponPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // v0.47.0 Stage 2 開火請求與伺服器校驗
        CHANNEL.registerMessage(id++, C2SCycleFireModePacket.class, C2SCycleFireModePacket::encode, C2SCycleFireModePacket::decode,
            C2SCycleFireModePacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // v0.47.0 Stage 2 切換射擊模式
        CHANNEL.registerMessage(id++, S2CHitMarkerPacket.class, S2CHitMarkerPacket::encode, S2CHitMarkerPacket::decode,
            S2CHitMarkerPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // v0.47.0 Stage 2 準心命中回饋封包
        CHANNEL.registerMessage(id++, C2SStartReloadPacket.class, C2SStartReloadPacket::encode, C2SStartReloadPacket::decode,
            C2SStartReloadPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // v0.47.0 Stage 3 雙軌換彈請求
        CHANNEL.registerMessage(id++, C2SSetAdsPacket.class, C2SSetAdsPacket::encode, C2SSetAdsPacket::decode,
            C2SSetAdsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // v0.47.0 Stage 3 開鏡狀態與移速同步
        CHANNEL.registerMessage(id++, C2SAttachActionPacket.class, C2SAttachActionPacket::encode, C2SAttachActionPacket::decode,
            C2SAttachActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // v0.47.0 Stage 3 Z鍵五大配件裝卸請求

    }

    /** 客戶端 → 伺服器。 */
    public static void sendToServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }

    public static void sendTo(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void sendToAll(Object packet) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), packet);
    }
}
