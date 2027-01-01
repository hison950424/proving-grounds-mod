# 開發慣例（施工串開工前先讀）
> 補充 `CLAUDE.md`（細節以它為準，衝突時 CLAUDE.md 優先）與 `docs/HANDOFF.md`（目前進度）。

## 1. 工作流程
- 專案路徑 `C:\mcdatapack\proving-grounds-mod`，工作分支 `main`（1.20.1 Forge 47.3.0＋TaCZ＋Java 17，模組 ID `provinggrounds`）。
- 開工先讀 `docs/HANDOFF.md`；非發佈不讀不改 `CHANGELOG.md`、`docs/CHANGELOG_ARCHIVE.md`。
- 每項需求先查現有功能（grep 類似類別）再決定新增或修改，不重複造輪子。
- 改完：`./gradlew.bat clean check build --no-daemon --offline --console=plain` 全過 → 更新 `docs/HANDOFF.md`（上限 150 行）→ `git add -A` ＋繁體中文 commit。平時不推送、不升版號；「發佈」才升版推送。
- 不執行 `一鍵部署.bat`、`tools/deploy.ps1`、`git reset --hard`、強制推送，不碰 `backups/`。部署由使用者手動做（部署時同時 clean build 會兩邊失敗）。
- 全程繁體中文（對話、註解、commit）。`.json`／`.mcfunction` 用 UTF-8 無 BOM。
- 一次只開一個改碼討論串；與其他 AI 輪流，不切分支、不覆蓋他人未提交修改。

## 2. 目錄與命名（`src/main/java/com/provinggrounds/`）
- `modes/` 大逃殺（`BattleRoyaleMode`、`br/`、`br/ai/`）、`modes/arena/` 團隊模式（`ArenaMode` 基底；`TdmMode`、`DomMode`、`GkMode`）。
- `special/` 特殊道具（註冊 `SpecialRegistry`、清單 `SpecialType`）；方塊／選單／一般物品註冊在 `registry/PGBlocks`。
- `network/` 封包（註冊在 `PGNetwork`，**改封包格式或新增封包要升 `VERSION` 字串尾碼 m…**，伺服器與客戶端要一起更新）。
- `ui/`、`client/`、`special/client/` 只在客戶端；`core/` 雙端共用規則；`compat/` 是外部模組（TACZ、lrtactical）反射封裝，**TACZ 只能在 `compat/` 以反射存取**。
- `mixin/` 類別字尾 `Mixin`，設定 `src/main/resources/provinggrounds.mixins.json`；不用 refmap（`remap=false`，開發名與 SRG 名並寫）；優先 `@Inject`／`@ModifyVariable`，嚴禁 `@Overwrite`，原版類別不用 `@Shadow`。
- 檔頭註解格式：`檔案: X.java　目的: …`；新物品或機制要同步更新 CLAUDE.md 與 GEMINI.md 第 3 節。

