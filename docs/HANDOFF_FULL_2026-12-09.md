# 交接文件（新對話先讀這份）

> 最後更新：2026-12-09。舊的完整紀錄在 `docs/HANDOFF_ARCHIVE.md`（1.20.1 時期，路徑與分支多已過時）。
> 專案根目錄：`C:\mcdatapack\proving-grounds-mod`（Windows）。

## 1. 目前狀態
- 分支 `feat/upgrade-mc26`；Minecraft `26.3`／NeoForge `26.3.0.119`；`mod_version=0.52.15`；通訊協定 `PGNetwork.VERSION = "56"`。
- HEAD `6625f36`，之後多輪改動**全部尚未提交、未推送、未部署**（`git status` 164 項）。不要 stash／reset／切分支。
- 產物：`build\libs\provinggrounds-0.52.15.jar`（2026-12-09 09:08，含下方「衝刺握姿與第三人稱槍械比例」）。
  固定驗證指令通過，255 項測試 0 失敗。之後有人改檔要重建。
- 統合核對：四批的檔案、資源與接線都在，沒有看到互相覆蓋或缺檔；`provinggrounds.mixins.json` 三批新增的項目並存。
  這是靜態核對，**不等於實機正常**。
- 不要同時開多個對話改同一資料夾：這次四個對話互相干擾建置（`clean` 會刪掉別人建置中的檔案）。
- 已完成並通過建置：
  - 衝刺舉槍、舉槍鎖定（不能開鏡／開火）、身法手臂動畫、`equip`／`raise`／`holster_fast`。
  - 窺探按鍵分離（S 不掉落）、4 格複合牆漏洞、低矮空間姿態預切換、Glock 半自動、彈道依真實槍口。
  - Glock 四層聲學＋三道 DSP 全套音檔（玩家回饋仍不滿意，見第 6 節第 6、7 項）。
  - 最新「第一批」：持槍鏡頭步伐晃動恢復、窺探視高固定、複合牆可貼牆滑行、蹬牆跳→窺探→翻越、階梯落點對齊。
  - 「身法碰撞與判定修正」4 項（只過建置與單元測試，**未實機**；測試 `core/V064SlabSlideStairTest`）：
    1. 窺探掛點高度改取玩家實際碰撞箱頂面（`shapeTopY`／`peekFeetY`）。注意：一般半磚改前讀到的頂面高度
       依程式推斷本來就相同，**原始回報的成因未確認**；若實機仍不同，需記下牆的方塊組合。
    2. 玩家貼牆滑行碰到牆緣一律停在窺探（`slideLedgeAlwaysPeeks`）；AI 維持原規則。
    3. 翻越階梯：往牆內多試探到最高階（`STAIR_LANDING_FORWARD_STEPS`）、路徑上樓梯暫不碰撞
       （`ignoresStairCollision`）、鏡頭不做 0.15 外推。
    4. 蹬牆跳接窺探翻不上去（成因為讀碼推斷）：進窺探改送 `ACTION_PEEK`；伺服器在滑行／蹬牆跳中
       且位置吻合時補登記掛牆（`adoptableHang`），翻越不再被回絕。

  - 「第一人稱手部與槍械動畫」3 項（只過建置與單元測試，**未實機**；測試 `ui/V066RetractContinuitySprintTest`）：
    1. 飛撲收尾新增 0.26s 收手（`ui/HandRetract`、`ClimbArmPose.DIVE_STOWED`），雙手沉出畫面後才播 `raise`；
       代價：飛撲後可開火時間晚約 0.26s。只套用在飛撲手臂；翻越／蹬牆跳收尾未改。
    2. 防回朔：換軌道一律從畫面上實際姿態混成；旋轉走最短弧；換彈／上膛進度只進不退
       （`ReloadTimeline.monotonicProgress`）；連射交接殘留後座（`client/anim/RecoilContinuity`）；
       換彈開始／結束槍與雙手 0.14s 過渡（`client/anim/PoseContinuity`）；開鏡中後座倍率改漸變。
    3. `sprint` 改下半圓 U 形（`SPRINT_SWING_X`／`SPRINT_BOTTOM_Y`），只有這條軌道重生後有變。
  - 「Glock 開火後座動畫」2 項（只過建置與單元測試，**未實機**；測試 `gun/V054AnimDevToolsTest`、`ui/V066RetractContinuitySprintTest`）：
    1. `fire`／`fire_last`：0.030s 瞬爆到峰值（Cubic Ease-Out），之後 0.19s 指數阻尼回正
       `(1+5u)e^(-5u)`（峰值先頓住再拉回、尾段緩收）。沒用單純指數：舊版就是單純指數（時間常數約 57ms）。
    2. 連射疊加：`client/anim/RecoilContinuity` 把畫面上當下的偏移照同一條曲線回正，再加上新一發；
       取代舊的 12ms 交接淡出。換彈、切槍時清掉。調手感要同時改 `generate_gun_models.py` 與該類別的三個常數。
    - 彈道**刻意沿用舊後座曲線**（內建公式，`ProceduralBlendLayer.ballisticWeaponPose`）：彈著點行為不變，
      代價是回正途中畫面槍口（含雷射）與彈道有落差，以射速上限連點時擊發瞬間推算不到 1 度。使用者若要彈道跟畫面走，拿掉這段即可。
  - 「配件破圖與背包外觀」2 項（開發版客戶端自動截圖看過，**使用者未實機**；測試 `gun/V067AttachmentBackpackModelTest`）：
    1. 裝配件變紫黑方塊的成因：第一人稱用 `ITEM_MODEL=provinggrounds:pg_mounted_*` 畫配件，但缺
       `items/pg_mounted_*.json`。已由 `generate_gun_models.py` 產出 7 個。順帶修左手持槍時配件橫移（一律用右手情境）。
       截圖確認紅點／消音器／補償器／紅外線／垂直握把；擴容彈匣被手擋住、三角握把沒截到。
    2. 背包改立體模型：`py scripts/generate_backpack_models.py`（`upgrade_textures_128.py` 不再碰背包）。
       卡其輕型／鋼藍雙側袋／碳黑橘＋頂包・睡墊・背架；識別牌橫條數＝等級。只有物品外觀，玩家身上沒有穿戴模型。
    - 已知未處理：左手持槍時槍身倒角零件飄在照門上方（`BedrockGeoRenderer` 只鏡像旋轉中心、沒鏡像方塊，讀碼推斷）；
      擴容彈匣外套掛在 `gun_body`，換彈抽彈匣時不跟著走（讀碼推斷）。
  - 「空倉切槍與戰術道具交互」3 項（**未實機**；測試 `gun/V067EmptyDrawLadderMedkitTest`）：
    1. （已被下方「切槍只抬槍」取代；`drawClipFor` 已移除。）
    2. 戰術拋繩梯（需求裡的「戰術樓梯」，依程式判斷指它）：子彈與近戰打任何一節都扣鉤爪耐久 4
       （子彈 1、近戰 2，`block/RopeLadderDamage`）。鉤爪擋子彈、垂掛段穿過；先打中人則梯子不扣。徒手不算近戰。
    3. 醫療包（AI-2／CAR／Surv12）滿血也可讀條並消耗。護甲電池未改。
    - 驗證狀況：當時另有對話同時在改同一資料夾，**正式資料夾的完整建置沒有通過紀錄**。在暫存副本跑完整指令：
      226 項中 1 項失敗（別的工作的 `ui/V067CreativeInventoryTest`）；副本拿掉該檔後 220 項全過、建置成功。
      各對話做完後要在正式資料夾重跑一次。（之後已在正式資料夾重跑通過，見本節開頭。）
  - 「創造模式背包操作與特殊物品欄」2 項（只過建置與單元測試，**未實機**；測試 `ui/V067CreativeInventoryTest`）：
    1. 清單／搜尋分頁：空游標在快捷欄按住左鍵 → 掃過其他格（蓋紅色）→ 移進物品清單區，一起刪除；沒進清單區就放開
       則只有第一格留在游標上、其他不動（`ui/CreativeDragDelete`＋`ui/ClientCreativeDragDelete`）。原版沒有這個手勢。
       這些分頁只看得到快捷欄 9 格；主背包 27 格在「物品欄」分頁，那裡沒有清單區，**本次未加拖到刪除格的手勢**。
       順帶修 `ui/ShiftDragMove`：清單分頁 Shift 拖曳原本用錯格子編號（會動到合成／防具格），改成同原版直接清掉。
    2. 特殊物品欄放不進去（成因為讀原版原始碼推斷）：創造畫面的選單自己覆寫 `canDragTo`，點擊時滑鼠稍微移動就被
       當成拖曳分堆，物品欄選單卻拒收該格，整次點擊無效。`mixin/CreativePickerMenuMixin`（客戶端）讓兩邊規則一致。
       **單元測試以專用伺服器啟動，無法驗證此 mixin 真的注入**；`required=false`，失敗也不會報錯，要實機確認。
       封包格式未改（協定仍 56）。
  - 「下樓腳步聲、成就教學、原版迷霧」3 項（**使用者未實機**；測試 `ui/V067StairSoundDeclutterFogTest`）：
    1. 下樓腳步聲（`core/StairStepAssist`＋`mixin/StairStepSoundMixin`）：移動開始時在地面、移動後離地、沒有上升、
       腳下 0.62 格內有樓梯時，照原版步距補一聲（本人與別人聽到的都走同一路徑）。只處理 `StairBlock`，半磚未處理。
       成因是讀碼推斷，聲音有沒有補齊、會不會一步兩聲要實機聽。
    2. 成就（`mixin/PlayerAdvancementsMixin`）：有畫面資訊的進度一律不掛觸發器、不授予、不傳給客戶端
       （含其他資料包的；舊進度檔不刪）。沒有畫面資訊的配方解鎖照常。客戶端（`ui/ClientVanillaDeclutter`）擋成就／
       配方解鎖／教學彈窗、成就畫面打不開（暫停選單按鈕按了沒反應），`options.txt` 的教學步驟會被寫成完成。
       00:18 開發版紀錄：mixin 有注入，客戶端只收到 2 個配方進度。
    3. 迷霧（`ui/ClientClearView`）：清掉距離霧、雨霧、渲染距離邊緣霧、水下霧。**刻意保留**失明／黑暗效果、
       岩漿與細雪內的霧、天空與雲漸層。毒氣霧與暴雪霧改為固定從 0～1024 格漸變（`ClientSpecial`、`ClientPlan15`）。

  - 「全第一人稱槍械動畫套用阻尼回正」（只過建置與單元測試，**未實機**；測試 `gun/V068DampedSettleTest`）：
    1. 共用曲線：`generate_gun_models.py` 的 `settle`／`arrive`／`Impact`，Java 對應 `client/anim/DampedEase`
       （`DAMPING 5`、回正過衝 `0.05`、分界 `0.5`，兩邊要一起改；開火也用同一條 `settle`，開火資料沒變）。
    2. 撞擊點（0.03～0.035s 到峰值 → 反向過衝約 18～20% → 阻尼收回）：退匣、拍匣、空倉滑套撞回、切槍上膛、
       退彈按卡榫與滑套鎖住。滑套與彈匣本身的軌道沒改，動畫總長與聲音時間點沒改。
    3. 回正（超過目標 5% 再阻尼收回）：兩種換彈與退彈收尾、`equip`、`raise`、`inspect`、握把近戰收招、
       衝刺放下槍（`BedrockKeyframeAnimator.settleTo`）。
    - 刻意沒改：`holster_fast`（0.15s 直接離開畫面，沒有回正點）、換彈開始／中斷的 `PoseContinuity`、
      走路↔待機的 0.12s 混成、近戰武器動畫。
    - 注意：空倉換彈收尾只有 0.21s、`equip` 只有 0.21s，阻尼尾段短；實機覺得太急就得加長動畫
      （要同步改伺服器時間、`ReloadTimeline`、音效時間點）。彈匣插入後阻尼尾段會被下一個動作蓋掉。
    - `inspect` 與握把近戰目前沒有遊戲內觸發（Java 沒有呼叫），只能用 `/pganim` 看。
    - 衝刺放下槍的過衝期間，槍口（彈道跟著畫面槍口）會比持槍姿勢低約 1.5 度，不到 0.1 秒。
  - 「第三人稱持槍、射擊與身法動畫」（開發版客戶端自動截圖看過本人 F5，**使用者未實機、多人未測**；
    測試 `client/V069ThirdPersonRenderTest`）。2026-12-09 00:56 完整指令通過，244 項測試 0 失敗。
    1. **原本整套第三人稱姿勢在 26.3 版從未執行**：NeoForge 在 `createRenderState` 最後 `resetRenderData()`，
       `LivingRendererMixin` 較早寫入的實體 ID 被清掉。改在 `PgClientCompat.registerRenderStateModifiers` 寫入。
       **同一修正也讓這些原本沒作用的功能開始生效，需實機確認**：趴姿貼地旋轉（`ProneAnimMixin`）、身法中隱藏手持物與
       特殊道具預瞄模型（`ItemInHandLayerMixin`）、變身史蒂夫／護盾破碎時隱藏防具（`ArmorHideMixin`）、
       無實體化幽靈外觀（`LivingRendererMixin`）、開傘舉手與護甲電池手勢（`HumanoidArmsMixin`）。
    2. 站／蹲／開鏡持槍：雙手與槍整組跟視角俯仰（`TacticalThirdPersonPose.solveGunHold`），副手肩膀前探 1～2 像素搆握把。
    3. 開火：`core/ThirdPersonFire`（0.03s 踢起、阻尼回正、舉槍保持 0.45s），由伺服器彈道封包觸發
       （96 格內都收得到；不用改協定，仍 56）。趴下後座較小。換彈姿勢改成漸入漸出。
    4. 順修：客戶端 `GunCompat.aimProgress` 對任何實體都回傳本機玩家進度（別人／Bot 會跟著你開鏡），第三人稱改用同步值。
    5. 身法（窺探、貼牆滑行、翻越低／中／高、蹬牆跳、飛撲）沿用 `Hitbox.computeLimbPose`，算式與碰撞數值沒改。
       「滑鏟」不存在（`docs/plans/2026-12-05-*` 定案不新增），未做。
    - 畫面與命中判定的差異：持槍手臂角度與肩膀位移只改畫面；趴下持槍雙臂畫面上前移 2 像素（避免槍插進臉）。
    - 已知未處理：趴下時身體離地約 0.1 格（`PRONE_Y`，判定共用常數，未改）；第三人稱槍口火光／拋殼位置仍是
      眼睛固定偏移（`ClientGunAnim.computeWorldSocket`），不跟模型槍口；趴下中沒有換彈手勢；
      身法中模型朝向牆面，伺服器部位判定用視角朝向（讀碼推斷）；`ClientGunAnim` 等其他地方呼叫
      `adsProgress(別人)` 的行為沒查。

  - 「切槍只抬槍、空倉換彈才上膛」（只過建置與單元測試，**未實機**；測試 `gun/V070DrawRaiseReloadRackTest`）：
    1. 掏出武器一律播 `raise`（`WeaponHandling.DRAW_CLIP`），不論彈量；聲音只剩原有的輕握把聲（`ads_in`，0.28）。
       `weapon.equip` 音效與 `equip` 軌道還在資源裡，但槍械不再使用。**抬槍鎖定從 0.85s（17 tick）縮短為 0.4s（8 tick）**。
    2. 掏出「有彈但沒上膛」的槍不再補拉滑套（`tickForcedCycle` 直接設為已上膛，無動畫無聲）。
       來源例如 `PgGunOps.setLoaded`／`GunCompat.fillAmmo` 往空槍寫彈數。拉栓武器的拉栓循環保留（目前沒有這種武器）。
    3. **玩法改變**：空倉換彈不再於約 65% 先塞彈。打斷（切槍、身法、拿特殊道具）後仍是 0 發、備彈不扣，
       下次按 R 從頭播完整空倉換彈。
    - 戰術／空倉換彈的軌道與音效觸發本來就分開，沒改。量測第三版 `reload_empty.ogg`：拉滑套起音 1.46s、
      撞回峰值 1.64s，對應動畫 1.46s／1.65s。

  - 「衝刺握姿統一與第三人稱槍械比例」3 項（只過建置與單元測試，**未開遊戲看畫面**；測試 `client/V071SprintGripGunScaleTest`）：
    1. 第一人稱 `sprint`：槍身與雙手角度全程等於待機，只做 U 形平移（半幅 1.15px、最低 `SPRINT_BOTTOM_Y=-5.70`、前後位置同待機）。
       **依使用者要求取消「衝刺槍口上抬 25～35°」**。衝刺中第一槍的槍口線因此是水平的（彈道程式沒改）。
    2. 第三人稱衝刺：`TacticalThirdPersonPose.solveSprintHold`，用站姿握姿整組左右擺（±0.22 rad）＋兩端微抬；
       兩肩跟著同一旋轉位移（只改畫面），雙手相對位置不隨步伐改變。衝刺中開槍依舉槍比例過渡到射擊姿勢。
       連帶：第三人稱衝刺的紅外線改朝視線方向（原本固定斜向左上），不跟擺動。
    3. 第三人稱槍：scale 0.72→0.44、translation `[0,1.8,-1.6]`→`[0,0.7,-0.6]`（`gun_display`；7 個 `pg_mounted_*` 一起變）。
       槍長約 8.4→5.2 像素。單獨拿在手上的配件／彈匣／子彈物品（`attachment_display`）沒改。
       要再調大小：改 `tp_scale`，同時調 `tp_trans` 讓握把留在拳內，並更新兩個第三人稱測試裡的座標。
    - 第三人稱槍口火光／拋殼仍是固定偏移，槍縮小後可能離模型槍口更遠（讀碼推斷）。

