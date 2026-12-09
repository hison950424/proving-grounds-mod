# Proving Grounds 模組守則（CLAUDE.md 與 GEMINI.md 內容相同；與其他文件衝突時以本檔為準）

## 1. 環境與架構
- MC 1.20.1／Forge 47.3.0（伺服器 47.4.8）／Java 17；ID `provinggrounds`。以下路徑省略 `src/main/java/com/provinggrounds/`。
- 主程式 `ProvingGroundsMod.java`；封包 `network/`（註冊 `PGNetwork`，改格式要升 VERSION）。
- Mixin 設定 `src/main/resources/provinggrounds.mixins.json`，類別在 `mixin/`（省略字尾 Mixin；不用 refmap：remap=false，開發名與 SRG 名並寫）。
- 雙端：ItemStack,ContainerMenu,InventoryMenu,Slot,PlayerPose,EntitySprint,EntitySpecial,LivingSpecial,CreativeSlot,LevelSetBlock,ExplosionHitPlayers,FlashShield,MeleeGlass,ChestMenu,ArmorAbsorb,BlockCollision,PlayerInventory,EntityTrackingRange
- 客戶端：EntityRenderRange,HumanoidArms,ProneAnim,ItemInHandLayer,EntityTurn,StairMovement,DamageSound,ContainerScreenBg,GuiGraphicsFill,PlayerSkin,ArmorHide,LivingRenderer,WindowFullscreen（強制無邊框全螢幕）
- 原生系統（0.45.0～0.48.0）：原生戰術連接玻璃在 `block/PgTacticalGlassBlock`＋`core/PgGlassHelper`；原生 JSON 槍械與配件引擎在 `gun/`；原生醫療／投擲／閃光盾／近戰在 `item/Pg{Medkit,Throwable,FlashShield,Melee}Item`＋`PgMeleeOps`，統一音效註冊表 `registry/PgSounds`；所有 `ItemStack` 自訂資料讀寫統一經 `data/helper/PgItemDataHelper`（與 `GunDataHelper`）封裝，徹底零外部模組依賴。
- 客戶端隔離：所有 `net.minecraft.client.*` 匯入僅限於 `client/`、`ui/`、`special/client/`、`mixin/`、`gun/Client*` 套件；雙端封包委派 `client/ClientPacketHandlers`、盾牌擴展委派 `special/client/KnockbackShieldClientExt`。

## 2. 註冊表
- 方塊、方塊實體、選單、創造分頁、一般物品：`registry/PGBlocks`
- 特殊道具物品、藥水效果、實體、音效：`special/SpecialRegistry`

