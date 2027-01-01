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
    private static final String VERSION = "0.44.0-m43"; // 0.44.0-m43 = 槍械模式新增「射手步槍」（WeaponMode 順序改變）、 0.44.0-m42 = 滑索改版（上索改按互動鍵：ZiplineBoardPacket 換成 ZiplineBoardPacket）、 0.44.0-m41 = 地圖標記新增鐘樓「正在敲響」、 0.44.0-m40 = 訓練場封包加迷你死鬥旗標（迷你死鬥可用投擲物輪盤）、 0.44.0-m39 = 訓練場選槍封包（TrainingPacket：訓練場狀態同步、領取配槍）、0.44.0-m38 = 迷你死鬥戰績面板封包（改按住戰績鍵顯示）、0.44.0-m37 = 對局經驗結算動畫封包（團隊死鬥、佔點加對局經驗）、0.44.0-m36 = 模組自製成就（第 35 批：解鎖通知、進度查詢）、0.44.0-m35 = 電梯滑門（第 32 批：電梯同步資料加每層的門、新方塊）、0.44.0-m34 = 競技排位結算動畫封包（第 31 批）、0.44.0-m33 = 貨輪狀態封包、地圖標記新增碼頭／貨櫃／氣球站種類（第 29 批）、0.44.0-m32 = 電梯改成升降平台（第 28 批：移除按鍵封包、新增面板選樓層）、0.44.0-m31 = 地圖標記新增山吹城機關種類（第 27 批）、0.44.0-m30 = 滑索封包（第 26 批：跳躍請求、騎乘按鍵、騎乘狀態、騎乘者同步）、0.44.0-m29 = 地圖標籤封包加本地圖特色說明（大地圖側欄）、地圖標記新增鐘樓種類、0.44.0-m28 = 地圖標籤封包加物資熱點區域、0.44.0-m27 = AI 指揮封包（指令、交出指揮權、指揮狀態）、隊友列加指揮欄位、0.44.0-m26 = 刪除地圖標點封包、隊友血量護甲封包、0.44.0-m25 = 大廳狀態加迷你死鬥 AI 人數欄位、管理員調整動作、0.44.0-m24 = 佔點商店（商店狀態封包、商店動作）、0.44.0-m23 = 助攻欄位（戰績、結算）、團隊死鬥配槍、護甲等級設定、0.44.0-m22 = 開局強制關閉介面封包、0.44.0-m21 = 大廳狀態加迷你死鬥特殊道具欄位與管理員開關動作、0.44.0-m20 = 大廳狀態加大逃殺天色欄位、0.44.0-m19 = 玻璃區域同步封包、0.44.0-m18 = 手榴彈高低拋封包、0.44.0-m17 = 背包槍間搬移配件封包、0.44.0-m16 = 背包丟指定數量封包、0.44.0-m15 = 背包拆配件封包、0.44.0-m14 = 容量背包、 0.44.0-m13 = 結算 Row 加 RP 欄位、0.44.0-m12 = 護甲同步多畫面邊框脈衝欄位、0.44.0-m11 = 結算面板加隊伍分組（Row 多 teamKey）、0.44.0-m10 = AI 強度分級（大廳狀態）、0.44.0-m9 = 進化護甲護盾同步、0.44.0-m8 = 特殊道具第四批（外觀旗標、視角互換）、0.44.0-m7 = 特殊道具第三批（無人機遙控、鎖頭目標）、0.44.0-m6 = 特殊道具第二批（火牆、螢幕震盪、絆線）、0.44.0-m5 = 特殊道具按 Q 拿起、右鍵施放、0.44.0-m4 = 特殊道具第一批（體型同步、區域外觀）、0.44.0-m3 = 重生點保護預覽同步、戰術拋繩梯、0.44.0-m2 = 大地圖隊友死亡標記、0.44.0-m1 = 新版身法（飛撲、窺探、空中變向、樓梯步）、 自 0.44.0 起連線版本標籤改用版本號字串；0.44.0 = AI 戰鬥重構、44 = 移除 AI 難度、觀戰查看背包、AI 除錯監控、43 = 一般玩家切換預覽地圖、42 = 地圖標點隊內編號、41 = 永久地圖標點、40 = 大廳 AI 敵人名單、39 = 動作聲音轉送、38 = 偵測器方位提示、翻爬三種動作、伺服器數據介面、37 = 競技排位模式（單／雙／三／四排）與規則鎖定, 36 = 團隊場地選單＋大地圖區域名稱＋進度條UI＋管理員控制台＋IME鎖定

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
        CHANNEL.registerMessage(id++, VenueBoardPacket.class, VenueBoardPacket::encode, VenueBoardPacket::decode,
            VenueBoardPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 迷你死鬥戰績面板（m38）
        CHANNEL.registerMessage(id++, TrainingPacket.class, TrainingPacket::encode, TrainingPacket::decode,
            TrainingPacket::handle, Optional.empty()); // 訓練場選槍（雙向：狀態同步／領取配槍，m39）
        CHANNEL.registerMessage(id++, MeleeGlassPacket.class, MeleeGlassPacket::encode, MeleeGlassPacket::decode,
            MeleeGlassPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 近戰打破玻璃（計畫書 6）
        CHANNEL.registerMessage(id++, LiftSelectPacket.class, LiftSelectPacket::encode, LiftSelectPacket::decode,
            LiftSelectPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 電梯面板選樓層（第 28 批）
        CHANNEL.registerMessage(id++, ZiplineBoardPacket.class, ZiplineBoardPacket::encode, ZiplineBoardPacket::decode,
            ZiplineBoardPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 滑索：站在固定架下按互動鍵上索
        CHANNEL.registerMessage(id++, ZiplineInputPacket.class, ZiplineInputPacket::encode, ZiplineInputPacket::decode,
            ZiplineInputPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 滑索：放手、反向
        CHANNEL.registerMessage(id++, ZiplineStatePacket.class, ZiplineStatePacket::encode, ZiplineStatePacket::decode,
            ZiplineStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 滑索：自己的騎乘狀態
        CHANNEL.registerMessage(id++, ZiplineSyncPacket.class, ZiplineSyncPacket::encode, ZiplineSyncPacket::decode,
            ZiplineSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 滑索：騎乘者清單（舉手姿勢）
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
        CHANNEL.registerMessage(id++, CargoShipPacket.class, CargoShipPacket::encode, CargoShipPacket::decode,
            CargoShipPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 鐵灣港城貨輪（第 29 批）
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
        CHANNEL.registerMessage(id++, DiveStatePacket.class, DiveStatePacket::encode, DiveStatePacket::decode,
            DiveStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 戰術飛撲鎖定狀態
        CHANNEL.registerMessage(id++, AirStrafeSyncPacket.class, AirStrafeSyncPacket::encode, AirStrafeSyncPacket::decode,
            AirStrafeSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 空中變向輸入
        CHANNEL.registerMessage(id++, TacticalStepPacket.class, TacticalStepPacket::encode, TacticalStepPacket::decode,
            TacticalStepPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 腳步聲空間定位
        CHANNEL.registerMessage(id++, MapDeathMarkSyncPacket.class, MapDeathMarkSyncPacket::encode, MapDeathMarkSyncPacket::decode,
            MapDeathMarkSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 同隊隊友死亡位置
        CHANNEL.registerMessage(id++, SizeSyncPacket.class, SizeSyncPacket::encode, SizeSyncPacket::decode,
            SizeSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 巨大化／縮小化的體型倍率
        CHANNEL.registerMessage(id++, DroneInputPacket.class, DroneInputPacket::encode, DroneInputPacket::decode,
            DroneInputPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 遙控無人機
        CHANNEL.registerMessage(id++, GlassZonePacket.class, GlassZonePacket::encode, GlassZonePacket::decode,
            GlassZonePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 玻璃能不能被子彈穿過（軌跡截斷用）
        CHANNEL.registerMessage(id++, PlayerFlagsPacket.class, PlayerFlagsPacket::encode, PlayerFlagsPacket::decode,
            PlayerFlagsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 外觀旗標（大頭）
        CHANNEL.registerMessage(id++, ArmorShieldSyncPacket.class, ArmorShieldSyncPacket::encode, ArmorShieldSyncPacket::decode,
            ArmorShieldSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 四部位進化護甲：護盾值、碎甲遮罩、電池充能
        CHANNEL.registerMessage(id++, SpectateCyclePacket.class, SpectateCyclePacket::encode, SpectateCyclePacket::decode,
            SpectateCyclePacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 旁觀切換下一位／上一位
        CHANNEL.registerMessage(id++, PickupItemPacket.class, PickupItemPacket::encode, PickupItemPacket::decode,
            PickupItemPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 手動撿取掉落物
        CHANNEL.registerMessage(id++, OpenNearbyPacket.class, OpenNearbyPacket::encode, OpenNearbyPacket::decode,
            OpenNearbyPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 按背包鍵開附近的箱子
        CHANNEL.registerMessage(id++, DropAmountPacket.class, DropAmountPacket::encode, DropAmountPacket::decode,
            DropAmountPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 背包畫面丟指定數量
        CHANNEL.registerMessage(id++, MoveAttachmentPacket.class, MoveAttachmentPacket::encode, MoveAttachmentPacket::decode,
            MoveAttachmentPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 背包拖移槍上配件到另一把槍
        CHANNEL.registerMessage(id++, DetachAttachmentPacket.class, DetachAttachmentPacket::encode, DetachAttachmentPacket::decode,
            DetachAttachmentPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 背包畫面拆槍上配件
        CHANNEL.registerMessage(id++, GrenadeModePacket.class, GrenadeModePacket::encode, GrenadeModePacket::decode,
            GrenadeModePacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 手榴彈左鍵切換高拋／低拋
        CHANNEL.registerMessage(id++, OpenInventoryPacket.class, OpenInventoryPacket::encode, OpenInventoryPacket::decode,
            OpenInventoryPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 附近沒有箱子：照常開物品欄
        CHANNEL.registerMessage(id++, CloseScreenPacket.class, CloseScreenPacket::encode, CloseScreenPacket::decode,
            CloseScreenPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 開局強制關閉介面
        CHANNEL.registerMessage(id++, GunLoadoutPacket.class, GunLoadoutPacket::encode, GunLoadoutPacket::decode,
            GunLoadoutPacket::handle, Optional.empty()); // 團隊死鬥配槍（雙向：儲存／同步）
        CHANNEL.registerMessage(id++, DomShopStatePacket.class, DomShopStatePacket::encode, DomShopStatePacket::decode,
            DomShopStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 佔點商店狀態
        CHANNEL.registerMessage(id++, MapMarkClearPacket.class, MapMarkClearPacket::encode, MapMarkClearPacket::decode,
            MapMarkClearPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 刪除自己的地圖標點
        CHANNEL.registerMessage(id++, TeamStatusPacket.class, TeamStatusPacket::encode, TeamStatusPacket::decode,
            TeamStatusPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 隊友血量護甲
        CHANNEL.registerMessage(id++, CommandPacket.class, CommandPacket::encode, CommandPacket::decode,
            CommandPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 團隊模式 AI 指令
        CHANNEL.registerMessage(id++, CommandTransferPacket.class, CommandTransferPacket::encode, CommandTransferPacket::decode,
            CommandTransferPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 交出 AI 指揮權
        CHANNEL.registerMessage(id++, CommandStatePacket.class, CommandStatePacket::encode, CommandStatePacket::decode,
            CommandStatePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 指揮狀態與團隊模式場地範圍
        CHANNEL.registerMessage(id++, RankResultPacket.class, RankResultPacket::encode, RankResultPacket::decode,
            RankResultPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 競技排位結算動畫（第 31 批）
        CHANNEL.registerMessage(id++, AchievementUnlockPacket.class, AchievementUnlockPacket::encode, AchievementUnlockPacket::decode,
            AchievementUnlockPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 成就解鎖通知（第 35 批）
        CHANNEL.registerMessage(id++, AchievementRequestPacket.class, AchievementRequestPacket::encode, AchievementRequestPacket::decode,
            AchievementRequestPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); // 成就畫面要自己的進度
        CHANNEL.registerMessage(id++, AchievementDataPacket.class, AchievementDataPacket::encode, AchievementDataPacket::decode,
            AchievementDataPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 自己的成就進度
        CHANNEL.registerMessage(id++, XpResultPacket.class, XpResultPacket::encode, XpResultPacket::decode,
            XpResultPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT)); // 對局經驗結算動畫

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
