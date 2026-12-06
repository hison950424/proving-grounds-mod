# 計畫書 AZ：單一模組化 Phase 1 —— 原生可擊碎無縫連接玻璃重構（取代 ConnectedGlass 全家桶）

## 0. 檔頭（Header）

* **檔案路徑：** `docs/plans/2026-12-06-native-connected-glass-refactor-plan.md`
* **目標版本：** **`v0.45.0`**（次版本進位：正式啟動單一獨立模組化與去外部依賴工程，完成第一個外部模組群組整併里程碑；實作 AI 須同步更新 `gradle.properties` 中的 `mod_version=0.45.0`）。
* **專案與環境：** Minecraft `1.20.1` Forge（雙端 `Client + Dedicated Server` 嚴格同步），模組命名空間 `provinggrounds`。
* **戰略目標（單一模組化 Phase 1）：**
  * 徹底解除專案對 `connectedglass-1.1.14`、`supermartijn642corelib-1.1.22` 與 `fusion-1.3.12` 三個外部模組的依賴。
  * 在 `provinggrounds` 命名空間下以 **100% 原創程式碼與自繪貼圖** 建立原生無縫連接玻璃方塊，並直接內建《Proving Grounds》既有的「近戰／子彈擊碎玻璃」與「對局自動復原」對戰物理機制。
* **版權與禁區規範：**
  * **嚴禁複製、提取或反編譯 `connectedglass`、`supermartijn642corelib` 或 `fusion` 的貼圖、模型、JSON 或原始碼**；所有方塊類別、方塊狀態模型與貼圖必須為專案原創。
  * **嚴禁編譯、讀取或修改 `backups/` 目錄內任何檔案。**
* **分段施工路線圖（Phased Execution Roadmap —— 實作 AI 必讀）：**
  * 為保證代碼品質與零回歸問題，實作 AI **必須嚴格分兩個獨立階段（Stage 1 → Stage 2）逐步施工，每次僅修改該階段對應模組**：
    * **Stage 1（原生無縫連接玻璃方塊註冊、原創貼圖模型與地圖一鍵遷移指令）：** `AZ-01`（註冊原生 `provinggrounds` 透明與常用染色無縫連接玻璃方塊，實作 6 向相鄰同類玻璃面剔除與無邊框模型判斷）、`AZ-02`（生成原創 `16x16` 戰術無縫玻璃像素貼圖與對應方塊模型／渲染層設定 `cutout`）、`AZ-03`（實作管理員地圖遷移指令 `/pg migrate_glass`，在外部模組尚未移除前將地圖與建築模板中的 `connectedglass:*` 批次無損轉換為 `provinggrounds:*`）。
    * **Stage 2（擊碎／復原機制接管、外部模組依賴完全移除與 `v0.45.0` 版本同步）：** `AZ-04`（將既有的近戰擊碎玻璃、子彈穿透擊碎 `bullet_ignore` 與槍王之王／團隊死鬥 `15` 秒自動復原邏輯完整對接至原生玻璃方塊，並確保安全復原偵測不會卡住實體）、`AZ-05`（掃描並清除全專案程式碼、標籤 `tags`、戰利品表與 `build.gradle` 中對 `connectedglass`、`supermartijn642corelib`、`fusion` 的任何引用與依賴，更新版本號至 `0.45.0`，驗證無該三個外部模組時雙端正常編譯啟動）。
  * 每完成一個階段，必須先通過雙端編譯驗證（`./gradlew build`）與該階段實測檢查表，提交獨立 Git Commit 並回報進度後，方可進入下一階段。

---

## 1. 全域規則（Global Rules）

1. **零外部依賴無縫連接實作原則：**
   * 不依賴 `fusion` 或 `ctm` 外部渲染模組，直接透過 Minecraft 1.20.1 原生 `Block` / `AbstractGlassBlock` 的 `skipRendering(BlockState, BlockState, Direction)` 與原創無邊框／細邊框貼圖設計（搭配 `RenderType.cutout()`），實現多塊相鄰放置時內部接縫完全透明無阻擋、外輪廓清晰可見的戰術玻璃效果。
2. **完整保留既有戰術破壞與復原規則：**
   * 原生連接玻璃必須 100% 繼承現有玻璃互動規格：
     * **近戰擊碎：** 玩家或 AI 在 `2.25` 格距離內揮拳／持近戰武器左鍵點擊即可瞬間擊碎（播放玻璃碎裂音效與粒子，不掉落物品）。
     * **子彈穿透擊碎：** 槍械射擊命中原生連接玻璃時，子彈不減傷穿透繼續飛行，同時立即擊碎該塊玻璃。
     * **回合與限時復原：** 依既有機制，回合結束時由 `BlockLedger` 全數還原；槍王之王與團隊死鬥模式下碎裂後 `15` 秒自動復原（若該格仍有實體站立則延遲至實體離開後再復原）。