## 3. 現有遊戲機制摘要
- 大逃殺：`modes/BattleRoyaleMode`、`modes/br/`（含排位 RankSystem）。模式分「娛樂」「競技」。
- AI 敵人：`modes/br/ai/`（大廳名單 `AiRoster`、本體 `AiPlayer`＝假的 ServerPlayer、反透視感知 `AiSenses`、行為 `AiBrain`／`AiCombat`／`AiSupport`／`AiLoot`、特殊道具分類 `AiGadgetEvaluator`（新特殊道具要讓 AI 會用：加進分類並在 `AiSupport.gadget*` 寫時機）、自製尋路 `AiPathfinder`／`AiNavigator`、追擊戰術 `AiTactics`、搶制高點 `AiHighGround`、爆破脫困與救援 `AiBreach`、聽覺 `AISoundEventBus`／`AiHearing`（只給聲音種類與 ±1.5 格的大概位置）、拉扯換點 `AiKite`（門檻 `[battle_royale.ai] kite_hp_threshold_ratio`）、勸架與舔包警戒 `AiThirdParty`、落點 `AiLanding`、三層狀態機在 `AiBrain`（戰略 10 tick／戰術 5 tick／執行每 tick，新行為加進 `tactics` 或 `goals`）、黑板 `AIBlackboard`（鎖定時間、失敗目標黑名單）與小隊 `TeamBlackboard`（原 AiSquad，含交叉火力分工）、尋路排隊 `AiPathScheduler`、10 秒進度看門狗（定點行為要呼叫 `holdStill()`）、依站著人數切換 `SquadMode`（滿編／雙人／獨狼）、交戰熱區 `TeamDangerZoneMap`（`danger_zone_cooldown_seconds`，搜刮、尋路、高點、祭壇都要避開）、倒地報點與清點後才救援 `AiRescue`／`DownedAlertInfo`（附近 20 格無敵、攻擊方向被牆或煙遮住、2.5 秒沒中彈才可扶）、負面狀態 `AiStatus`（lrtactical blind／deafened、暈眩、毒火）、搜刮分兩階段（`LootBuildings` 只給建築與入口，箱子要 14 格內親眼看到，AI 不可掃描物資點座標找箱子）、煙幕彈調整 `compat/SmokeTweaks`＋`ui/ClientSmoke`（[battle_royale.smoke_grenade]：0.5 秒引爆、+3 秒、半徑 +2），AI 煙幕一律 `throwSmoke` 蹲下低拋到自己或倒地隊友身邊、可見目標直瞄不加提前量、彈道資料取自 `PgGunOps.ballistics`（讀取原生武器 JSON 的 `muzzle_velocity` 與 `gravity`）、30 格以上瞄上胸＋點射、兩人以上有指揮官（`TeamBlackboard.leader`，只發布建議用的 `SquadIntent`，不可強制或打斷隊員動作；隊員自己跑戰略層）、落點加權隨機＋`GlobalSquadDropRegistry`（56 格互斥）、空投自第 1 階段結束起每階段抽一次、AI-2 回 20、撤退與掩體點一律過 `zoneSafe`（圈內縮 2 格）、打藥只被敵方實體直接傷害中斷、背包整理與自丟忽略 `AiBag`、數值 `AiTuning`、管理員監控 `AiDebug`＝道具 `ai_debug`／`/pg debug ai`；AI 槍法強度有弱／中／強／惡夢四階（`AiDifficultyResolver`：瞄準部位機率與首發反應時間，不動血量移速；單體覆寫優先於全域）、視野前方 180 度、開箱需 4.5 格內無遮擋且準心對準；觀戰附身按背包鍵唯讀看目標物品 `SpectateInvPacket`；復活牌發光只送同隊存活隊友）；槍枝驅動走 `gun/PgGunOps`、近戰走 `compat/LrBot`。AI 程式不可直接讀敵人座標；AI 不寫入玩家永久數據。
- 團隊死鬥：`modes/arena/TdmMode`；佔點：`DomMode`；槍王之王：`GkMode`；共用 `ArenaMode`、職業 `ArenaClass`。
- 計畫書 H、I（特殊道具修復）已實作未編譯（進度見 docs/HANDOFF.md 第 5 節）：特殊道具視覺／物理／機制優化；伺服器端攔截 Mixin `InteractSelfMixin`、無人機隱藏 HUD 在 `ClientPlanG`。
- 道具清單 `special/SpecialType`；效果 `SpecialUse`、`NewSpecials`、`Plan9Specials`；模式規則 `DomGear`。
- 醫療品三階數值與物資 `item/PgMedkitItem`（AI-2／CAR／Surv12）；團隊初始手槍 `ArenaClass.Kits.STARTER_PISTOL`、補品上限 4。
- 敵人偵測器 `special/ScannerManager`（HUD 方位提示，不發光；被偵測者整隊只收文字警告、收不到任何方位）；地雷炸方塊 `core/BlockProtection.mineBlast`。
- 伺服器數據介面 `ui/ServerStatsScreen`（各模式累計在 `data/PlayerDataManager`）。
- 跑酷方塊 `block/ParkourBlock`／`ParkourCourse`（parkour_start／checkpoint／function／end；放置不可在伺服器端取消；存檔名 provinggrounds_parkour_blocks，勿與跑庫塔 `venue/Parkour` 的 provinggrounds_parkour 重名）。
- 大廳子區域戰鬥 `venue/VenueCombat`（訓練場傷害歸零、迷你死鬥快速重生與配裝還原；30 格內依最近場地座標換區）。
- AI 突襲應急 `AiAmbush`（由仲裁器呼叫，威脅持續 60 tick）；跳傘分散 `AiLanding.pickFromPlane`＋`GlobalSquadDropRegistry`（排他距離與跳機錯峰；不可讀敵人空中位置）；游擊 `AiBrain.goalGuerrilla`。
- AI 高分段戰術 `AiPro`（轉角預瞄、補殺／架屍、決賽圈忍耐）；開關與數值在 `AiConfig`（[battle_royale.ai]）。蹲姿分三種旗標：`wantCrouch`（定點）、`wantStealthCrouch`（靜步）、`wantCombatDodgeCrouch`（蹲射，不受姿勢鎖定）。
- AI 感知：視錐與認知累積在 `AiSenses`（總視野 150 度、8 格內瞬發）；子彈掠過與槍口火光 `BulletWatch`；消音冷槍 `AiSuppression`（不可把攻擊者座標寫進記憶）。
- AI 安全救援 `AiRescue`（安全閘門、掩護煙、`TeamBlackboard.forbidden` 救援禁區、全隊單一救援者、倒地完全遮蔽爬行）；其他地方不要直接呼叫 `startReviveByKey`。
- 敵情統一記在 `TeamBlackboard.enemies`（`SquadIntel`，只在感知事件寫入）。
- AI 掩體判定一律用 `AiCover.CoverTier`（`has`／`tierAt`／`hidesDowned`，假掩體不算）；救援視線用 `AiSenses.safelyBlocked`（煙要展開且剩餘時間足夠），一般感知用 `canSee`。
- AI 統計 `AiMatchStatsTracker`（只收資料、不可影響決策）與管理員道具 `ai_tactical_analyzer`（`item/AiTacticalAnalyzerItem`，只在創造分頁、不進戰利品）；熱開關 [battle_royale.ai] enableMicroOverlays／enableCqcLockBreak／enableSafeRevive／autoExportStatsJson。
- 特殊道具對 AI：真人靠客戶端產生的效果（新增或修改道具時要一起做 AI 版）放 `modes/br/ai/AiSpecialEffects`，影響視覺的放 `AiSenses`（毒氣、擬態、殘影分身、敵我不分）。
- AI 撤退打藥掩體：一律走 `AiSupport.findCover`（`AiCover.fanBlocked` 扇形三射線＋`AiCover.inset` 內縮）與 `approachCover`（到位半徑、最多內挪一次；`brain.precisionStep` 時微操停手）；超時原地打藥 `startHealHere`、讀條中貼臉反打 `AiArbitrator.checkHealBreach`。
- AI 小隊層戰術 `TeamTactics`（優勢窗口、角色分工、統一撤退集結點，寫進 `TeamBlackboard`；個人保命優先）。
- AI 進攻戰術 `AiPlaybook`；戰後舔包分派 `AiThirdParty.tickGuard`；新增戰術要同步改 `URGENT_TACTICS`／`RETREAT_INDEX`／`COMBAT_INDEX`。
- 大廳分隊：陣營隔離 `core/SquadValidator`（AI 隊編號 >= 1000）；AI 名單與上限 `AiRoster`（[battle_royale.squad]）。對戰玻璃復原 `modes/arena/GlassRestore`（[gun_game] glass_restore_seconds）。
- 開局流程：`planPlane`（開局決定航線）→ `modes/br/ChunkPreloadQueue` 預熱 → `beginPlane` 分批登機；AI 跳機時間表 `DropSchedule`。狙擊數值 [weapons.sniper]（`core/GunBalance`）；擊殺時間基準與白名單 [weapons.balance]（步槍 1.5／衝鋒槍 1.3／機槍 1.55 秒；狙擊、手槍、霰彈、爆破沿用舊值），客戶端面板 `ui/GunTooltip` 用同一套算式。
- 空投保底戰利品 `modes/br/AirdropLoot`（戰利品表 br:crates/airdrop 只放槍、非瞄準鏡配件、投擲物；數值 [battle_royale.airdrop]）。
- AI 受創反制 `AiRetaliate`（門檻為實際血量 [battle_royale.ai] zone_*；只能用偏移過的懷疑區域 `TeamBlackboard.threatCenter`，15 格內開火才可精準鎖定）。
- AI 目標規範：新目標一律先過 `AiBrain.zoneAllows`；移動一律走 `walkTo／travel`（`AiProgress` 3 秒無進展→黑名單 400 tick）；進圈、躲雷、出毒火要設 `zoneMove`；只有非戰鬥戰術／目標有 40 tick 鎖定，戰鬥的維持與打斷只寫在 `AiArbitrator`「持續與打斷」一節（`crisis`、`combatUrgent`、`holds`、`rescueUrgent`、`abortReading`、`checkCloseQuarters`），新增戰術要更新 `URGENT_TACTICS`／`RETREAT_INDEX`／`REVIVE_INDEX`／`COMBAT_INDEX`。
- AI 戰鬥模組一律實作 `IAiTacticalModule`（`canExecute` 要準，否則會一直中止上一個模組；`onAbort` 只清私有執行暫存），只由仲裁器 `run／switchTo` 呼叫。
- AI 效能：煙幕與小隊名單讀 `AiFrameCache`（每 tick 一次，不要自己掃實體）；大範圍射線搜尋要走 `AiRayBudget`（`brain.rays`）分幀，呼叫端要分得出「還在找」（`coverPending`）與「沒有」。
- AI 室內脫困 `AiNavigator.exitDetour`＋`AiPathfinder.findExit`（`AiBrain.walk` 設 `nav.leaveBuilding`）；室內不可用直線向量朝遠方目標硬推。
- AI 戰鬥架構（0.44.0）：情報層 `ThreatContext`（感官只寫情報）→ 仲裁器 `AiArbitrator` 的 4 個互斥主狀態（撤退打藥／掩體對槍／進攻／警戒架角，鎖定 30～40 tick，重創、跌破撤退血量、無槍貼臉才可插隊）→ 微操副層 `AiMicro`（只改當 tick 的移動與蹲跳，不改目的地）。`AiRetaliate`、`AiSuppression`、`AiAmbush`、`AiPlaybook`、`AiPro`、`AiKite` 只是主狀態的執行者：戰鬥行為加進仲裁器的狀態或變體，不要再往 `tactics` 清單加戰鬥戰術。監控器第二列固定 `[主狀態] | [情報] | [微操]`。數值在 [battle_royale.ai]。
- 大廳選單提示 `ui/LobbyMenuHint`；競技淘汰等結算＝`BRStatePacket.waitingResult()`（phase 無＋selfState 淘汰），客戶端鎖選單鍵。
- AI 投擲物一律經 `AiBallistics` 在生成時解算；靜步 `AiBrain.sneaking`、貼臉中斷 `checkCloseThreat`、預瞄 `AiCombat.holdAngle`。
- 大廳 `core/LobbyManager`；翻爬 `core/WallClimb`；槍枝引擎完全由 `gun/` 與 `data/provinggrounds/{weapons,attachments}/` 驅動（不可引入任何外部戰術／槍械／裝飾模組依賴）。

