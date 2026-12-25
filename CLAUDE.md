# Proving Grounds 模組守則（CLAUDE.md 與 GEMINI.md 內容相同；與其他文件衝突時以本檔為準）

## 1. 環境與架構
- MC 1.20.1／Forge 47.3.0（伺服器 47.4.8）／Java 17；ID `provinggrounds`。以下路徑省略 `src/main/java/com/provinggrounds/`。
- 主程式 `ProvingGroundsMod.java`；封包 `network/`（註冊 `PGNetwork`，改格式要升 VERSION）。
- Mixin 設定 `src/main/resources/provinggrounds.mixins.json`，類別在 `mixin/`（省略字尾 Mixin；不用 refmap：remap=false，開發名與 SRG 名並寫）。
- 雙端：GunData,ItemStack,ContainerMenu,InventoryMenu,Slot,PlayerPose,EntitySprint,EntitySpecial,LivingSpecial,CreativeSlot,LevelSetBlock,ExplosionHitPlayers,FlashShield,MeleeGlass,ChestMenu,ArmorAbsorb,BlockCollision,PlayerInventory,EntityTrackingRange,TaczDiveAim,LrDiveMelee,DashSpeedCap,AirStepHeight,LivingSprintLock,StairStepSound,EntitySectionStorage,TaczBigHead
- 客戶端：EntityRenderRange,HumanoidArms,ProneAnim,ItemInHandLayer,EntityTurn,StairMovement,DamageSound,ContainerScreenBg,GuiGraphicsFill,PlayerSkin,ArmorHide,LivingRenderer,CameraSmooth,LocalPlayerPush,TaczDiveClientAim,TaczDiveClientShoot,LrDiveClientMelee,GameRendererBob,LocalPlayerCamera,MultiPlayerGameMode

## 2. 註冊表
- 方塊、方塊實體、選單、創造分頁、一般物品：`registry/PGBlocks`
- 特殊道具物品、藥水效果、實體、音效：`special/SpecialRegistry`

