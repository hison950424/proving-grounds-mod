# 交接文件（精簡版，上限 150 行）
> 最後更新：2026-12-25　目前版本：**0.73.1**（1.20.1 Forge 47.3.0＋TaCZ 1.1.8＋LR Tactical 0.4.3）
- **0.73.1（最新，待測）**：使用者決定：單人 AI 不一律對正面敵人開火（維持受傷、貼臉 12 格內、背對、有掩體才開），決賽圈忍耐保留（已依場上隊伍數 ≥3 判斷）。`AiArbitrator.engage` 獨狼不開火時，看得到敵人又沒掩體就 `moveToCover`，不站著當靶（記錄在 noFire 原因）。階段 4（換掉 M67）使用者要先測試，暫不做。
- **0.73.0（最新，待測）**：三份計畫書一次實作。①計畫書 45：背包左鍵單擊補品／電池／核心＝換到第 4 格並自動開始使用（背包不關，`ui/ClientPackUse` 等手上拿到才 useItem，最多等 20 tick）、投擲物單擊換到第 5 格；這三類不再雙擊搬運；讀條中再點同物品取消；使用中的列畫進度條與剩餘秒數；丟棄視窗改水平拉桿（右鍵或拖出背包，總數>1 才開）。lrtactical 醫療品關背包後是否中斷要實測。②計畫書 43：AI 開闊地發呆——`AiCombat.noFireSummary` 記最後沒開槍原因（ai_debug 詳細資料），`[battle_royale.ai] logIdleInCombat`（預設關）40 tick 沒開槍沒移動寫日誌；`AiPro.tickDiscipline` 被子彈掠過即解除、忍耐前先找掩體；`openHide` 掩體搜尋中不再蹲原地（橫移，超過 20 tick 後退）。待使用者確認：單人 AI 是否一律對正面敵人開火、決賽圈忍耐是否保留（`final_circle_discipline`）；`AiArbitrator.engage` 的單人限制這次沒改。③計畫書 44 階段 1～3：自製 `provinggrounds:frag_grenade`（`item/GrenadeItem` 基底＋`FragGrenadeItem`＋`GrenadeEntity`，數值照 M67，素材由 `tools/make_frag_grenade_assets.py` 原創合成，AI 已接入）；階段 4（掉落表／商店／職業／PGConfig 預設清單換用）未做，等使用者實測，場上 M67 照舊。創造分頁可拿。
- **0.72.17（最新，待測）**：音效去重低音＋受傷指示統一。自己受傷只用一種音（`body/hit_self`，有護甲也是），不再播 `armor/hit_self`；爆甲音保留（自己：疊兩份 `break_self`，拿掉原版盾牌破裂層與低頻衝擊；打爆敵人：`shield_break`）；打中敵人護甲 `armor/hit_enemy` 本來就是高頻，保留。`tools/make_body_hit_sounds.py`、`make_armor_break_sounds.py` 改成 1.5～9 kHz 無低頻。畫面：方向指示器有護甲也一律紅色；`EvoShieldSystem` 爆甲時 pulse 加 8，`ClientArmorState` 收到 8 才用護甲顏色畫整圈邊框（1 秒），一般護盾受擊是紅色邊框。
- **0.72.16（最新，待測）**：毒圈（圈外）傷害不再打斷祭壇讀條：`BattleRoyaleMode.onDamaged` 對 `OUTSIDE_BORDER` 不呼叫 `interruptOnHit`（這裡原本會清 altarTicks 與取消自救）；其他傷害照舊打斷。連帶：圈外受傷也不取消自救。AI 的祭壇判斷（AiBrain 用自己的受擊紀錄）沒動。
- **0.72.15（最新，待測）**：打中身體音檔重做：`tools/make_body_hit_sounds.py <ffmpeg 絕對路徑>` 合成 body/hit_self.ogg（自己被打：中頻啪＋肉質撞擊）與 body/hit_enemy.ogg（打中敵人：乾脆雙音嗒），能量 1.5～4 kHz（原本只有低頻悶響被槍聲蓋掉）、tanh 軟削波、峰值 0.97、單聲道；`EvoShieldSystem.playHitSounds` 音量 0.65→0.9。方向感沿用 hurtOrigin。沒聽過成品，請實測。
- **0.72.14（最新，待測）**：在原版樹葉裡跳不高：`LeavesEvents` 用 `makeStuckInBlock`，原版會在移動後把速度歸零，起跳速度被吃掉。改成只縮水平速度（×0.99）並限制下降速度 -0.15，垂直上升不動。鬼打牆樹葉是整格實心擋人，沒有身處其中的情況，不受影響。樹葉不能攀爬／窺探的 0.68.1 行為沒動。
- **0.72.13（最新，待測）**：硫酸雨（`ClientZones.onAcidRain`）雨絲材質捲動方向反了（v 加 ft＝往上飄），改成減並用整數圈數（-2/秒）才接得上循環；自己頭上有遮蔽就整個不畫，窗外高於鏡頭 2 格的欄也不畫。伺服器傷害本來就要 `canSeeSky` 才扣，沒動。
- **0.72.12（最新，待測）**：倒地也能用 4～9 長按輪盤（`ClientWheel.allowed` 加入 SELF_DOWNED）；選取走既有 `WheelSelectPacket`，伺服器本來就沒擋倒地。倒地不能「使用」物品的規則（`DownedEvents.onUseItemTick` 等）沒動。
- **0.72.11（最新，待測）**：槍上已裝的配件可以拖移：`PackScreen` 在配件格按下記 `dragBox`，放開時：沒移動＝拆下（舊行為）；拖到另一把槍或其配件格＝`MoveAttachmentPacket`（伺服器：兩把都要是自己的槍、雙方都裝得上才換，目標部位已有配件就交換；失敗提示並還原）；拖回背包欄＝拆下。PGNetwork VERSION 升 m17。
- **0.72.10（最新，待測）**：爆甲音檔重做：`tools/make_armor_break_sounds.py`（py tools/make_armor_break_sounds.py <ffmpeg 絕對路徑>）合成 armor/break_self.ogg（自己：玻璃爆裂＋金屬脆響＋低頻衝擊＋往下掉的裂）與 armor/shield_break.ogg（打爆敵人：更亮的高音「叮」＋碎片＋往上衝閃光），能量集中 2～9 kHz、tanh 軟削波、峰值 0.97、RMS 約 0.4（舊 hit_self 約 0.17）、單聲道。程式端：兩份模組音效＋原版盾破降到 0.6（自己）、攻擊者拿掉原版層；sounds.json shield_break 音量 1.0。沒聽過成品，請實測。
- **0.72.9（最新，待測）**：背包合併列右鍵丟棄只丟一組（該物品一個堆疊上限量，不足一組丟剩下的），其餘留在背包（`PackScreen.mouseClicked`）；Shift＋右鍵選數量照舊。
- **0.72.8（最新，待測）**：隊友站著不動卻一直有腳步聲（使用者：從隊友方向、平地會、樓梯不會）。推測根因：伺服器替隊友／AI 發 `TacticalStepPacket`，只看累積步距，原地來回抖動（AI 卡住來回、位置被拉扯）的累積也算。`Footsteps.play` 伺服器端新增「距上次出聲位置的淨水平位移要 ≥0.4 格」。偵錯：啟動參數 `-Dpg.footstepDebug=true` 會把每次發聲／擋下記到日誌（名字、是否 AI、步距、位置）。
- **0.72.7（最新，待測）**：背包撿進背包：`HotbarRules.insert` 本來就會把不更高級的背包當一般物品帶著，但 `Backpack.handleContainerClick` 對箱子／墓碑／附近清單裡的背包 Shift+點一律強制換裝（舊的丟回容器），所以撿不進背包。現在 PackMenu 或不比身上高級的背包直接走一般撿取（放進背包格）；更高級的在一般箱子仍是換裝。使用者的意思是我的推測，待實測。
- **0.72.6（最新，待測）**：戰術拋繩梯（rope_ladder，使用者說的「戰術樓梯」）頂端比牆頂高一格：`RopeLadderBlock.raiseAnchor` 往上提時用了 `hasAnchorSupport`，它也接受「背後下一格有牆」，所以牆頂上方那格仍被當成可掛；改成只認同層背後有牆或正上方有天花板。直接命中時的 `hasAnchorSupport` 不變（窗沿、屋簷照舊）。這是推測的原因，待實測。
- **0.72.5（最新，待測）**：敵隊復活牌看不到也撿不到：`BattleRoyaleMode.isForeignCard`（伺服器，比對牌上死者與撿者是否同隊）→ `NearbyOpen.scanGround` 不列入、`ManualPickup.tryPickup` 擋掉；客戶端 `ClientGroundItems.foreignCard`（死者名字不是自己或隊友）→ 準心目標與名稱提示略過、`ItemEntityScaleMixin` 把模型縮到幾乎看不見。隊友的牌照舊。
- **0.72.4（最新，待測）**：放進箱子有聲音：`ContainerMenuMixin` 比對點擊前後「身上＋游標」總數變少（排除丟出畫面外與 THROW）→ `PickupSound.playPut`（原版展示框放入音，別人 1.0 音量約 16 格有方向、自己 0.3，同 tick 一次）。AI 目前不會把東西放進箱子（只丟地上），所以沒有 AI 放入的聲音；進化核心本來就在補品輪盤與其他物品輪盤（healing 標籤）。
- **0.72.3（最新，待測）**：蹬牆跳後卡攀爬姿勢：根因＝`startWallJumpServer` 只清伺服器的 SERVER_ACTIVE，只廣播 KIND_WALL_JUMP 同步，客戶端 `applyClientSync` 沒清掉該實體的攀爬／窺探狀態（窺探最久 100 tick 才自己過期）；也可能被伺服器晚到的舊攀爬同步在本地重建。修法：收到蹬牆跳同步時清非本地殘留；本地蹬牆跳動畫期間忽略舊同步；自己的非本地狀態著地即清（`tickRemoteClients`）。站著有腳步聲：沒找到確切來源，客戶端 `Footsteps.play` 補上跟伺服器一樣的水平步距檢查（`clientLastStepWalk`，站著不動不出聲）。
- **0.72.2（最新，待測）**：6～9 輪盤無法換物品：靜態查流程（客戶端 `ClientWheel`→`WheelSelectPacket`→`HotbarRules.wheelSelect`）沒有錯誤，唯一明確的問題是 `wheelOther` 只收 Kind.OTHER／SHIELD，而補品、護甲電池（HEALING 標籤）、進化核心、投擲物、近戰都被排除，BR 裡可選的東西幾乎是空的。改成只排除槍、背包、特殊道具、配件、彈藥、護甲。若仍不能換，請使用者說明輪盤有沒有打開、列了什麼。
- **0.72.1（最新，待測）**：①AI 開箱不再播 BARREL_OPEN（`AiLoot`）；真人開箱本來就無聲，若仍有聲音需要使用者描述情境。②拿東西的聲音：`PickupSound.play` 改成別人聽得到（音量 1.0、約 16 格、有方向），自己維持 0.2；AI 從箱子、地面拿也會播（`AiLoot.insert`／地面撿取）；玩家手動撿地上物品（`ManualPickup`）改靜音原版聲、走 PickupSound。
- **0.72.0（最新，待實測看版面）**：`GuideBookScreen` 圖文教學重寫為 10 章：新增「2. 身法教學」（攀爬窺探／貼牆滑行蹬牆跳／飛撲與空中操控／繩梯，數值取自 `WallMovementMath`）與「4. 背包與物資介面」（三欄、容量、拖曳丟棄、黃框提示）；快捷欄 4～9 輪盤、AI 四級強度、倒地、護盾（30/45/60/75、核心、電池）全部更新；道具圖鑑特殊道具本來就動態讀 `SpecialType`（113 種），新增電池 2 種、進化核心、繩梯條目，更新背包容量與互動鍵說法。沒進遊戲看過文字是否超出卡片，章節多了要確認左欄捲動。
- **0.71.7（最新，待測）**：進化護甲各級護盾 +15：T1 15→30、T2 30→45、T3 45→60、T4 60→75（全身一池，只存在胸甲，頭腿靴本來就是 0，所以沒有分部位數值）。改 `EvoShieldSystem.Tier` 與測試。已穿的舊護甲只是上限變高，目前護盾量不補。若使用者其實是想要「全套合計 +15」，改回 15/30/45/60 再各加 15 即同，要改的是別的意思就再問。
- **0.71.6（最新，待測）**：`ItemEntityScaleMixin` 地上模型：背包、所有護甲、降落傘、擊退盾縮到 0.35 倍（槍 0.5、配件與近戰 0.6 不變，其他 1.0）。撿取框沿用 0.70.10 的放寬判定。其他偏大的物品要實測後再指名。
- **0.71.4＋0.71.5（最新，待測；一起發佈為 0.71.5）**：①倒地可開背包：`DownedEvents.onOpenContainer` 對倒地者的 `PackMenu` 放行（斗篷中仍關）；`NearbyOpen.scanBlocks／scanGround` 倒地回空，所以只能整理與丟棄、不能搜箱撿東西。丟棄鍵（`onToss`）與畫面外點擊丟棄原本就放行，沒找到擋住的程式，待實測。②倒地移動速度 2 倍：設定改 `speed_penalty_v4` 預設 -0.2（原 0.4＝剩 60%，改成 120%）；若趴姿另有減速，實際倍率可能不到 2 倍。
- **0.71.3（最新，待測）**：`PackScreen.drawHints` 最後一輪畫 2 格粗黃框（z+200，不被相鄰列蓋掉）：停在槍或配件上本身亮黃框；停在槍上→清單裡裝得上的配件亮黃框；停在或拖著配件→裝得上的槍與對應配件格亮黃框。0.70.4 的舊細框在第一輪畫，疑似被蓋住或太淡，沒有靜態可確認的 bug，待實測。
- **0.71.2（最新，待測）**：爆甲提示音加強（`EvoShieldSystem.playHitSounds`）：自己爆甲＝模組音效兩份（音調略不同）＋原版盾牌破裂；打爆敵人護甲同樣三層，音量拉到 1.0。保留 0.71.1 的方向感（自己那邊）。若還不夠明顯可能要換音檔。
- **0.71.1（最新，待測）**：自己受擊音（護甲、爆甲、血肉）原本放在自己身上所以沒有方向；`EvoShieldSystem.hurtOrigin` 改放在傷害來源方向 2.5 格處（`playLoud(target, at, …)`，來源位置取 `getSourcePosition` 或攻擊者位置，沒有來源才放自己身上）。打中敵人的提示音不變。
- **0.71.0（最新，待測）**：①背包畫面（`PackScreen`）同種可堆疊物品合併成一列顯示總數（`merged`，不可堆疊各一列；雙擊、拖曳移動整組）；右鍵丟整組，Shift＋右鍵開數量視窗（`DropAmountPacket`，PGNetwork VERSION m16，伺服器端 `dropAtFeet`）。②拖到 6～9 格失效：移除 0.70.7 加的客戶端限制（只有輪盤限 `wheelOther`，拖曳放任何伺服器規則允許的物品）。③AI：`AiCombat.suppress` 看不到人時不再往推算位置射擊，只朝最後看到位置補射（30 tick 內、隔 5 tick），分享或粗略情報不開槍。子彈曳光穿牆顯示沒查出原因（疑為 TACZ 客戶端子彈在伺服器移除前繼續飛，彈速×2 更明顯），待實測回報。
- **0.70.12（最新，待測）**：`tools/deploy.ps1` 打包單一模組 zip 後，刪除桌面上其他版本的 `provinggrounds-數字.數字.數字.zip`（`Remove-OldModZips`，只認這個檔名格式，不碰其他檔案）；整包 zip 本來就是同名覆蓋。已用暫存資料夾的假檔案驗證刪除邏輯，沒有執行部署。
- **0.70.11（最新，待測）**：背包的箱子與墓碑改即時綁定：`PackMenu` 固定 6 個動態欄位（`DynContainer`，54 格）＋地面物品；每 tick `refreshBlocks` 用 `NearbyOpen.scanBlocks` 掃：走近的真箱子或真墓碑綁進空欄位並開蓋，超過 5.5 格解開並關蓋（欄位類型用 DataSlot `kind` 同步，客戶端依此顯示標題）。同時最多 6 個箱子，墓碑名字不再顯示。0.70.8 的逐組關閉機制被取代。
- **0.70.10（最新，待測）**：①附近清單即時更新：地面物品群組常駐（`PackMenu.GroundContainer.CAP`＝48，每 tick `NearbyOpen.scanGround` 重掃，已在清單的留原格不跳位置），開著背包丟東西立刻出現；新走近的箱子仍不會中途加入。②左欄用整個高度（`visibleRowsA`）。③地上掉落物大小統一：新 mixin `ItemEntityScaleMixin`（槍 0.5、配件與近戰 0.6，其他 1.0，數值待實測調）。④準心判定框加大（0.45／0.35），看到模型任何位置就顯示名稱可撿。
- **0.70.9（最新，待測）**：背包畫面全螢幕（`PackScreen`）：整個畫面蓋半透明深色底（0x99060A12），版面仍用設計座標 558×224，依視窗大小整體縮放（`fitScale`，0.5～2.6 倍）並置中，滑鼠座標與提示都換算；面板底色更深（0xC0）、底下常駐操作說明。待測：各 GUI 縮放與解析度下有沒有超出或模糊、提示位置、拖曳準不準。
- **0.70.8（最新，待測）**：修 0.70.3：離箱子太遠不再關整個背包，改成逐組處理（`PackMenu.broadcastChanges`）：超過 5.5 格那一組的物品從左側清單消失、不能拿放、箱蓋關上；走回 4.5 格內再開蓋、物品回來。畫面中途走近的新箱子不會加入（格子數在開畫面時定死，要重開背包）。
- **0.70.7（最新，待測）**：背包畫面左二欄底部新增快捷欄 6～9 四格（`PackScreen` 的方格，拖雜項進去；非雜項客戶端先擋並提示，規則同 `HotbarRules.wheelOther`），6～9 不再列在背包清單裡；停在清單物品上按 6～9 本來就是原版數字鍵 SWAP（`hoveredSlot`），伺服器規則把關。撿到自動填入沒做。
- **0.70.6（最新，待測）**：快捷欄 6～9 長按開「其他物品」輪盤（`ClientWheel` 擴成第 4～9 格，`predOf`；收集 `HotbarRules.wheelOther`＝雜項與擊退盾，排除槍、近戰、補品、投擲物、配件、彈藥、防具、背包、特殊道具）；選好由 `WheelSelectPacket` 搬到被按的那一格（`HotbarRules.wheelSelect` 檢查原格放得回去）。輪盤沒有可選物品時不開（照原版選格）。
- **0.70.5（最新，待測）**：對物資箱或真墓碑直接按使用鍵，大逃殺內也走 `NearbyOpen.tryOpen` 開新背包畫面（其他模式仍開原本的箱子畫面）；假墓碑與假箱的陷阱不變。注意：`NearbyOpen` 的 aim 判斷在假墓碑上會再呼叫 use，不會遞迴到真墓碑路徑。
- **0.70.4（最新，待測）**：背包畫面滑鼠停在有東西的格子上會發光（`PackScreen.glow`）：槍與配件是金色邊框加亮光，其他物品白色邊框；配件格（可裝的部位）停上去也發光。
- **0.70.3（最新，待測）**：開背包時範圍內箱子與墓碑本來就會開蓋（`startOpen` 改 `OPEN` 方塊狀態，所有人看得到）；新增離箱子或墓碑超過 5.5 格就自動關閉整個背包畫面（`PackMenu.anchors`／`stillValid`，箱蓋隨 `stopOpen` 關上）；移除關箱的 BARREL_CLOSE 聲音（使用者要求開關背包無聲）。不是逐個箱子關：只要其中一個走遠，整個畫面關閉。開背包時角色仍可移動。
- **0.70.2（最新，待測）**：背包畫面特殊道具格從角色旁移到右下、近戰旁邊（原 PUBG 投擲物欄位置），角色旁不再重複；不做手槍欄，投擲物照舊用輪盤與背包清單（使用者同意）。
- **0.70.1（最新，待測）**：背包畫面照使用者的 PUBG 截圖對齊：角色左側由上到下＝頭盔、背包、防彈背心；右側＝特殊道具在上、護腿與靴子在下；右欄主武器 1、2 是高格（圖示放大 2 倍）下方一排配件格，近戰在最下。與截圖不同：沒有腰帶與裝飾物欄、沒有小槍 3（本模組快捷欄 3 是近戰）、沒有投擲物專用欄（投擲物在背包清單）、沒有排序按鈕、主槍 1、2 對換仍用拖曳到另一格。
- **0.70.0（最新，待測）**：背包畫面改 PUBG 版面（`PackScreen` 寬 520，半透明、不變暗背景、不暫停）：附近｜背包｜中央（角色預覽＋頭胸腿腳、背包、特殊方格＋容量條）｜右側武器（主武器 1、2 各帶一排 6 個配件格，近戰在下）。配件格直接顯示已裝配件，拖配件到槍或格子裝上、點格子拆下。`NearbyOpen` 附近什麼都沒有也開這個畫面（大逃殺內）。與 PUBG 不同：非大逃殺模式仍是原版物品欄；沒有 3D 配件預覽、沒有重量／子彈分欄、沒有拖曳預覽動畫。待測：角色預覽位置、版面在小解析度會不會超出、配件格拖曳。
- **0.69.0（最新，待測）**：①背包畫面第四欄「配件」：滑過或點到槍就顯示該槍可裝的部位（`allowAttachmentType`），拖配件到槍或配件欄裝上（先檢查 `canAttach`，換下的舊配件放回原格），點配件欄拆下放進背包（`DetachAttachmentPacket`，VERSION m15）。②墓碑併入附近清單（`NearbyOpen` 組「○○ 的墓碑」；不再走 `TombstoneMenu` 的整套換甲補滿規則，待測是否影響）。③觀戰背包畫面換深色風格。④分類擊殺時間：查證後 main 本來就有（`GunBalance`＋[gun_balance] rifle_ttk_v3 1.5／smg_ttk_v3 1.3／mg_ttk_v3 1.55／pistol 2.6／auto 2.2），沒有改動。⑤AI：搜索架槍時敵人看不到且 8 格外，附近有掩體先進掩體再架槍（`AiArbitrator.search`）；扶人讀條掃視 0.55.5 已有，沒改。
- **0.68.3（最新，待測）**：開背包或箱子不再有聲音（移除 `NearbyOpen` 與 `CrateBlock.use` 的 `BARREL_OPEN`），改成只有拿到東西才有原版撿取聲：`modes/br/PickupSound`；容器點擊前後比較身上物品總數（`ContainerMenuMixin`），BR 規則的 Shift 移動在 `HotbarRules.quickMove`；地面撿取本來就走 `take()` 的原版聲音。同 tick 只播一次。待測：開箱靜音、雙擊或拖曳拿箱子與地面物品有聲、丟東西與換位置沒聲。
- **0.68.2（最新，待測）**：冰凍彈與溜冰鞋不加速：客戶端滑行邏輯（`ClientPlan9Specials` 溜冰鞋段）與移植前逐行相同，靜態讀不出根因，推測是 `horizontalCollision` 在樓梯、半磚、擦邊時誤亮，每 tick 把滑行歸零。改成「旗標亮著且水平速度被吃掉七成以上」才算撞牆。特殊道具逐一比對：移植前（feat/upgrade-mc26）與現在的數值常數（時間、半徑、傷害）完全一致，無差異。待測：溜冰鞋與冰凍彈能否線性加速到 1.45、撞牆受傷是否照舊；若仍不加速請提供該場景（地形、是否上樓梯），再加日誌。
- **0.68.1（最新，待測）**：樹葉（原版與迷宮）不能攀爬與窺探：`WallClimb.isLeaf`，在翻越／窺探／爬的偵測入口（`detectLedgeWithTolerance`、`computePeekAtSample` 等四處）看到樹葉就回 null。我把「窺探」理解為趴在牆頂邊緣探頭看；蹬牆跳與滑牆沒有改。待測：站在樹葉旁跳起不會掛上去也不會探頭。
- **0.68.0（最新，待測）**：計劃書 34 背包新介面（仿 PUBG）。按背包鍵（BR 中）→ `NearbyOpen` 把 4.5 格內看得到的**所有物資箱＋地上掉落物**合成 `block/PackMenu`（格子 0～26 主背包、27～35 快捷欄、36～39 防具、40 副手、41 背包欄、42 特殊欄、43～ 附近各群組；座標都在畫面外），準心指墓碑或假箱照舊走 `use`，附近只有墓碑開最近的；畫面 `ui/PackScreen`：左＝附近清單、中＝背包清單、右＝裝備（防具、主武器 1／2、近戰、背包、特殊）與容量條；拖曳整列到另一欄／裝備格、雙擊移動、右鍵丟棄、拖出視窗丟棄、滾輪捲動、懸停原版提示、數字鍵照原版。操作都是一般 `clicked`（PICKUP／QUICK_MOVE），HotbarRules 與容量照舊生效；地面格只能拿不能放（`PackMenu.GroundContainer`）。容量基底改 250（250／400／550／700）。`PGBlocks.PACK_MENU`、`ClientModEvents` 註冊畫面。**沒做**：配件拖到槍上與拆配件、畫面內拖曳排序、墓碑併入清單（墓碑仍用舊畫面）、觀戰畫面換風格、重量表進設定檔。待測：多個箱子一起列、地面物品拿取、拖到武器欄被規則拒絕時是否放回、雙擊與拖曳判定、大小視窗與 GUI 縮放 4 時排版、開箱音效。
- **0.67.1（最新，待測）**：計劃書 01 收尾——有窗的門與活板門只有窗洞可穿透：`core/DoorHoles`（洞位置由原版貼圖透明像素逐格比對產生，橡木、鐵、叢林、金合歡、竹、櫻花、緋紅、扭曲、紅樹等；樺木、雲杉、深色橡木沒有透明窗洞維持實心；模組門不處理），接在 `BulletShapes.shape` 最後；門板外框取方塊本身的碰撞形狀，鐵門與鐵活板門本體照舊打不壞。限制：貼圖左右鏡像未處理（只有扭曲木活板門不對稱，差一兩像素）；AI 視線仍把門當實心。待測：隔窗洞開槍穿過、打門板實心處被擋、門開關與四個朝向。
- **0.67.0（最新，全部待測；計劃書 01 之外的剩餘計劃書一次做完，與 0.66.x 同一次發佈）**：(1) 中彈不再彈起：`mixin/EntityMarkHurtMixin`（`markHurt`／`m_5834_` HEAD 取消，只對 ServerPlayer、`BulletHitEvents.noKnockback()` 且非 `isAllowed`）；AI 受傷後不閃身跳（`AiMicro`）。(2) 旁觀切換：`SpectateCyclePacket`＋`BattleRoyaleMode.cycleSpectate`＋`events/SpectateFollow`，`]` 下一位、`[` 上一位；競技參賽旁觀者只能看隊友。(3) 防爆：`DeployedStructures.shielded(level, 爆點, 目標)`——雷神錘、地雷、炸彈包被道具方塊（碉堡、掩體…）擋住時不受傷不被推。(4) 鬼打牆燒毀：`DeployedStructures.ignite`（每 6 tick 擴散到相鄰迷宮樹葉，燒掉即移除），火焰鑽頭、燃燒地雷、龍息彈、火牆會呼叫。(5) 結算面板第二期：個人頁點欄位標題排序（名次／擊殺／傷害／MVP 分）、MVP 卡片顯示分數構成、競技顯示 RP 變化（`MatchResult.Row` 加 `ranked`、`rp`）。(6) 玻璃與玻璃片被子彈穿過並打破（`GlassEvents.pierceGlass`，在 `TaczBlockShapeMixin` 內，爆炸彈也穿過；鐵柵欄與穿透戰術玻璃不算；不允許破壞的地方維持原狀）。(7) 容量制背包（計劃書 34 階段 1、2）：`modes/br/Capacity`（150＋150×等級，重量表在 `weightOf`）、`HotbarRules.insert` 只放得下的部分、`violations` 加超重量使點擊還原、`Backpack.locked` 一律 false（27 格全開）、`AiLoot.hasRoom` 看容量、各畫面右上角容量字、`ui/CapacityTooltip`；按背包鍵（BR 中）先送 `OpenNearbyPacket`，`events/NearbyOpen` 找準心或 4.5 格內看得到的箱子／墓碑直接開，沒有才回 `OpenInventoryPacket` 開物品欄。連線版本 `0.44.0-m14`。**沒做**：01 的門與活板門窗洞（要逐門窗洞位置，卡在需要使用者提供或同意用貼圖比對）；34 的新畫面、拖曳、地面清單（階段 3～6）；27 的樹葉腳步聲、逐 tick 破壞上限。待測：啟動日誌 Mixin 有沒有對不上（`EntityMarkHurtMixin`、`TaczBlockShapeMixin`）；子彈穿玻璃後後方的人能否命中；超重撿取與箱子拿取；按背包鍵開箱延遲；容量表數值手感。
- **0.66.1（最新，待測；與 0.66.0 同一次發佈）**：計劃書 42 槍械有效距離：所有非狙擊／爆炸性的槍不限射程（`TaczRangeScaler`：子彈最多存活 200 tick），傷害改線性遞減（`GunBalance.ourFalloff／linearFalloff`，設定鍵 `*_falloff_*_v3`）：霰彈 10→30 格最低 15%、手槍 20→60／40%、衝鋒槍 30→80／45%、步槍 50→150／60%、機槍 60→160／60%（`gun_balance` 設定，機槍與手槍各自一組）；AI 躲狙用的有效射程 `AiAntiSniper.effectiveRange` 改依槍種（霰彈 25、手槍 50、衝鋒槍 70、步槍 120、機槍 140）。其他 AI 開火距離判斷沒逐一檢查。待測：各槍種 10／30／60／150／250 格傷害、遠距子彈不憑空消失、AI 不在遠距離空放。
- 0.66.0（全部待測；計劃書 32～42 一次做完，34 沒做）**：36 電池與核心的讀條／完成粒子全拿掉（只剩聲音）；39 進化門檻 150／450／900；35 `AiItems.isMedical` 排除核心（核心不再被當回血藥、不計醫療品數量、不被送給隊友），只想讀核心而記得有敵人時不讀；41 畫面邊框（`ClientArmorState` 邊框狀態＋`DamageIndicator.renderBorder`：護盾吃傷害＝階級色 0.4 秒、沒護盾＝紅、電池／核心完成 0.8 秒、升級 1.2 秒；圈外不亮；設定 `screen_border_enabled／opacity`），方向長條 100（消音器 220）並用同色，`ArmorShieldSyncPacket` 多 `pulse` 欄，連線版本 `0.44.0-m12`；40 第一人稱（`ClientForgeEvents.onRenderHand`，核心也有、舉高轉一圈、按壓 0.10、最後 0.5 秒一推）與第三人稱（`HumanoidArmsMixin`）動畫加大；33 `InteractEvents.holdsConsumable`（主手醫療／投擲物／拋繩梯右鍵不互動，F 照常）；32 `AttachmentStrip`（`ContainerMenuMixin` 前後比對非玩家欄格，新出現的槍拆配件還身上，`GunAdapter.removeAttachments` 用 TACZ `IGun.unloadAttachment`；容器內的槍不能右鍵改裝）；37 六種受擊音（`tools/make_hit_sounds.py` 合成，`EvoShieldSystem.playHitSounds`，同 tick 每人每種一次；自己被子彈／近戰／爆炸打到時 `ClientSounds` 關掉原版 `entity.player.hurt`）；38 `ManualPickup`（真人自動撿取事件最高優先度取消；`PickupItemPacket`→伺服器檢查距離（方塊互動距離＋0.75）與視線後 `playerTouch`；復活牌、AI、創造、旁觀不受影響）、`FlatItemRenderer` 平躺繪製（用 FIXED 顯示模式，TACZ 槍畫出來的樣子沒驗證）、`ClientGroundItems` 準心指到顯示名稱與按鍵（世界座標文字）、右鍵撿取只在手上不是槍／盾／補品／投擲物／特殊道具／近戰時，F 一定可撿，BR 進行中掉落物壽命 30 分鐘。**沒做**：34 PUBG 背包（工程太大，要先決定範圍）；37 全反擊與近戰的原版受傷聲沒細分；35 監控器的核心狀態列。待測：邊框顏色與長條、爆甲聲、掉落物平躺（槍與子彈）、右鍵／F 撿取、箱子拖槍退配件。
> 工作分支：`main`（12/25 由 `port/tacz-1.20.1` 合併）。`feat/upgrade-mc26` 留給 26.3，`backups/` 不可動。
- **0.65.7（最新，待測）**：開賽前自動搭的等待平台（沒設定 `/pg map waiting` 時）屏障圍牆從 4 格加高到 17 格（`WAITING_WALL_HEIGHT`＝16），攀爬、蹬牆跳翻不出去。管理員自己設定的等待區不是程式搭的，高度要自己建。
- 0.65.6（待測）：趴下按跳躍起身無效。推測原因（靜態推導，未能進遊戲驗證）：按下跳躍的同一 tick 客戶端已經離地，伺服器收到起身封包時 `p.onGround()` 為 false，回「落地後才能站起來」。修法：`ClientForgeEvents.onMovementInput`（LOWEST）在趴著或還沒站直時清掉 `input.jumping`，不讓那一下跳起來。若仍無效，看伺服器 actionbar 訊息與 `ProneManager.toggle`。
- 0.65.5（待測）：補品輪盤（`ui/ClientWheel`）在使用醫療品／電池／進化核心時不再中斷；選好的物品記成 pending，用完或取消後（`tickPending`）才重新找那種物品所在格再送 `WheelSelectPacket`。投擲物輪盤與未在使用時行為不變。
- 0.65.4（待測）：狙擊槍與爆炸性（rpg）子彈射程改無限：`TaczRangeScaler` 對這兩類把子彈 `life` 設 6000 tick（實際受區塊未載入／撞擊限制）；其他槍不變：機槍 256、步槍 220、衝鋒槍 120、手槍 80、散彈 48 格。
- 0.65.3（待測）：緊急修正伺服器啟動崩潰（`Registry Object not present: provinggrounds:maze_leaves`）。原因：0.65.1 讓 `DeployedStructures` 掛上 `@Mod.EventBusSubscriber`，模組建構階段就載入該類別，其 `static {}` 對 `PGBlocks.MAZE_LEAVES.get()` 太早取用。已移除靜態區塊，改在 `isTempBlock` 執行時才查。0.65.1、0.65.2 受影響（會崩潰）。規則：靜態初始化不可呼叫 RegistryObject.get()。
- 0.65.2（待測）：計劃書 20～29 的 7 樣丟出類（泡沫、碉堡、違章建築、衝天柱、路障、霍格華茲樓梯、鬼打牆）完全沒反應：根本原因是 `SpecialProjectile.onHit` 最後的落地分支只認 `bouncesUntilLanding／isBounceBall／SONIC_BOMB`，`isStructureThrow` 的球掉進 `else discard()`，從沒呼叫 `AssaultSpecials.landed`→`StructureSpecials.landed`（0.58.0 起就是這樣，不是近期改動造成）；已加上 `k.isStructureThrow()`。摺疊掩體、空橋、鷹架是直接用，不經投擲物所以本來就正常。新增投擲類道具要同時改 `onHit` 的落地分支。
- 0.65.1（待測）：修道具方塊兩個 bug。(1) 打壞後殘留、打不壞也不到期：根本原因是非大逃殺範圍（團隊場地等）子彈命中時 `BlockProtection.beginBulletHit` 會設 `guarded`，`LevelSetBlockMixin` 取消該格 setBlock，`DeployedStructures.destroy` 先清耐久與到期紀錄、`destroyBlock` 卻被取消，方塊變成沒登記的殘留；現在 `beginBulletHit` 對 `isDeployed` 的格放行，`destroy` 也先 `endBulletHit`、先拆再清紀錄、還在就強制拆。(2) 梯子掉落：支撐方塊被拆（到期、打壞、坍塌）時，旁邊的梯子被原版 `Block.updateOrDestroy` 連帶以「有掉落」拆掉；`DeployedStructures.onItemJoin` 取消生在登記中道具方塊位置的掉落物。沒改：不走 `DeployedStructures` 的生成方塊（穿牆術、火牆等）。
- 0.65.0（待測）：道具放的臨時方塊（雪牆、快乾水泥、摺疊掩體、泡沫、空橋、鷹架、碉堡、違章建築、衝天柱、路障、霍格華茲樓梯、鬼打牆迷宮，凡走 `DeployedStructures.register`）的裂痕隨存活時間加深：`DeployedStructures.progress`＝存活時間比例＋已受傷害比例，每 10 tick（`tickCracks`）用 `destroyBlockProgress` 送階段（階段變了才送，每 200 tick 補送一次，客戶端 400 tick 會丟掉）；兩者相加≥1 且時間還沒到 98% 就提早壞（**受傷的牆會比原本早壞**，若覺得太狠改成只看時間）。`LIFE`／`SHOWN` 只存記憶體，重開伺服器後舊方塊沒有裂痕（到期清除照舊）。
- 0.64.1（待測）：DASH 在空中結束時保留慣性（`Plan15Specials.DASH_AIR_COAST`＝0.6 格／tick，約衝刺 1.25 的 48%，之後空氣阻力每 tick ×0.91 自然衰減，約 14 tick 剩 0.16；客戶端 DASH 旗標再讓開 `DASH_COAST_TICKS`＝14 tick 的空中限速，否則 `ClientAirStrafe` 會立刻壓掉）；地面結束仍收到 0.2。若實測滑太遠調小 `DASH_AIR_COAST`。
- 0.64.0（待測）：(1) 近戰也能破壞子彈打得壞的方塊：`MeleeGlassPacket.tryBreakGlass` 對有 `BlockDurability.hardnessOf` 的方塊（木板、原木、木門、活板門、柵欄、鐵柵欄、樹葉）呼叫 `BlockDurability.hit`，傷害＝近戰輕／重擊顯示傷害（20／55），和子彈共用同一份累積耐久、同樣只在大逃殺可破壞範圍；玻璃與道具臨時地形本來就能近戰打。徒手不算。(2) 主手或副手拿盾牌（原版盾、閃光盾、擊退盾）時右鍵不能和方塊／實體互動（`InteractEvents.block` 加 `holdsShield`，F 鍵互動仍可，舉盾照舊）。**沒做**：牆、石頭等子彈本來也打不壞的方塊不變。
- 0.63.0～0.63.3（都待測）：0.63.0 進化核心（進度 150／350／650、擊倒與扶人 +50、核心讀條 5 秒 +150、紅甲不能用、電池滿盾不能用，AI 安全時用；貼圖暫用）；0.63.1 飛撲碰地武器冷卻 `DiveLock.LAND_COOLDOWN` 5→2；0.63.2 趴著按跳躍＝起身（`ClientForgeEvents`＋`BRMovement.onJump` 擋未站直）、`HumanoidArmsMixin` 的 `hat` 跟著 `head`；0.63.3 醫療品只剩 AI-2／Surv12（CAR 移出 `pools/medical.json`，權重併入 791／119）。
- **計劃書 19 框架（0.57.1，最新，待測）**：`special/DeployedStructures`（道具放的臨時地形共用耐久，雪塊 60、水泥 150；子彈在 `GlassEvents.onBulletHit`、爆炸在 `onExplosionDetonate`（扣 150，傷害算完才拆）、近戰在 `MeleeGlassPacket` 都扣同一份；歸零移除不掉落；到期與清場沿用 `SpecialWorld.Ledger`）。雪牆改 45 秒（設定鍵 `snow_seconds_v2`）、水泥改 40 秒（`cement_seconds`）。耐久只存記憶體。待測：打雪牆／水泥、炸雪牆、近戰砍水泥、到期消失。下一步 20、22 道具（用框架）。
- **計劃書 01 第一期（0.57.0，最新，待測，風險較高）**：`core/BulletShapes`（柵欄、柵欄門、鐵柵欄的子彈形狀，有測試）＋`mixin/TaczBlockShapeMixin`（接 TACZ `BlockRayTrace.getBlockHitResult` 的 RETURN，有自訂形狀就改用形狀 clip，沒打到回 null 讓射線繼續）＋`data/tacz/tags/blocks/bullet_ignore.json`（replace，只剩 `#minecraft:leaves`；柵欄類不再整格忽略，靠 `mods.toml` 的 AFTER 順序覆蓋 TACZ 的檔）＋`core/BlockDurability`（木板／原木／木門／木活板門／柵欄／鐵柵欄累積顯示傷害到硬度才破壞，只在大逃殺範圍，10 秒不再中彈歸零，接在 `GlassEvents.onBulletHit`）。**沒做**：有窗的門與活板門的窗洞形狀（需要逐門建表）、玻璃與樹葉的「穿過並扣耐久」（D2，需要在 TACZ 射線端取得子彈脈絡）、鐵柵欄只算中柱。實測先看：啟動日誌有沒有 Mixin 對不上 `BlockRayTrace` 的警告；子彈打柵欄縫隙穿過、打橫桿被擋；打木牆多發後破壞；若柵欄變成全擋或完全沒變，回報給我。
- **計劃書 02、03 拋繩梯（0.56.2，最新，待測）**：02 `MeleeGlassMixin` 的處理方法收 `MeleeAction`（`@Coerce`，用列舉名稱 `RIGHT` 判重擊），`MeleeGlassPacket.tryBreakGlassAtAim(p, heavy)` 往下傳，並寫 debug 日誌（`melee aim hit`）；右鍵若仍打不斷，開 debug 看有沒有走到這裡。03 `RopeLadderBlock.deployFromImpact`：打牆側面時鉤爪沿牆往上提（`raiseAnchor`，背後仍有支撐就繼續，最多 64 格）；打天花板／屋簷底掛在方塊下方（`hasAnchorSupport` 新增正上方實心）；打平地時 3 格內找最近牆面；都找不到維持退還。**沒做**平地自立梯（計劃書預設不做）。待測：牆底／牆中／牆頂、屋簷底、平地靠牆、空地；左鍵 3 下右鍵 1 下斷；AI 爬懸空梯。
- **計劃書 17、18（0.56.1，最新，待測）**：18 `SpecialPreviewSpec.needsAim`：丟出類（炸彈包除外）與雷神錘×2、多人重新跳傘指定器、阿拉花瓜、火牆、鉤索、穿牆術維持「Q 拿起、右鍵施放」；其餘按 Q 直接使用（`SpecialPreviewClient.handleUseKey` 送 KEY、`SpecialUse.onAction` 的 KEY 分支直接 `useNow`，HOLD 只收需要瞄準的）；圖鑑文字同步。17 用客戶端偵測取代新封包：`ClientAirStrafe` 水平速度超過 0.75 格／tick（或超過起跳速度 1.5 倍＋0.3）就視為被彈飛，`launched` 期間不套用空中限速，落地／入水／攀爬／5 秒解除。這也影響彈簧鞋、風場、跳板等沒傷害的推力（原本會被限速）。炸彈包距離 2.0／1.0 沒調，實測太遠再放進設定。待測：直接使用類各抽幾個；炸彈包按一下丟、再按引爆；傳送珠丟出後再按傳送；炸彈包把人彈到約 15～20 格；一般跳躍手感不變；專用伺服器不出現 moved too quickly。
- **計劃書 16 結算面板第一期（0.56.0，最新，待測）**：`MatchResult.Row` 多 `teamKey`（封包變更，連線版本 `0.44.0-m11`，雙端換 jar）；`MatchResult.teamRows()` 純函式（有測試 `MatchResultTeamRowsTest`）。`MatchResultScreen` 加「團體｜個人｜亮點」分頁（記住上次選擇，沒有組隊就沒有團體分頁）、頂部「我：第 N 名／共 M 隊…」、團體一隊一列點一下展開隊員（自己隊預設展開）、前三名金銀銅、亮點的 MVP 放大。第二期（排序、MVP 分數拆解、競技 RP）**沒做**。待測：單排、四排、人數多要捲動、小視窗與高 GUI 縮放、`/pg result`。
- **計劃書第 4 批：14、15（0.55.12，最新，待測；16 結算面板留到下一批）**：14 `WallClimb.climbModeAllowed` 伺服器改成「BR 存活參賽者走實戰規則；團隊場地參賽者、旁觀者不行；其餘（大廳、已淘汰、沒參賽者）都可以」，客戶端 `ClientWallClimb` 同規則（SELF_ALIVE／NONE／DEAD 且非團隊場地）；創造模式不再排除窺探與攀爬（飛行中仍由 `canStartPosture` 擋）。15 附身他人時 `ArmorPaperDollHud.renderSpectateTarget` 在畫面下方顯示名字、血量條與護盾（讀對方胸甲同步的 NBT，不用新封包，版本號不變；真人與 AI 都適用）；倒地狀態沒顯示。待測：競技淘汰後在跑庫塔能爬、團隊對戰內只能窺探、創造模式能窺探與攀爬；附身 AI 時血盾即時更新、離開後恢復。
- **計劃書第 3 批：11、13（0.55.11，最新，待測；12 暫緩）**：11 空投共用排程 `AirdropManager.reserve()`：階段、信號槍、假信號槍、管理員指令兩兩至少隔 `[battle_royale.airdrop] min_interval_seconds`（預設 90，取代從沒用過的 min_gap_seconds）；太近的進 `pending` 佇列，信號槍立刻廣播「將在 N 秒後投下」、座標用發射當下位置，排定空投到時才抽落點、決賽圈仍不投；地圖標記只顯示實際在掉的。管理員強制空投也排隊（回應仍是「成功」）。13 純 AI 對局：沒有真人參賽時，管理員按「強制所有人準備」→ 娛樂大逃殺且 AI 名單非空才進 10 秒倒數（`LobbyManager.aiOnlyCountdown` 避免被「沒人準備」取消）；`BattleRoyaleMode.start` 只在競技拒絕無真人；AI 戰績本來就不寫永久資料。**12 中彈擊退沒做**：計劃書要先確認現象再加 `markHurt` Mixin（要查 SRG 名），請先實測是否真的有擊退。待測：連射兩發信號槍第二發排隊、與階段空投撞期、純 AI 開局到結束與零真人時伺服器行為。
- **計劃書第 2 批：07、08、09（0.55.10，最新，待測）**：07 `SlabRampShapes.isNearRamp`（完整方塊斜角相鄰下半磚也算）只放寬 `BlockCollisionMixin` 的 isSuffocating，碰撞形狀不變——原因是推測，未重現，若仍被推回要看伺服器日誌有無 `moved wrongly`（偏向 `AirStepHeightMixin` 台階高度不同步）。08 `HotbarRules.compact` 每 10 tick（`HotbarEvents.onPlayerTick`）合併未滿堆疊，優先序 第 4、5 格→手上→其他快捷欄→背包，開著畫面／游標有物／使用中不動，電池走 `mergeInto`。09 只做「旁觀者時 `ClientPrank`、`ClientSpecial`、`SpecialPreviewClient`、`ClientDive` 的 `InteractionKeyMappingTriggered` 監聽一開頭放行」；日誌與「切換下一位」備援封包**沒做**（原因未確認，先實測）。待測：半磚走上書櫃（直、斜、衝刺）；撿取後零散堆疊自動併起來、拆疊與開背包時不立刻合回；旁觀點擊 AI 能附身。
- **計劃書第 1 批：05、04、06（0.55.9，最新，待測）**：05 堆疊上限小電 4、大電 2（`BatteryCharges.SMALL_STACK／LARGE_STACK`，改用 `stack.getMaxStackSize()`；`splitChargeList` 支援 2～4 顆，回傳 [拿起, 其餘…]；用掉一顆只移除那一筆電量）、Surv12 堆疊 2（`LrMedical`）。04 `pools/medical.json` 重分權重：AI-2 600、CAR 220（**恢復出現，推翻先前「補品改 2 種」**）、Surv12 90、小電 420、大電 120，其餘不變；空投保底沒動。06 受傷不再中斷電池／醫療品讀條（刪 `EvoShieldSystem.interruptHealing`），AI 的 `tickHealing` 也不再因被打停止；倒地、死亡、取消、飛撲、攀爬照舊。待測：撿取合併、背包拖曳、左右鍵拆分；中彈、爆炸、近戰時讀條完成；平衡若太強再調讀條秒數。
- **AI 衝突修正 S5、S6＋選做（0.55.8，最新，待測）**：S6 監控器第二列最前面加 `[戰術: 名稱]`（`AiBrain.tacticName`，名稱表 `TACTIC_NAMES` 與 `tactics` 清單同順序，新增戰術要一起改）；`[battle_royale.ai] logTacticFlipping`（預設關）開啟後，同一 AI 1 秒內戰術切換超過 3 次寫一筆日誌。選做：`AiHearing.evadeBlast` 改走 `survivalDelay`（透過 GRENADE_DODGE 通道，弱慢、惡夢幾乎立刻）；`snapLook` 同 tick 不重轉在 0.55.3 已做，沒再改。S5 檢查結果（只列出不改）：呼叫 `holdStill()` 且可能在看得到敵人時仍站著的候選有 `AiBrain` 掩護重整、掩護等隊友（約 886、1163 行）、`AiLoot` 開箱與搜房（265、451 行）、`AiSupport` 約 1009 行、`AiThirdParty` 241 行、`AiHighGround` 171 行；這些在戰術清單裡是否排在戰鬥之後、或本身有看到敵人就放行的判斷，尚未逐一確認，實測有「看得到敵人卻站著」再查。待測：監控器顯示戰術名稱；被 RPG 炸到弱 AI 約慢 0.5 秒才離開。
- AI 修正規劃 A～D 批與衝突修正 S1～S4（0.55.3～0.55.7，待測）的細節已併入 CLAUDE.md 第 3 節與 git 歷史（狙擊應變、救援安全、掩體重找、躲雷反應時間等）。
- **AI 改善 1～3 批摘要（0.53.1～0.55.2，待測，細節看 git 歷史與 CLAUDE.md 第 3 節）**：空手隊友找槍與拿刀趕路條件、看得到的雷與躲雷（`AiHearing.scanThrown`）、換目標通道 `AIM_SWITCH`、換彈門檻 `AiItems.needsReload`、單人放寬 `soloMayFire`、方向情報誤差 `AiTuning.whizError／hitError／silencedError`、槍線與威脅分類 `ThreatLanes`、狙擊應變與救援安全（`AiRescue.quiet`、`reviveDanger`）、不站樁（停步上限、隊友擋線側移、露天架槍 30 tick、高點扇形掃視）、強度表集中在 `AiDifficultyResolver.Tier`（保命反應 14／9／5／1、首發延遲 16／11／6／1、抖動倍率 2.0／1.3／0.7／0、每 tick 最大轉角 15／25／40／70°、變速落後 8／6／4／2、認知係數 1.4／1.0／0.8／0.6）、`SideSwitch` 隨機換邊、警戒擺頭平滑掃視、尋路排隊前方淨空才直走、`STUCK_TICKS`＝20、`AiProgress.LIMIT`＝40。**第 3 批之一關於轉角上限的說明已更正**：原本 `snapLook` 轉完後同 tick 轉向段又轉一次，實際是上限的兩倍；0.55.3 起 `snapLook` 當 tick 只轉一次（`snapTick`），開槍另要夾角夠小（`AiTuning.aimedEnough`）。
- **屍體護甲整套互換（待測）**：墓碑畫面點右側（墓碑）任一防具格，整套四件與自己身上互換（`TombstoneMenu.clicked`／`swapArmorSet`），自己的護盾缺口原樣留在墓碑上；墓碑死後第一次被換走時，換到的那套護盾補滿（旗標 `TombstoneBlockEntity.Items.armorTaken`，存檔）。只處理點墓碑防具格（左鍵與 Shift），不是拖放。待測：第一個人拿到滿盾、第二個人拿到的是前一人留下的缺口甲；身上沒甲時也能整套拿；多人同時開不重複補滿。
- **背包整列解鎖（待測）**：背包每級解鎖主背包一整列（9／18／27 格），`Backpack.columns()` 固定 9，已移除 `backpack_columns` 設定。　- **貼牆滑行修正（待測）**：空中再按跳躍面對任何夠高的垂直牆（牆高 ≥1.06／1.45 格；攀爬與窺探構不到時），不論牆頂有沒有空間、牆高在 3.05～3.45 格之間，都會貼牆滑行；上升中也能切入；離地淨空門檻由 1.15 降為 0.30 格。
- **護甲／電池／破甲音（待測）**：護甲不再被動恢復（`EvoShieldSystem.onServerTick`）；電池單顆電量 75→45（`BatteryCharges.MAX_CHARGE`，讀條 47 tick 補 45 點，依頭→胸→腿→靴）；破甲音效換成自己合成的新音（`tools/make_shield_break_sound.py` → `sounds/armor/shield_break.ogg`，約 0.85 秒；墜落吸收仍用原版盾牌格擋音）。程式在 `core/WallClimb.computeSlideTargetAtSample` 與 `findWallSlideTargetImpl`。
## 規則摘要
- 一律繁體中文；不 push、不 reset --hard、不執行部署腳本（`一鍵部署.bat`、`tools/deploy.ps1` 由使用者手動執行）。
- 一次只開一個施工討論串；完成建置測試 → 更新本檔 → 本機 commit 後停止。
- 建置指令：`./gradlew.bat clean check build --no-daemon --offline --console=plain`（成品 `build/libs/provinggrounds-<版本>.jar`）。
- 平常不讀改 `CHANGELOG.md`、`docs/CHANGELOG_ARCHIVE.md`；`git stash` 裡有 `feat/upgrade-mc26` 的 CLAUDE.md／GEMINI.md 未提交修改，保留不動。
- 未追蹤的 `tools/bin/`（ffmpeg.exe，約 101 MB）、`.cache/`、`config/` 是本機檔案，不提交。
## 批 3 重點
- 方塊 ID `provinggrounds:tactical_<色>_glass`、`..._glass_pane`。轉換指令：整個伺服器用批 8 的一鍵更換；單一範圍 `/pg migrate_glass [半徑|loaded|br:<id>|arena:<id>]`，不能復原。
- **順序不能反：先備份世界 → 保留 connectedglass 執行轉換到沒有「未載入區塊」與「殘留玻璃」提示 → 才移除 connectedglass（與前置 fusion、supermartijn642corelib，若沒有別的模組在用）。** 先移除的話，舊玻璃會直接從世界消失。
## 批 2 重點
- 連線版本目前為 `0.44.0-m10`（AI 批 1 改了封包）：客戶端與伺服器都要換新 jar，否則連不上。
- 武器鎖集中在 `core/DiveLock`：TaCZ 開火／開鏡／換彈（`compat/` 與 `TaczDive*Mixin`）、LR 近戰（`LrDive*Mixin`）、特殊道具都問它。
- 槍的模型仍由 TaCZ 畫；身法結束時 `ui/ClientWallClimb.tickHands` 先收手，再請 TaCZ 重新舉槍，伺服器端由 `TaczRedraw.expect` 配合。
- （舊批次的身法、玻璃、批 4～6 待測清單已精簡，需要時查 git 歷史。）
## 批 7 重點（繩梯、團隊死鬥重生點保護與預覽；最後一批移植）
- 戰術拋繩梯 `provinggrounds:rope_ladder`（取自 26.3 版）：按住右鍵 0.25 秒後放開，鉤住 8 格內牆面／平台邊緣，往下最多 10 格；鉤不住會退還。攀爬 1.4 倍速。4 發子彈、近戰 2 下或爆炸波及鉤爪就整條收起。
- 與新版身法：抓牆、窺探、滑牆不會把繩梯當牆；身法中不能丟。與 26.3 版不同：TaCZ 子彈打到垂掛段會停住，不會穿過。
- 重生點保護（取自 b9db900）：管理員控制台「團隊場地」頁有 2D 尺寸圖、一鍵抓站位、180° 鏡像、四邊統一，套用後不關視窗；`/pg arena map preview` 或該頁右上「關窗保留世界框」開關 3D 框（對戰中不顯示）。
- **批 7 待測項目**：繩梯丟牆面、丟屋頂邊緣都能展開；太遠或鉤不住會退還；遇到地面就停。 爬上爬下不抖、不被拉回，頂端能走上屋頂；從飛撲、滑牆落到繩梯能直接接著爬。 子彈 4 發、近戰 2 下（含 LR 刀）、手榴彈都能打斷；大逃殺賽後繩梯消失。 管理員控制台調四邊／半徑時，2D 圖與 3D 框即時跟著變；套用後重開仍是新值，下一場生效。 對戰中敵方重生區的紅牆位置與預覽一致。
## 批 8 重點（自製玻璃調整，版本 0.48.1）
- 無色玻璃（整格與玻璃片）中間完全透明、只剩邊框，改用鏤空圖層；玻璃片的外露邊緣與轉角用 `tactical_clear_glass_edge` 貼圖畫實心框。其他 17 色沒改。
- 一鍵更換全伺服器玻璃 `data/GlassServerJob`：`/pg migrate_glass all` 顯示警告，`all confirm` 開始，`status`／`cancel`；管理員控制台「系統維護」也有按鈕（按兩下）。涵蓋所有維度與未載入區塊，只載入有舊玻璃的區塊；對局中自動暫停；可重複執行。
- 不會換：箱子與背包裡的玻璃物品。之後用建築藍圖或重新生成地圖會再出現原版玻璃，要再執行一次。
- **批 8 待測項目**：無色玻璃大面積拼接只有外圈有框；玻璃片的轉角、尾端、上下緣有框；隔著它看水、煙霧正常。 先備份，再一鍵更換：進度條會走、伺服器不明顯卡頓，完成後遠處地圖的玻璃也換好、玻璃片接得上牆。 更換途中開一場對局會暫停，結束後自動繼續。
## 批 9 重點（特殊道具第一批：共用框架＋機動、變身 7 種，版本維持 0.48.1）
- 新道具：DASH（2 次）、鉤索（3 次）、升空風場、彈簧跳板、穿牆術、巨大化、縮小化。取自 `0cbf2ed`（最後一個 1.20.1＋TaCZ 版本），已進戰利品表、佔點自選、圖鑑；競技道具池沒加。AI 會撿會用（穿牆術除外）。
- 共用框架（後面批次直接用）：`Targets`（玩家＋村民）、`ZoneFx`／`ClientZones`（客戶端畫區域與光束）、`EntityScaleManager`、`SizeSyncPacket`、`SpecialType.maxUses`、`SpecialUse.consumeWhole`。`SpecialFxPacket` 編號沿用後續版本，6～8、12、13 留空。
- 與身法、TaCZ：變身中不能抓牆／窺探／滑牆／飛撲；DASH 期間空中限速讓開，途中抓牆或飛撲就停；鉤人會先中斷對方的攀牆；體型非正常時 TaCZ 子彈改用整個碰撞箱判定（沒有爆頭與部位護甲）。
## 批 9 待測項目
1. DASH 地面與空中都約 10 格、撞牆停；鉤索落空扣 1 次、鉤中整條用掉，對方在攀牆時也拉得動。 風場、跳板撞牆會反彈、落地才展開；真人與 AI 都會升空，落地不摔傷（跳板）。
2. 穿牆術：斜角、樓梯旁、有火把的牆；時間到牆完整復原，留在裡面的人被送到出口。 巨大化：大逃殺會撞碎方塊、賽後復原，其他模式不破壞；打得到上半身；結束不卡牆。縮小化：打得到、跳得高、結束回滿血。 變身中死亡、倒地、登出、換局後體型與血量上限都正常；別人看到的大小正確。
## 批 10 重點（身法判定修正，版本維持 0.48.1）
- 新增 `core/WallSurface`：貼在方塊側面的開啟地板門（與門板）視為牆的一部分，掛點與滑行會往外讓 3/16 格；以前掛點會撞到它、滑牆會把它當地面。
- 樓梯與方塊之間的半格空間（含側放樓梯、倒放樓梯）可抓住窺探，也能蹬牆跳、放手，但塞不進去所以不能翻入。高度一律從最後站地算起最多 3 格，且不重算蹬牆跳次數，避免分段爬高牆。AI 不用。
## 批 10 待測項目
1. 2～3 格牆側面在不同高度貼開啟的地板門：能抓牆緣、W＋空白翻上去；高牆滑行經過地板門不會停在上緣。
2. 樓梯上壓方塊、方塊上放倒放樓梯、側放樓梯：跳起後再按空白鍵能掛住，不抖、不被伺服器拉回；滑牆經過會停在窺探。 4 格以上、有多道樓梯縫的高牆不能一路爬上去。
## 批 11 重點（窺探修正，版本維持 0.48.1）
- 連續蹬牆後抓不到牆緣：牆緣高度改從「最後一次蹬牆的高度」算起（落地清除），人在高牆半空時牆緣再近也先窺探。滑行中蹬牆次數用完後，方向＋空白一律放手落下（只按空白仍可窺探構得到的牆緣）。樓梯半格縫仍從地面算。
- 新增 `core/WallAlign`：窺探掛點會沿牆面挪到整個身體進得去的位置（最多約 0.37 格）；翻越落點改用完整碰撞箱檢查，必要時先左右對齊再往內走。玩家找不到放得下的落點時停在窺探，不硬翻；AI 落點規則不變。
## 批 11 待測項目
1. 4～6 格高牆連續蹬牆 2～5 次後，在牆緣附近按空白鍵都能窺探，再按 W＋空白翻上去。
2. 牆緣左、右或兩側有較高方塊，從邊角斜著抓：掛點自動挪開，翻上去不被擠下來、不被伺服器拉回（多人也測）。 沒有旁邊方塊時掛點不會亂移；一般低牆、樓梯、1 格與 1.5 格入口的翻越和以前一樣。
- **批 12 重點（攀爬判定兩項）**：夾在牆裡的一層柵欄算同一道牆（`WallSurface.isFenceLayer`）；玻璃片不算。前方矮方塊上方空間不足時可攀爬並自動蹲／趴（`WallClimb.lowGapAt`＋`WallAlign.lowEntry`），AI 不用。攀爬中同樣適用：掛牆時頭上有突出方塊、站著翻不上去就改蹲／趴鑽入（`lowMantle`）；蹬牆後腳已到牆緣高度（上 0.15～下 0.65 格）但被上方方塊擋住，按空白鍵直接鑽入（`isLipAtFeet`）；鋪地毯等略矮於 1 格的空間（至少 0.61 格）也能抓，半格縫仍不行。測試用假世界 `FakeWorld`（src/test）。
## 批 12 待測項目
1. 方塊＋柵欄＋方塊（3 格）、兩格方塊＋柵欄＋方塊（4 格，要蹬牆）：抓得到最上面並翻上去，滑牆經過柵欄不中斷。 一格方塊上方留 1 格或 1.5 格空間：能爬進去並自動趴下／蹲下，不卡、不被伺服器拉回（多人、手上持槍都測）。 兩格高走道裡遇到一格方塊：W＋空白直接爬；上方空曠的一格方塊照常跳。 掛在 2～3 格牆緣、頭上 1 格或 1.5 格處有突出方塊：W＋空白能趴／蹲著進去。高牆中間留 1 格洞：連續蹬牆到洞口高度再按空白鍵能鑽入，不被拉回（大廳與大逃殺、多人都測）。
## 批 13 重點（特殊道具改成按 Q 拿起、右鍵施放，版本維持 0.48.1，取自 0cbf2ed 的 AY-09）
- 全部 69 種都套用：Q 拿起／再按收起；右鍵施放，投擲類（反彈球、傳送珠、火焰鑽頭）按住預備、放開丟出。滾輪、數字鍵、開畫面、開始飛撲或攀爬、死亡會收起。沒用成（例如附近沒有牆）會繼續拿著。擊退盾衝撞、傳送珠傳送仍是直接按 Q。
- 快捷欄選的格子不變，只鎖武器：`SpecialPreviewManager`（伺服器狀態）、`SpecialPreviewClient`（輸入、手上模型、綠／紅範圍框）、`SpecialPreviewSpec`（規格）。`DiveLock.weaponsLocked` 包含拿著道具，`maneuvering` 不包含。
- **之後批次的道具自動套用**：新的球補 `throwSpeed`（漏補測試會失敗），要顯示範圍就補 `profileOf`。AI 直接呼叫 `SpecialUse.useNow`，不用先拿起。
## 批 13 待測項目
1. 持槍（含開鏡、換彈中）按 Q：槍收起、顯示道具；右鍵不會開鏡、左鍵不會開火；收起或用完後槍立刻能用。 投擲類按住不放不會自己丟出，放開才丟；按住時按 Q 取消；落點框與實際落點接近。
2. 對著門、箱子按右鍵只會施放，F 照常互動；丟棄鍵不會丟掉手上原本的武器。 扶隊友時 Q＋右鍵用急救針會立刻扶起；倒地時也能用。DASH、地雷等多次道具每次都要重新拿起。
3. 別人看得到你手上的道具，收起、死亡、換局後會恢復；AI 照常使用特殊道具；佔點冷卻中按 Q 只有提示。
## 批 14 重點（特殊道具第二批：攻擊、控場類 16 種，共 85 種，版本維持 0.48.1，取自 0cbf2ed）
- 新道具：炸彈包（2 顆）、龍息彈、臭臭彈、緩速球、靜電線圈（各 2 次）、阿拉花瓜、微型黑洞、冰凍彈、火牆、震盪聲波彈、硫酸雨、暴雪、快乾水泥、三種絆線（各 2 條）。已進戰利品表、佔點自選（硫酸雨除外）、圖鑑；競技道具池沒加。AI 會撿會用。
- 炸彈包：Q 拿起、右鍵丟出，之後按 Q 直接引爆。1 分鐘沒引爆或主人死亡就消失，重丟不扣次數。
- 線圈與絆線節點可被打掉（10 血），敵人靠近才看得到；只能在對戰中用，重生點 5 格內會返還。一般地雷規則不變。
- 與 0cbf2ed 不同：絆線節點黏在牆上不會掉；水泥不會把人封在牆裡；室內的阿拉花瓜從天花板下放出；攀牆中的人不被黑洞吸走；AI 有屋頂才放硫酸雨。
## 批 14 待測項目
1. 炸彈包黏牆、黏地、黏天花板；引爆能彈飛自己與敵人（含掛在牆上的人）且不扣血；2 顆次數正確。 三種絆線：門框兩側能連線；敵人碰到才觸發，隊友不會；太遠時返還 2 次；打掉一端整條消失。閃光絆線要真的炸出 LR 閃光彈。
2. 靜電線圈：敵人靠近展開、打斷打藥與扶人；子彈與近戰打得掉。 火牆會跟著準心轉、擋視線與 AI；阿拉花瓜降落、追人、自爆，只有大逃殺炸地形，賽後復原。
3. 黑洞吸人與掉落物，結束後聲音停止；冰凍彈離開範圍就不滑；水泥牆 12 秒後消失、不留縫。 暴雪與硫酸雨的畫面、幀數；酸雨在屋頂下不扣血；換局後火牆、雪霧、震盪都沒有殘留。
4. AI 會躲龍息火場與酸雨、會引爆炸彈包，在室內會拉絆線。
## 批 15 重點（特殊道具第三批：偵測、欺敵、防護類 7 種，共 92 種，版本維持 0.48.1，取自 0cbf2ed）
- 新道具：無人偵察機、X 光透視眼鏡、死屍偽裝、假的信號槍、假聲產生器、全反擊護盾、這不是外掛?。都是 Q 拿起、右鍵施放。已進戰利品表、佔點自選（假信號槍除外）、圖鑑；競技道具池沒加。AI 會撿會用。
- 無人機遙控中本體蹲著不動，再按 Q 引爆。身法、電梯、趴下、互動都用 `ActionLock.piloting` 擋掉。
- 與 0cbf2ed 不同：全反擊護盾別人也看得到、連發每一發都反彈；假墓碑與死訊在佔點也能用，被打開、開槍、近戰打到人、用物品都會現形；X 光改比對位置判斷有沒有在動；AI 的自動鎖頭只對親眼看到的目標有效；AI 不碰隊友放的假箱與假墓碑。
## 批 15 待測項目
1. 無人機：右鍵後畫面切過去，WASD、空白、蹲下、滑鼠都能飛；看到的敵人只有自己隊伍看得到外框；Q 引爆、被打爆、10 秒到、本體死亡或倒地後畫面都回到自己，視角正常。
2. 遙控中本體被打會扣血、被炸飛或腳下方塊消失時位置正確；不能開槍、開箱、抓牆。鏡頭貼牆時畫面變黑。
3. 全反擊護盾：TaCZ 子彈、LR 近戰、投擲物從正面打不痛且反彈；背後照常受傷；第一與第三人稱都看得到盾，結束後槍立刻能用。