# 專案靜態自我稽核與上線檢查清單 (Static Self-Audit Checklist)

- **稽核版本**: `0.48.0`（`gradle.properties`：`mod_id=provinggrounds`、`minecraft_version=1.20.1`、`forge_version=47.3.0`）
- **稽核基準提交**: `80e489f`（`fix(audit): enforce client/server boundary and rename legacy glass helper`）
- **建置與測試驗證**: `./gradlew.bat clean build check --no-daemon --offline --console=plain`（`BUILD SUCCESSFUL`，`SUITES=26`、`TESTS=86`、`FAILURES=0`、`ERRORS=0`、`SKIPPED=0`）
- **獨立打包驗證**: `build/libs/provinggrounds-0.48.0.jar`（`3,132,611` bytes，`1,517` entries，`assets/` 僅 `provinggrounds`、class 僅 `com/provinggrounds`，零第三方依賴混入）

---

## 一、 核心獨立化與第三方依賴剔除 (Standalone & Zero External Dependencies)

### 1.1 程式碼與設定檔殘留掃描
- [x] 全專案搜尋（排除註解與歷史遷移單元測試 `GunEngineStage4Test.java` 黑名單斷言字串）無殘留 `com.tacz` / `tacz:` / `lrtactical` / `connectedglass` / `supermartijn642` / `doomsday_decoration` / `fusion:`（僅剩原版 `MobEffects.CONFUSION`）引用。
- [x] 修正 `PgGlassHelper.isExternalConnectedGlass` 方法命名殘留，已更名為 `PgGlassHelper.isLegacyExternalGlass`（`src/main/java/com/provinggrounds/core/PgGlassHelper.java`、`src/main/java/com/provinggrounds/data/GlassMigration.java`）。
- [x] `src/main/resources/`（含 `data/`、`assets/`、`META-INF/`）靜態掃描外部命名空間命中 `0` 筆。

### 1.2 建置與包裝宣告 (`build.gradle` / `mods.toml` / `gradle.properties`)
- [x] `build.gradle` `repositories` 無 `flatDir` 或本機外掛目錄；`dependencies` 僅保留 Forge `1.20.1-47.3.0`、Mixin `0.8.5`（`compileOnly`）與 JUnit Jupiter `5.10.2`。
- [x] `META-INF/mods.toml` 僅宣告 `forge`（`[47.3,)`）與 `minecraft`（`[1.20.1,1.21)`）兩個核心依賴。
- [x] `gradle.properties` 確認 `mod_version=0.48.0`。

### 1.3 原生物品、彈道與方塊替換
- [x] 原生玻璃方塊 `PgTacticalGlassBlock`（`TacticalGlassVariant` 共 `18` 變體：無色、防眩光與 `16` 種染色）及資料遷移機制 `GlassMigration` 已完整就位。
- [x] 原生槍械、配件與彈藥註冊完畢：`pg_gun`、`pg_scope`、`pg_muzzle`、`pg_grip`、`pg_magazine`、`pg_stock` 與 `light_ammo`、`heavy_ammo`、`sniper_ammo`、`shotgun_ammo`。
- [x] 原生醫療、投擲與近戰物品註冊完畢：
  - 醫療品：`PgMedkitItem`（`ai2`、`carfak`、`surv12`）
  - 護甲電池：`ArmorBatteryItem`（`armor_battery`，`BatteryCharges` 三階段充能）
  - 投擲物：`PgThrowableItem` + `PgThrowableEntity`（`m67`、`rgn`、`molotov`、`flash_grenade`、`smoke_grenade`）
  - 閃光盾與近戰：`PgFlashShieldItem`（`flash_shield`）、`PgMeleeItem` + `PgMeleeOps`（`tactical_dagger`、`karambit`、`baseball_bat`）

---

## 二、 雙端隔離與專用伺服器安全 (Client / Server Isolation)