## 3. 常用寫法
- 規則判斷入口：`HotbarRules.active(p)`＝大逃殺或團隊模式參賽中（槍械放置規則）；`HotbarRules.activeBr(p)`＝只有大逃殺。物品分類 `HotbarRules.kind(stack)`。
- 背包畫面（PUBG 式，三欄）：伺服器 `events/NearbyOpen`→`block/PackMenu`，客戶端 `ui/PackScreen`、`ui/ClientNearbyOpen`；容量 `modes/br/Capacity`（只有大逃殺有容量限制；其他模式與創造模式容量無限，只靠各模式另外的物品數量限制；創造模式背包有按鈕切到原版創造清單）。
- 撿取：任何真人不自動吸取，一律對準心按使用鍵／F（`events/ManualPickup`＋`PickupItemPacket`）；AI 照舊（`AiLoot`）；「只有某人能撿」用 `ManualPickup.ONLY_OWNER_TAG`＋`lockedToOther`。
- 丟棄：團隊模式規則在 `ArenaMode.allowToss`（各模式覆寫）；特殊道具丟出即銷毀（`ArenaManager.onToss`）；背包畫面丟指定數量走 `DropAmountPacket`（同一套規則）。
- 助攻一律問 `core/AssistTracker`（各模式各自一份），不要自己記傷害來源；新模式只決定獎勵。
- 全員同一套護甲用 `core/MatchArmor`；固定裝備的模式覆寫 `ArenaMode.equipKit`（團隊死鬥範例：發裝備、擊殺補給、`enforceKit` 收掉不該有的）。
- 選槍資料：可選的槍與配件從槍包讀（`TdmArsenal`），做成裝好配件的滿彈槍用 `GunCompat.buildGun`；彈匣容量算配件用 `GunCompat.magazineWithAttachments`。
- 開局強制關介面：`core/ScreenCloser.closeAll(p)`（新增遊戲模式的開局流程要對每位真人呼叫一次）。
- 大量放置／拆除方塊走 `core/BlockBudget` 與 `DeployedStructures`，不自己迴圈 `setBlock`；破壞後呼叫 `NoDropZones.mark`。
- 身體縮細：「打不打得到人」問 `core/SlimBody.hitBox／pickBox`（子彈走 `Hitbox.hitsModel`），「會不會卡住、走不走得過」才用 `getBoundingBox`；第三人稱模型的粗細只在 `ui/ClientSlimBody` 的 begin／end 之間改，新的手臂姿勢要確認肩膀內收後兩手位置。
- AI 看得到與躲得住（第 10 批）：掩體扇形射線 `AiCover.fanBlocked` 與 `shielded` 除中心線外，另測左右肩膀外緣（`AiCover.SIDE`＝5 像素×`SlimBody.WIDTH`）與腿腳；看見判定 `AiVisibilityHelper` 的取樣含手肘與前伸的手（沿目標 `yBodyRot`）。自認安全卻被同一槍線（夾角 35 度內）打到：`AiSupport.noteHitWhileSafe` 要求再往掩體深處退 0.5 格，每個停靠點最多 2 次。改身寬只動 `SlimBody.WIDTH` 與 `EntityScaleManager.HEAD_NORMAL`，`GUN_LEFT_YAW` 要跟著重估（模型實測 gap≈0 為準）。
- 回合制團隊模式的商店與購買視窗（佔點範例 `DomMode`＋`DomShop`）：規則放純資料類別方便單測；「花錢＝扣錢＋立刻發物」要先確認放得進去再扣；退款只認「本回合買的、沒丟過的」（丟出走 `onTossed` 歸零，撿來的不增加可退數，定期取 min(可退, 持有)）；持有上限同時擋購買、撿取（`handlePickup`）與定期收超額（`enforceCaps`）。
- 陣亡收進墓碑用 `Tombstones.placeDom`（只放指定物品，槍與配件留身上），掉線分身被殺走 `ArenaMode.onDeadBodyLogin`；護甲耐久上限損耗存胸甲 NBT（`EvoShieldSystem.capLoss`），算 `maxShield` 一律問它。
- 特殊道具在團隊模式預設丟出即銷毀；要可丟的模式覆寫 `ArenaMode.specialsDroppable`。
- 計時用 `player.tickCount` 的狀態要在重生／Clone 時重設（見 CLAUDE.md 0.88.12）。
- AI 規則：AI 不可直接讀敵人座標；新目標先過 `AiBrain.zoneAllows`；移動走 `walkTo／travel`；改 AI 前先看 CLAUDE.md 第 3 節 AI 各條。
- 設定：伺服器 `config/PGConfig`，客戶端設定 `provinggrounds-client.toml`；新設定要有預設值並寫在對應段落。