3. **跨版本抗老化準備（為未來升級 `26.x.x` 鋪路）：**
   * 所有玻璃方塊註冊集中於統一的 `PgBlocks` 註冊表類別，破壞與復原判定統一透過獨立的 `PgGlassHelper.isBreakableTacticalGlass(BlockState)` 方法判斷，避免硬編碼方塊名稱散落各處。

---

## 2. 分階段實作規格（Stage 1 ～ Stage 2）

### Stage 1：原生連接玻璃方塊註冊、原創貼圖模型與地圖遷移工具（`AZ-01` ～ `AZ-03`）

#### [`AZ-01`] 註冊原生無縫連接玻璃方塊群組（`PgTacticalGlassBlock`）
* **建立原生方塊類別 `PgTacticalGlassBlock`（繼承 `AbstractGlassBlock`）：**
  * 覆寫 `skipRendering(BlockState state, BlockState adjacentState, Direction side)`：當相鄰方塊同為 `PgTacticalGlassBlock`（且同色系）時回傳 `true`，讓相鄰玻璃之間的內部面完全剔除不渲染，達到純淨無縫大面落地窗視覺。
  * 設定方塊物理屬性：`noOcclusion()`、`isValidSpawn` 恆為 `false`、`isRedstoneConductor` 恆為 `false`、`isSuffocating` 恆為 `false`、`isViewBlocking` 恆為 `false`，並設定與玻璃相符的碎裂音效（`SoundType.GLASS`）。
* **註冊常用戰術玻璃變體（覆蓋透明與基礎色系）：**
  * 註冊 `provinggrounds:tactical_clear_glass`（無色透明戰術玻璃）、`provinggrounds:tactical_tinted_glass`（深灰防眩光戰術玻璃）、`provinggrounds:tactical_white_glass`、`provinggrounds:tactical_light_gray_glass`、`provinggrounds:tactical_gray_glass`、`provinggrounds:tactical_black_glass`、`provinggrounds:tactical_blue_glass`、`provinggrounds:tactical_light_blue_glass`、`provinggrounds:tactical_cyan_glass`（可視地圖需要擴充齊全 16 色標準變體，確保地圖所有玻璃都有對應原生方塊）。
  * 同步註冊對應的 `BlockItem` 並加入《Proving Grounds》專屬創造模式物品欄分頁。

#### [`AZ-02`] 原創貼圖生成與雙端渲染層設定
* **生成 100% 原創像素貼圖：**
  * 在 `src/main/resources/assets/provinggrounds/textures/block/` 下產生原創 `16x16` 戰術無縫玻璃貼圖（極細微高光反光線條＋極簡角落定位點，中心完全透明無雜訊），對應建立 `blockstates/` 與 `models/block/`、`models/item/` JSON 檔案。
* **客戶端渲染層註冊：**
  * 在客戶端初始化事件（`FMLClientSetupEvent`）中，將所有 `PgTacticalGlassBlock` 註冊為 `RenderType.cutout()`（確保多層玻璃前後重疊時無排序閃爍 Bug）。

#### [`AZ-03`] 管理員地圖方塊無損遷移指令（`/pg migrate_glass`）
* **提供一鍵掃描與替換指令（Server OP 權限）：**
  * 實作指令 `/pg migrate_glass <radius | region>`（支援指定半徑如 `256` 格或對戰地圖區域範圍）：
    * 自動掃描範圍內所有命名空間為 `connectedglass`（或原版玻璃）的方塊，依其顏色名稱自動映射轉換為對應的 `provinggrounds:tactical_*_glass`（例如 `connectedglass:clear_glass` / `borderless_glass` $\rightarrow$ `provinggrounds:tactical_clear_glass`，`*_gray_*` $\rightarrow$ `provinggrounds:tactical_gray_glass`）。
    * 轉換完成後在聊天欄回報「共成功轉換 X 塊玻璃方塊」與未匹配方塊清單（若有），讓管理員在拔除 `connectedglass.jar` 前一鍵完成整張地圖的無損遷移。

---

### Stage 2：擊碎／復原機制接管、外部模組依賴移除與 `v0.45.0` 版本同步（`AZ-04` ～ `AZ-05`）