### 2.1 禁止伺服端／共用端引入 Client 類別
- [x] 靜態掃描共用端檔案（排除 `client/`、`ui/`、`special/client/`、`mixin/`、`gun/Client*`）零 `net.minecraft.client.*`、`com.mojang.blaze3d.*`、`org.lwjgl.*`、`Minecraft.getInstance`、`\bLocalPlayer\b`、`\bGuiGraphics\b` 引用。
- [x] 本次稽核發現 `compat/ClientActionSound.java` 位於非 client 套件，已搬遷至 `src/main/java/com/provinggrounds/client/ClientActionSound.java`（同步更新 `ActionSoundSyncPacket` 呼叫路徑並刪除原檔）。
- [x] 所有 `Minecraft`、`LocalPlayer`、`GuiGraphics` 與螢幕操作已隔離至 `ClientPacketHandlers`、`ClientModEvents`、`KnockbackShieldClientExt`、`client/`、`ui/`、`special/client/`。
- [x] Mixin 白名單檢查：`BlockCollisionMixin` 與 `DashSpeedCapMixin` 僅呼叫共用 `Player.isLocalPlayer()` 方法或含註解，無任何 client import。

### 2.2 事件訂閱標籤與渲染執行時期保護
- [x] 所有監聽客戶端事件之類別皆標註 `@Mod.EventBusSubscriber(..., value = Dist.CLIENT)`。
- [x] 本次稽核發現 `DiveLock.onClientTick(TickEvent.ClientTickEvent)` 位於無 `Dist.CLIENT` 宣告的 `DiveLock` 類別中，已改包入內部類別 `DiveLock.ClientEvents`（`@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)`）。
- [x] `ClientModEvents`（含 `ClientGunHudAndAds`、`PgHitMarkerHud`、`ItemProperties`、`ItemBlockRenderTypes`、`KeyMapping`）全程受 `value = Dist.CLIENT` 保護。

### 2.3 Item／Block 類別生命週期安全
- [x] `PgGunItem`、`PgMedkitItem`、`PgThrowableItem`、`PgFlashShieldItem`、`PgMeleeItem` 與方塊類別本身無直接註冊 `@SubscribeEvent` 或 `TickEvent`，邏輯皆由獨立 Service／Manager 處理。

---

## 三、 註冊管線、網路封包與資料驅動合規 (Registries, Networking & Data)

### 3.1 DeferredRegister 掛載完整性
- [x] `ProvingGroundsMod` 建構子依序呼叫 `PGBlocks.register(modBus)`、`PgSounds.register(modBus)` 與 `SpecialRegistry.register(modBus)`。
- [x] `PgSounds.SOUNDS`（`32` 項音效鍵）與 `SpecialRegistry.SOUNDS`（`gas_cough`，`1` 項）合計 `33` 項全部對應至 `assets/provinggrounds/sounds.json`。

### 3.2 網路封包編解碼與雙向註冊 (`PGNetwork.java`)
- [x] `PGNetwork` 已註冊全數 `77` 個封包（含 `C2SFireWeaponPacket`、`C2SStartReloadPacket`、`C2SAttachActionPacket`、`C2SSetAdsPacket`、`C2SCycleFireModePacket`、`S2CGunDefinitionsSyncPacket`、`S2CHitMarkerPacket`、`ActionSoundSyncPacket` 等），經靜態檢查每項均具備 `encode`、`decode`、`handle` 與 `ctx.get().setPacketHandled(true)`，且非迴圈讀寫操作數量對稱。

### 3.3 JSON 資料驅動與設定檔健全性
- [x] `data/provinggrounds/weapons/` 共 `8` 把槍械（`akm`、`awm`、`glock19`、`m4a1`、`m870`、`mk14_ebr`、`mp5`、`vector`）與 `data/provinggrounds/attachments/` 共 `13` 種配件（`angled_grip`、`compensator`、`drum_mag`、`extended_mag`、`lightweight_stock`、`precision_mag`、`red_dot`、`scope_2x`、`scope_4x`、`scope_8x`、`suppressor`、`tactical_stock`、`vertical_grip`），全數欄位與 `GunDefinitionRegistry` 解析鍵一致。
- [x] 物件與方塊資料層維持以 `PgItemDataHelper`／`GunDataHelper` 隔離 `ItemStack` NBT，經 `Stage3MigrationReadinessTest` 驗證通過。

---

## 四、 資源與貼圖音效完整性 (Assets, Models & Sounds)