- AI 與比賽模式：AI 問比賽狀況走 `AiMatch`（不直接問 `BattleRoyaleMode`）；新模式讓 AI 參戰的步驟見 CLAUDE.md §3「AI 加入團隊模式」。
- **競技模式（第 6 批）**：判斷「現在是不是競技」一律問 `core/CompetitiveRules.active()`（不要自己比對模式）；新模式要有競技就在 `ArenaManager.start` 傳 competitive、`ArenaMode` 覆寫 `rankTrack`／`watchingDead`／`mateWatchable`，大廳加進 `isCompetitiveLobby`。競技不留特殊道具、AI 固定惡夢、人數必須相同；排位數值只在 `RankSystem`（`calculateDuel`）。統計鍵：`tdm_ranked`／`dom_ranked`／`br_ranked_<排位>`。「娛樂」已改稱「一般」，新文字不要再用娛樂。
- **迷你死鬥 AI 與 AI 換槍（第 11 批）**：迷你死鬥 AI 的名單與生成只在 `AiVenue`（不是大廳 `AiRoster`，也不算參賽者，`LobbyManager.participants` 會排除）；AI 問比賽狀況仍走 `AiMatch`（`Kind.VENUE`）。`AiMatch.arena()` 的意思是「不是大逃殺」，新增只給團隊模式的行為要用 `arenaMode() != null` 判斷。AI 死 2～4 次才換槍一律問 `AiManager.deathRollDue`（新模式要讓 AI 換槍就在死亡處呼叫，換成功用 `rollLoadout`）。AI「非常危險」的判定只在 `AiCombat.critical`。
- **團隊 AI 配合（第 12 批）**：兩人以上的配合放 `AiCombo`（狀態登記在 `TeamBlackboard.combo*`，不直接叫隊友動作；突入者靠仲裁器 `interrupt` 後走 PUSH）。丟閃光一律問 `AiCombo.flashSafe`（真人看得到爆點且在視線錐內就不丟）；AI 隊友在配合裡自己轉開，不在配合裡的丟閃光（如閃震破點）連 AI 隊友也算。團隊模式沒有裝備壓力，投擲冷卻與等待時間用 `AiMatch.arena()` 縮短。

