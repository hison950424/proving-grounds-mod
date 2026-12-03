# 交接文件（給接手的 Claude 對話）

> 用途：對話記憶（上下文）快滿時，把重點交接給新的對話。**接手的對話先讀完這份**，記憶到 90% 時更新這份文件、提交，再開新對話交接（使用者會提醒）。
> 最後更新：2026-12-02（第七項 15 種道具已寫完、尚未編譯，見第 5 節最上面。以下為舊紀錄：**v0.43.0 已發佈到 GitHub**，網路版本 43，含大逃殺 AI 敵人、地圖標點等；使用者已用部署批次檔編譯並開服，AI 功能的 `docs/TESTING.md` 項目尚待使用者回報。規範以 CLAUDE.md 為準：不主動執行建置。）

## 1. 使用者與溝通
- 一律用**繁體中文**；使用者第一次做 Forge 模組、不懂程式：每一步先用白話說明「要做什麼、為什麼、做完會怎樣」，術語第一次出現附一句解釋。
- 使用者常用**手機遠端**看：結尾訊息要能獨立看懂，最後一句寫出問題與選項（例如「要現在發佈嗎？（現在發佈／先不要）」）。
- 回報時要誠實：哪些實測過、哪些只編譯過、哪些沒做，都講清楚。
- 對話記憶用到 **90%** 要在回覆開頭提醒（`get_usage` 的 `context.percentUsed`）。
- 自動記憶資料夾（`C:\Users\assas\.claude\projects\...tacz-reborn\memory\`，索引 `MEMORY.md`）跟著工作資料夾自動載入，裡面有更多偏好。

## 2. 規則
- **分工（使用者確認過）**：模組的所有實作（新要求、回饋、修錯）都由「目前接手的那個對話」負責，其他對話不寫程式。對話記憶用到 **90%**（`get_usage` 的 `context.percentUsed`）時：先在回覆開頭提醒使用者 → 更新本檔（最後更新日期、已完成、進行中／待決定）並提交 → 開新對話交接，並把這條「所有實作由新對話負責、90% 交接」的規則一起交代下去。
- **Claude 與 Gemini 輪流（使用者 2026-11-26 確認）**：使用者會輪流用 Claude 和 Gemini 改這個模組，**同一時間只有一個 AI 在這個資料夾工作**，都在 `feature/phase1-setup` 分支上，不另開分支或資料夾（避免合併衝突）。
  - 開始前：先讀本檔，跑 `git status`、`git log -3` 看上一個 AI 做到哪；有不是自己改的、還沒提交的檔案就先問使用者，不要覆蓋、不要 stash、不要切分支。
  - 結束前：全部提交，並更新本檔的「最後更新」與「進行中／待決定」，讓下一個 AI 接得上。
  - 提交訊息結尾寫實際做事的 AI（例如 Gemini 寫自己的名字），不要冒用別的 AI 的名字。
- **發佈與驗證節奏（使用者 2026-11-26 新規則）**：連續修改調整期間先改程式與文件，**等使用者決定要發佈時再一次執行 `gradlew build`、開發伺服器開機檢查與 `git commit`**，避免每改一小項就等編譯開服。
- **發佈（使用者 2026-12-01 新規則：只需要更新 GitHub）**：使用者先用「一鍵編譯與部署.bat」編好 → 寫 `CHANGELOG.md` 段落 → 提交（含版本號）→ 標籤 `v<版本>` → 推送分支與標籤 → `gh release create --prerelease` 附上 `build\libs\provinggrounds-<版本>.jar`。不跑 `tools\release.ps1`、不用問伺服器與客戶端關了沒。版本規則：`docs/VERSIONS.md`。
  發佈後告訴使用者測試步驟在 `docs/TESTING.md`；`docs/NEXT_RELEASE_NOTES.md` 內容移到 CHANGELOG 後清空。
- **下載**：做模組需要的東西可以下載，但先問，說明用途、檔名、來源、大小；能核對雜湊就核對。素材要能散佈的授權（公眾領域／CC0，CC BY 要記在 `docs/CREDITS.md`）。不要用其他遊戲的素材。
- 改伺服器設定預設值：用**改名的設定鍵**（例如 `xxx_v2`），不要動使用者的 toml。改伺服器 toml 前確認沒有 java 在跑。
- `.mcfunction`／`.json` 用 UTF-8 無 BOM。提交訊息繁體中文，結尾 `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`。
- 不要分享使用者的 email 或個資；不要取出 git 憑證；release 腳本不 `--force`、不改寫歷史。

## 3. 位置與工具
| 東西 | 位置 |
|---|---|
| 模組原始碼 | `C:\mcdatapack\proving-grounds-mod`（分支 `feature/phase1-setup`，套件 `com.provinggrounds`） |
| 模組伺服器 | `C:\mcdatapack\1.20.1 Proving Grounds_Server_Mod`（設定 `world/serverconfig/provinggrounds-server.toml`） |
| Prism 客戶端 | `C:\Users\assas\AppData\Roaming\PrismLauncher\instances\1.20.1 Proving Grounds_Client_Mod\minecraft` |
| 舊資料包（舊版規則參考） | `C:\mcdatapack\1.20.1 Proving Grounds_Server Side_V3.0.0\world\datapacks\tacz_reborn` |
| ffmpeg | `C:\mcdatapack\tools\ffmpeg\bin\` |
| Python | `C:\Users\assas\AppData\Local\Programs\Python\Python314\python.exe`（加 `-I`；印中文設 `PYTHONIOENCODING=utf-8`） |
| javap（看 TACZ 類別） | `C:\Program Files\Java\jdk-17\bin\javap.exe` |
| 槍包原始立體聲備份 | `C:\mcdatapack\backups\tacz_stereo_20261124` |

- 開發伺服器：`./gradlew runServer`（用 `run_in_background`，等日誌出現 `Done (`），RCON 埠 25575，密碼在 `run/server.properties`。開發客戶端：`./gradlew runClient`（只能看日誌，電腦控制工具抓不到遊戲視窗）。
- Mixin 沒有 refmap：`remap = false`，方法名同時寫開發名與 SRG 名。SRG 對照：`~/.gradle/caches/forge_gradle/mcp_repo/de/oceanlabs/mcp/mcp_config/1.20.1-20230612.114412/joined/downloadClientMappings/client_mappings.txt`（官方名→混淆名）＋同目錄 `rename/config/joined.tsrg`（混淆名→SRG）。客戶端專用 mixin 放 `provinggrounds.mixins.json` 的 `client`。
- TACZ 只能在 `compat/` 用反射存取（建置的 `checkGunModIsolation` 會檢查）。TACZ 設定可用反射設值（例：`ClientGunAim.applyDotCrosshairOnce`、`hideTaczInteractText`）。
- 小技巧：Bash heredoc 會吃反斜線，大段替換建議用 Write 寫一個替換清單檔再用 Python 套用；`./gradlew build -q` 會跑完整檢查。

## 4. 已完成（重點）
- v0.25.0 已發佈：計畫書 5（`docs/PLAN5_REPORT.md`）、互動鍵 F、點狀準心、邊緣標題、擊殺提示、團隊模式規則、防蹲點、佔點光柱、戰績面板、商店 122 把槍（`docs/SHOP_PRICES.md`）、跑庫塔、方塊還原（`data/BlockLedger` + `LevelSetBlockMixin`）、只有大逃殺會破壞方塊（`core/BlockProtection`）、匯入地圖（`/pg map import`，`docs/MAP_IMPORT.md`）、全員準備自動開始、單人可開任何模式、不擊退（`events/BulletHitEvents`、`ExplosionHitPlayersMixin`）、倒地速度 30%。
- 已提交、**未發佈（v0.26.0）**，說明草稿 `docs/NEXT_RELEASE_NOTES.md`：降落傘（`item/ParachuteItem`、`ui/ParachuteRenderer`、`HumanoidArmsMixin`）、毒氣彈（模糊漸變、真人咳嗽 `tools/extract_cough_clips.py`、方向偏移）、槍聲方向（`tools/mono_gunpack_sounds.py`，已處理客戶端槍包）、管理員 F3+B 精準判定框（`ui/HitboxDebugRenderer`）、隱藏 TACZ 互動字樣、全體孤狼、一般物品優先放背包。

## 5. 進行中／待決定
- **計畫書 H（`docs/PLAN_v0.44.0_H.md`：特殊道具視覺、物理、音效與機制優化；2026-12-02，尚未編譯）**：
  - 已做（提交見 git log）：二-7 炸彈包 4 格、二-8 黑洞數值（音效停止封包沒做：目前音效只是每秒一次的一次性音效，沒有持續音可停）、二-2 升空風場拿掉緩降與水平減速、二-4 彈簧跳板拿掉緩降、二-12 X 光 20 秒、二-14 的「擋攻擊鍵」部分（`ClientPlanG.onInteract`；伺服器端 handleInteract 攔截與互動距離放寬**沒做**）、改名（冷凍彈、阿拉花瓜）、二-15 信號彈名稱說明顏色同信號槍（音效本來就用同一個）。
  - 第二批已做：一-3 碰地即觸發、二-13 無人機隱藏手與 Hotbar（`ClientPlanG.onRenderHand／onHideHud`）、二-14 伺服器端攔截自己為目標（`mixin/InteractSelfMixin`，**互動距離放寬沒做**）、二-11 死屍偽裝假陣亡（`PlanGSpecials.fakeKillFeed`，用 `KillFeedPacket`；`BattleRoyaleMode.colorOf` 改 public）。
  - 第三批已做：二-17 的(1)失敗返還與(2)觸發後銷毀（`PlanGSpecials.nodeLanded`、`MineEntity.tickTripwire`；(3)改用 lrtactical 閃光彈實體沒做）、二-5 冷凍彈改套 ICE_SKATES 效果、二-6 反向拉扯 55%（`ClientPlan9Specials`；冷凍彈範圍內撞牆也會受溜冰鞋撞牆傷害，未特別排除）、二-10 穿牆術 3D 視線與保留附著物（`PlanGSpecials.tunnel／isAttachment`）。
  - 第四批已做：二-9 火牆客戶端不透明牆（`special/client/ClientFireWall`；伺服器 `PlanGSpecials.tickWalls` 每 tick 送 `SpecialFxPacket.WALL`；沒用自製貼圖，借用原版熔岩與火焰貼圖；「拉牆期間視角偏轉」原本就有）、二-1 換彈癌經檢查原本就是真換彈，不改。
  - 第五批已做：二-16 阿拉花瓜自訂實體（`special/entity/BoomMelonEntity`、`special/client/BoomMelonRenderer`、`SpecialRegistry.BOOM_MELON`；行為仍在 `PlanGSpecials.tickChickens`，名稱沿用 CHICKENS／Strike）。村民模型用原版縮放 0.5 倍，降落傘是用方塊圖集畫的簡易面片。
  - 第六批已做：二-17(3) 閃光彈實體（`PlanGSpecials.spawnLrFlash`，反射 `setItem／setLife／setGravity／setShouldBounce／setBounceFactor`，實體 `lrtactical:stun_grenade`；沒編譯、沒實測，風險：實體資料沒設好可能無效或報錯，要留意 log）、二-8 黑洞停止音效封包。
  - 第七批已做：二-3 水泥（`PlanGSpecials.cement`，以落點為中心 4×2）、一-2 專屬貼圖（`tools/make_special_icons.py` 的 GEN 程式繪製形狀，35 種）、一-1 計畫書 G／15 道具移除粒子（`special/ZoneFx` 送 `SpecialFxPacket.ZONE／LINE_A／LINE_B`，客戶端 `special/client/ClientZones` 用 `RenderType.lightning()` 畫半透明幾何；需實測半透明排序與效能）。**早期道具的粒子也已改成 `ZoneFx`（新增 BURST／RING／SOLID_CYL／SOLID_SPHERE／`ZoneFx.body`；封包 a 的位元排列改為 形狀 3 位元、半徑 8 位元、高度 6 位元、顏色 12 位元）。專案內 special 套件已無 sendParticles。計畫書 H 只剩二-14 互動距離放寬沒做。**
  - 計畫書 I「特殊道具修復、視覺重製與移除清單」（桌面 code_artifact.md，26 項）已做（尚未編譯）：項目 18／26 移除、01、02、03、04、05（GEN 23 種）、06（`PlanGSpecials.spawnLrGrenade` 通用化）、07、08、09、10、11、12、13、14、15（模型放大；爆頭判定沒放大）、16（`SpecialEvents.onPlayerTick`＋`ClientPlanG` 鎖姿勢）、17（新封包 kind `SHAKE`＝12）、19（`ClientZones.updraftLift`，伺服器對真人略過）、20、21、22、23、24、25（`ClientPlanG` 第一／第三人稱畫染色盾牌，位置未實測）。與計畫書不同：03 目標第一人稱的手與 Hotbar 沒做（做不到）；15 爆頭判定沒放大。
  - 計畫書 J「特殊道具修復、擊殺表現與大逃殺交互優化」（桌面 code_artifact.md，12 項）已做（尚未編譯）：01 跳傘器（`DomGear.tier` 強制 0＋`SpecialUse` 非 BR 拒絕）、02（`BattleRoyaleMode.onDamaged`：毒圈 `OUTSIDE_BORDER` 不重置祭壇、敵人傷害呼叫 `interruptProgress`）、03 煙幕（原因：`spawnLrGrenade` 先前把壽命設成 2 tick，傳 0 = 沿用物品資料）、04（`ClientZones.onAcidRain`，AFTER_WEATHER，原版 rain.png＋粒子 shader）、05、06（`ZoneFx.body` 停用）、07、08、09（`PlanGSpecials.detonateDrone`）、10、11（`KillHud.renderIcon`）、12（`KillHud.play` ×0.65）。與計畫書不同：04 沒有改原版天氣管線本體，是自己畫同一張貼圖；08 若專案有自訂快捷欄 HUD 可能沒蓋到；02 原本程式碼裡「受傷不中斷」是 6 A19 的刻意設計，這次改成「敵人打到才中斷」。
  - 計畫書 K「大逃殺 AI 大隊伍分散搜刮與物資箱防卡死」（桌面 code_artifact.md，2 項）已做（尚未編譯）：全在 `modes/br/ai/AiLoot`（箱子黑名單 `ignoredCrates`、失敗次數 `failedOpens`、全場排他鎖 `LOCK_OWNER`、`watchIdle` 站著不動 40 tick 強制換棟、`explore` 先避開隊友的建築與房間；`AiPlayer.brainHouse`）。與計畫書不同：AI 搜的箱子是專案自訂的 `CrateBlockEntity`（本身就是 `Container`），原版箱子與變種木桶 AI 本來就不會搜，所以沒有加 ITEM_HANDLER 通道；沒有找到小隊人數上限，原因是推測（見 CHANGELOG）。
  - 計畫書 L「AI 全系列特殊道具行為支援」（桌面 code_artifact.md，33 種）已做（尚未編譯）：新增 `modes/br/ai/AiGadgetEvaluator`（五類：保命／掩體／擾亂／欺敵／趕路增益）與 `AiSupport.gadgetCombat／gadgetPursuit／gadgetIdle`，`canUse` 一併放行；RESKYDIVE 三種與領域展開不收（AI 不撿）。與計畫書不同：①「還你一個／還你全部」實際是強制看向最上方，不是反彈負面狀態，AI 依實際效果使用（交火時讓敵人抬頭、被圍或殘血時用全部）；②計畫書說領域展開已移除，但程式裡仍存在（已移除的只有子彈時間與強制換彈），AI 沒有加它；③123木頭人會傷到移動的 AI 自己，AI 只在血量 > 55% 時用，沒有額外讓 AI 站住；④穿牆術只在大逃殺使用（非大逃殺不碰競技場方塊）。
  - 計畫書 M「AI 槍法強度分級（強／中／弱）」（桌面 code_artifact.md，3 項）已做（尚未編譯）：`modes/br/ai/AiDifficultyResolver`（弱 30／中 60／強 90% 鎖頭，身體 49／28／7%、腳 21／12／3%；全域預設中，單體覆寫優先）；`AiCombat.tierAim` 只改瞄準點高度（每 5 tick 或換目標重抽），沒有人為打偏；選單 `MainMenuScreen` 的 AI 區新增「AI 槍法強度」與「選取 AI 強度」，動作 `SET_AI_TIER`／`SET_AI_TIER_ONE`，`LobbyStatePacket` 末尾加 `aiTier`、AiEntry 加 `tier`。與計畫書不同：①計畫書說「大廳統一指令書」，專案裡對應的是大廳主選單（`MainMenuScreen`），沒有另一本指令書，所以做在那裡；②單體覆寫存在伺服器靜態表，不是 NBT，AI 全部移除（對局結束）、清空名單或被移出名單時清除（AI 死亡時不另外清，因為死後不會再開槍）；③單一 AI 的提示放在選單右欄 AI 名字後面的 [弱]／[中]／[強]，沒有做頭頂字；④頭被擋住、只看得到身體的時候維持原本瞄法，不再抽頭。另：使用者說明計畫書 H 二-14（互動距離放寬）已修好，從待做移除。
  - 計畫書 N「AI 名稱後方顯示強度標籤」（桌面 code_artifact.md，1 項）已做（尚未編譯）：客戶端工具 `ui/AiTierLabel`（讀大廳狀態封包裡的 AI 名單與全域強度，附 [強]§c／[中]§e／[弱]§a），套用在頭頂名條（`ClientTeamColors.onAiTierNameTag`，只改內容，顯示與否沿用原規則）、擊殺播報 `KillHud`、大逃殺記分板 `ScoreboardPanel`、選單右欄 AI 名單；伺服器端 `AiDifficultyResolver.decorate` 用在連殺終結的聊天廣播。與計畫書不同：①頭頂名條用客戶端 `RenderNameTagEvent` 改內容，沒有改 `CustomName`（玩家實體不吃 CustomName）；②切換強度時靠既有的大廳狀態廣播刷新，沒有另寫刷新事件；③伺服器端其他零星聊天訊息（撿復活牌、祭壇啟動）沒有加標籤，只加在連殺終結；④全部只改顯示，隊伍／選取比對仍用原名；⑤AI 不會出現在個人戰績榜，所以戰績榜沒加。
  - 計畫書 O「AI 惡夢難度與四階首發反應時間」（桌面 code_artifact.md，3 項）已做（尚未編譯）：`AiDifficultyResolver.Tier` 加第四階 `NIGHTMARE`（100% 鎖頭，名稱後綴 §5 深紫 [惡夢]，放在列舉最後；`getHeadshotWeight`／`sampleFirstShotDelayTicks`／`formatTierBadge` 為統一入口）；首發反應 弱 12～16、中 8～10、強 4～6、惡夢 0～2 tick，`AiCombat.firstShotDelay` 取代原本的 `c.react`，只在重新發現目標（`c.since` 改變）時抽一次，持續交火不重抽；選單選項加「惡夢（100%頭）」。與計畫書不同：①計畫書說指令書按鈕循環切換「弱→中→強→惡夢→弱」，專案選單是下拉選單（上一批就是），所以四階直接列在下拉裡；②原本的反應時間（2～8 tick，看距離與警戒）整個被各階表取代，只保留「預先瞄準中最多 2 tick」和「隊友分享的情報不延遲」兩個既有例外；③單體覆寫與計時器的清除沿用上一批（對局結束清空，AI 每局重新建立所以計時器不殘留）。
  - 計畫書 P「AI 戰術行為重構與診斷擴充」（桌面 code_artifact.md，5 項）已做（尚未編譯）：①`AiSupport.startHealing` 先找 10 格內掩體、空地要丟煙才補、否則記 `openFieldAt`，`AiArbitrator.desired` 在 2 秒內不重進撤退（邊退邊打）；撤退前 30 tick 敵人可見時 `combat.suppress` 側身點射；開補前用新的 `AiCoverEvaluator.isPositionShieldedFromThreats` 檢查遮蔽（`AiRescue` 也共用）。②`AiArbitrator` 加 `dwellUntil` 遲滯鎖 35 tick（血 < 25% 或 4 格內貼臉才打破）、`flankAllowed`／`splitFlank` 限制 PUSH 側翼（> 12 格要敵人殘血、補血換彈或隊友正面牽制，或被指派為側翼）；`AiBrain.checkLootAlert` 搜刮時每 5 tick 聽 24 格。③`AiRescue.shelteredEnough`（室內或視線被擋且 14 格內無威脅 → 免煙救援）、爬行搜尋加到 15 格。④`TeamBlackboard` 加 `flankers`（最多 2）、`priorityFocus`；`TeamTactics.detectFocus` 標記殘血／補血／換彈敵人；`AiCombat.chooseTarget` 對集火目標 −70 分。⑤`AiMatchStatsTracker` 新增五組 JSON（命中數掛在 `ArmorEvents.recordHit`，開火在 `AiCombat.fire`）。與計畫書不同：敵人血量讀自「親眼看到」的敵人實體；`topStateOscillations` 以統計用狀態（含 EXPLORE）2 秒內來回計；狀態機沒有 ROLE_* 旗標，沿用既有 `coordinate` 的壓制手／側翼分工並限制 2 人；`gadgetsUsed` 只涵蓋投擲物、特殊道具與醫療品（沒有抓鉤的 AI 使用點）；補血讀條「空地」以遮蔽檢查統計。
  - 計畫書 Q「24 型與集束手榴彈 1 秒預備及 AI 預先掐雷」（桌面 24_1_ai.md，2 項）已做（尚未編譯）：槍包 `Suffuse-GunSmoke-Pack/data/suffuse/index/throwable/m24.json`、`m24_cluster.json` 的 `prepare_time` 37.4 → 20（兩個伺服器資料夾都改，客戶端槍包要同步）；`AiCombat.COOK` 表（M67、24 型、集束的預備／引信／初速／重力）＋`AiBallistics.flightTicks` 估飛行時間，`holdTicks()` = 預備 + max(0, 引信 − 飛行 − 4)；`dropThrow()` 在倒地／震暈時鬆手。與計畫書不同：①集束原本沒 `cookable`，補上 true；②引信等數值是照槍包 JSON 寫死的表（不是執行時讀取），RGN 未開 cookable 不掐；③鬆手後的掉落與引信由 lrtactical 本身處理，未驗證。
  - 計畫書 R「24 型與集束手榴彈 5 tick 預備與引信 55」（桌面 code_artifact.md，3 項）已做（尚未編譯）：槍包 `Suffuse-GunSmoke-Pack1.0.8-hotfix` 三份（Server Side、Server_Mod、Prism 客戶端 `tacz`，`backups` 沒動）的 `data/suffuse/index/throwable/m24(.json|_cluster.json)` `prepare_time`=5、`entity.life_time`=55；`assets/suffuse/animations/throwable/m24(.animation|_cluster.animation).json` 的 `unlock_safe`（原 1.8667 秒，片段清單：static_idle、unlock_safe 1.8667、unlock_safe_loop 9.5833、throw 0.5167、inspect 2.9333、re_draw 0.6333、put_away 0.3、draw 0.55）等比例壓到 0.25 秒（含音效時間鍵），其他片段不動；`AiCombat.COOK` 兩款改 {5,55}，新增 `releaseReady`（對準 ≤ 8° 或第 10 tick，等轉向時引信照燒）。與計畫書不同：①沒改任何 `.jar`（m24 只在 Suffuse 槍包，jar 裡沒有）；②欄位是 `entity.life_time` 不是 `fuse_time`；③計畫書說轉向等待「不扣引信」，實際引信在握持期間照燒，所以改成：再等會讓飛行＋緩衝超過剩餘引信就直接放手；④客戶端集束原本沒 `cookable`，補 true 與伺服器一致。
  - 計畫書 S「燃燒彈擊殺歸因與全系統結算修復」（桌面 code_artifact.md，2 項）已做（尚未編譯）：新增 `core/IncendiaryAttributionTracker`。燃燒瓶是 `lrtactical:effect_cloud` 型，爆開後生成 `me.xjqsh.lrtactical.entity.sp.SpEffectCloudEntity`（繼承 `AreaEffectCloud`，`getOwner()` = 投擲者，`isIgnite()` 會點火）；著火後的灼傷是原版 onFire／inFire，沒有攻擊者。每 5 tick 掃雲（用類別名稱判斷，不 import 模組類別），在雲半徑內且 `isOnFire()` 的生物寫入 `{投擲者, now+100}`；`LivingDeathEvent` HIGHEST 取消原死亡、用 `damageSources().source(原火傷類型, 投擲者)` 呼叫 `victim.die()` 重新死亡（reentry 旗標防遞迴），大逃殺與團隊模式 HIGH 的倒地／淘汰處理因此直接看到有攻擊者的事件。清理：死亡取出即刪、登出、`BattleRoyaleMode` 兩處結束、`ArenaManager.clear/forceStop`、每 100 tick 掃過期。與計畫書不同：①不是自己維護 `ConcurrentHashMap` 以外的歸因，也沒有另外補寫計分／發錢，全部靠「改寫死亡來源」讓既有管線照常運作（所以不會重複發獎）；②擊殺圖示的武器是擊殺者當下手持的物品，不是燃燒瓶（各模式發封包時都取 `getMainHandItem()`，沒改）；③補刀優先權靠「死亡來源本來就帶攻擊者就不覆蓋」，沒有額外標記；④直接被燃燒瓶砸中的瞬間傷害（非雲）與方塊蔓延火沒追蹤。
  - 計畫書 U「AI 彈藥持有上限、同口徑均分與無用彈藥自動丟棄」（桌面 code_artifact.md，3 項）已做（尚未編譯）：新增 `AiAmmoManager`。口徑判斷用 `TaczBot.isAmmoFor` 對兩把主武器逐一測，「同口徑」= 兩把槍對兩疊的接受結果完全相同；上限 = 用得到它的槍裡最大 `GunCompat.magazineSize` × 6（讀不到用 30）。掛載點：`AiLoot.wants`／`takeAmmo`（箱內部分拿取，用 `remaining`）、`AiBag.onPickup`（地面撿取事件，口徑不對或已滿就取消）、`AiBag.tick` 每秒呼叫 `purgeUnusedAndExcessAmmo`（U-02）與 `tryRedistributeWithSquad`（U-03，冷卻 map 以 `currentGameId` 換局清空）。與計畫書不同：①丟棄走既有 `AiBag.discard`（附近隊友缺的話改帶去給他、自己 30 秒不撿回），沒另外設 10 tick 撿取延遲；②換槍／開完箱不立刻丟，等下一次每秒背包整理（開箱中、交戰中本來就禁丟）；③地面撿取是整堆（不做部分撿取），撿多了由 U-02 丟掉超額；④均分的雙方距離與脫戰以 AI 自身情報判斷（16 格內有已知敵人即不轉），隊友是否「開箱中」無法取得，只檢查倒地與敵人。
  - 計畫書 V「Hitbox 縮放、全模式救援統一、大逃殺大地圖優化」（桌面 code_artifact.md，7 項）已做（尚未編譯）：①體型本來就有（`Plan15Specials` 的 `EntityEvent.Size`＋`SizeSyncPacket`，AI 也是 ServerPlayer 所以一併適用），只新增 `special/EntityScaleManager` 統一倍率常數、`headExtra`（`Hitbox`、客戶端大頭渲染共用）、`findSafeSpot`（半徑 3、上方 2）與 20 tick `inWallImmune`（`restoreSize` 呼叫，`onAttack` 取消 IN_WALL）；大頭爆頭判定本來就在 `Hitbox.headExtra`。②`core/ReviveConfigHelper`：BR 160、其他 107；`BattleRoyaleMode` 與 `ArenaDowned` 改讀它（`brReviveSeconds`／`arenaReviveSeconds` 設定已不使用）；團隊模式新增 `ReviveProgressPacket`＋`client/ClientReviveState`，`HUD.render` 在 BR 階段為 NONE 時用同一個 `renderProgress` 畫讀條，並移除 ActionBar 文字。③地圖：`MapRender` 標點改菱形＋準星＋`[標記] 名稱 (距離m)`（語系鍵 `map.mark_label`／`map.death_label`），箭頭改雙層外框；`core/MapDeathMarks`＋`MapDeathMarkSyncPacket`（`BattleRoyaleMode.eliminate` 登記、`respawnAtAltar` 移除、開局／結束清空，每秒檢查墓碑 6 格內是否還在）。與計畫書不同：①圖示本來就是固定螢幕像素（只有位置隨縮放），沒有改縮放矩陣；②新封包加在最後但沒升網路版本（維持 44）；③醫護兵 2 秒扶起保留；④AI 在非大逃殺模式不存在，無需另外處理；⑤小地圖（`names=false`）不顯示標點文字；⑥臨時標點（X 鍵 ◆）沒改，只改地圖持久標點。
  - 計畫書 Y「全模式觀戰自動附身、快捷欄同步與跑酷塔隊友觀戰選單」（桌面 code_artifact.md，3 項）已做一部分（尚未編譯）：`core/SpectatorPossessManager`（Y-01 自動綁定＋每 2 tick 單點快照；Y-03 跑酷塔 Tower 觀戰 session，每 tick 檢查脫離）、`SyncPossessedTargetPacket`／`PossessMenuPacket`（加在封包最後、網路版本維持 44）、客戶端 `client/PossessClientState`、`ui/PossessHud`（取消原版 HOTBAR overlay 後自畫）、`ui/PossessMenuScreen`（按鍵 H）。與計畫書不同／沒做：①**第一人稱手臂與 tacz 槍械動畫、開鏡 FOV、剔除目標身體模型**沒做——原版旁觀者模式在 `GameRenderer` 就把手臂渲染擋掉，要靠 Mixin 才能代理，且 tacz 的第一人稱渲染綁本地玩家，沒編譯過不敢盲寫；目前只用右下角手持物放大圖示代替；②tacz 開鏡／換彈／射擊脈衝沒同步（只送槍膛與備彈數）；③目前遊戲只有「整隊淘汰」才送跑酷塔（`returnEliminatedToLobby`），那時沒有存活隊友，選單通常是空的，這是計畫書與現有流程的矛盾，需要使用者決定要不要改成「陣亡但隊友還活著也待在塔上」；④蹲下脫離走原版機制（相機回到自己），伺服器下一個 tick 就傳回，不是攔截輸入，所以理論上有 1 tick 的視角空檔但看不到自由飛行；⑤非大逃殺模式沿用各模式原有的 `setCamera` 觀戰，沒改它們的切換邏輯。
  - 計畫書 Y v2 補完（桌面 code_artifact.md，基於 185dff9）已做（尚未編譯）：①`mixin/GameRendererPossessMixin`（兩個 `@Redirect`，分別對 mojmap 與 SRG 名稱，攔 `renderItemInHand` 裡的 `getPlayerMode()`，附身時回傳 SURVIVAL；對不上只會警告）＋`PossessClientState.tickProxy`（`ClientForgeEvents` 每 tick 呼叫，把快照的快捷欄／副手／選中格寫進本地旁觀者背包並在解除時還原）；移除 `PossessHud` 右下角圖示。②`SpectatorPossessManager` 改成 `SESSIONS`（WATCH／TOWER）：`beginDeathWatch`（`BattleRoyaleMode.eliminate` 競技模式、非 AI）、`sendPlayerToParkourTower`（統一入口，找不到跑酷塔時不放開相機）、`release`（`respawnAtAltar`、`returnEliminatedToLobby` 前）、`markTower`；`tickSessions` 每 tick 檢查蹲下（相機＝自己→立刻送塔）、目標陣亡換人、被復活／對局結束放開。`BattleRoyaleMode.tickSpectators`／`attachToTeammate` 已移除（交給管理器）。③H 鍵移除；M 鍵（`ClientForgeEvents`）在 `PossessClientState.menuState()!=0` 時開 `PossessMenuScreen`（`PossessMenuPacket` 加了 `state` 欄位，狀態改變時伺服器主動送）。**沒做／與計畫書不同：**tacz 開鏡進度、換彈、射擊脈衝沒有同步（tacz 第一人稱動畫狀態機綁本地玩家，要寫反射／Mixin 進 tacz 內部，沒編譯不敢猜類別與欄位；封包也沒加這些欄位），所以附身端槍械只會以本地玩家的待機姿態顯示；開鏡 FOV 同樣沒做；僅競技（COMPETITIVE）大逃殺套用新流轉，一般場維持原樣；`M` 在非大逃殺模式沒改（維持商店）。
  - 計畫書 Z「遠距狙擊應變、雷射防穿牆與強化、攀爬取消衝刺、AI 倒地通報」（桌面 code_artifact.md，5 項）已做（尚未編譯）：Z-01 `modes/br/ai/AiAntiSniper`（`AiBrain.onHurt／onWhiz` 呼叫 `onFire`，`AiBrain.tick` 在 `micro.apply` 後呼叫 `apply`；群組 D 用 `engage` 共用）；Z-02 `mixin/LaserBeamMixin`（目標 `BeamRenderer.stringVertex`，@Pseudo、require=0）＋`compat/ClientLaserBeam`（畫面空間→世界座標用相機旋轉，玻璃判定用 `BlockLedger.isMeleeBreakable`，計畫書寫的 `GlassBreachHelper` 專案裡不存在）；Z-03 `WallClimb.cancelServerByInput`＋`BRMovement.applyDash／removeDash`＋`BattleRoyaleMode` 結束時 `clearAllDash`；Z-04 `AiRescue.onDowned`（記距離／槍種、喚醒）、`tick` 內 `decide`／`applyPlan`、`DownedAlertInfo.Plan`、`TeamDangerZoneMap.add(center, now, radius, ticks)`、`AiCombat.throwPush`；Z-05 雷射配件 JSON（Server_Mod、Prism 客戶端、`run/tacz` 三處；腳本在 scratchpad `laser_buff.py`）。**未解決：** 光點沒畫（TACZ 原本就沒有）、路徑成本的危險區半徑仍用固定 28 格、Mixin 方法簽名沒編譯驗證。
  - 計畫書 AA「AI 反應時間統一階梯」（桌面 code_artifactt.md，3 項）已做（尚未編譯）：`modes/br/ai/AiReactionHelper`（四檔常數是唯一來源，`AiDifficultyResolver.Tier.reactMin/Max` 引用；`check(ai, Channel, active, now)` 非重置倒數，`release`、`clear`、`clearAll`）；掛載點：`AiCombat.firstShotDelay／chooseTarget／investigateAlert`、`AiHearing.tickEvade`、`AiSupport.trigger`（`useSpecialDecided` 給已過決策延遲的呼叫端，避免雙重延遲）、`AiAntiSniper.onFire→pending→apply`、`AiBrain.breakGlass`、`AiRescue.tick`（decide 前）。舊的首發 12～16／8～10／4～6／0～2 被新階梯取代。`AiSenses.react` 本來就沒有被讀取，沒有雙重延遲。風險：弱 AI 破玻璃等待時原地不動；預瞄開火仍維持 2 tick（不是遇敵反應）。
  - 計畫書 AB（桌面 code_artifact.md，3 項）已做（尚未編譯）：AB-01 `MainMenuScreen.isAdminNow()`（非管理員首頁→LOBBY）；AB-02 `modes/br/ai/AiVisibilityHelper`（9 點、負結果快取 5 tick）接入 `AiSenses.visibleAim/canSee`，`Contact.aimHead` 讓 `AiCombat.tierAim/leadPoint` 非頭部不做爆頭預判；AI 只存在於大逃殺，所以「全模式」實際只有 BR；AB-03 `PossessClientState.tickProxy` 差異式、`SyncPossessedTargetPacket` 追加 `aiming/aimingProgress/reloading`、`ClientForgeEvents.onPossessFov`、`PlayerSkinMixin` 目標皮膚、`GunAdapter.isReloading`（TACZ 反射 `getSynReloadState().getStateType()`）。風險：反射名稱未驗證（失敗即關閉）、Mixin 名稱未驗證；網路版本仍 44。
  - 計畫書 AC（桌面 ai_hitbox.md，1 項）已做（尚未編譯）：`AiVisibilityHelper` 加偏好部位（`Pref`，惡夢固定頭，其餘 `AiDifficultyResolver.roll` 頭或胸口，保留 60 tick），每 tick 偏好優先評估；`AiCombat.tierAim` 直接回傳 c.aim。AI 只存在於大逃殺，其他模式沒有；未做遠距簡化採樣（9 點已有 3 點先測＋5 tick 負快取）。
  - 計畫書 AD（桌面 code_artifact.md，2 項）已做（尚未編譯）：`AiCombat` 移除遠距點射（`burst/burstLimit`）、探頭固定連射時限改為「敵人仍在交火就不縮回」（`lastFightTick`）、舊 `suppressLeftover` 換成 `suppressiveTail`（10～20 tick、餘彈 > 25%）。壓槍：盤點確認沒有既有補償，也不需要新增（TACZ 伺服器端射擊吃傳入的俯仰偏航，`fire()` 每 tick 重算瞄準角）；若實測發現彈道上飄再補。`AiConfig.peekBurstTicks／longBurstRange` 設定值仍在（`AiArbitrator` 還用 longBurstRange 判斷遠距戰術）。
  - 計畫書 AE（桌面 code_artifact.md，4 項）已做（尚未編譯）：AE-01 槍械包 `tacz/immersive_ballistic/data/tacz/tags/blocks/bullet_ignore.json`（伺服器 `1.20.1 Proving Grounds_Server_Mod` 與 Prism 兩個客戶端實例；原檔未備份到 `backups`，只是加兩行）＋`BlockLedger.isBulletPassable`／`AiSenses.canSee`；AE-02 `TombstoneBlock`（空碰撞、`ENTITYBLOCK_ANIMATED`）、`Tombstones.findSpot` 螺旋、`ui/TombstoneRenderer`（alpha 0.30；用包裝 VertexConsumer 改 alpha，Forge `ModelBlockRenderer.renderModel` 簽名未驗證）；AE-03 `InteractEvents.block`；AE-04 `AiPathfinder` JUMP 進趴下格例外、`AiNavigator.holeJumpProne`／`holeJumping`、`AiBrain` 禁跳放行、`AiBreach.wallBang`＋`AiCombat.engage` 呼叫、`AiReactionHelper.Channel.WALL_BREACH`。風險：墓碑渲染器是最可能編不過或畫不出來的一塊；趴下孔洞的實際鑽過要實測。
  - 計畫書 AF（桌面 code_artifact.md，1 項）已做（尚未編譯）：`BattleRoyaleMode.aiAmmoFloorActive`、`AiAmmoManager.guaranteeFloor/give/isKeeper` ＋ `cap` 納入快捷欄所有槍（窗口內）、`AmmoCategories.fullStackFor`、`AiBrain.tick` 呼叫。風險：tacz 彈藥 `getMaxStackSize` 與資料裡的堆疊上限若不同，cap 用的是前者、發放數量用後者；無法解析口徑的槍略過。
  - 計畫書 AG（桌面 code_artifact.md，4 項）已做（尚未編譯）：AG-01 `ItemStackMixin`（BR 分支＝原版×全域倍率×0.4，已依 7841802 修訂）；AG-02 根因＝`PlanGSpecials.spawnLrGrenade` 查不存在的物品 `lrtactical:smoke_grenade` 而退回自製 ZoneFx，已改成 `lrtactical:throwable{ThrowableId}`＋`ThrowableIndex.createEntity`；AH（桌面 code_artifact.md，空中趴下飛撲＋兩段式起臥冷卻，尚未編譯）：全部在 `core/ProneManager`（`toggle` 閘門＋`tick` 狀態機＋`tryStartDive`），玩家與 AI 共用；冷卻沿用 `prone.cooldown_seconds_v2`；客戶端沒有另外攔截按鍵，由伺服器擋並用 ActionBar 提示。AI（桌面貼上的計畫書，轉角橫移拉出，尚未編譯）：`AiCornerPeek`（模組，掛在 `AiArbitrator.search`；`AiBrain.peek`；姿勢由 `AiBrain` 併入 `peek.wantsProne()`）；趴下降級用 `ProneManager.canProneNow`。AJ（桌面貼上的計畫書，蹲下鍵／趴下，尚未編譯）：專案本來就沒有連按蹲下→趴下的程式（AJ-01 無改動）；AJ-02＝`ProneTogglePacket(toCrouch)` ＋ `ClientForgeEvents` 偵測蹲下鍵 ＋ `ProneManager.toggle(p, true)`。AG-03 `mixin/AttachmentUnloadDropMixin`（重導 `lambda$handle$0` 裡的 `Inventory.add`，SRG／mojmap 各一，名稱沒驗證；TACZ 改槍畫面若在客戶端先擋「背包已滿」則仍不能按，需實測）；AG-04 `TeamBlackboard.sectorYaw` ＋ `AiBrain.sectorWatch`。
  - 待做（以下已做的項目請忽略）：一-1 全面移除粒子（改客戶端渲染，工程最大）、一-2 每個道具專屬貼圖（`tools/make_special_icons.py` 目前用共用形狀＋顏色）、一-3 碰地即觸發（`SpecialProjectile` 的 `LAND_SPEED` 條件改掉）、二-1 換彈癌真換彈、二-3 水泥尺寸（目前寬 4 高 2 要實測）、二-5/6 冷凍彈與溜冰鞋滑行物理與反向拉扯減弱（`ClientPlan9Specials` 溜冰鞋）、二-9 火牆世界邊界風格不透明牆、二-10 穿牆術斜向＋保留上方附著物、二-11 死屍偽裝假陣亡訊息改用大逃殺標準格式、二-13 無人機隱藏手與 Hotbar、二-14 伺服器端攔截、二-16 阿拉花瓜改自訂實體與小村民模型、二-17 閃光絆線三項。
- **計畫書 G（`docs/PLAN_v0.44.0_G.md`：AI 趴下救援、反彈物理、陷阱規則、26 項新道具；2026-12-02 起，尚未編譯）進度**：
  - 批次 1 已做：第一章（`AiRescue.coverPlan`＋`AiBrain.wantProne`）、第二章（`SpecialProjectile` 彈到地板才觸發、100 tick 超時；臨時雪牆維持舊規則）、第三章地雷部分（`MineEntity` 10 HP 可打爆、`special/TrapRules`、單一發現者顯形、每 tick 線段偵測、AI 避障 `AiPlayer.avoidTrap`）。**與計畫書不同**：發現者只播微弱蜂鳴、沒有高亮輪廓；沒有另做視線阻隔檢測（原本地雷就沒有視線條件）。
  - 批次 2 已做（提交見 git log）：道具 3 大頭模式（`BIG_HEAD`，外觀旗標走新封包 `PlayerFlagsPacket`＋`SpecialHooks.hasFlag`；爆頭框在 `Hitbox` 用 `headExtra`）、4 鍵盤進水（`KEYBOARD_WET`）、5 GO TO SLEEP、8 震盪聲波彈（`SONIC_BOMB`，用 lrtactical:deafened 效果）、16 盲狙大師（`TaczBot.aim` 擋＋`ClientGunAim`）、17 這把槍太重了（移速用效果屬性、開鏡變慢＝按住 0.6 秒才開鏡的近似）、20 清空彈匣（`TaczBot.setLoaded`）、21 換彈癌；全在 `special/PlanGSpecials`＋`special/client/ClientPlanG`。
  - 批次 3 已做：9 液態氮（`FREEZE_BOMB`，只做緩速與粒子，換彈加倍與真冰面沒做）、15 假聲（`FAKE_SOUND`，用 `AISoundEventBus.noise`）、22 黑洞（`BLACK_HOLE`，`PlanGSpecials.tickBlackHole`）、23 升空風場（`UPDRAFT`）、24 快乾水泥（`QUICK_CEMENT`，灰色混凝土，記在 `SpecialWorld.Ledger.snow` 一起到期清除）、25 彈簧跳板（`SPRING_PAD`，用粒子不是方塊）；都在 `PlanGSpecials.landed／tickZones`。
  - 批次 4a 已做：6 靜電線圈（`STATIC_COIL`，重用 `MineEntity`：`field` 狀態＋`tickField`）、7 火牆（`FIRE_WALL`，`PlanGSpecials.Wall`＋`wallBlocks` 掛在 `SpecialWorld.smokeBlocks`）、18 反彈護盾（`REFLECT_SHIELD`，`PlanGSpecials.onAttack`；只畫粒子盾，沒做真的半透明模型）、19 子彈時間（`BULLET_TIME`，每顆投射物進結界減速一次，純射線槍沒處理）、26 穿牆術（`PHASE_TUNNEL`，寬 1 格高 2 格、水平軸向，到期或清理復原）。
  - 批次 4b 已做：14 死屍偽裝（`FAKE_CORPSE`，假墓碑＝`TombstoneBlockEntity.markFake`，點開走 `TombstoneBlock.use`→`PlanGSpecials.fakeCorpseOpened`；隱身用原版隱形＋速度，開槍用 `GunCompat.onShoot` 解除）、13 X 光（`XRAY`，只做「移動中的人發光」＋AI `AiPlayer.xrayClue`，黑白後處理與隱藏名牌沒做）。
  - 批次 5 已做：10 閃光絆線（`FLASH_TRIPWIRE`，節點＝`MineEntity`＋`partner`，`tickTripwire`／`TrapRules.bodyToSegment`；閃光＝`PlanGSpecials.flashTrap` 1 秒後用原版失明模擬，沒用 lrtactical 的閃光彈實體）。
  - 批次 5b 已做：1 呼叫空炸雞（`CHICKEN_STRIKE`，用原版雞＋`PlanGSpecials.tickChickens`：緩降、追敵、貼身 `Engines.shockwave` 自爆；降落傘只畫雲朵粒子，沒有模型）。
  - 批次 5c 已做：11 信號彈（`FAKE_FLARE`；`AirdropManager.flareDrop(p, true)` 把落地的空投箱 `makeFake`，打開走 `SpecialUse.triggerFakeCrate`→`PlanGSpecials.fakeAirdropOpened`）。
  - 批次 6 已做：2 這不是我的視角（`VIEW_SWAP`：客戶端 `ClientPlanG.setCamera` 換攝影機＋`LocalPlayerCameraMixin` 讓本體照樣被操控；風險大，務必實測）、12 無人機偵察機（`DRONE`：原版 Allay 當機身，`DroneInputPacket` 回報視角與按鍵，`PlanGSpecials.tickDrones`，遙控時本體 ROOTED）。**計畫書 G 的 26 項道具全部寫完。**
  - 規格有但沒做的部分：X 光的黑白後處理與隱藏名牌（13）、冷凍彈換彈時間加倍與真冰面（9）、子彈時間對純射線槍的延遲命中（19）、鍵盤進水的靜走↔趴下互換（4）、槍太重了的真正 ADS 速度（17，現為按住 0.6 秒近似）、地雷顯形的高亮輪廓（三）。原批次說明：26 項道具做法沿用 `Plan15Specials`／`Targets`／`VillagerEffects`，新道具加在 `SpecialType` 最後，清理走 `SpecialWorld.cleanup`。
- **道具調整＋村民（2026-12-02，尚未編譯；以本條為準，上面第七項舊描述中 DASH／緩速球／臭臭彈的行為作廢）**：使用者要求所有道具效果也作用在村民 → 新檔 `special/Targets`（選目標）、`special/VillagerEffects`（村民行為效果）、`mixin/GameRendererBobMixin`。DASH 改速度衝刺（8 tick×1.25）、緩速球／臭臭彈改 10 秒區域、幽靈化（enum 仍叫 `ETHEREAL`）穿牆不限厚、雪牆兩格厚、毛線沒敵人也能用、伺服器卡了鎖視角與晃動。自行決定：村民一律算敵人；暈眩類＝亂走轉頭；雷達／偵查地雷讓村民原版發光；伺服器卡了只影響使用者 128 格內村民；領域展開把村民關在裡面但不沒收物品。AI 看得到偵測器結果但仍不攻擊村民。測試 V-1～V-7。
- **團隊死鬥／佔點道具調整（2026-12-02，尚未編譯）**：TDM 重生銷毀舊道具換新；佔點賭徒會掉道具（`DomGear.blockLoot` 已刪）、生命增減整場保留（`NewSpecials.saveGamble／restoreGamble／reapplyGamble`）。測試 M-1、M-2。使用者確認要能撿：`DomGear.pickupLoot`（暫時換掉整場道具）＋`restoreEmptySlots`（每 10 tick 補回）。測試 M-3。
- **第七項：15 種新特殊道具（2026-12-02，Claude Sonnet 5.5，尚未編譯；以本條為準，下一條的「尚未開始」作廢）**：提交 7dda960。綜合計畫書 F 全部寫完。下一步請使用者跑「一鍵編譯與部署.bat」，有紅字先修（沒有編譯器自查；風險：新檔 `special/Plan15Specials`、`special/client/ClientPlan15`、兩個新 Mixin `EntitySectionStorageMixin`／`LocalPlayerPushMixin`、`modes/br/ai/AiSpecialEffects`），再測 `docs/TESTING.md` N-0～N-14。
  - 架構：狀態＝自訂 MobEffect；體型另有 `SizeSyncPacket`（註冊在最後）＋`EntityEvent.Size`；`SpecialType.maxUses()` 取代 `twoUses()`；清理走 `SpecialWorld.cleanup` → `Plan15Specials.cleanup`。
  - 與計畫書不同：靈敏度不改 `Options`，改在 `EntityTurnMixin` 乘倍率（效果相同、不會污染設定檔）；巨人用「腳底以上方塊無碰撞」避免卡牆（非大逃殺可穿牆，結束回最後站得下的位置）；龍息火場、鉤索是伺服器區域／射線＋粒子，不是 AreaEffectCloud／鉤索實體；炸彈包＝2 顆（丟＋引爆做兩輪，`maxUses` 4，使用者 2026-12-02 確認）；暴雪額外加白霧、AI 視距 24；硫酸雨／龍息傷害 2／6（每 0.5 秒）；飛機上與跳傘中的人不受伺服器卡了影響；毛線路徑每秒重算（每 5 tick 畫）；巨大化破壞方塊受大廳「炸毀方塊」開關控制。
  - 可能要實測調整：巨人效能（每 2 tick 掃約 2 萬格）、`jumping` ×3 是否太高、AI 用道具時機。
- **綜合計畫書 `docs/PLAN_v0.44.0_F.md`（2026-12-02，以本條為準）**：已做第一、二、三、五、六項（提交 04b8b89、335412e 與下一個），**尚未編譯**；第四項也已做（閃光彈角度分級、干擾斷情報、分析儀顯示；**硫酸雨／龍息避難留給第七項一起做**）。**第七項（15 項新特殊道具）尚未開始**，由接手的新對話實作。
  - 已修兩個實際崩潰（伺服器 `crash-2026-12-01_23.28.35`：`ArenaManager.onToss` 遞迴；客戶端 `crash-2026-12-01_23.29.11`：`MainMenuScreen` 地圖 `indexOf(null)`）。
  - 與計畫書不同：部署物清理沿用既有 `SpecialWorld.cleanup`（開局／結束原本就呼叫），只在佔點回合開始補一次；沒有另寫 `cleanupMatchDeployables`，新道具的部署物要記得加進 `SpecialWorld.cleanup`。槍王客戶端沒有自己的武器清單 HUD，第二項的客戶端同步防呆沒有對應程式可改。時段選項在大廳畫面（`LobbyStatePacket` 多了 `matchTime` 欄位、動作 `SET_MATCH_TIME`，網路版本照計畫書維持 44，兩端要一起更新）。
  - 第四項提示：AI 已處理 lrtactical blind／deafened、原版失明／反胃、CONCUSSION、毒氣（`AiStatus`、`AiSenses`、`AiSpecialEffects`）；缺的是閃光彈角度分級、EMP 類斷小隊情報、硫酸雨／龍息避難、分析儀顯示。
  - 第七項提示：新道具照 `SpecialType`＋`SpecialUse`＋`SpecialWorld.cleanup`；客戶端效果要同時做 AI 版（`AiSpecialEffects`）；體型縮放類要雙端 `EntityDimensions` 與還原保險；TACZ 只能在 `compat/` 反射。
- **特殊道具對 AI 生效（2026-12-01 晚上，Claude Sonnet 5.5，尚未編譯；以本條為準）**：新檔 `AiSpecialEffects`（走火、溜冰、定身、抬頭、洗腦、妄想、干擾、敵我不分）；毒氣／擬態／分身在 `AiSenses`。自行決定：敵我不分認錯機率 35%（寫死）、抬頭 20～30 tick、毒氣視距 12、洗腦時 AI 不能開始打藥。沒改：123 木頭人（扣血本來就生效，AI 不會刻意站住）、過熱詛咒（扣血本來就生效，AI 不會刻意換格）。測試 `docs/TESTING.md` S-1～S-7。
- **批次 6 使用者回報編譯成功（2026-12-01 21:35 的 jar；以本條為準，下一條的「尚未編譯」作廢）**：尚未回報實測與戰報。
- **批次 6（E-2/E-3，`docs/PLAN_v0.44.0_E2.md`）（2026-12-01 晚上，Claude Sonnet 5.5，尚未編譯；以本條為準）**：下一步請使用者編譯、有紅字先修，測 `docs/TESTING.md` L-1～L-4，戰報跟 `20261201_211216_547.json` 比。
  - 自行決定：三射線套用在撤退／打藥／躲避掩體（`AiSupport.findCover`）與撤退集結點；掩體對槍探頭點、倒地爬行（原有多射線）沒套。高信心＝敵情信心 ≥ 0.5，最多再加 3 筆、範圍用 revive_threat_range。全身掩體看站姿眼高、矮掩體看蹲姿。貼臉中斷適用所有打藥讀條（不限撤退狀態），觸發後 2 秒內不回撤退。超時打藥在「跑向打藥掩體」階段也適用。
  - 可疑未處理：撤退時 `teamRetreatModule` 切換會讓 `AiKite.onAbort` 結束掩體補血流程（批次 5 引入，是否造成撤退死亡未證實）。
- **批次 5 已編譯並實測一場（2026-12-01 21:12，快速模式；以本條為準，下一條的「尚未編譯」作廢）**：jar 21:05，伺服器 `latest.log` 沒有 AI 錯誤或卡頓警告。戰報 `20261201_211216_547.json`：擊殺 13、死亡 14（撤退中 9、掩體對槍 4、警戒 1、進攻 0、非戰鬥 0）、卡住 3、切換 14.1/分、救援成功 1／中斷 1、放棄（無煙 7、近敵 5、倒地者已死 10）、進攻 11.9%、撤退時間 4.1%。撤退中死亡占比 64% 是下一個要查的；可疑但未證實：`teamRetreatModule` 優先於拉扯，切過去會讓 `AiKite.onAbort` 結束掩體補血流程。K-1～K-6 使用者尚未逐項回報。
- **批次 5（E 計畫，`docs/PLAN_v0.44.0_E.md`）（2026-12-01 晚上，Claude Sonnet 5.5，尚未編譯）**：下一步一定先請使用者跑「一鍵編譯與部署.bat」，有紅字先修（改動大：`AiArbitrator`、新檔 `IAiTacticalModule`／`AiFrameCache`／`AiRayBudget`、`AiNavigator`、`AiPathfinder`），再依 `docs/TESTING.md` K-1～K-6 實測，戰報跟 `20261201_204536_047.json`（批次 4：擊殺 8、死亡 12、撤退中死亡 6、非戰鬥 5、卡住 19、切換 14.0/分、救援 2／中斷 0、進攻 5.4%）比較。
  - 自行決定／與計畫書不同：射線預算是**每位 AI** 每 tick 12 條（不是全伺服器共用）；受擊應變、開始打藥、致盲找掩體仍當場找完；`AiHighGround` 本身不用射線所以沒改，分幀的是打法高點 `highSpot`；出口不是掃格子再試路，改成一次由近到遠展開的路徑搜尋（找到的點一定走得到，節點上限 8000）；走出建築後 15 秒不再觸發脫困（避免進出打轉，寫死）；撤退只有擠在一起時才走到獨立站位（避免延後打藥）；非戰鬥行為仍保留 2 秒鎖定。
  - 待辦：撤退中死亡仍高；`suffuse:ptrd41` 傷害錯誤（每發約 3）未修。
- **接手重點（2026-12-01 晚上，上一個對話記憶約 86%；下一個大計畫書請在新對話做）**：
  - 版本 0.44.0、網路版本 "44"。流程：改程式 → 提交（Co-Authored-By 寫實際模型）→ CHANGELOG 0.44.0 段 → TESTING → 本檔 → 推 `feature/phase1-setup` → `gh release edit v0.44.0 --notes-file <0.44.0 整段>`（不附 jar、不移動標籤）。不自己編譯；使用者跑「一鍵編譯與部署.bat」。
  - 使用者每批會附 AI 戰報 JSON（伺服器 `logs/provinggrounds/ai_stats/`）和下一份計畫書（另一個「計畫 AI」寫的，參考 `docs/AI_REVIEW.md`）；回覆時用白話比較戰報、列出與計畫書不同之處。
  - 回覆一律繁體中文白話；**對話記憶到 90% 要在回覆開頭提醒、更新本檔、提交、開新對話並把這條規則帶過去。**
  - 編輯技巧：長中文取代先用 Write 寫清單檔再用 Python 套用（保留換行、UTF-8 無 BOM）；Bash heredoc 會吃反斜線與中文，不要拿來寫腳本內容。
- **批次 4（D 計畫）（2026-12-01 晚上，尚未編譯）**：下一步請使用者編譯，有紅字先修；測 F-1～F-3、匯出戰報比較。C-2（ac7cf09）使用者已編譯並實測一場快速模式（`20261201_203009_631.json`：擊殺 13、死亡 12、撤退中死亡 6、非戰鬥死亡 2、卡住 1、救援 1／中斷 4、進攻 7.4%）。自行決定：人數優勢條件＝我方站著比已知敵人多 2；擊殺信號用倒地信號代替；火力壓制只在掩體對槍狀態；路徑檢查用尋路節點抽樣。待辦想法：撤退中死亡仍高；`ptrd41` 傷害錯誤未修。
- **C-2 跳傘分流（2026-12-01 晚上，尚未編譯）**：下一步請使用者編譯、測 D-1～D-3；**計畫 AI 表示修好後才給 D 計畫**。批次 3（cc8023d）使用者已編譯並回傳戰報 `20261201_201850_096.json`（擊殺 12、死亡 13、撤退中死亡 8、救援 4／中斷 3、卡住 25、切換 12.8、非戰鬥死亡 1）。自行決定：用飛機時段選點、到航線最近點跳（橫向超過 120 格也在最近點跳）；收傘改自由落體加快下降；移除依敵人降落傘改道。
- **批次 3：分級掩體、敵情表、封煙救援（2026-12-01 晚上，尚未編譯）**：批次 2（7546095）使用者已編譯並回傳戰報 `20261201_195333_400.json`（擊殺 7、死亡 16、撤退中死亡 7、救援成功 4／中斷 3、卡住 22、切換 13.3 次/分、進攻 9.1%）。自行決定：矮掩體照視線幾何（平地蹲姿需 1.5 格，倒地 0.6）；救援安全只看敵情表（拿掉舊的「20 格內敵人」附加條件）；丟煙超過 12 格飛行 16 tick。待觀察：槍聲敵情會讓第三方交火附近 14 秒內不救人。
- **批次 2：四項錯誤修正（2026-12-01 晚上，尚未編譯）**：批次 1（b0d4aa1）使用者已編譯成功（jar 19:24）並回傳第一份戰報 `ai_stats/20261201_193357_903.json`（一場：擊殺 14、死亡 16，其中撤退打藥中 8 次但只占 3.2% 時間；救援成功 0，放棄原因無煙 8、近敵 5、倒地者已死 6；切換 11.7 次/分；卡住 5）。下一批建議先處理撤退中死亡與救援從未成功。自行決定：衝向掩體時 8 格內有敵照常開槍；追擊條件為消失 4～10 秒且血量達進攻門檻；受擊區域的側翼搜剿也改歸進攻狀態。
- **計畫書 A 批次 1：分析儀與統計（2026-12-01 晚上，尚未編譯）**：下一步請使用者編譯（墓碑、安全救援、邊界防護、本批一起），有紅字先修；測試 A-1～A-5。自行決定：熱開關用「組合循環」（全開→各關一項→全關）；切換頻率以戰鬥時間計算；道具貼圖借用原版重生指南針。後續批次依使用者的計畫書（可參考 docs/AI_REVIEW.md）。
- **AI 邊界防護（第四份 0.44.0 計畫書，2026-12-01 晚上，尚未編譯）**：`AiCover`、`AiArbitrator.checkCloseQuarters`、`AiSenses.safelyBlocked`。下一步請使用者編譯（墓碑、安全救援、本批一起），有紅字先修；測試 E-1～E-3、R-A～R-E、G-1。自行決定：掩體要兩格高完整方塊（矮牆一格高不算，AI 可能更常找不到掩體）；撤退中不套貼臉解鎖；治療找掩體（`AiSupport.findCover`）沒套用新判定。
- **AI 安全救援（第三份 0.44.0 計畫書，2026-12-01 晚上，尚未編譯）**：下一步請使用者編譯（連同墓碑那批），有紅字先修；測試 `docs/TESTING.md` R-A～R-E。自行決定：任何視線都算暴露（不另判敵人面向）；掩體條件照計畫書 3.5 格（偏嚴，若常常不扶就調 revive_cover_radius）；保留舊規則「2.5 秒沒中彈、20 格內看得到倒地點的敵人」不扶；掩護與包抄沿用仲裁器原條件，沒有強制指派 PUSH；救援者挑選用距離代替「離掩體最近」。
- **墓碑不可摧毀（2026-12-01 18:55，尚未編譯）**：`TombstoneBlock` 覆寫爆炸／生物破壞；`BlockProtection.holdsTombstone` 保護墓碑與正下方一格。伺服器 mods 裡有 18:41 編出的 `provinggrounds-0.44.0.jar`（含 TTK 版本 c2272de，推定那次編譯成功，使用者尚未明講、尚未回報實測）。測試 `docs/TESTING.md` G-1。
- **TTK 平衡＋0.43.1 併入 0.44.0（2026-12-01 晚上，尚未編譯；以本條為準）**：使用者第二份計畫書；網路版本改回 **44**（取代下一條「改成字串 0.44.0」的描述）。使用者確認過：照 1.5 秒做（雖然比原本 2.2 秒快）。自行決定：傷害用 `100 / 發數`（不用計畫書的無條件進位）；半自動狙擊保留舊值（約 1.75 秒，不套 14～20）；空投槍沒有另列白名單（清單裡的槍一般高階箱也有，列了反而變弱）；手槍、爆破武器不動；面板只加物品提示，沒改 TACZ 自己的數值欄。發現但沒修：`ptrd41`（射速 1200、單發彈匣）被當半自動狙擊，每發只有約 3 傷害（改版前就是）。
  - GitHub 上的 v0.43.1 發佈頁與標籤已刪除（使用者確認；內容併入 0.44.0，提交 9106d54 仍在分支上）。v0.44.0 標籤仍指向 8fc2415（TTK 之前），未移動。發佈內容改用 `gh release edit v0.44.0`，標籤不移動。
- **v0.44.0 已實作並推送（2026-12-01 晚上，Claude Sonnet 5.5），尚未編譯**：下一步一定先請使用者跑「一鍵編譯與部署.bat」並回報；有紅字就修（沒有編譯器自查過，風險集中在 `modes/br/ai/` 的新舊檔案），修完提交、推送、`gh release edit v0.44.0`（標籤不移動）。之後依 `docs/TESTING.md` Z1～Z13 實測。
  - 版本：`mod_version=0.44.0`；`PGNetwork.VERSION` 由數字 "44" 改為字串 "0.44.0"（照計畫書「連線版本一致」；下面舊條目的「網路版本 44」是歷史紀錄）。
  - AI 架構見 CLAUDE.md 第 3 節「AI 戰鬥架構」：`ThreatContext` → `AiArbitrator` → `AiMicro`；`AiBrain.tactics` 的戰鬥戰術只剩 `doRetreat`／`doCombat`。
  - 與計畫書不同（要告訴使用者／等回饋）：物資箱倍率直接改戰利品表 json，**沒有**做 [battle_royale.loot] 設定；撤退打藥需要身上有藥（沒藥照打）；「假攻誘敵」移除、「雙線夾擊」保留為沒有高點時的備案；打空切近戰只在 4 格內（4～15 格切副武器，沒有副武器就照舊換彈）；換彈「背身低頭」只做蹲低；佯撤、煙霧轉向等是抽權重發生，不保證每次出現。
- （已完成，見上一條）**新任務交接（2026-12-01 晚上，上一個對話記憶約 83% 交接）**：使用者送來 `docs/PLAN_v0.44.0.md`（版號升 0.44.0、物資箱強化、AI 戰鬥架構收斂重構），**尚未開始實作**。版號依使用者要求改為 0.44.0（網路版本是否同步改要看程式裡的版本標籤；計畫書寫「連線版本一致」，未指定網路協定號 44 是否變動，動手前先確認程式寫法，不確定就問使用者）。AI 重構很大，建議分批提交：版號＋物資箱 → 情報層 ThreatContext → 主狀態仲裁（取代 AiRetaliate／AiSuppression／AiPlaybook／AiAmbush／AiPro 等各自搶權）→ 微操副層 → 監控器格式；每批可各自編譯。
  - 注意：目前 AI 程式在 `modes/br/ai/`，戰術清單在 `AiBrain.tactics`（改順序要同步 `URGENT_TACTICS`／`ENGAGE_INDEX`）；使用者之前所有批次都已編譯成功（`2e90dac`），但遊戲內幾乎沒實測。
  - 工作方式（上一個對話實測有效）：Windows 上用 `py`（`python` 是假的商店捷徑）寫小腳本做精確取代、保留 UTF-8 無 BOM 與換行；發佈頁用 `gh release edit`。0.44.0 是新版號：CHANGELOG 新增 0.44.0 段、建 `v0.44.0` 標籤與 Release（不附 jar，因為部署批次檔從 GitHub Releases 抓更新內容），舊標籤不動。
- **接手重點（2026-12-01 18:03）**：`2e90dac` 編譯成功（jar 18:03，含 874265d、54ba03f、6c5c62a、08705bc、e319d42、2e90dac 六批）。下一步是遊戲內實測（`docs/TESTING.md` Y、X、W、V、U、T 與更早各段），修正實測問題優先於新功能。下面條目寫的「尚未編譯」以本條為準。版本 0.43.1、網路版本 44。流程：改完 → 提交 → CHANGELOG 0.43.1 段 → 推 `feature/phase1-setup` → `gh release edit v0.43.1 --notes-file <該段>`（不附 jar）；不自己編譯；繁體中文白話回覆。對話記憶約 82%，到 90% 提醒使用者並開新對話（把這條規則帶過去）。
- **AI 懷疑威脅區域（2026-12-01，網路版本 44，尚未編譯）**：取代上一批的精準鎖定；測試 `docs/TESTING.md` Y1～Y4。874265d 起共六批都還沒確認能編譯；下一步一定先請使用者編譯。對話記憶約 83%。
- **AI 受創鎖敵（2026-12-01，網路版本 44，尚未編譯）**：測試 `docs/TESTING.md` X1～X3。自行決定：傷害門檻 6／8 視為 20 血單位（100 血時 30／40）。874265d 起的批次都還沒確認能編譯；下一步先請使用者編譯。對話記憶約 80%。
- **空投保底戰利品（2026-12-01，網路版本 44，尚未編譯）**：測試 `docs/TESTING.md` W1～W3。874265d 起的批次都還沒確認能編譯。對話記憶約 77%。
- **開局防卡頓／狙擊／孤狼／跳傘排程（2026-12-01，網路版本 44，尚未編譯）**：測試 `docs/TESTING.md` V1～V6。874265d、54ba03f 與本批都還沒確認能編譯。未做／改做法：分批傳送改在倒數結束後連續登機（不是倒數 8～3 秒高空待機）；箱子戰利品本來就是開箱才生成、沒有三層掃描，未另做地圖快取檔；客戶端武器面板數值不會反映伺服器平衡；AI 滑翔操作沿用原本。對話記憶約 75%。
- **大廳雙欄分隊／槍王玻璃（2026-12-01，網路版本 44，尚未編譯）**：測試 `docs/TESTING.md` U1～U7。自行決定：AI 總上限維持 40（設定 max_ai）；團隊死鬥玻璃復原從 10 秒改共用 15 秒；新增大廳動作列舉值放在最後（封包格式不變）。
- **舔包／倒地掩體／跳傘／掠過／消音／視錐／進攻戰術（2026-12-01，網路版本 44，尚未編譯）**：測試 `docs/TESTING.md` T1～T8。自行決定：8 格內任何方向瞬發（新規格總視野 150 度取代上一份的 16 格全向察覺，R6 描述以此為準）；舔包員走路期限＝max(60 tick, 距離×8)，不是固定 3 秒。
- **編譯狀態（2026-12-01 15:56）**：使用者回報 `3c6f205` 編譯成功（含 `af57106`）。下一步是遊戲內實測：`docs/TESTING.md` S、R 與更早的 Q、P、N、M 各段；修正實測問題優先於新功能。下面條目寫的「尚未編譯」以本條為準。版號：使用者上一份計畫書寫 v0.42.1，維持 0.43.1，尚未得到明確回覆。
- **AI 高分段戰術（2026-12-01，網路版本 44，尚未編譯）**：使用者計畫書標題寫 v0.42.1，版號仍維持 0.43.1（已請使用者確認）。測試 `docs/TESTING.md` S1～S6。簡化處：彈匣容量用看過的最大裝彈量估；轉角點用尋路路線上最後一個看得到的節點；「未被發現」以全隊 10 秒內沒被打判定。
- **突襲應變／跳傘分散／靜步與游擊／槍王崩潰／場地規則（2026-12-01，網路版本 44，尚未編譯）**：測試 `docs/TESTING.md` R1～R9。槍王崩潰根因：`GkMode.statusLine` 在階段超過上限後仍取 `order.get(stage-1)`；現在階段不再超過上限並加 `matchEnded`。自行決定：交戰中不強制衝刺（TACZ 衝刺時不能開槍），只有無槍逃逸／搶槍強制；場地依 30 格內最近座標切換。
- **編譯狀態（2026-12-01 14:33）**：使用者回報 `95d07fb` 編譯成功（0.43.1 jar；含 `357f02a`、`91ad911`、`9b834e0`、`95d07fb` 四批）。下一步是遊戲內實測：`docs/TESTING.md` Q、P、N、M 與更早各段；修正實測問題優先於新功能。下面條目寫的「尚未編譯」以本條為準。
- **AI 防震盪／防死循環（2026-12-01，網路版本 44，尚未編譯）**：安全區硬性過濾（`zoneAllows`）、進展看門狗（`AiProgress`）、黑名單 400 tick（含掉落物 UUID）、行動鎖定 40 tick。測試 `docs/TESTING.md` Q1～Q5；最需留意誤判放棄（繞路、樓梯）。自行決定：倒地爬行、進圈、躲雷、出毒火、看得到敵人時的移動不套用看門狗。
- **大廳提示／跑酷方塊／偵測器／AI 微操（2026-12-01，Claude Sonnet 5.5，網路版本 44，尚未編譯）**：使用者貼的 5 項需求。下一步請使用者跑「一鍵編譯與部署.bat」（這批連同 `357f02a`、`91ad911` 都還沒確認能編譯），有紅字先修；測試 `docs/TESTING.md` P1～P9。
  - 自行決定（待使用者確認）：「功能方塊」做成踩了回檢查點的返回方塊；一般偵測器也會警告被偵測隊伍；爆破系列第三方隊伍仍看得到方向；投擲物只保證第一落點，落地彈跳沿用模組物理。
  - 舊跑酷方塊曾因嚴重 BUG 移除；舊碼與跑庫塔共用存檔名（可能是崩潰原因，推測未驗證）。
- **接手（2026-12-01 下午，上一個對話記憶 91% 交接）**：
  - 規則：繁體中文白話回覆；不自己編譯；改完提交 → CHANGELOG 0.43.1 段 → 推 `feature/phase1-setup` → `gh release edit v0.43.1 --notes-file <該段>`（不附 jar、不移動標籤）；版號只照使用者說的改；網路版本 44。**對話記憶到 90% 要在回覆開頭提醒、更新本檔、提交、開新對話並把這條規則帶過去。**
  - 尚未確認編譯：`357f02a`（AI 負面狀態、兩階段進屋搜刮）與其後的煙幕彈那批。下一步先請使用者跑「一鍵編譯與部署.bat」，有紅字先修。
  - 煙幕彈：模組固定第 40 tick 冒煙（資料的 fuse_time 無效），`SmokeTweaks` 以撥快實體 tickCount 達成；低拋靠改投擲物初速（`AiManager.onSmokeSpawn`）。需實測客戶端粒子與持續時間。
  - 之後以遊戲實測回報的問題優先於新功能。
- **AI 負面狀態／兩階段進屋搜刮（2026-12-01，網路版本 44，已推送、尚未編譯）**：測試 `docs/TESTING.md` M1～M6。建築是把物資點依距離聚類（寬 40 格內），入口優先用門；沒有分析牆上破洞。地圖物資點座標仍用於落點、聚類建築與搶高點，開箱目標只來自視線。對話記憶已約 9 成，下一批工作請開新對話。
- **接手重點（2026-12-01 中午）**：
  - 狀態：`feature/phase1-setup` 最新程式已編譯通過並推上 GitHub；版本 0.43.1（版號只照使用者說的改）、網路版本 44。
  - 流程：改完 → 提交 → `CHANGELOG.md` 0.43.1 段補內容 → 推送 → `gh release edit v0.43.1 --notes-file <該段>`；不附 jar、不移動標籤。使用者自己跑「一鍵編譯與部署.bat」，回報結果後在本檔與 `TESTING.md` 標記並推送。
  - 待做：遊戲內實測幾乎都還沒回報（`docs/TESTING.md` C～L，建議先測基本行為、K 彈道、L 救援、I／J 指揮官），修正實測問題優先於新功能。
  - 注意：AI 主循環是三層狀態機（`AiBrain` 的 `tactics`／`goals` 清單）；定點行為要 `holdStill()`；撤退點要過 `zoneSafe`；指揮官只給建議（`SquadIntent`），不可強制隊員。改 `AiBrain` 用整段刪除時要核對沒有多刪方法（曾發生過）；區域變數不要跟欄位同名（`bag` 曾撞名導致編譯失敗）。
- **AI 倒地報點／清點後救援（2026-12-01，網路版本 44，已推送、使用者回報 `ca87184` 編譯沒有錯誤、尚未實測）**：測試 `docs/TESTING.md` L1～L4。AI 只和 AI 組隊，所以報點只對 AI 小隊有作用。注意：兇手一直在附近時隊友會一直不扶（照需求）。對話記憶近 90%，下一批大改請開新對話。
- **AI 彈道偏高修正（2026-12-01，網路版本 44，已推送、使用者回報 `1391bff` 編譯沒有錯誤、尚未實測）**：原因是 `tacz-common.toml` 的 `GlobalBulletSpeedModifier=2.0` 沒算進 AI 的下墜補償（彈速少一半、補償約多 3～4 倍）；改在子彈生成時量實際初速／gravity／friction。測試 `docs/TESTING.md` K1～K3。
- **指揮官改非強制大方向／空投提前／AI-2 回 20／落點分散（2026-12-01，網路版本 44，已推送、使用者回報 `8defd6f` 編譯沒有錯誤、尚未實測）**：測試 `docs/TESTING.md` J1～J5。`SquadOrder` 已刪（改 `SquadIntent`）；舊空投設定 two_chance、min_gap_seconds 停用但保留。復活牌仍有「建議人選」避免擠同一張。對話記憶接近上限時依規則換新對話。
- **AI 指揮官／圈邊過濾／圈外打藥／背包整理（2026-12-01，網路版本 44，已推送、使用者回報 `4da982c` 編譯沒有錯誤、尚未實測）**：測試 `docs/TESTING.md` I1～I5。監控器編組連線用 `AiDebugPacket.LINK` 附在 line2（封包格式未變）。簡化處：集火仍由各隊員依分數挑（指揮官看到的敵人加權）；ORDER_MOVE_TO／FLANK 以跟隨指揮官與 `coordinate` 分工實現。
- **AI 存活模式／祭壇鎖定／直瞄／熱區／空降／爬屋頂（2026-12-01，網路版本 44，已推送、使用者回報 `0ed0e20` 編譯沒有錯誤、尚未實測）**：測試 `docs/TESTING.md` H1～H8。簡化處：雙人遇滿編的「卡窄口防守」只做到露天撤退、室內不追；獨狼「走建築陰影、避開主幹道」只做蹲走與貼圈邊；熱區是圓形不是網格。
- **編譯狀態（2026-12-01 10:05）**：使用者回報 `fc45a08` 編譯沒有錯誤（0.43.1 jar，含以下各批 AI 改動）。下一步是遊戲內實測（`docs/TESTING.md` G、F、E、D、C）。
- **發佈規則（2026-12-01 起）**：每次更新完成後把更新內容寫進 `CHANGELOG.md`（版號由使用者指定，目前 0.43.1）並推上 GitHub；並在 GitHub 建立／更新 `v<版本>` 的 Release（只有更新內容，**不附 jar**），因為「一鍵編譯與部署.bat」是從 GitHub Releases 抓更新內容。新版號：建標籤＋Release；同版號再更新：`gh release edit` 改內容（標籤不移動、不 --force）。
- **AI 分層狀態機＋小隊戰術（2026-12-01，網路版本 44，尚未實測）**：測試 `docs/TESTING.md` G1～G8。`AiSquad` 改名 `TeamBlackboard`。看門狗不保證百分之百脫困（沒有傳送保底）。
- **AI 聽覺＋冠軍戰術（2026-12-01，網路版本 44，尚未實測）**：測試 `docs/TESTING.md` F1～F10。簡化處：聲音位置不做牆壁衰減；勸架只靠聽到的槍聲位置分兩群；清邊只調整目的地到圈邊（尋路不避開圈中心）；封路只在有目擊／聲音情報且敵人較低時丟投擲物。
- **AI 13 項更新（2026-12-01，網路版本 44，尚未實測）**：測試 `docs/TESTING.md` E1～E14。`AiDifficulty` 已刪除（改 `AiTuning`）；新增 `AiHighGround`、`AiBreach`、`AiDebug`、`SpectateInvPacket`／`SpectateInventoryScreen`、`AiDebugPacket`／`AiDebugRenderer`。簡化處：制高點只抽樣評估高度與物資點、爆破只處理四個水平方向 1～2 格牆、監控器圖示借用望遠鏡。
- **AI 旋轉樓梯防摔（2026-12-01，網路版本 43，尚未實測）**：`AiPathfinder.Step.precise`、`AiNavigator.guardLedge/watchFall/stairBans`；測試 `docs/TESTING.md` D1～D4。接續 0.43.1（需求裡寫的 v0.43.4 是筆誤，使用者已確認）。
- **AI 跳落／瞄頭／移動／武器仲裁（2026-12-01，接續 0.43.1，網路版本 43，尚未實測）**：測試 `docs/TESTING.md` C1～C8。手持欄位一律走 `AiBrain.select(slot, Prio)`；跳落依世界 `fallDamage` 規則；脫困在 `AiNavigator`。上一批（ec8775f）使用者已編成 0.43.1。對話記憶約 85%，接近交接門檻。
- **AI 七項修正（2026-12-01，接續 v0.43.0，網路版本仍 43，尚未實測）**：測試 `docs/TESTING.md` B1～B8。重點：`AiPathfinder`（高度權重、樓梯、蹲趴通道、懲罰區）、`AiNavigator`（中心線、中繼點、卡點）、`AiCombat`（掩體探頭循環、提前量）、`AiTactics`（強：撤退方向、出口）、`BattleRoyaleMode.reviveTargetOf／isBeingRevived`。三難度的感知與槍法數值相同（`AiDifficulty` 靜態常數）。
- **大逃殺 AI 敵人（網路版本 40，Claude Sonnet 5.5，尚未實測）**：下一步是請使用者跑「一鍵編譯與部署.bat」，優先修編譯錯誤，再依 `docs/TESTING.md` A1～A13 實測。程式在 `modes/br/ai/`、`compat/TaczBot`、`compat/LrBot`。
  - 已知簡化：沒有分析建築出口／窄口與縮圈路線截擊（只依敵人移動向量推算與固定側翼偏移）；地雷丟在推算方向；小隊情報是內部分享（沒有畫面標點）；不主動撿地上物（踩到才撿）；不搭本模組的電梯方塊。
  - 追加（網路版本 43，含標點隊內編號、`MapPreviewPacket` 讓所有玩家切換預覽地圖、近戰打不破鐵欄杆，未編譯）：永久地圖標點 `core/MapMarks`＋`MapMarkSyncPacket`（大地圖左鍵／X）；AI 打玻璃抄近路（`AiPathfinder` 成本＋`MeleeGlassPacket.tryBreakGlassAtAim`）。
  - 追加（同日）：自製 A* 尋路 `AiPathfinder`（走、跳、落下、翻爬、梯子、門）＋`AiNavigator`；AI 翻爬走 `WallClimb.startServer`、位置由 `serverClimbPos` 推進；搜墓碑；偵測器經 `ScannerManager.readings`／`GlowManager.glowFor`。
  - 待使用者決定：AI 頭頂名條目前跟玩家一樣只有同隊看得到（敵人看不到）；競技模式有 AI 時 RP 照算；AI 加入時聊天欄會有「加入遊戲」訊息、佔伺服器人數上限。
- **v0.40.1（決賽圈 `11.5` 格＋邊界平滑移動＋容器替換背包＋HUD 面板收起與大地圖標題位置調整＋5 張地圖三層高密度升級與原地重建）**：
  - `BattleRoyaleMode.tick()` 縮圈時 10Hz 同步＋`ClientBRState.smoothCircle()` 逐幀線性插值驅動 `CircleRenderer`／`HUD`／`BigMapScreen`，消除邊界跳格；`Backpack.handleContainerClick()`＋`ContainerMenuMixin` 支援在其他容器內 Shift+點擊或游標點擊替換背包時將舊背包放回原容器。
  - `HudEditScreen` 支援側邊設定面板「收起／展開設定」；`BigMapScreen.renderMapTitle` 將地圖名稱（含「地圖預覽：xxx」）移至地圖左側顯示（極窄視窗自動退回安全截斷置放），避免與「HUD 設定」按鈕重疊。
  - 新增室內近距團隊地圖「黑曜地堡」：`ObsidianBunkerBlueprint`（85×14×65 雙層全室內、走道 3～4 格寬、高密度沙包／機櫃／貨櫃掩體、紅藍 3 出口、4 樓梯＋2F 天橋）＋`ArenaMapRegistry`（SavedData 切換 `default` 與自訂場地）＋`ArenaMapGenerator`＋`/pg arena map <generate|regen|list|select|tp|status|cancel>`，連動 `ArenaMode`／`TdmMode`／`DomMode`／`GkMode`；新增 `ObsidianBunkerBlueprintTest` 驗證 3D BFS 屏障封鎖與全圖連通性。
  - 新增 `MapRelightJob`（`ChunkSkyLightSources` + `ThreadedLevelLightEngine` 天空／方塊光照清空重傳並補送 `ClientboundLightUpdatePacket`）＋`/pg map relight [all|<id>|status|cancel]`，同時接入 `BRMapGenerator` 的 `RELIGHT` 階段與 `initializeLightSources()`，徹底解決 5 張新地圖地面殘留陰影問題。
  - `Circle.FINAL_RADIUS` 由 `7.5` 改為 `11.5` 格（並同步更新 `CircleCommand`/`CirclePreset`/`PGConfig` 說明）。
  - 新增 `admin/build/WildStructures.java`（8 種無木箱小型建築 `HOUSE`/`GAS_STATION`/`BUNKER`/`WAREHOUSE`/`MINKA`/`COTTAGE`/`ADOBE`/`ARCTIC_POD`＋4 種野區微據點 `CHECKPOINT`/`FIELD_CAMP`/`CONTAINER_YARD`/`RUIN_WALLS`），擴充 `BRMapLayout` 自動在大城區間填入小房區（帶支線小路）、微據點與密集樹林／岩脊／戰術矮牆掩體，並在 `BRMapGenerator` 加入 `/pg map generate regen` 原地重建機制。
  - 網路協定維持 `PGNetwork.VERSION="35"`（屬於 `small` 更新）；擴充 `BRMapLayoutTest` 驗證全部三層建築零重疊與數量密度。
- **v0.40.0（5 張主題大逃殺地圖生成＋大廳地圖預覽＋管理員右鍵傳送，已於 `4ab4c96` 發佈）**：
  - 新增 `BRMapPresets`、`BRMapLayout`、`BRMapGenerator` 與 `/pg map generate <list|all|status|cancel|preset>`：提供 `300 / 400 / 500 / 600 / 700` 五張主題分區密集建築群地圖（共 17/22/30/38/55 棟無木箱建築）、放射與環狀道路及跨河橋、野外戰術掩體、多座復活祭壇（5/7/9/11/13 座並寫入 `AltarLedger`）與自動 `MapRenderJob` 俯視圖；新增 `BRMapLayoutTest` 驗證零重疊與邊界/祭壇配置。
  - `MenuDataPacket.MapEntry` 擴充地圖中心／半徑，`MenuRequestPacket` 與 `LobbyManager` 在玩家進入大廳、開啟選單、切換大逃殺地圖或切回大逃殺模式時同步大逃殺地圖俯視圖（`MapImagePacket`）。
  - `MainMenuScreen` 於大廳大逃殺模式為所有玩家提供「預覽大逃殺地圖」入口；`BigMapScreen` 支援大廳預覽與管理員右鍵點擊任意位置開啟選單並透過 `MapTeleportPacket`（伺服器強制載入區塊＋高程安全檢查）傳送過去。
  - `PGNetwork.VERSION` 已升為 `"35"`（下次發佈需走 `big`）。
- **v0.39.0（室內物資點緊貼掩體＋8 大風格各新增 3 棟建築共 52 棟＋半磚平滑與平地等速，已於 `4c43820` 發佈）**：
  - `SlabRampShapes`＋`BlockCollisionMixin` 對生物將下半磚與相鄰上半磚／實心方塊高差接縫轉為 16 階／8 階平滑斜坡，`StairMovement` 擴充支援半磚斜坡 3D 等速補償與下階貼地。
  - `BuildingCanvas.finalizeLootNearCover()` 在定型時自動把開闊處物資點吸附到鄰近掩體旁並避開門洞；同時 8 個建築檔共調整既有走廊物資點並新增 24 棟建築（皆無木箱、無新增電梯、寬樓梯與多入口掩體）。
  - 已更新 `PGNetwork.VERSION` 為 `"34"`（`v0.39.0` `big`），並新增 `SlabRampShapesTest` 與 `BuildingCatalogTest`；尚未於真實客戶端／伺服器實測（見 `docs/TESTING.md` 的 `J1～J4`、`K1～K3`）。
- **v0.38.2（近戰破玻璃依各刀真實揮刀命中幀＋樓梯與平地 3D 等速＋攀爬放慢 100% 與方向取消＋決賽圈半徑 7.5 格，已於 `c0e5b97` 發佈）**：
  1. `mixin/MeleeGlassMixin.java` + `provinggrounds.mixins.json` + `compat/GunCompat.java`：新增 `@Pseudo` Mixin 掛勾 `CombatProperties.postAttack` 呼叫 `IMeleeWeapon.attack` 的瞬間，讓伺服器在每把 `lrtactical` 近戰武器各自真正的揮刀命中幀呼叫 `MeleeGlassPacket.tryBreakGlassAtAim`，自動完全遵循每把刀的拔刀時間、左／右鍵與連段揮刀延遲與冷卻。
  2. `network/MeleeGlassPacket.java` + `ui/ClientMeleeGlass.java`：`lrtactical` 近戰武器不再於滑鼠按下瞬間送包，也不再受 `COOLDOWN_LIGHT = 10` / `COOLDOWN_HEAVY = 14` 固定冷卻限制；封包格式與 `PGNetwork.VERSION = "33"` 維持不變（屬 `small` 更新），僅為非 `lrtactical` 近戰武器保留原本按鍵破玻璃後備路徑。
  3. `ui/StairMovement.java` + `mixin/StairMovementMixin.java`：移除寫死 `0.70` 減速，改為依玩家實際移動方向對 45° 斜坡量測腳底幾何坡度 `m = |dy| / 0.25`（0.5 格高腳底框避免矮天花板誤擋），套用 `1 / sqrt(1 + m^2)` 使 3D 實際移動速度在直上、直下、斜走、橫走與平地平台皆維持與平地 100% 相同，並補足 3D 距離至 `walkDist` 與下樓 `moveDist` 維持相同視野晃動與腳步聲節奏。
  4. `core/WallClimb.java` + `ui/ClientWallClimb.java` + `network/WallClimbPacket.java`：攀爬速度減慢 100%（`STOW_TICKS = 4`、`DURATION_TICKS = 18`，共 22 tick ≈ 1.1 秒，`TaczRedraw.expect` 延長至 `4000L`）；攀爬中偵測新按下後退／左／右鍵（或第 2 tick 起持續按後退）即朝該水平方向輕推取消攀爬，本地立即恢復動作與舉槍動畫，並透過 `WallClimbPacket.cancel()`（`yaw = NaN`，不改封包格式與版本 `33`）通知伺服器解除鎖定及同步所有客戶端。
  5. `modes/br/Circle.java` + `command/CircleCommand.java` + `config/PGConfig.java` + `modes/br/CirclePreset.java`：大逃殺決賽圈固定半徑 `Circle.FINAL_RADIUS` 由 `2.5` 格增加 5 格改為 `7.5` 格（直徑 15 格），並同步更新指令顯示與註解說明。
- **v0.38.0 已發佈（樓梯 45° 斜坡、柵欄石牆 1 格高、跳躍二段空白鍵翻爬零抖動與切刀演出，Gemini 實作）**：
  1. `core/StairRampShapes.java` + `mixin/BlockCollisionMixin.java`：雙端將所有正放樓梯（`Half.BOTTOM` 含直階與內／外轉角）改為 16 階（每階 0.0625 格）45° 平滑斜坡碰撞箱；並將 `#minecraft:fences`、`#minecraft:walls` 與關閉中 `#minecraft:fence_gates` 碰撞高度改為 1 格高可直接跳過。
  2. `core/WallClimb.java` + `ui/ClientWallClimb.java` + `mixin/StairMovementMixin.java` + `network/WallClimbPacket.java` + `network/WallClimbSyncPacket.java`：改為「跳躍浮空後再按空白鍵」即可攀爬前方 ±45° 內、頂面不高於自身頭頂的任意碰撞方塊；於 `LivingEntity.travel` HEAD 接管本地移動並取消伺服器每 tick `setPos` 回扯，徹底消除第一人稱視角抖動。
  3. 第一人稱與重新切刀／切槍：`ui/ClientWallClimb.java` 于 `RenderHandEvent` 先 2 tick 下收手持物品後改畫雙手前抓向下撐起手臂（`renderPlayerArm` `m_109346_`）；翻完透過 `ClientGunAim.triggerItemDraw`（`AnimateGeoItemRenderer.tryInit` + TACZ `draw`）重播 `lrtactical` 切刀與 `TACZ` 切槍動畫，並以 `MeleeDrawSpeed.restartDraw` 重置伺服器拔刀計時。
  4. 同步包含 `ActionLock` 動作鎖定、`EntityTurnMixin` 攀爬左右 ±45° 轉頭限制、`ItemInHandLayerMixin` 第三人稱空手、`Hitbox`＋`ProneAnimMixin`＋`HumanoidArmsMixin` 同步判定框，以及 `PGNetwork.VERSION = "33"`。
- **v0.37.0 已發佈（近戰右鍵破玻璃／鐵欄、柵欄石牆攀爬完善、跳傘優化與樓梯一致化，Gemini 實作，待正式客戶端實測 `G1～G6`）**：
  1. `ui/ClientMeleeGlass.java` + `network/MeleeGlassPacket.java`：支援近戰左／右鍵破壞玻璃、玻璃片與鐵欄杆（監聽 `InteractionKeyMappingTriggered` 與 `MouseButton.Pre` 防 `lrtactical` 攔截；右鍵冷卻 14 tick）。
  2. `core/WallClimb.java` + `network/WallClimbPacket.java` + `network/WallClimbSyncPacket.java` + `ui/ClientWallClimb.java` + `mixin/ItemInHandLayerMixin.java`：需視野面向牆面（±55° 內）才觸發攀爬；持物／持槍時先 3 tick 收起物品騰雙手再翻爬（第一／三人稱隱藏手持物品），爬完重播切換舉起與 TACZ draw 動畫；透過 `ActionLock` + `DownedEvents` + `ClientGunAim`／`GunCompat` 禁止開槍、攻擊、使用與中斷持續吃藥／換彈。
  3. `mixin/EntityTurnMixin.java` + `ui/ClientForgeEvents.java` + `ui/ClientSkydive.java`：在 `Entity.turn` 輸入層直接硬限攀爬左右 ±45° 與跳傘鞘翅抬頭角度，消除橡皮筋拉扯感。
  4. `ui/HUD.java` + `ui/HudLayout.java` + `ui/ParachuteRenderer.java` + `modes/BattleRoyaleMode.java` + `events/BREvents.java` + `special/NewSpecials.java` + `special/SpecialEvents.java`：拉高提示高度並清除飛機／自動開傘重複提示，雙腳落地當下雙端立即結束跳傘狀態並保留 12 tick 摔落傷害免疫。
  5. `core/Hitbox.java` + `mixin/ProneAnimMixin.java` + `mixin/HumanoidArmsMixin.java` + `PGNetwork.java`（VERSION `31` → `32`）：攀爬動畫與伺服器／`F3+B` Hitbox 完全同步。
  6. `ui/StairMovement.java` + `mixin/StairMovementMixin.java`：上、下樓梯水平速度降 30% 且不中斷疾跑，下樓梯自動貼地降階踩過每一格台階、維持上下一致的速度感。
- **v0.36.0 已發佈（大逃殺電梯戰術平衡＋8 大風格共 28 棟超大型無木箱高物資建築，Gemini 實作）**：
  1. `block/ElevatorEvents.java`：大逃殺進行中（非創造／旁觀）搭乘電梯需讀條 **1.8 秒**，兩層播放機械警示音與雲霧粒子，離開方塊或受 `LivingHurtEvent` 傷害立即中斷，到達後響鈴並冷卻 **6 秒**（大廳／創造／團隊模式維持即時傳送）。
  2. `BuildingStyle.java` + `BuildingPickerScreen.java` + `BuildingCatalog.java`：擴充為 **8 大風格**（2 列 × 4 欄分頁）、`MAX_UNDO = 8`、`PGNetwork.VERSION` 升為 `31`。
  3. 升級既有 4 風格（各補強掩體與物資點＋各新增 1 棟超大型：`mod_prison_fortress`、`ind_oil_refinery`、`jp_edo_street`、`sci_mech_bay`），並新建 `CivicBuildings.java`、`MedievalBuildings.java`、`DesertBuildings.java`、`MaritimeBuildings.java` 各 3 棟（合計 **28 棟**，每棟 **34～52 個物資點**，零木箱，僅 4 棟超高建築留單座電梯）。
- **v0.35.0 已發佈（建築生成修復、12 棟高物資大型無木箱建築、物資工具準星指向＋3D 預覽框，Gemini 實作）**：
  1. `admin/build/BuildingCanvas.java`：`finalizeShapes()` 改為兩輪 `Block.updateFromNeighbourShapes`（第二輪依 Y 由高到低排序）修復玻璃片／石牆／鐵欄／柵欄／樓梯轉角連接；新增 `staircaseZ`／`staircaseX` 讓最後一階精準與上層地板齊平；補地基深度擴為 16 格；新增無木箱室內掩體與照明輔助函式。
  2. `ModernBuildings.java`、`IndustrialBuildings.java`、`JapaneseBuildings.java`、`ScifiBuildings.java`：刪除舊 40 棟建築，重製 4 風格各 3 棟（共 12 棟，尺寸 `29×25×19`～`39×31×18`，每棟 **28～36 個物資點**）大型／超大型建築與豐富掩體內裝（零木箱／木桶）。
  3. `admin/AdminTools.java`、`admin/SpawnPointView.java`、`ui/SpawnPointRenderer.java`、`item/AdminToolItem.java`：`SPAWN_PLACER`／`SPAWN_REMOVER` 改為準星 16 格射線指向判定（防隔牆誤刪），手持自動顯示黃框，放置顯示綠／橘預覽框，刪除顯示紅鎖定放大框＋交叉線。
  4. `BuildingCatalog.java`、`BuildingStyle.java`、`ui/BuildingPickerScreen.java`、`PGNetwork.java`（VERSION `29` → `30`）：更新 12 棟註解／上限 `MAX_UNDO = 10`／舊 NBT 失效自動彈窗重選。
- **v0.34.0 已發佈（大逃殺建築生成工具與 4 風格共 40 棟建築，Gemini 實作）**：
  1. `admin/build/BuildingStyle.java` + `BuildingBlueprint.java` + `BuildingCanvas.java` + `BuildingCatalog.java`：支援 4 向旋轉、飛行對地（24 格）、斜坡往下補地基（12 格）、自動登記物資點到目前所在的 BR 地圖、最多 15 筆一鍵復原（還原方塊＋移除新增物資點）。
  2. `ModernBuildings.java`（10 棟）、`IndustrialBuildings.java`（10 棟）、`JapaneseBuildings.java`（10 棟）、`ScifiBuildings.java`（10 棟）：4 種風格共 40 棟命名建築。
  3. `item/AdminToolItem.java` + `command/PGCommand.java` + `network/BuildingPacket.java` + `PGNetwork.java`（VERSION 升為 `29`，下次發佈為 `big` → `v0.34.0`）：新增 `building_placer` 與 `building_undo` 工具物品與 `/pg build undo`。
  4. `ui/BuildingPickerScreen.java` + `ui/BuildingPreviewRenderer.java`＋圖示／模型／語系檔：4 風格分類選擇 UI 與手持 3D 青色佔地／金色正門預覽框。
- **v0.33.3 已發佈（分身藏 ID、UI 跳躍、站姿同步轉身、斷線無敵修復、佔點不噴裝、移除 C4、職業限撿與槍王丟槍，Gemini 實作，待正式客戶端實測）**：
  1. `special/client/DecoyRenderer.java` + `special/entity/DecoyEntity.java`：分身隱藏頭頂 ID（`shouldShowName = false`）。
  2. `ui/UiWalk.java`：開 UI 介面時一併接管跳躍鍵（`in.jumping = jump`）。
  3. `ui/ClientForgeEvents.java` + `core/Hitbox.java`：站立／蹲下／趴下全面同步 `yBodyRot` 與視角朝向（消除 45° 轉向延遲）。
  4. `core/DisconnectBodies.java` + `venue/VenueManager.java` + `events/PlayerEvents.java` + `modes/BattleRoyaleMode.java` + `modes/arena/ArenaMode.java`：修復斷線重連後無敵（迷你死鬥斷線不再清空場地紀錄且登入自動偵測場地；重連強制清 `invulnerable`／`abilities.invulnerable`／`spawnInvulnerableTime`／`ETHEREAL`／`protectUntil`；BR 回歸補齊 `GameManager.addPlayer` 與隊伍同步）。
  5. `modes/arena/DomMode.java` + `modes/arena/ArenaManager.java`：佔點死亡直接清空玩家背包並取消全部掉落物（不噴裝、不產墓碑）。
  6. `data/provinggrounds/arena/shop.json` + `assets/lrtactical/lang/zh_tw.json`：移除全部 C4。
  7. `modes/arena/ArenaClass.java` + `modes/arena/ArenaMode.java` + `modes/arena/ArenaManager.java`：團隊死鬥／佔點禁止拾取非本職業限定槍械。
  8. `assets/provinggrounds/lang/zh_tw.json` + `en_us.json`：「槍戰對決」改名為「槍王之王」。
  9. `modes/arena/GkMode.java` + `modes/arena/ArenaMode.java` + `modes/arena/ArenaManager.java`：槍王之王允許丟棄槍械並以 `pg_gk_owner` 鎖定僅限本人拾取，沒有武器滿 5 秒自動補發本階段武器並清除場上丟棄的槍。
- **v0.33.2 已發佈（蹲下 Hitbox、趴下手感、室內團隊精簡、護甲修復包／殘影／彈簧鞋、佔點冷卻與獨立定價，Gemini 實作，待正式客戶端實測）**：
  1. `core/Hitbox.java`：蹲下時補上 `-0.125f` Y 位移（對齊原版 `PlayerRenderer.getRenderOffset`），修復蹲下 Hitbox 整體偏高。
  2. `ui/ClientMovement.java` + `core/Footsteps.java` + `network/QuietWalkPacket.java` + `core/ProneManager.java`：趴下／倒地爬行時雙端禁止蹲下（`shiftKeyDown = false`）與靜走。
  3. `ui/ClientForgeEvents.java` + `core/ProneManager.java` + `config/PGConfig.java`：移除 0.5x 趴下動畫放慢（動畫時間減半，約 0.55 秒），冷卻預設改鍵名 `prone.cooldown_seconds_v2 = 0.5`（減半）。
  4. `special/DomGear.java` + `special/NewSpecials.java`：團隊模式（佔點選單、團隊死鬥隨機池、團隊死鬥賭徒釣竿掉落）排除 6 種不適合室內作戰的道具（三種重新跳傘、擬態、兩把雷神錘）。
  5. `special/SpecialType.java` + `special/SpecialUse.java` + `special/SpecialConfig.java` + `mixin/ItemStackMixin.java` + `events/ArmorEvents.java` + `ui/ClientForgeEvents.java` + 語系檔：殘影分身改為可用 2 次；護甲修復包新增耐久上限 +25%（不可疊加，`pg_dura_bonus`）；強化護甲修復包改為抗彈係數 +1.5%（不可疊加，`pg_bp_bonus`），並於防具提示顯示強化效果。
  6. `special/DomGear.java` + `modes/arena/ArenaConfig.java` + `modes/arena/ArenaMode.java` + `client/ClientDomGear.java` + `special/client/SpecialHotbar.java` + `ui/LoadoutScreen.java` + `ui/ShopScreen.java`：佔點模式特殊道具改為依強度冷卻回合（弱 1／中 2／強 3，以 NBT `pg_dom_cd` 同步顯示），並調降商店加價為 51 種道具各自獨立定價（弱 +2%～+8%、中 +8%～+16%、強 +18%～+28%，支援 `item_markup_overrides_v1` 單獨覆寫），網路協定維持 28（small 更新）。
  7. `special/SpecialType.java` + `special/SpecialUse.java` + `special/DomGear.java` + 語系檔：彈簧鞋改為可用 2 次（第 1 次 60% 衝刺強度、第 2 次 40% 強度），並讓佔點模式中所有 `twoUses()` 道具可同回合用 2 次；全部已通過 `gradlew build` 與 `gradlew runServer`（0 ERROR），已發佈為 `v0.33.2`。
- **v0.33.1 已發佈（趴下動畫重製與 Hitbox 全面對齊，Gemini 實作）**：
  1. `mixin/ProneAnimMixin.java`：接管陸地 `PlayerRenderer.setupRotations`（`m_7523_`），將貼地偏移（`Hitbox.PRONE_Y/Z`）移到 `RX(-90°)` 之前並套用 `proneEase` 平滑曲線，徹底消除插進地板問題。
  2. `core/Hitbox.java` 重寫為原版 `Matrix4f` 轉換鏈＋共用 `computeLimbPose()`：修正四肢走路擺動相反、支援 `swimAmount` 平滑過渡插值（`ProneManager` 伺服器端也同步 0.5x 過渡速度）、完整對齊手持物品／使用動作（舉盾／拉弓／弩／望遠鏡／長矛）／攻擊揮手／TACZ 持槍與開鏡（新增 `GunCompat.aimProgress`）／降落傘／陸地趴下爬行與趴下持槍。
  3. `mixin/HumanoidArmsMixin.java`（priority 1500）：陸地趴下時直接套用 `Hitbox.computeLimbPose()`，取代原版水中划水動作並保證畫面四肢與 Hitbox 100% 一致。
  4. `ui/ClientForgeEvents.java` + `core/ProneManager.java`：每 tick 與每渲染幀將趴下玩家的 `yBodyRot` 鎖定跟隨視角，消除 45° 轉向延遲。
  5. 網路版本維持 28；`gradlew build`、`gradlew runServer` 與 `release.ps1 -Level small`（v0.33.1）皆已通過，等待使用者實測 `TESTING.md` 的 `A1～A6`。
- **v0.33.0 已發佈（計畫書 10＋領域展開實體碰撞，Gemini 實作）**：詳細說明在 `docs/PLAN10.md`。
- **v0.32.0／v0.32.1 已發佈（計畫書 9＋熱修）**：詳細紀錄在 `docs/PLAN9.md`。
- **未發佈（下一版 v0.30.2）**：標點不被方塊擋住＋顯示在地圖、致盲珠速度 ×2、閃光盾耐久 50、強心劑自傷不擊退、距離減傷兩段、刀打玻璃要冷卻、墓碑重力、近戰傷害平衡（左鍵 20／右鍵 55）。說明在 `docs/NEXT_RELEASE_NOTES.md`，測試在 `docs/TESTING.md` 最上面 L1～L8。都已提交、建置與開發伺服器通過，還沒實測、還沒發佈（發佈前照規則問伺服器與客戶端關了沒）。
- **佔點特殊物品裝備（計畫書 8）已完成、未發佈**（eab405c）：佔點移除職業、自選三個（冷卻制）、商店一次性特殊物品、長按 5 特殊物品輪盤、佔點投擲物改長按 6、每回合冷卻歸零。強度表與做法在 `docs/PLAN8_DOM_SPECIALS.md` 最後；核心在 `special/DomGear.java`；網路版本 25。測試 D1～D11 在 `docs/TESTING.md` 最上面。建置與開發伺服器通過，**還沒在真正客戶端實測**。使用者說不確定怎麼設計比較好玩，設計是 Claude 決定的，回饋後可能要調。
- 這個對話（「電腦4.0」）做過的重點：計畫書 7 全部（v0.29.0）、標點（X，近戰改 Y）、防彈只算被打中部位（`mixin/ArmorAbsorbMixin`＋`events/ArmorEvents`，防彈率已減半）、一行匯入地圖（`/pg map import auto`）、移除跑酷方塊（`events/LegacyCleanup` 清排行榜）、子彈穿透方塊（改伺服器與客戶端 `tacz/immersive_ballistic/data/tacz/tags/blocks/bullet_ignore.json`，原檔備份 `C:\mcdatapackackupsullet_ignore_20261125`）、隊友一律藍色（`ui/ClientTeamColors`）、刀子距離 1.75（`events/MeleeReach`）、下拉選單（`ui/Dropdown`）。
- **計畫書 7（`docs/PLAN7.md`，使用者手機端寫的第七份）**：A1～A8、B、C1～C11、D、E、F、G 全部完成並提交，建置與開發伺服器啟動通過（**都還沒在真正客戶端、多人實測**）。每項的做法、與計畫書不同的地方都寫在 PLAN7.md 最後的「電腦端進度紀錄」。發佈說明 `docs/NEXT_RELEASE_NOTES.md`、測試步驟 `docs/TESTING.md` 最上面已寫好。網路版本 23。墓碑畫面沒有套用 A4 的位置設定（回報裡說明）。
- **計畫書 6（`docs/PLAN6.md`）**：A1～A21、B、C、D、E 全部完成並提交，建置與開發伺服器啟動通過（**都還沒在真正客戶端實測**）。發佈說明 `docs/NEXT_RELEASE_NOTES.md`、測試步驟 `docs/TESTING.md` 最上面已寫好。A22 已移除 variantbarrels（jar 在伺服器與客戶端的 mods-backup），v0.28.0 已發佈，等使用者實測回饋。
- v0.27.0 已發佈（比賽中調 HUD、子彈彈道、降落傘繩、圈外受傷聲、炸毀方塊開關、補品互換——互換已在計畫書 6 A2 拿掉）。
- **介面大小 3 重新排版＋HUD 自訂畫面**：已完成並提交（0b85849，屬於未發佈的 v0.26.0），建置與開發伺服器啟動都通過，**還沒在真正客戶端看過**。內容：`ui/ClientGuiScale`（固定介面大小 3，設定 `[gui] force_gui_scale_v1`）、`ui/HudLayout`（15 個 HUD 元件的位置／大小／開關，存 `config/provinggrounds-hud.json`）、`ui/HudEditScreen`（主選單首頁「HUD 介面設定」）、主選單／大廳／商店／選地圖重新排版。測試項目 UI-1～5、HE-1～7 在 `docs/TESTING.md` 最上面。等使用者測完回饋。
- **Spark 已移除**（2026-11-24，移到伺服器與客戶端的 mods-backup）。改裝 5 個優化模組：客戶端 Embeddium 0.3.31、ImmediatelyFast 1.5.5、Entity Culling 1.11.3、FerriteCore 6.0.1、ModernFix 5.27.91；伺服器只裝 FerriteCore、ModernFix（正式伺服器已實際開關一次正常）。使用者若回報畫面異常，先懷疑 Embeddium。FPS 報告分析：20% 在等 FPS 上限、地形繪製 33%、我們 HUD 6.5% 已改 drawManaged。
- 已完成（未發佈 v0.26.0）：電梯方塊（block/ElevatorEvents）、準星 65%＋黑框（TACZ 準星改 EMPTY）、拔刀動畫播完才加速（events/MeleeDrawSpeed）。
- **三個第三方資料包**（armored elytra、custom villager shops、elevators，在伺服器 `world/datapacks/`）每 tick 搜尋實體，佔伺服器 22.9%，建議移除，**還沒問使用者**。
- 未做：掉線分身（H1）、大逃殺掉線保留、團隊模式倒地開關、擊殺的穿牆樣式、大逃殺戰績面板。