特殊道具（103 種）：
- 偵測：簡略的敵人偵測器、敵人偵測器、敵人偵測器加強版、簡略的爆破敵人偵測器、爆破敵人偵測器、爆破敵人偵測器加強版、雷達脈衝、偵查地雷。
- 機動：彈簧鞋、靜音靴、傳送珠、回溯點、回溯點加強版、隱形斗篷、強心劑、一雙溜冰鞋、送大家一雙溜冰鞋、幽靈化、擬態、殘影分身、重新跳傘器、多人重新跳傘器、多人重新跳傘指定器、DASH、鉤索、縮小化、你的褲子脫線鉤到我的鞋子了。
- 防護：擊退盾、煙幕彈、不死圖騰、護盾泡泡、急救針、護甲修復包、強化護甲修復包、圈外庇護、臨時雪牆、巨大化。
- 攻擊控場：致盲珠、擊退風暴彈、地雷、燃燒地雷、震爆地雷、毒氣彈、定身球、火焰鑽頭、雷神錘、雷神錘加強版、磁人手榴彈、臭臭彈、龍息彈、緩速球、炸彈包、硫酸雨、這不是外掛?。
- 干擾趣味：假的普通箱、假的中階箱、假的高階箱、信號槍、不可控的洗腦工具、賭徒釣竿、沒救的賭徒釣竿、欸你看、欸你們看、欸幹你手上有蟑螂、領域展開:刀戰、敵我不分、被害妄想症、123木頭人、走火詛咒、簡陋的空間交換器、空間交換器、顯示干擾器、過熱詛咒、高敏手感好、大頭模式、你的鍵盤進水了、GO TO SLEEP、震盪聲波彈、盲狙大師、這把槍太重了、你媽有告訴你你忘記換彈了嗎、換彈癌發作、升空風場、快乾水泥、彈簧跳板、冷凍彈、假聲產生器、微型黑洞、火牆、穿牆術、靜電線圈、反彈護盾、領域展開:子彈時間、死屍偽裝、X 光透視眼鏡、閃光絆線、阿拉花瓜、信號槍（假）、這不是我的視角、無人機偵察機、ㄟ你踩到...地板了、這是我50年不洗頭為你積的一場雪、欸伺服器卡了。
- 新道具程式：`special/Plan15Specials`（伺服器）、`special/client/ClientPlan15`（客戶端）、AI 版在 `modes/br/ai/AiSpecialEffects`；部署物與狀態一律由 `SpecialWorld.cleanup` 清除；使用次數看 `SpecialType.maxUses()`。
- 道具對象＝玩家（含 AI）與村民：選目標一律用 `special/Targets`，村民的行為效果寫在 `special/VillagerEffects`；新道具要兩邊都顧到。