- **大地圖標點與隊友列（第 13 批）**：地圖標點（`core/MapMarks`）一律畫在 `MapRender.drawMarkers0` 最底層；隊友血量護甲走 `TeamStatusPacket`→`ui/ClientTeamStatus`，位置用 `HudLayout.El.TEAM_STATUS`、顯示項目用客戶端設定 `team_hud_*`。新增 HUD 元件：加 `HudLayout.El`、`HudEditScreen.sample` 與 HUD 的 push／pop。
- **AI 指揮輪盤（第 14 批，團隊死鬥與佔點）**：X 短按標點、長按輪盤（`ui/CommandWheelScreen`，目標＝準心；`ClientPing` 只在 `ClientCommandState.canCommand()` 時分流）。伺服器 `modes/arena/CommandControl`：開局 `onStart` 把各隊 AI 輪流分給真人（`ORIGINAL`）、`ownerOf`（佔點指揮官陣亡由最近活真人接手，團隊死鬥回 null＝AI 自主）、`orderOf` 只認指令發出者等於目前擁有者的指令，`DomMode.startRound` 清指令；`Type` 順序是網路編號，不可改。AI 端 `modes/br/ai/AiOrders` 掛在 `AiBrain.goals` 第一項（`arenaOnly`），所以戰鬥與緊急戰術自然優先；有指令時 `doGoal` 不吃 40 tick 目標鎖；做不到一律 `CommandControl.report` 回報後放棄；投擲用 `AiCombat.orderedThrow`（回 null＝已開始、`THROW_BUSY`＝稍後重試、其他字串＝原因）。封包 `CommandPacket`／`CommandTransferPacket`／`CommandStatePacket`（連線版本 m27）；團隊模式隊友列沿用 `TeamStatusPacket`（`cmd` 欄）（團隊模式沒有大地圖）。AI 強度預設「每個 AI 單獨設定」：`AiDifficultyResolver.perAi`／`lobbyCode`（0＝單獨）。尚未支援：迷你死鬥 AI、槍王之王。
- **地圖水系、植被與野外場景（第 16 批）**：細節與檔案對照在 CLAUDE.md §3「大逃殺地圖地形、水系與野外植被」。慣例：①規劃新放置物（建築、祭壇、掩體、微據點）判斷水邊一律用 `Plan.wetAt／wetNear`，不要只比 `waterLevel`；②`BRHydrology`、`BRVegetation` 是純函式（只看預設與種子，可單測，不碰 Minecraft 方塊），改規則要連同 `BRHydrologyTest`、`BRVegetationTest`、`BRRoadGradeTest` 一起看，並用 `PG_MAP_PREVIEW=1` 看俯視圖；③改地形或佈局規則要升 `BRMapLayout.LAYOUT_VERSION`；④生成器改動要用暫時的測試世界實際生成驗證（改 `run/server.properties` 的 `level-name` 與用 rcon 下 `pg map generate <預設>`，做完還原並刪掉暫時世界）。
- **分層道路網與區域地板（第 18 批）**：細節與檔案對照在 CLAUDE.md §3「分層道路網與區域地板」。慣例：①道路種類看 `RoadSeg.kind`（`BRRoadNet.MAIN／BRANCH／LANE／TRAIL`），`countryPath()` 只是「不是主幹道」；判斷離路多遠仍用 `Plan.roadDistance`，查最近的路一律走 `Plan.nearestRoad`（有格狀索引），不要自己 for 全部 `plan.roads`；②新規劃的路要順地勢、避開障礙，一律走 `BRRoadNet.link／walk`，不要再拉直線；水邊判斷同上一批；③小房區層的路（支路、田埂）在 `packSmallCompounds` 結尾、野區層的路（獸徑）在 `buildPlan`／`rebuildLayers` 的微據點之後產生，局部重製要連同清除範圍（`addRoadArea`）一起處理；④地板與路面材質只放 `BRFloors`（純函式，`BRFloorsTest` 會檢查材質種類與邊界起伏），`columnSpec` 只負責決定「這一格是路／地板／自然地面」；⑤改規則後用 `BRRoadNetTest`（連通、落差、死路）與 `PG_MAP_PREVIEW=1` 俯視圖（主幹道深灰、支路白、田埂黃、獸徑橘）檢查，生成器改動照常用暫時世界實際生成，過程中日誌若出現 `Failed to create block entity minecraft:bed` 是暫時世界的原版村莊殘留，和本模組無關。
- **霓虹深城與焦土廢城（第 19 批）**：細節在 CLAUDE.md §3。慣例：①新主題 `Theme.NEON／WASTELAND` 與 `RegionBiome` 只能往後加（佈局存檔存序號）；`BRHydrology.isDry` 的主題不產生水系；新增預設一律附在 `BRMapPresets.DEFS` 最後（`byKeyOrSize` 先到先中）；②建築藍圖放 `CyberBuildings`／`WasteBuildings`，目錄靜態初始化不可碰 `Blocks`（顏色表放內部類 `Pal`），測試用的假伺服器不能出現 `*_CONCRETE_POWDER`；樓梯照 `StairFlightTest` 的規則（梯口前 2 格、頭頂 3 格、兩座相隔 ≥2）；③玻璃天橋不存進 Plan，由已放置高樓決定性算出（`CyberSkybridges.plan`），改規則記得同步 `CyberSkybridgesTest`；④焦土地形特徵一律走 `BRWasteland`（純函式），輻射水窪位置問 `BRWasteland.puddle`，下一批的毒水機制不要另算；⑤新主題地圖的預設編號與舊存檔補位在 `MapRegistry.ensureNewThemeSlots`（一次性旗標 `theme_slots_v19`），新增主題地圖照 `NEW_SLOTS` 加。
- **霓虹深城縮小與滑索（第 26 批）**：霓虹深城半徑 200（`BRMapPresets` neon）；`minAltarGap` 小圖（半徑≤250）取 0.6×半徑；`BRMapLayout.isComplete`／`altarFits` 對 `Theme.NEON` 不檢查區域外框重疊（樓與樓之間的街道放祭壇）。天橋三層 `CyberSkybridges.LEVELS`（15／30／45）。電梯在 `CyberBuildings.tower()`（`BuildingCanvas.elevator`）。滑索：規劃 `data/CyberZiplines`（純資料，`plan` 回傳 `Line(a,b)`，端點 `End`，施工 `build`；生成器 `BRMapGenerator` 在天橋後逐 tick 蓋並設定兩端方塊實體的 partner）；方塊 `ZiplineAnchorBlock`／`ZiplineAnchorBlockEntity`（載入時登記到 `Zipline` 的每 Level 清單）；規則與伺服器 `core/Zipline`（SPEED、HANG、GRAB、tryAttach、onInput、騎乘中 `DiveLock.locked` 為真、暫給 mayfly）；封包 `ZiplineJumpPacket`／`ZiplineInputPacket`（客戶端→伺服器）、`ZiplineStatePacket`（自己）、`ZiplineSyncPacket`（所有人，舉手）；客戶端 `ui/ClientZipline`、`ui/ZiplineRenderer`。測試 `CyberZiplinesTest`。新增道路或規劃要注意：NEON 沒有小房區，`BRRoadNetTest` 對 NEON 放寬支路／田埂／獸徑／死路。
- **建築通則（使用者定案，團隊模式與大逃殺的所有建築物都適用，新建築一律照做）**：①室內不限寬度，但越寬的室內掩體要越多，不能有很大的室內卻沒有掩體；判斷標準是寬敞處（5×5 沒有牆的範圍）任何可站位置 3 格內要有掩體（3 格是 AI 定的，可調）。②走道至少 2 格寬，掩體旁的通行縫也算；門口可以 1 格；窗口與射擊孔不算通道，可以 1 格。③玩家碰得到的地方只能放掩體式擺設（半身 1 格、全身 2 格的整格方塊，不用會開介面的方塊），純裝飾只能放在玩家碰不到的地方。檢查寫法照 `ObsidianBunkerBlueprintTest.wideSpacesAlwaysHaveCoverNearby`與 `onlyCoversInsideAndNothingBlocksTheWay`（每格走道都屬於某個 2×2 淨空）。黑曜地堡（第 32 批）與所有生成建築（第 33 批）都已套用。生成建築由 `admin/build/InteriorRules` 在 `BuildingCanvas.finalizeShapes` 自動檢查並修正（換掉碰得到的裝飾、補滿或移開家具造成的窄縫、寬敞處補掩體），`InteriorRulesTest` 要求 0 違規，失敗時平面圖在 `build/interior-audit.txt`。寫新建築：先把牆、樓梯、門擺對（自動修正只動家具，牆與樓梯之間留的 1 格縫要自己改），要保持淨空的地方用 `keepClear`，刻意 1 格寬的樓梯井用 `allowNarrow`，不適用的（野外小掩體）用 `skipInteriorRules`。
- **升降電梯（第 28 批）**：細節在 CLAUDE.md §3。慣例：①建築要放電梯一律用 `BuildingCanvas.elevator(x0,z0,x1,z1, 門朝向, 牆, 燈, 各層地板 y…)`（第 32 批起是封閉井道加滑門），不要自己放底座、門與按鈕；井道在 `finalizeShapes` 一開頭施工，門口外留 1 格淨空，`WildStructuresWalkTest.everyElevatorIsEnclosedAndReachable` 會四個朝向都檢查；門的開關時間與防夾規則只改 `lift/LiftDoor`（`LiftDoorTest`）；②要判斷某格是不是電梯井問 `Lifts.inShaft`，判斷人是不是在平台上問 `Lifts.standingOn`；③新增會帶著玩家移動的東西時，伺服器不可直接移動真人，照 `ClientLift` 由客戶端帶；④改平台碰撞要同時想三條路：原版碰撞、TaCZ 子彈、攀爬牆緣。
- **地圖環境危害（第 20 批）**：細節在 CLAUDE.md §3。慣例：①機制只由 `modes/br/MapHazards` 依地圖名稱判斷（`kindOf`），一張圖一種；新增機制在 `Kind` 加項目、`tick` 加分支、`period()` 給呼叫頻率，不要在別處另寫計時；②傷害一律走 `damageSources().outOfBorder()`（護盾引擎不接管、客戶端靜音處理都靠它）；③AI 只讀 `MapHazards` 的靜態查詢（`inToxicWater`、`acidRaining`、`exposedAt`、`toxicWaterOn`、`quicksandOn`），不可讀別人座標；尋路用加權成本，不要用 `hazard()` 直接禁止（起點在危害裡會找不到路）；④流沙方塊標記是棕色混凝土粉末（`BRQuicksand.block()`，用方法包起來讓單測不必啟動方塊註冊），整個模組不可再用它當別的建材，也不要放在水邊（遇水會硬化）；⑤新機制的生成痕跡改了表面方塊但沒改佈局時不用升 `LAYOUT_VERSION`，但要在交接寫明既有地圖需 regen。
- **暴風雪、鐘樓與丟棄聲（第 22 批）**：細節在 CLAUDE.md §3。慣例：①暴風雪與酸雨同走 `MapHazards.tickRain`（`isWeather`／`firstDelay`／`durationSec` 等依 `active` 取各自設定），新增「天氣型」機制照這個加 Kind 與設定，AI 一律問 `harmfulWeather()`；②鐘樓是「對局期間臨時蓋的方塊」：改過的方塊一律記在 `MapBells.SAVED`、`restore()` 反向還原，新增這類機制不可直接 setBlock 不記錄；③事件類機制（敲鐘）不用 `period()`，用 Forge 事件＋ `@Mod.EventBusSubscriber`，進入前先確認 `BattleRoyaleMode.isInPlay()`；④丟棄聲在 `DropSound`，新增「丟東西的新路徑」只要最後走原版 `Player.drop`／ItemTossEvent 就會自動有聲音，被規則取消的丟棄不會發聲。
- **貨輪靠港與偵查氣球（第 29 批）**：細節在 CLAUDE.md §3。慣例：①碼頭位置、航線、船與吊臂時間表都是純函式（`data/HarborPort`、`data/HarborWorks`），伺服器放方塊與客戶端畫船共用同一份，改船型或吊臂要跑 `HarborPortTest`（會檢查重疊與吊運路徑）；②在對局中臨時蓋東西又要還原的機制，放在 `BlockLedger.beginMatch` 之後 `begin`、`clearState` 裡 `stop`，不要自己記原狀；③貨櫃就是空投箱方塊（`AirdropCrateBlock.CARGO`），新增「會出現的大箱子」照 `AirdropManager.placeCargo` 做，AI、附近欄、爆炸搬移、清理都會自動適用；④會消失的方塊（船、橋）要擋墓碑（`CargoShip.blocksTombstone`）與空投（`AirdropManager` 的 `bad`）；⑤可被打的非玩家實體照 `ReconBalloonEntity`：`isPickable`／`isAttackable` 為真、`hurt` 自己扣耐久、註冊時 `noSave`。
- **機關城山吹城（第 27 批）**：細節在 CLAUDE.md §3。慣例：①「過不去」的屏障一律用 `SlickBlock` 類方塊，高低差至少 4 格；改了地形、城牆或機關位置要跑 `CastleWorksTest`（走訪模型會抓出漏洞）；②機關格子與機關台位置只由 `CastleWorks.mechanisms` 依地圖種子算出，執行期不存檔；新增機關接在後面（id 連號）、同步 `CastleRoutes.passages` 與 `MapFeatures`；③會在對局中改地圖方塊的機制要在方塊紀錄開始後才動手，並走 `BlockBudget`；④空投落點規則在 `AirdropSpot`（純函式有單測），不要在 `AirdropManager` 另寫搜尋；⑤測純 AI 對局：AI 名單只能從大廳選單加，而且沒有真人在線時 `AiManager` 會立刻結束對局（無人驗證時要暫時繞過，驗完還原）。