## 3. 現有遊戲機制摘要
- 大逃殺：`modes/BattleRoyaleMode`、`modes/br/`（含排位 RankSystem）。模式分「娛樂」「競技」。
- AI 敵人：`modes/br/ai/`（大廳名單 `AiRoster`、本體 `AiPlayer`＝假的 ServerPlayer、反透視感知 `AiSenses`、行為 `AiBrain`／`AiCombat`／`AiSupport`／`AiLoot`、自製尋路 `AiPathfinder`／`AiNavigator`、追擊戰術 `AiTactics`、搶制高點 `AiHighGround`、爆破脫困與救援 `AiBreach`、聽覺 `AISoundEventBus`／`AiHearing`（只給聲音種類與 ±1.5 格的大概位置）、拉扯換點 `AiKite`（門檻 `[battle_royale.ai] kite_hp_threshold_ratio`）、勸架與舔包警戒 `AiThirdParty`、落點 `AiLanding`、三層狀態機在 `AiBrain`（戰略 10 tick／戰術 5 tick／執行每 tick，新行為加進 `tactics` 或 `goals`）、黑板 `AIBlackboard`（鎖定時間、失敗目標黑名單）與小隊 `TeamBlackboard`（原 AiSquad，含交叉火力分工）、尋路排隊 `AiPathScheduler`、10 秒進度看門狗（定點行為要呼叫 `holdStill()`）、依站著人數切換 `SquadMode`（滿編／雙人／獨狼）、交戰熱區 `TeamDangerZoneMap`（`danger_zone_cooldown_seconds`，搜刮、尋路、高點、祭壇都要避開）、倒地報點與清點後才救援 `AiRescue`／`DownedAlertInfo`（只派一人；已知敵人看不到、旁邊有掩體或可靠的煙、2.5 秒沒中彈才可扶；救援者倒下處是 `TeamBlackboard.forbidden` 禁區；煙是否可靠一律問 `AiSenses.safelyBlocked／smokeCovers`）、小隊共享敵情 `SquadIntel`（`TeamBlackboard.enemies`，只寫看到、聽到、受擊的大概位置）、小隊戰術 `TeamTactics`（優勢壓上、集火、角色、統一撤退點；由仲裁器的狀態執行）、分方向警戒 `AiBrain.sectorWatch`、負面狀態 `AiStatus`（lrtactical blind／deafened、暈眩、毒火）、搜刮分兩階段（`LootBuildings` 只給建築與入口，箱子要 14 格內親眼看到，AI 不可掃描物資點座標找箱子）、煙幕彈調整 `compat/SmokeTweaks`＋`ui/ClientSmoke`（[battle_royale.smoke_grenade]：0.5 秒引爆、+3 秒、半徑 +2），AI 煙幕一律 `throwSmoke` 蹲下低拋到自己或倒地隊友身邊、可見目標直瞄不加提前量、彈道資料量自實際子彈（`TaczBot.ballistics`，伺服器 `GlobalBulletSpeedModifier=2`，不可用槍包原始彈速推算）、30 格以上點射（瞄準點照抽到的部位，不下移，只做彈道下墜補償）、兩人以上有指揮官（`TeamBlackboard.leader`，只發布建議用的 `SquadIntent`，不可強制或打斷隊員動作；隊員自己跑戰略層）、落點加權隨機＋`GlobalSquadDropRegistry`（互斥距離 `drop_exclusive_distance`，預設 160 格）、空投自第 1 階段結束起每階段抽一次、AI-2 回 20、撤退與掩體點一律過 `zoneSafe`（圈內縮 2 格）、背包整理與自丟忽略 `AiBag`、數值 `AiTuning`、管理員監控 `AiDebug`＝道具 `ai_debug`／`/pg debug ai`；四級強度 `AiDifficultyResolver`（弱／中／強／惡夢，預設中，單獨設定優先於全場、對局結束清除；決定瞄頭機率與反應時間）、反應時間一律問 `AiReactionHelper`（每 10 tick 內要再問一次，只問一次的決策用 `useSpecialDecided`）、看得到哪個部位問 `AiVisibilityHelper`、客戶端名字標籤 `ui/AiTierLabel`、視野前方 180 度、開箱需 4.5 格內無遮擋且準心對準；觀戰附身按背包鍵唯讀看目標物品 `SpectateInvPacket`；復活牌發光只送同隊存活隊友）；槍與近戰走 `compat/TaczBot`、`compat/LrBot`。AI 程式不可直接讀敵人座標；AI 不寫入玩家永久數據。
- 團隊死鬥：`modes/arena/TdmMode`；佔點：`DomMode`；槍王之王：`GkMode`；共用 `ArenaMode`、職業 `ArenaClass`。
- 道具清單 `special/SpecialType`；效果 `SpecialUse`、`NewSpecials`、`Plan9Specials`、`Plan15Specials`（體型、DASH、鉤索）、`PlanGSpecials`（風場、跳板、穿牆術）、`AssaultSpecials`（攻擊控場 12 種：區域、炸彈包、火牆、阿拉花瓜 `BoomMelonEntity`、黑洞、聲波、水泥）、`Tripwires`（絆線連線、返還、觸發；節點與靜電線圈是 `MineEntity`，`SpecialType.isDevice` 可被打掉，規則 `TrapRules`）、`ReconSpecials`（無人偵察機 `DroneInputPacket`、X 光、假聲、死屍偽裝、全反擊護盾、自動鎖頭；客戶端 `client/ClientRecon`；遙控中一律問 `ActionLock.piloting`；假墓碑＝`TombstoneBlockEntity.fakeOwner`）、`PrankSpecials`（干擾 11 種；真人的畫面與按鍵 `client/ClientPrank`、AI 照做 `modes/br/ai/AiPranks`、毛線路線 `AiRoute`；鎖定一律問 `ActionLock.lagged`／`sleepy`，別人的大頭問 `SpecialHooks.bigHead`（`PlayerFlagsPacket`），大頭判定 `Hitbox.bigHeadHit`，直接讀按鍵的程式要看 `ClientPrank.keysInverted`）；體型倍率一律問 `SpecialHooks.scaleOf`；選目標用 `Targets`；區域外觀用 `ZoneFx`→`client/ClientZones`，不用伺服器粒子；次數 `SpecialType.maxUses`；操作：需要瞄準的（`SpecialPreviewSpec.needsAim`：丟出類除炸彈包、雷神錘×2、指定跳傘、阿拉花瓜、火牆、鉤索、穿牆術）按 Q 拿起、右鍵施放（投擲類按住預備、放開丟出），其餘按 Q 直接使用：狀態 `SpecialPreviewManager`、規格 `SpecialPreviewSpec`（新道具自動套用；新的球要補 `throwSpeed`，碰到就停的列進 `stopsOnHit`，要顯示範圍就補 `profileOf`）、客戶端 `special/client/SpecialPreviewClient`，AI 直接呼叫 `SpecialUse.useNow`；炸彈包丟出後按 Q 直接引爆（`AssaultSpecials.bombOf`）；模式規則 `DomGear`。
- 醫療品三階數值 `compat/LrMedical`（反射改 lrtactical）；團隊初始手槍 `ArenaClass.Kits.STARTER_PISTOL`、補品上限 4。
- 蓋東西類新道具 `special/StructureSpecials`（計畫書 20～29：摺疊防彈掩體、戰術空橋 `SKY_BRIDGE` 需瞄準，速成戰術鷹架 `QUICK_TOWER` 直接用，其餘 `isStructureThrow` 丟出碰方塊就停（泡沫、碉堡、違章建築、衝天柱、路障、霍格華茲樓梯、鬼打牆迷宮 `HEDGE_MAZE`：自訂方塊 `block/MazeLeavesBlock`，不在樹葉標籤內所以擋人，子彈穿過扣耐久 12）；耐久用 `DeployedStructures.Cell`，支柱坍塌用 `groupPillars`，延遲用 `later`；一律走 `DeployedStructures.place`，不直接 setBlock；新道具要補 `blocked`／耐久表 `defaultHp`／`TYPES`；AI 暫不使用）。
- 道具臨時地形共用框架 `special/DeployedStructures`（雪牆、水泥等；以「是不是道具放的」決定耐久，子彈／近戰／爆炸都扣同一份耐久，到期與清場仍走 `SpecialWorld.Ledger`；雪塊 60、水泥 150；雪牆 `snow_seconds_v2`＝45 秒、水泥 `cement_seconds`＝40 秒）。
- 敵人偵測器 `special/ScannerManager`（HUD 方位提示，不發光；被偵測者整隊只收文字警告、收不到任何方位）；地雷炸方塊 `core/BlockProtection.mineBlast`。
- 伺服器數據介面 `ui/ServerStatsScreen`（各模式累計在 `data/PlayerDataManager`）。
- 跑酷方塊 `block/ParkourBlock`／`ParkourCourse`（parkour_start／checkpoint／function／end；放置不可在伺服器端取消；存檔名 provinggrounds_parkour_blocks，勿與跑庫塔 `venue/Parkour` 的 provinggrounds_parkour 重名）。
- 大廳子區域戰鬥 `venue/VenueCombat`（訓練場傷害歸零、迷你死鬥快速重生與配裝還原；30 格內依最近場地座標換區）。
- AI 突襲應急 `AiAmbush`（由仲裁器呼叫，威脅持續 60 tick）；跳傘選點 `AiLanding.select`＋`GlobalSquadDropRegistry`（互斥與跳機間隔，不讀敵人空中位置）；子彈上限、均分、補彈一律走 `AiAmmoManager`；先跑圈還是先打藥問 `AiZoneRun`；室內找出口 `AiNavigator.exitDetour`（`leaveBuilding`／`requestExit`）；箱子佔用 `AiLoot.CrateLocks`；游擊 `AiBrain.goalGuerrilla`。
- AI 高分段戰術 `AiPro`（轉角預瞄、補殺／架屍、決賽圈忍耐）；開關與數值在 `AiConfig`（[battle_royale.ai]）。蹲姿分三種旗標：`wantCrouch`（定點）、`wantStealthCrouch`（靜步）、`wantCombatDodgeCrouch`（蹲射，不受姿勢鎖定）。
- AI 感知：視錐與認知累積在 `AiSenses`（總視野 150 度、8 格內瞬發）；子彈掠過與槍口火光 `BulletWatch`；消音冷槍 `AiSuppression`（不可把攻擊者座標寫進記憶）。
- AI 進攻戰術 `AiPlaybook`；戰後舔包分派 `AiThirdParty.tickGuard`；新增戰術要同步改 `URGENT_TACTICS`／`RETREAT_INDEX`／`COMBAT_INDEX`。
- 大廳分隊：陣營隔離 `core/SquadValidator`（AI 隊編號 >= 1000）；AI 名單與上限 `AiRoster`（[battle_royale.squad]）。對戰玻璃復原 `modes/arena/GlassRestore`（[gun_game] glass_restore_seconds）。
- 開局等待區（計畫書 10）：`BattleRoyaleMode.gatherAtWaitingArea`（PREPARING 先把參賽者傳到 `BRMap.waitingPos`，沒設定就在地圖中心上空搭屏障平台，無敵到登機；指令 `/pg map waiting <id>`／`clear`）→ 子階段 `prepStage` 0 載入（`ChunkPreloadQueue.loadedRatio`，最少 5 秒最多 30 秒）→ 1 擺放物資 → 2 十秒登機倒數；倒數期間 `CrateBlock.use` 不能開箱。
- 開局流程：`planPlane`（開局決定航線）→ `modes/br/ChunkPreloadQueue` 預熱 → `beginPlane` 分批登機；AI 跳機時間表 `DropSchedule`。狙擊數值 [weapons.sniper]（`core/GunBalance`）。
- 空投保底戰利品 `modes/br/AirdropLoot`（戰利品表 br:crates/airdrop 只放槍、非瞄準鏡配件、投擲物；數值 [battle_royale.airdrop]）。
- AI 受創反制 `AiRetaliate`（門檻為實際血量 [battle_royale.ai] zone_*；只能用偏移過的懷疑區域 `TeamBlackboard.threatCenter`，15 格內開火才可精準鎖定）。
- AI 目標規範：新目標一律先過 `AiBrain.zoneAllows`；移動一律走 `walkTo／travel`（`AiProgress` 3 秒無進展→黑名單 400 tick）；進圈、躲雷、出毒火要設 `zoneMove`；戰術／目標有 40 tick 鎖定（`crisis`、`urgent` 例外），新增戰術要更新 `URGENT_TACTICS`／`RETREAT_INDEX`／`COMBAT_INDEX`。
- AI 戰鬥架構（0.44.0）：情報層 `ThreatContext`（感官只寫情報）→ 仲裁器 `AiArbitrator` 的 4 個互斥主狀態（撤退打藥／掩體對槍／進攻／警戒架角，鎖定 30～40 tick，重創、跌破撤退血量、無槍貼臉才可插隊）→ 微操副層 `AiMicro`（只改當 tick 的移動與蹲跳，不改目的地）。`AiRetaliate`、`AiSuppression`、`AiAmbush`、`AiPlaybook`、`AiPro`、`AiKite` 只是主狀態的執行者：戰鬥行為加進仲裁器的狀態或變體，不要再往 `tactics` 清單加戰鬥戰術。監控器第二列固定 `[主狀態] | [情報] | [微操]`。數值在 [battle_royale.ai]。
- AI 空手與搜刮（第 1 批）：沒槍＝`AiBrain.unarmed()`；空手者不理小隊意向（`intentApplies`）、不靠攏、不送藥；建築是否搜過一律問 `AiLoot.searchedFor`（空手者忽略全隊 `squad.searched`，超時與圈外只記個人）；第二把主武器讓給 64 格內空手隊友（`AiLoot.gunSlotFor`）；拿刀趕路要平靜（`AiBrain.calmForMelee`，含小隊警報、倒地通報、近 10 秒槍爆聲 `AiHearing.recentCombat`）；破玻璃只剩拔刀延遲（`GLASS_EXTRA`）；低空備用落點 `AiBrain.dropSpot`。
- AI 躲雷與選目標（第 1 批之二）：躲雷看得到的投擲物落點（`AiHearing.scanThrown`／`dodgeSpot`），聲音只是備援，反應走保命反應 `AiReactionHelper.survivalDelay`；舊目標消失換看得到的新目標走 `AIM_SWITCH`；剛打中我的人（`AiSenses.lastHitBy`，只記身分）看得到時選目標加分。
- AI 換彈與單人交戰（第 1 批之三）：換彈門檻一律問 `AiItems.needsReload`（彈匣容量 `TaczBot.magCapacity`，查不到用 `defaultMag`）；脫戰補彈 `AiBrain.idleReload`；單人中強度以上的開火與追擊放寬見 `AiBrain.soloMayFire／soloMayChase`。
- AI 方向情報誤差：掠過與命中只給方向，誤差一律問 `AiTuning.whizError／hitError／silencedError`（依強度），同方向連中縮小 `narrowed`；消音遠射用真實方向加大誤差，不用亂數方向。
- AI 槍線與威脅分類：`ThreatLanes`（`ThreatContext.lanes`，只存帶誤差的方向、10 秒、上限依強度）；分類與鎖定 30 tick 規則在該類別，仲裁器只讀主要威脅（`lanes.main`）；掩體選擇「主要威脅必擋、其餘越多越好」（`AiSupport.coverCandidate`／`threatEyes`），不可回傳沒掩體。
- AI 狙擊應變與救援安全：躲狙規則 `AiAntiSniper.shouldDodge`（射手拿狙擊就進掩體、其他槍超出射程才脫離，沒有固定距離門檻）；沒有已知敵人也要 `AiRescue.quiet` 才扶；扶人中危險一律由 `AiSupport.reviveDanger(dying)` 立即放手（開始扶之前也問同一個；倒地者瀕死時只有雷火毒會放手）；沒有已知敵人時只有敵方玩家打倒（`DownedAlertInfo.enemyCaused`）且 10 秒內有新傷害才要求遮蔽；狙擊分類回掩體與躲狙共用 `AiAntiSniper.mustHide`；倒地報點位置是帶誤差的估計值。
- AI 衝突修正（0.55.6～0.55.8）：救援非瀕死時看得到敵人就讓給戰鬥（`AiRescue.holdPostUnlessEnemy`），狙擊應變只擋走過去扶、丟煙照常（`approachBlocked`）；`AiSupport.moveToCover` 威脅換方向超過 `AiTuning.COVER_REDIRECT_DEGREES` 就作廢舊掩體，`findCover` 兩組進度 `scan`／`scanAlt`；`AiMicro` 躲狙中（`antiSniper.active()`）不做閃身騙槍與間距推擠；`AiHearing.evadeBlast` 走保命反應時間；監控器第二列加 `[戰術: …]`（`AiBrain.tacticName`），1 秒內切換超過 3 次寫日誌（[battle_royale.ai] `logTacticFlipping`，預設關）。
- AI 補強（修正規劃）：投擲物由 `AiHearing.pollThrown` 每 2 tick 掃描並觸發緊急中斷；被爆炸傷到走 `AiHearing.evadeBlast`；露天目標躲起來超過 30 tick 走 `AiCombat.openHide`（找掩體或蹲低橫移，共 80 tick）；扶人時隊友在狙擊應變中不暴露去扶（瀕死例外）；槍線超過上限先丟優先序最低者。
- AI 不站樁：長距離蹲射停步有上限並橫移、隊友擋線側移（`AiCombat.sidestepForLine`）、露天架槍最多 30 tick（`OPEN_HOLD_TICKS`）、高點扇形掃視（`AiHighGround`）。
- AI 強度數值：保命反應、首發延遲、抖動倍率、最大轉角、變速落後、認知係數一律在 `AiDifficultyResolver.Tier`；保命通道走 `AiReactionHelper.survivalDelay`、首發走 `firstShotDelay`；`snapLook` 有轉角上限（每 tick 總轉角不超過 `Tier.maxTurn`，同 tick 轉向段不重複轉），精準對位用 `snapLookPrecise`；`AiCombat.fire` 夾角超過 `AiTuning.aimedEnough` 就不開槍（8 度，6 格內 20 度）。
- AI 左右換邊一律用 `SideSwitch`（隨機段長，不可再寫 `(now / N) % 2` 這種固定節拍）。
- AI 尋路排隊與卡住：排隊中沒有路線只在前方淨空才直走（`AiNavigator.frontClear`）；卡住檢查 `STUCK_TICKS`＝20、進度看門狗 `AiProgress.LIMIT`＝40。
- AI 掩體與打藥：掩體好壞一律問 `AiCover`（分級、扇形三射線、內縮停靠），找掩體用 `AiSupport.findCover`（分幀，射線預算 `AiRayBudget`；回 null 先看 `coverPending()`，一次性決定才用 `findCoverNow`），走進掩體用 `approachCover`（這段設 `precisionStep`，微操不可改方向）、必須蹲著用 `forceCrouch`；貼臉反打 `AiArbitrator.checkCloseQuarters／checkHealBreach`，換人只能走 `focusOn`（保留強度反應時間）；追擊只在進攻狀態（`engage(目標, true)`）。
- 大廳選單提示 `ui/LobbyMenuHint`；競技淘汰等結算＝`BRStatePacket.waitingResult()`（phase 無＋selfState 淘汰），客戶端鎖選單鍵。
- AI 遠距狙擊應變 `AiAntiSniper`（仲裁器在掩體與警戒狀態呼叫；只收帶誤差的開火位置）；掐雷 `AiCombat.releaseReady`（手雷引信、初速在 `COOK` 表，換槍包或改資料檔要同步）；炸牆打人 `AiBreach.wallBang`；道具對 AI 的強制效果一律加在 `AiPranks`（`afterInput` 為移動與走火），敵我不分認錯的隊友會在 `contacts` 裡，寫小隊情報前先問 `AiSenses.mate`；燃燒瓶餘火擊殺歸屬 `core/IncendiaryAttributionTracker`。
- AI 分級身法 `AiMovementTacticsEvaluator`（權限、冷卻、連段、翻牆高度上限 `climbLimit`、落點檢查 `safePath`；起跳與空中趴下在 `tickFrame` 排程，放在微操之後）；轉角側移拉出 `AiCornerPeek`；連續蹬牆往上 `chainUp／tickChain`（只在滑牆中觸發）；矮開口爬入 `AiPathfinder.lowClimb`→`AiNavigator.lowClimb`。
- AI 特殊道具：會用的清單 `AiSupport.canUse`，施放一律走 `AiSupport.useSpecial`（回傳 false＝沒用成）；拋物線、誤傷檢查、脫身與穿牆術在 `AiGadgets`，新增範圍型道具要補 `impactRadius` 或 `auraRadius`。
- AI 投擲物一律經 `AiBallistics` 在生成時解算；靜步 `AiBrain.sneaking`、貼臉中斷 `checkCloseThreat`、預瞄 `AiCombat.holdAngle`。
- 身法：規則與數值 `core/WallMovementMath`、狀態 `core/WallClimb`（跨翻／窺探／滑牆／蹬牆跳，AI 掛牆由 `AiMovementTacticsEvaluator` 控制）、空中操控 `core/AirStrafePhysics`、飛撲 `core/ProneManager`＋`ui/ClientDive`、武器鎖一律問 `core/DiveLock`、開火禁跑 `gun/SprintLockout`、樓梯 `core/StairStepAssist`；客戶端輸入與手臂 `ui/ClientWallClimb`。
- 穿透戰術玻璃（計畫書 30）：`block/PgPassGlassBlock`／`PgPassGlassPaneBlock`（各 18 色，id `tactical_pass_<色>_glass`，只在創造分頁；子彈穿過靠 `data/tacz/tags/blocks/bullet_ignore.json`，近戰與爆炸打不壞，`BlockLedger.isGlass`／`isMeleeBreakable` 與 `PgGlassHelper` 都排除它；舊戰術玻璃顯示名稱改為「○色連接玻璃」）。原版樹葉（計畫書 31）：生物走得進去（`BlockCollisionMixin`，樹葉視覺形狀維持整格讓 AI 視線被擋）、緩速緩降 `events/LeavesEvents`、子彈穿過並扣耐久 12（`TaczBlockShapeMixin`→`BlockDurability.bulletThroughLeaves`）。
- 自製戰術玻璃：`block/PgTacticalGlassBlock`（整格）、`PgTacticalGlassPaneBlock`（玻璃片）、18 色 `TacticalGlassVariant`；玻璃判斷與名稱對應 `core/PgGlassHelper`，外部玻璃轉換 `/pg migrate_glass`（`data/GlassMigration`；全伺服器 `all confirm`＝`data/GlassServerJob`）。
- 戰術拋繩梯（投擲物，不是特殊道具）：方塊與展開 `block/RopeLadderBlock`、受擊 `RopeLadderDamage`、加速 `RopeLadderEvents`、物品與飛行 `item/RopeLadderItem`／`RopeLadderProjectile`；子彈走 `GlassEvents.onBulletHit`、近戰走 `MeleeGlassPacket`；`WallClimb` 不把它當牆，AI 會爬但不撿不丟。
- 團隊場地重生點保護預覽：客戶端快取與尺寸 `client/ArenaCampPreview`、3D 框 `ui/ArenaWorldRenderer`、設定頁 `ui/AdminPanelScreen`、同步 `AdminPanelPacket.campSync`、指令 `/pg arena map preview`。
- 大逃殺地圖生成：主題 `data/BRMapPresets`、佈局 `BRMapLayout`（改規則要升 `LAYOUT_VERSION`）、施工 `BRMapGenerator`、佈局紀錄 `BRLayoutStore`、小建築與微據點 `admin/build/WildStructures`（新樣式 `WildSmallBuildings`／`WildMicroSites`、地區建材 `WildPalette`、小掩體 24 種 `WildCovers`（列舉順序會存檔，只能往後加）；新增後 `WildStructuresWalkTest` 會自動檢查走不走得到）、樓梯用 `BuildingCanvas.staircaseZ／staircaseX／cornerStairs`（起點前留 2 格、上下層不可相貼，`StairFlightTest` 會檢查）、物資密度補足 `Plan.extraLootRatio`→`BuildingCanvas.addExtraLoot`；重製只認主題名稱，不可用半徑配對。；祭壇分區平均放 `BRMapLayout.placeAltars`、只搬祭壇 `relocateAltars`（`LAYER_ALTAR`，不可與其他層混用）、清假紀錄 `AltarLedger.pruneMissing`
- 大廳 `core/LobbyManager`；TACZ 只能在 `compat/` 以反射存取。
- 進化護甲 `core/EvoShieldSystem`（全身制一池護盾，存胸甲 NBT，皮革15、每級+15；HUD 在原版飢餓值位置 `ui/ArmorPaperDollHud`；玩家與 AI 的減傷只走這裡，不再用防彈百分比與耐久；大逃殺進化進度 150／450／900 升級：進度＝累計傷害＋擊倒敵人與扶起隊友各 +50（`EvoShieldSystem.awardProgress`）＋進化核心 `item/EvolutionCoreItem`（讀條 5 秒 +150、不能堆疊、紅甲不能用；物資箱 medical 稀有、空投必有一個；AI 安全時會用，`AiItems.findCore`））：扣盾在 `events/ArmorEvents`（LOW，不可調早），同步 `ArmorShieldSyncPacket`→`client/ClientArmorState`→`ui/ArmorPaperDollHud`；判斷護甲好壞用 `armorScore`、缺盾用 `totalMissingShield`，給新護甲用 `initializeArmor`。
- 護甲電池 `item/ArmorBatteryItem`（小型 3 秒補 15、大型 5 秒補滿，讀條到時間才瞬間生效；護盾已滿時不能用（0.63.0 起，升級改用進化核心）；讀條不會被受傷打斷（只有倒地、死亡、取消、飛撲、攀爬等會停），醫療品同；堆疊小型 4、大型 2、Surv12 2；數值 `BatteryCharges`；屬 HEALING 標籤但不是補血，AI 判斷用 `AiItems.isBattery`；單擊自動讀條 `ui/ClientBattery`）。
- 容量制背包（0.67.0，只用於大逃殺）：`modes/br/Capacity`（容量 150＋150×背包等級，重量表在 `weightOf`；撿取走 `HotbarRules.insert` 只放得下的部分，超重的點擊由 `violations` 還原；主背包 27 格全開；AI 看 `AiLoot.hasRoom`）；按背包鍵先問伺服器 `OpenNearbyPacket`→`events/NearbyOpen`，附近所有物資箱與地面物品合成 `block/PackMenu`＋`ui/PackScreen`（仿 PUBG 三欄：附近／背包／裝備，格子在畫面外、畫面自己排版；準心指墓碑或假箱走 `use`），沒有才回 `OpenInventoryPacket` 開物品欄（`ui/ClientNearbyOpen`）；容量 250＋150×等級。道具放的方塊擋爆炸一律問 `DeployedStructures.shielded`，火焰燒迷宮走 `DeployedStructures.ignite`；子彈穿過並打破玻璃在 `GlassEvents.pierceGlass`（由 `TaczBlockShapeMixin` 呼叫）；地面物品改手動撿取 `events/ManualPickup`＋`ui/ClientGroundItems`；旁觀切換 `SpectateCyclePacket`（`[`／`]`）。
- AI 戰術除錯分析儀 `item/AiTacticalAnalyzerItem`＋`modes/br/ai/AiMatchStatsTracker`（只收統計，不影響決策；開關在 `AiConfig`；戰報 `logs/provinggrounds/ai_stats/`）。