## 4. 開發與省額度規範（強制）
- 全程用繁體中文回覆與寫註解。
- 嚴禁主動執行 `./gradlew build`、`runServer`、`runClient`、檔案搬移、打包壓縮等耗額度指令；改完只列修改檔案清單，使用者自己跑「一鍵編譯與部署.bat」測試。
- 新增特殊道具先參考註冊表與現有寫法，不重複掃描無關檔案。
- Mixin 優先 `@Inject`／`@ModifyVariable`，嚴禁 `@Overwrite`。原版類別不可用 `@Shadow`（無 refmap，正式環境會失效），改用轉型存取。
- 新增或修改物品後，同步更新 CLAUDE.md 與 GEMINI.md 的第 3 節。
- **每次版本發布或更新必須完整執行：** 更新 `gradle.properties` 的 `mod_version`、在 `CHANGELOG.md` 最上方補上該版本號與完整更新內容、建立 `v<版本>` Git 標籤，並推送主幹分支與標籤至 GitHub（含建立／更新對應 GitHub Release 並檢附編譯成品）。
- `.json`／`.mcfunction` 用 UTF-8 無 BOM。接手先讀 `docs/HANDOFF.md`；與另一個 AI 輪流，不切分支、不覆蓋他人未提交修改。

## 5. 文件輕量化與省 Token 規範（強制）
- **`docs/HANDOFF.md` 嚴格上限 150 行：** 每次更新必須覆寫精簡，不可無限往下累加；已測試通過且穩定運作的舊項目直接移除，只保留「目前版本號、未測試／待修清單、最近 1～2 輪改動摘要與規範」。
- **平常修復與微調禁止讀取或修改 `CHANGELOG.md` 與 `docs/CHANGELOG_ARCHIVE.md`：** 只有明確執行版本發佈流程時例外。
- **版本發佈時自動封存舊紀錄：** 更新後 `CHANGELOG.md` 超過 250 行時，把較舊的大版本紀錄搬到 `docs/CHANGELOG_ARCHIVE.md`，主檔只保留最近 3 個大版本（大版本指版本號第二碼，如 0.50／0.51／0.52）。