- **排位結算動畫與段位小階（第 31 批）**：細節在 CLAUDE.md §3。慣例：①顯示段位名稱一律 `RankLevel.nameOf(rp)`，不要直接印 `Tier.displayName`；②新的競技模式結算後呼叫 `RankResultPacket.send(本人, MatchDelta)` 就有動畫；③改節奏只動 `RankTimeline` 並跑 `RankTimelineTest`；④結算後要自動開的畫面先過 `ClientRankResult.defer`；⑤改勳章只改 `tools/make_rank_badges.py` 再重跑（測試會檢查每張都在而且各不相同）。

## 4. 使用者長期規則
- **TACZ 相容**：不得破壞 TACZ 本身的槍械行為；槍的資料、動畫、彈道只透過 `compat/` 存取；槍包資料不改。
- 素材原創，不使用 lrtactical／TaCZ 素材（自製手榴彈、醫療品等）。
- 使用者常要求「慢慢做、求穩、不要有 BUG，不確定就提出」：有歧義的規則先選保守做法並在回報中列出請使用者確認。
- 新增或改動物品後，回報要列出「需要使用者實測的項目」。
- 團隊模式的備彈不再無限（第 8 批）：新增發槍或換槍的流程不用手動發子彈，`AmmoReserve.tick` 看到沒記錄過的槍會自動發一份；整套清背包的流程要先呼叫 `AmmoReserve.reset`。特殊彈匣（TACZ `ammo_mod_*`）只能出現在大逃殺，新增非大逃殺的配件來源要過 `SpecialMags.isSpecial`。
- Python：這台電腦 `python` 是商店空殼，要用 `py`；改檔案時注意換行（`WorldEvents.java` 等是 CRLF）。
- 計劃書做完就刪，只保留 AI 接手還需要的文件。