### 4.1 方塊與物品模型貼圖清單檢查
- [x] `assets/provinggrounds/blockstates/`（`30` 檔）、`models/block/`（`35` 檔）、`textures/block/`（`35` 張 `.png`）經逐筆檢查無缺檔；其中 `tombstone` 為無物品形態方塊（無 `BlockItem`），`altar` 對應 `altar_lower.json` / `altar_upper_*.json`。
- [x] `assets/provinggrounds/models/item/`（`186` 檔）與 `textures/item/`（`150` 張 `.png`）經全數登錄物品（`PGBlocks.ITEMS`、`SpecialRegistry.ITEMS`、電池分階覆寫與 `12` 項新增戰術道具）比對，缺失數為 `0`。

### 4.2 音效資源與播放映射檢查 (`sounds.json`)
- [x] `sounds.json` 共 `33` 個音效鍵，涵蓋 `PgSounds` 全部 `32` 鍵（含 `ClientSounds.SMOKE_END` -> `throwable.smoke_end`）與 `SpecialRegistry.GAS_COUGH`（`gas_cough`），全數對應存在的 `minecraft:` 音效事件參考。

### 4.3 後續開發替換規範文件
- [x] `docs/ASSET_REPLACEMENT_GUIDE.md`（`22,808` bytes）完整列出全量貼圖、模型與音效鍵路徑，方便後續 Blockbench / Audacity 熱替換。

---

## 五、 核心遊戲系統管線核對 (Core Gameplay Mechanics)

### 5.1 戰術玻璃破壞與復原管線
- [x] `PgBulletBallistics.traceBlocksThroughGlassAndFences` 與 `PgMeleeOps` 偵測可擊碎玻璃（`PgGlassHelper.isBreakableTacticalGlass` / `BlockLedger.isGlass`），擊碎時寫入 `BlockLedger.recordGlass` 與 `ArenaManager.onGlassBroken`。
- [x] `GlassRestore` 依 `PGConfig.SERVER.glassRestoreSeconds`（預設回退 `300` ticks = `15` 秒）排程還原並於玩家站位時延遲重試。

### 5.2 護甲充電與醫療／技能道具管線
- [x] `BatteryCharges` 定義 `MAX_CHARGE=75.0`、`MAX_STACK=2`、`PHASE1_TICKS=15`、`PHASE2_TICKS=47`、`PHASE3_TICKS=8`（總計 `70` ticks = `3.5s`），供 `ArmorBatteryItem` 雙端共用並搭配 `EvoShieldSystem` 運作。
- [x] `PgMedkitItem`（`ai2`／`carfak`／`surv12`）、`SpecialUse` 與 `SpecialPreviewManager` 完整運作於各職業特殊道具槽。

### 5.3 原生槍械射擊、彈道與配件系統
- [x] `PgGunItem`、`PgWeaponFireService`、`PgReloadManager`、`PgBulletBallistics`（含 `HitZone` 部位判定）、`PgGunOps` 與 `PgAttachmentScreen` 完整串接。
- [x] `SpectatorPossessManager` 觀戰附身切換與武器視角同步機制存在且維持既有架構。

---

## 六、 專案目錄紀律與構建產出驗證 (Project Hygiene & Build Verification)

### 6.1 備份與歷史遺產保護
- [x] 儲存庫根目錄不存在 `backups/` 資料夾；外部備份路徑 `C:\mcdatapack\backups\server_redlog_20261130` 時間戳未曾異動。

### 6.2 編譯、單元測試與獨立 JAR 產出驗證
- [x] 執行 `./gradlew.bat clean build check --no-daemon --offline --console=plain`：退出碼 `0`（`BUILD SUCCESSFUL in 25s`）。
- [x] JUnit 測試總結：`SUITES=26`、`TESTS=86`、`FAILURES=0`、`ERRORS=0`、`SKIPPED=0`（含 `Stage2AssetIntegrityTest`、`Stage3MigrationReadinessTest`、`GunEngineStage4Test`）。
- [x] 驗證 `build/libs/provinggrounds-0.48.0.jar`：無任何 `tacz` / `lrtactical` / `connectedglass` / `supermartijn642` / `doomsday_decoration` / `variantbarrels` 項目混入。
