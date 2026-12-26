# 計畫書 50：自製手榴彈改用 TaCZ 動畫引擎（使用者已決定，尚未動工）

## 結論
- TaCZ 槍包格式本身沒有投擲物；lrtactical 的 M67 是用 TaCZ 的動畫引擎（`AnimateGeoItemRenderer`、`BedrockAnimatedModel`、`LuaAnimationStateMachine`、`ItemAnimationStateContext`）自己做的。我們要照同樣方式，在自己的程式裡用這套引擎，**不依賴 lrtactical**。
- 授權：不可複製 lrtactical 的模型、貼圖、動畫、Lua（美術保留所有權利，程式 GPL-3.0）。一律原創；Lua 狀態機自己寫（只參考它的結構：軌道行、軌道、PLAY_ONCE_HOLD、put_away 動畫與 `getPutAwayTime`）。

## 需要的東西
1. 編譯期依賴：`build.gradle` 加 `compileOnly fg.deobf('blank:tacz-1.20.1:1.1.8-hotfix')`（libs 已有 jar）。`com.tacz` import 仍只能在 `compat/`（`checkImports` 任務）。
2. 渲染器：在 `compat/` 做 `PgGrenadeRenderer extends AnimateGeoItemRenderer<BedrockAnimatedModel, PgGrenadeContext>`，`PgGrenadeContext extends ItemAnimationStateContext`（欄位：usingTick、using、prepareTime、stackCount、模式高／低拋）。以 `IClientItemExtensions` 掛到 `GrenadeItem`。
3. 資產（原創）：`assets/provinggrounds/geo_models/grenade/frag_grenade.json`（基岩版模型：手榴彈、雙手、插銷骨骼）、`animations/grenade/frag.animation.json`（draw、put_away、idle、pull_pin、pin_hold、throw_high、throw_low、switch_low／high）、`scripts/frag_grenade_state_machine.lua`、貼圖。我用程式產生，但沒有 Blockbench 目視，位置要靠使用者實測回饋。
4. 切換收放：TaCZ 引擎的 `getPutAwayTime` 對應 `EquipLock.putAway`；從槍切到手榴彈的收槍動作由 TaCZ 自己的 `AnimateGeoItemRenderer` 流程負責（槍收起後才取出新物品），這就是使用者要的行為。
5. 保留功能：左鍵高低拋（`GrenadeModePacket`）→ 傳進 context；準心進度條、掐雷、切格收彈（保留手榴彈、引信重置）、7 格爆炸、AI 投擲（走 `AiCombat.COOK`，不碰渲染）都不動。
6. 移除：`ClientGrenadeHand`、`ShoulderArm` 的手榴彈用途、`ClientEquipAnim` 的手榴彈分支（空手與其他物品的下壓維持）。

## 分批
- 批 1：編譯依賴＋最小渲染器＋極簡模型與 idle／draw／put_away，確認載得進去、切槍有收槍。
- 批 2：拔銷、預備、丟出、高低拋切換動畫與 Lua 狀態機。
- 批 3：雙手掏出／收起、掐雷切格收彈，移除舊的手臂程式。

## 風險
- TaCZ 1.1.8 內部 API 改版會壞（要鎖版本）。
- 渲染器用到 TaCZ 內部類別，需實機測試；無法在建置階段驗證畫面。

## 批 1 查證紀錄（0.78.9）
- TaCZ 從模組 jar 載入資源包的方式：jar 內放 `assets/<命名空間>/gunpack_info.json`（lrtactical 也這樣），之後 `ClientAssetsManager.getBedrockModelPOJO／getBedrockAnimations／getScript(id)` 就能取得模型、動畫、Lua。所以我們在 `assets/provinggrounds/` 放 `gunpack_info.json`、`geo_models/`、`animations/`、`scripts/`。
- 建立方式（對照 lrtactical `ThrowableDisplayInstance.create`）：`new BedrockAnimatedModel(pojo, version)`（`BedrockVersion.isLegacyVersion` 決定版本）→ `Animations.createControllerFromBedrock(動畫檔, model)` → `new LuaStateMachineFactory().setController(..).setLuaScripts(script).build()`。
- 渲染器繼承 `AnimateGeoItemRenderer<BedrockAnimatedModel, CTX>`：`initContext／updateContext／getStateMachine／getModel／getTextureLocation／getPutAwayTime／renderFirstPerson`，第一人稱時 `stateMachine.processContextIfExist(更新 context)`→`update()`→`model.render(...)`→`cleanAnimationTransform()`。
- 收槍相容：渲染器的 `getPutAwayTime` 與 TaCZ 的切換流程相連，這是從槍切到手榴彈會播收槍的關鍵。
- 狀態：已加 `compileOnly` TaCZ；渲染器與資產尚未寫。