## 5. 測試
- 單元測試在 `src/test`（`gradlew check` 會跑）；地圖建築另有走訪測試（`WildStructuresWalkTest`、`StairFlightTest`）。
- **測試分流（2027-01-01）**：9 個地圖重測試（`BRMapDistributionTest`、`BRVegetationTest`、`WildStructuresWalkTest`、`SpareLootTest`、`HotLootPlanTest`、`BRHydrologyTest`、`CastleWorksTest`、`InteriorRulesTest`、`StairFlightTest`，合計約 9 分鐘）加了 `@Tag("map")`，一般 `test` 不跑它們，改由 `mapTest` 跑（`check` 會帶上）。`mapTest` 只在「地圖相關檔案」內容雜湊與上次通過時不同才跑，否則印訊息略過；雜湊存在 `.gradle/pg-map-test.stamp`（`clean` 不會清，失敗不寫入＝下次必重跑）。地圖相關檔案＝`data/`、`admin/build/`、`block/`、`registry/`、`config/`、`modes/br/` 頂層、`core/PgGlassHelper.java`、`src/test` 的 `data/` 與 `admin/`、`build.gradle`（定義在 `build.gradle` 的 `mapTestHash`）。**發佈前必須 `-PfullTest` 強制全跑**：`./gradlew.bat clean check build --no-daemon --offline --console=plain -PfullTest`。新增地圖重測試要加 `@Tag("map")`；若改了範圍外但會影響地圖的程式（例如 `core/`、`modes/br/ai/` 被地圖規劃呼叫），自己加 `-PfullTest`。
- 遊戲內實測清單寫進 `docs/HANDOFF.md` 的「待測」，細項見 `docs/TESTING.md`。
- **物資箱外觀與熱點大區域（第 21 批）**：細節在 CLAUDE.md §3「物資箱外觀與熱點大區域」。慣例：①箱子外觀不分階級，要新增箱子外觀只改 `crate_orange_*` 貼圖（跑 `py tools/make_crate_textures.py`，同時會重畫空投紅白與預覽圖），不要再讓階級在外觀上可辨；②熱點由原有點位算出，只有生成器可以用 `MapRegistry.setHotLoot` 寫入（第 34 批起加密過的地圖會存檔，細節見 CLAUDE.md §3「熱點物資點加密」），不要在別處手動改；算點數時要分清楚 `lootPoints`（全部）與 `basePoints()`（不含加密點），要改選取規則改 `HotZones.find` 並跑 `HotZonesTest`；③新增「按點位位置調整生成」的規則一律放 `LootSpawner.processPoint`／`spawnChance`，期望箱數 `expectedCrates` 要同步；④改 `MapLabelsPacket` 這類封包欄位要升 `PGNetwork.VERSION`，並用暫時世界跑 runServer、`/pg loot count <地圖>` 檢查熱點結果。
- **鐘樓與大地圖側欄（第 25 批）**：細節在 CLAUDE.md §3「暴風雪、鐘樓與丟棄聲」。慣例：①畫在大地圖上的全體標記一律走 `BattleRoyaleMode.syncMarkers` 的 `drops` 清單＋`MapMarkersPacket` 新種類（只能往後加）＋`MapRender.drawMarkers0` 的 switch，不要另開封包；②一次性的地圖機制（鐘）狀態放在該機制類別（`MapBells.BELLS／RUNG`），開局 `place`／結束 `restore` 一起清；③大地圖側欄文字全在 `data/MapFeatures`（`Facts` 純資料＋`describe` 可單測，數字一律從設定讀，不寫死），新增地圖機制或改設定鍵要同步改 `hazard()` 與 `MapFeaturesTest`；④`BigMapScreen` 側欄版面：先算側欄再決定 `mapSize`（地圖不可被蓋住），新增大地圖旁的面板照 `featDock／featOverlay` 兩種模式處理縮放，並用 `enableScissor` 裁切與滾輪捲動。