特殊道具（113 種）：
- 偵測：簡略的敵人偵測器、敵人偵測器、敵人偵測器加強版、簡略的爆破敵人偵測器、爆破敵人偵測器、爆破敵人偵測器加強版、雷達脈衝、偵查地雷、無人偵察機、X 光透視眼鏡。
- 機動：彈簧鞋、靜音靴、傳送珠、回溯點、回溯點加強版、隱形斗篷、強心劑、一雙溜冰鞋、送大家一雙溜冰鞋、無實體化、擬態、殘影分身、重新跳傘器、多人重新跳傘器、多人重新跳傘指定器、DASH、鉤索、升空風場、彈簧跳板、穿牆術、縮小化。
- 防護：擊退盾、煙幕彈、不死圖騰、護盾泡泡、急救針、護甲修復包、強化護甲修復包、圈外庇護、臨時雪牆、巨大化、全反擊護盾、死屍偽裝、摺疊防彈掩體、結構修補泡沫、戰術空橋、速成戰術鷹架、防爆沙包碉堡、違章建築、給我上去！、前方道路施工、霍格華茲樓梯、鬼打牆。
- 攻擊控場：致盲珠、擊退風暴彈、地雷、燃燒地雷、震爆地雷、毒氣彈、定身球、火焰鑽頭、雷神錘、雷神錘加強版、磁人手榴彈、炸彈包、龍息彈、阿拉花瓜、微型黑洞、冰凍彈、火牆、靜電線圈、震盪聲波彈、緩速球、臭臭彈、硫酸雨、這是我50年不洗頭為你積的一場雪、快乾水泥、閃光絆線、震盪絆線、定身絆線、這不是外掛?。
- 干擾趣味：假的普通箱、假的中階箱、假的高階箱、信號槍、不可控的洗腦工具、賭徒釣竿、沒救的賭徒釣竿、欸你看、欸你們看、欸幹你手上有蟑螂、領域展開:刀戰、敵我不分、被害妄想症、123木頭人、走火詛咒、簡陋的空間交換器、空間交換器、顯示干擾器、過熱詛咒、假聲產生器、假的信號槍（名稱與說明跟真的完全相同，落地是假箱）、大頭模式、你的鍵盤進水了、GO TO SLEEP、盲狙大師、這把槍太重了、你媽有告訴你你忘記換彈了嗎、高敏手感好、ㄟ你踩到...地板了、欸伺服器卡了、你的褲子脫線鉤到我的鞋子了、這不是我的視角。

## 4. 開發與省額度規範（強制）
- 全程用繁體中文回覆與寫註解。
- 嚴禁主動執行 `./gradlew build`、`runServer`、`runClient`、檔案搬移、打包壓縮等耗額度指令；改完只列修改檔案清單，使用者自己跑「一鍵編譯與部署.bat」測試。
- 新增特殊道具先參考註冊表與現有寫法，不重複掃描無關檔案。
- Mixin 優先 `@Inject`／`@ModifyVariable`，嚴禁 `@Overwrite`。原版類別不可用 `@Shadow`（無 refmap，正式環境會失效），改用轉型存取。
- 新增或修改物品後，同步更新 CLAUDE.md 與 GEMINI.md 的第 3 節。
- `.json`／`.mcfunction` 用 UTF-8 無 BOM。接手先讀 `docs/HANDOFF.md`；與另一個 AI 輪流，不切分支、不覆蓋他人未提交修改。