## 待補齊項目（2026-12-09 統合時）
- `mixin/CreativePickerMenuMixin`：沒有任何自動驗證或啟動紀錄證明它有注入，只能實機確認。
- 創造模式「物品欄」分頁（主背包 27 格）沒有拖曳到刪除格的手勢。
- 左手持槍時槍身倒角零件飄在照門上方；擴容彈匣外套換彈時不跟著彈匣走（皆讀碼推斷）。
- 配件截圖缺三角握把，擴容彈匣被手擋住。
- 背包只有物品外觀，玩家身上沒有穿戴模型。
- 護甲電池的滿血使用規則未改（只改了三種醫療包）。
- 音效整套重製等試聽結果（第 6 節）。
- `CLAUDE.md`／`GEMINI.md` 仍寫 1.20.1 Forge 時期的環境與規則（例如禁止建置、版本更新要推主幹），與現況衝突。

## 2. 專案鐵律
- 嚴禁修改 `main` 分支與 `backups/` 目錄（含 `C:\mcdatapack\backups\`）與任何 1.20.1 舊目錄。
- 驗證指令固定：`./gradlew.bat clean check build --no-daemon --offline --console=plain`。
- 嚴禁自動執行 `一鍵部署.bat`、`tools/deploy.ps1`、`tools/release.ps1` 或任何打包部署腳本（部署由使用者手動）。
- 提交、推送要使用者開口才做；不提交機密與執行產物。下載任何東西前先問（檔名、來源、大小、用途）。
- `.json`／`.mcfunction` 一律 UTF-8 無 BOM。
- 槍械元件／插槽／第一人稱座標唯一來源是 `scripts/generate_gun_models.py`，Java 不寫死位置補丁。
- 使用者第一次做模組：用繁體中文，每步先白話說明；誠實區分「已實測／只編譯／未做」。
- 同一資料夾可能由 Gemini 輪流修改：動手前先看 `git status`。
- 不可退步的手感：Glock 高握與 Thumbs-Forward、開鏡手臂低於滑套、開鏡 Cubic Ease-Out（手槍 FOV 0.88）、
  COD 式後座、換彈右傾 42°、預設無準心、衝刺時握姿與待機完全相同（只平移擺動，不上抬）。

## 2.5 協作方式（使用者 2026-12-08 起，省 token）
- 一份計畫開一個新對話；做完更新本檔。一次只做 2～3 項同類工作，超過先建議拆法。
- 問題用「怎麼做 → 看到什麼 → 應該怎樣」描述；使用者改主意時先停下。
- 音效／動畫先做一個樣本給使用者確認，再做整套。
- 上一輪未實機試玩，先提醒試玩再開下一輪。簡單修改建議用較低思考強度。
- 第 6 節建議拆成兩個對話：「動畫」（5、8 項）與「音效」（6、7 項，先各做一個樣本）。

## 3. 戰術身法（`src/main/java/com/provinggrounds/`）
- `core/WallMovementMath.java`：純數學與常數（可單元測試）。`resolvePeekInput`、`isWithinClimbReach`（累計高度 ≤3.05）、
  `needsLowPoseNow`、`mergeSlideSurface`（滑行跨過 ≤0.55 凹槽）、`peekCameraY`、`resolveRampLandingY`、蹬牆跳速度與衰減。
- `core/WallClimb.java`：雙端狀態機。牆緣偵測 `detectLedgeWithTolerance`、窺探 `buildPeekTarget`、掛點翻越 `mantleFromPeek`、
  滑行 `computeSlideTargetAtSample`、蹬牆跳 `startWallJumpServer`／`triggerWallJumpClientLocal`、低姿態 `lowPoseDue`。
- `ui/ClientWallClimb.java`：按鍵判定與第一人稱雙手。`ui/StairCamera.java`／`CameraContinuity.java`：鏡頭位置。
- `core/ViewBobPolicy.java`＋`mixin/GameRendererBobMixin.java`：鏡頭晃動與手持晃動分開（`renderLevel`／`renderItemInHand`）。
- `mixin/BlockCollisionMixin.java`：正放樓梯是 45° 斜坡碰撞箱（`core/StairRampShapes`、`SlabRampShapes`）。
- 低姿態：`core/ProneManager.enterProneForClimb`、`core/PoseOverride`、`mixin/PlayerPoseMixin`。
- 牆緣／落腳淨空至少 1.0（0.5 格夾縫不能抓）；趴 1.0、蹲 1.5、站 2.0。

## 4. 武器範本、動作狀態機、第一人稱動畫
- 武器資料：`src/main/resources/data/provinggrounds/weapons/glock_17.json`；定義 `gun/WeaponDefinition`；
  範本測試 `gun/V052MasterTemplateTest`。
- 資產：`scripts/generate_gun_models.py` → `assets/provinggrounds/geo/glock_17.geo.json`、`animations/glock_17.animation.json`
  （重生：`py scripts/generate_gun_models.py`，不要用 `python`）；原始檔 `assets_src/bbmodel/`。
- 播放：`client/anim/BedrockKeyframeAnimator`（關鍵幀與混成）、`ProceduralBlendLayer`（開鏡／後座／握持鎖定）、`BedrockGeoRenderer`。
- 狀態機：`ui/ClientGunAnim.renderWithBedrockPipeline`（優先序：收槍 → 舉槍 → 換彈 → 衝刺 → 走／待機）。
- 軌道：`equip` 0.82s（槍械已不使用）、`raise` 0.36s（切槍與身法後都用它）、`holster_fast` 0.15s、`sprint` 0.56s 循環（時間跟腿部 `walkAnimation`）。
- 飛撲收尾順序：飛撲手臂 → 收手（`ui/HandRetract`，程式化，不在 json 裡）→ `raise`。
- 重量縮放與時間常數：`gun/WeaponHandling`；換彈事件時間點 `gun/ReloadTimeline`；鎖定 `gun/EquipLock`。
- 彈道：`gun/MuzzleLine`（槍口起點與方向，伺服器驗證 ≤60°、偏移 ≤1.0）、`gun/PgWeaponFireService`、`ui/ClientGunInput`。
- `sprint` 是下半圓 U 形：左右兩端最高、中線最低。
- 熱重載工具：`client/AnimDevTools`（`/pganim`）；`provinggrounds_anim_override` 裡的舊檔會蓋掉模組內新動畫。

## 5. 音效
- Glock：`scripts/glock_acoustics.py`（只用標準函式庫），指令 `py scripts/generate_audio_assets.py --glock-only`。
- 需要 `tools/bin/ffmpeg.exe`（本機檔、不進 git）。非 Glock 全套另需 numpy（`scripts/requirements-audio.txt`）。
- 輸出 `assets/provinggrounds/sounds/weapon/*.ogg`（單聲道 44.1kHz）；量測 `assets_src/audio_metrics.json`、
  事件時間 `assets_src/audio_cues.json`；測試 `gun/V056GunAudioTest`、`V059WeaponAcousticsTest`。
- 舊配方四層（試聽樣本以外的音效仍用）：Punch（約 200→90Hz，≤45ms）／Crack（3k～12kHz，0～12ms）／Mechanic（18～55ms 滑套兩擊）／Tail；單發 108～124ms。
- 舊配方三道 DSP：EQ（削 300～500Hz、抬 2k～5kHz）→ 慢啟動壓縮（attack 20ms）→ tanh 飽和（開火 drive 2.2、操作 1.5）。

## 6. 音效重製（2026-12-09 第三版樣本，**等使用者實機試聽**；只過建置與單元測試）
- 實機回饋紀錄：第一版「啾啾電子雷射／哨音」（掃頻、調頻、長單音正弦）；第二版啾聲**已確認消失**，但開火像低音鼓、
  換彈像敲玻璃杯「ㄎㄧㄣ」（高頻孤立正弦脈衝）。**音效禁用：掃頻／調頻、高頻孤立正弦、高 Q 帶通。**
- 第三版樣本三個檔，其他 ogg 逐位元不變：
  - `glock19_fire.ogg`：相對第二版量測 150Hz 以下 -5.0dB、2.5k～8kHz +6.2dB、整體約 +3dB；新增 `blast` 層（約 45ms 硬削波噪音）。
    `sounds.json` 這一項音量 0.88 → 1.0（再約 +1dB）。
  - `reload_tactical.ogg`：退彈匣＋插彈匣拍緊，之後無任何聲音。
  - `reload_empty.ogg`：同上＋滑套後拉與閉鎖，滑套段頻段較高。事件時間點都沒動。
- 換彈撞擊全部用限頻噪音（本體 350～950Hz），不含振盪器。配方在 `scripts/glock_acoustics.py`「試聽樣本」區塊
  （`metal_polymer_hit`、`latch`、`friction`、`sample_*`）。
- 舊配方仍用在其他音效，聽起來仍可能有啾聲或玻璃聲。
- **暫時狀態**：`sounds.json` 的 `weapon.glock19_fire` 只列 `glock19_fire`（`_b`／`_c` 檔案保留但不播），
  `V056GunAudioTest` 期望 1 個。整套做完要改回 3 個。
- 試聽：不裝消音器開槍；彈匣有子彈按 R 聽戰術換彈、打空後按 R 聽空倉換彈。
- 使用者滿意後才套用到：開火 `_b`／`_c`、`pistol_fire`、`unload`、`unload_mag`、`dry_fire`
  （`equip`、`reload_complete` 目前遊戲內不會播到 Glock 上，不必重做）。

## 7. 待實機驗收（都只有編譯與單元測試，沒人進遊戲確認）
- [ ] 遊戲能正常啟動（00:18 開發版客戶端曾進到單人世界、紀錄無模組錯誤；**正式 jar 與伺服器未驗證**）。
- [ ] 持槍走路／衝刺鏡頭有起伏、槍不亂甩；開鏡時不晃。
- [ ] 不同高度進入窺探，視野一樣高。
- [ ] 複合牆（1 實心＋半格空氣＋半磚＋2 實心）能滑行但不能爬 4 格。
- [ ] 同一面牆：滑行 → 蹬牆跳 → 窺探 → W＋空白能翻上去（單人與多人各試）。
- [ ] 滑行碰到牆緣停在窺探，不會自己爬上去。
- [ ] 從低側、側面、背面翻上樓梯：鏡頭不抖、不被推、落地不掉落或卡住；翻到一半按 A/S/D 取消不卡進樓梯。
- [ ] 半磚牆緣與完整方塊牆緣的窺探視野一致。
- [ ] 窺探：單按 S 不掉、空白鬆手、S＋空白後跳；1.0／1.5 格入口不卡。
- [ ] 抬槍中不能開鏡開火；半自動一按一發；各姿勢彈著點合理；多人連線彈道。
- [ ] 身法手臂、舉槍、衝刺擺動手感。
- [ ] 第三版開火、戰術換彈、空倉換彈樣本試聽（第 6 節）：爆裂感、有無玻璃聲、兩種換彈分得出來、音量、與動作對齊。
- [ ] 飛撲落地：雙手完全沉出畫面下緣，再從左右下方抬槍；收手中不能開火開鏡。
- [ ] 快速連點射擊、開鏡中按換彈、換彈結束、衝刺中開槍：槍身不往回抽。
- [ ] Glock 後座：單發有「踢上去、頓一下、慢慢回來」；腰射與開鏡快速連點不歸零、不抽動、不越疊越高；
      開鏡時照門不被抬得太誇張（若手感沒變，先清掉 `provinggrounds_anim_override` 舊檔）。
- [ ] 阻尼回正手感：戰術換彈、空倉換彈、退彈、切槍、身法後舉槍、衝刺停下：撞擊有「頓一下、晃回來」，
      收尾不等速、不抖、不像彈簧亂晃（若沒變，先清掉 `provinggrounds_anim_override` 舊檔）。
- [ ] 衝刺擺動呈 U 形（若沒變，先清掉 `provinggrounds_anim_override` 裡的舊檔）。
- [ ] 第一人稱衝刺：手腕與槍的角度和站立時一樣、沒有斜上；手臂後端沒有露出破口。
- [ ] 第三人稱衝刺（F5＋另一位玩家）：雙手持槍在胸前左右擺、副手不脫手、手臂與身體接縫不突兀。
- [ ] 第三人稱槍械大小合理，握把在手裡、不懸空不穿模（站、蹲、趴、開鏡；左右手；裝上各配件）。
- [ ] 切槍（有彈／空槍／剛撿到或剛補彈的槍）都只抬槍、只有輕握把聲，沒有拉滑套動作與聲音；抬完即可開火。
- [ ] 剩彈按 R：退匣插匣後直接回待機。打空按 R：最後拉滑套，聲音對齊。
- [ ] 空倉換彈中途切槍再切回：仍是空槍（滑套在後）、備彈沒少，按 R 從頭換。
- [ ] 戰術拋繩梯：打 4 槍（垂掛段或鉤爪）或近戰 2 下整條消失；射梯子上的人不會扣梯子。
- [ ] 滿血使用三種醫療包：能讀條、會消耗。
- [ ] 逐一裝上 7 種配件（含三角握把、擴容彈匣）：沒有紫黑方塊，腰射／開鏡／換彈時位置合理。
- [ ] 三種背包在物品欄、地上、手上一眼分得出等級。
- [ ] 創造模式「物品欄」分頁：拿特殊道具點特殊物品欄，**點的時候故意讓滑鼠動一下**也放得進去；可取出、可換成另一個；
      關掉再開、重新登入後還在。
- [ ] 創造模式清單／搜尋分頁：按住左鍵掃過快捷欄再移進清單區會一起刪（重開畫面不會復活）；沒移進去就放開不會多刪；
      Shift＋左鍵掃過快捷欄會清掉、身上防具不受影響。
- [ ] 下樓梯（走、衝刺、蹲、靜步）有連續腳步聲、不重複；跳下樓梯只有落地聲；別人聽得到你下樓。
- [ ] 進世界、撿物品、合成：沒有成就、配方、教學彈窗；按 L 不開成就畫面。
- [ ] 遠距離、雨天、地獄、水下沒有霧；毒氣彈與暴雪的霧仍正常；失明效果仍有效。
- [ ] 第三人稱（F5＋另一位玩家看）：站、蹲、趴、開鏡、開火、衝刺、換彈時槍在手上、副手貼槍；抬頭低頭不插進頭。
- [ ] 他人視角開火有後座；自己開鏡時別人和 Bot 不會跟著變成開鏡。
- [ ] 他人視角的窺探、滑行、翻越、蹬牆跳、飛撲姿勢正常，身法中手上看不到槍，結束後槍回來。
- [ ] 這次連帶啟用的功能：變身史蒂夫、護盾破碎隱藏防具、無實體化、特殊道具預瞄、開傘舉手。
- [ ] 伺服器與客戶端都換新 jar（協定 56）。