- **空投箱 3×3×3、跳傘物理限制與飛機高度（第 24 批）**：細節在 CLAUDE.md §3。慣例：①空投箱由「中心＋26 填充方塊」組成，凡是新增要處理空投箱的程式（爆炸、清場、AI、開箱）一律用 `AirdropManager.isAirdropBlock`／`AirdropPartBlock.centerOf`，位置一律用中心格；放下用 `placeCrate`、挑位置用 `spotFor`，不要自己 setBlock 單格；②模型元素超出 0～16 的方塊（這種大方塊）要 noOcclusion＋`propagatesSkylightDown`，否則被填充方塊包住後模型一片漆黑；③滑翔限制不鎖視角，而是在 `ClientSkydive` 玩家 tick 前後暫換 xRot（先換入、結束換回並把 xRotO 一起設回，否則畫面插值會跳）；以後要「視角自由、物理受限」類需求照這個做；④飛機高度走 `BRMap.planeHeight()`，新增山地圖要把名稱加進那裡。
- **按鍵預設（第 23 批）**：特殊物品 E、丟棄 Q、G＝投擲物格（短按切第 5 格、長按開輪盤，與數字鍵 5 同效；`ClientWheel.THROW_KEY`）。預設按鍵一律在 `ClientKeyDefaults` 以「批」為單位一次性遷移（`applyKeysV2／V3／V4`＋客戶端設定旗標），新增或改預設就加下一批、只換仍是舊預設的鍵（玩家自改的保留），並檢查撞鍵（含 TACZ，原版物品欄除外只警告）；任何會吃掉數字鍵的鎖（`ClientControlLock`、`ClientSkydive`、`SpecialPreviewClient`）新增按鍵時要一併處理；提示文字用 `getTranslatedKeyMessage()` 讀目前綁定，不要寫死字母。
- **模組自製成就（第 35 批）**：細節在 CLAUDE.md §3。慣例：①加成就＝`AchCatalog` 登記一行＋事件處呼叫 `AchEvents`，拿不到的模式不要登記；②新的特殊道具傷害用 `Engines.source`／`NewSpecials.sourceFor`，或自己用 `AttackDamage.of` 包，不要直接用 `playerAttack`；③改了計殺、倒地、扶起流程要一起看 `knocked／revived／killed` 的呼叫點。
- **AI 使用地圖特色（第 30 批）**：細節在 CLAUDE.md §3。慣例：①決定「要不要做」的條件寫成靜態純規則並補 `AiMapFeatureRulesTest`；②敵人位置只能用 `senses.contacts`、`hearing.recent()` 與小隊情報，大地圖上全體看得到的標記（鐘、機關、熱點）可以直接用；③會擋路的動作（關門、關橋）一定要先檢查隊友（含真人）在哪一側；④AI 沒有客戶端，凡是真人由客戶端推算位置的移動（滑索），伺服器要另外替 AI 推進。