#### [`AZ-04`] 全面對接近戰擊碎、子彈穿透擊碎與自動復原系統
* **統一玻璃判定介面 `PgGlassHelper`：**
  * 建立 `PgGlassHelper.isBreakableTacticalGlass(BlockState state)`，回傳 `state.getBlock() instanceof PgTacticalGlassBlock`（同時相容方塊標籤 `provinggrounds:breakable_glass`）。
* **完整接管三項對戰互動：**
  1. **近戰擊碎：** 檢查現有玩家與 AI 近戰破窗事件監聽器，確保對準 `PgTacticalGlassBlock` 在 `2.25` 格內揮擊時立即擊碎玻璃並記錄至 `BlockLedger`。
  2. **子彈穿透擊碎：** 檢查子彈命中與方塊穿透標籤（`bullet_ignore` / 子彈射線檢測），確保子彈射中 `PgTacticalGlassBlock` 時不會被阻擋或扣減傷害，並同步擊碎該玻璃塊。
  3. **回合與 `15` 秒自動復原：** 確保 `BlockLedger` 正確記錄 `PgTacticalGlassBlock` 的原始 `BlockState`，在回合重置或槍王之王／團隊死鬥 `15` 秒倒數結束（且該格無實體佔用）時完整復原。

#### [`AZ-05`] 徹底清除 `connectedglass`、`supermartijn642corelib`、`fusion` 依賴並更新至 `v0.45.0`
* **全專案依賴與引用大掃除：**
  * 搜尋全專案（包含 `build.gradle`、`mods.toml`、Java 原始碼、JSON 標籤與設定檔），確認沒有任何殘留的 `connectedglass`、`supermartijn642corelib` 或 `fusion` 類別引用或硬性依賴宣告（`AZ-03` 遷移指令改以 `ResourceLocation` 字串比對處理，不依賴對方 Java 類別）。
* **版本號正式遞增為 `0.45.0`：**
  * 更新 `gradle.properties`（及 `mods.toml` 若未動態讀取）中的 `mod_version=0.45.0`，使建置產出物正式成為 `provinggrounds-0.45.0.jar`。
  * 確認專案在開發與執行環境**完全移除這三個外部 `.jar` 後**仍可順利編譯並啟動雙端伺服器。

---

## 3. 分段驗證與測試清單（Verification Checklist）

* **Stage 1 驗收（`AZ-01` ～ `AZ-03`）：**
  * 從創造模式物品欄取出 `provinggrounds:tactical_clear_glass` 與染色玻璃並排或疊高放置時，相鄰玻璃之間的接縫面完全消失，呈現乾淨無縫的大面積戰術玻璃牆。
  * 執行 `/pg migrate_glass` 指令可成功將地圖中現有的 `connectedglass` 方塊全數無損轉換為 `provinggrounds` 原生玻璃。
* **Stage 2 驗收（`AZ-04` ～ `AZ-05`）：**
  * 將 `connectedglass-1.1.14.jar`、`supermartijn642corelib-1.1.22.jar` 與 `fusion-1.3.12.jar` 從伺服器與客戶端 `mods/` 資料夾徹底移除後，遊戲雙端以 `provinggrounds-0.45.0.jar` 正常啟動無任何缺模組或方塊報錯。
  * 對原生玻璃揮拳（`2.25` 格內）可瞬間擊碎；開槍射擊可無損穿透並擊碎玻璃；對局中碎裂的玻璃在 `15` 秒後（無人站在該格時）或回合結束時自動完整復原。

---

## 4. 實作 AI 交接指令與回報格式（Handoff & Reporting Format）

* **分段施工啟動指令範例（請依序分兩次執行 Stage 1 → Stage 2）：**
  > 「請閱讀 `docs/plans/2026-12-06-native-connected-glass-refactor-plan.md`，嚴格遵守雙端同步、版權潔淨（100% 原創程式碼與貼圖）與禁碰 `backups` 規範，為保證代碼品質與零回歸問題，**本次僅執行 Stage 1（或指定的 Stage 2）全部項目，切勿跨越階段修改其他模組**。完成後請執行 `./gradlew build` 確認雙端編譯無誤、提交獨立 Git Commit，並依計畫書第 4 節格式回報修改檔案清單與驗證結果。」
* **每階段回報必填格式：**
  1. **完成階段（Stage 1 / Stage 2）與 Commit Hash**
  2. **修改／新增檔案清單（標註 Client / Server / Common 端別）**
  3. **該階段驗收清單逐項自檢結果**
  4. **編譯狀態（`./gradlew build` 通過確認，Stage 2 須確認輸出版本為 `0.45.0`）**
