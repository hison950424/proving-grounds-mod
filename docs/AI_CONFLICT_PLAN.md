# 大逃殺 AI 模組衝突修正規劃（給實作 AI）

> 撰寫日期：2026-12-25　基準：`main`，`mod_version 0.55.5`（`3dd2506`）
> 依據：靜態閱讀。**沒有編譯、沒跑測試、沒進遊戲重現**，觸發情境是從程式推得，動手前請先讀該段確認。
> 行號是基準版本的行號，改過後請用方法名稱定位。
> 以下路徑省略 `src/main/java/com/provinggrounds/modes/br/ai/`。

## 0. 必守規則（`CLAUDE.md` 優先於其他文件）
- 全程繁體中文，註解也是。
- **不要執行** `./gradlew build`、`runServer`、`runClient`、部署腳本。改完只列修改檔案清單。
- 在 `main` 上做，不切分支、不 push、不 reset。
- AI 不可直接讀敵人座標，不寫入玩家永久數據。
- 純規則寫成靜態方法並補測試。
- **不要重寫架構**，只修下列交接點。

## 背景：誰在決定 AI 做什麼
1. `AiBrain.think`：戰術清單 `tactics`，前面的贏；行動鎖定 40 tick，`crisis()`（剛中彈、6 格內有敵人、毒圈逼近）時跳過鎖定。
2. `AiArbitrator`：4 個互斥主狀態，由 `doRetreat`（清單第 14 項）與 `doCombat`（第 18 項）呼叫。
3. 每 tick 覆蓋層：`micro.apply` → `peek.frame` → `movement.tickFrame` → `apply`。

救援（`doRevive`）排在 `doCombat` 之前，而且自己有一套判斷，是本次衝突的來源。

---

## S1 救援「架槍等待」壓過戰鬥（最優先）
**位置**：`AiRescue.tick` 約 619、655、663 回傳 `holdPost(info)`；`holdPost`（約 776）只架槍不開火。

**觸發情境**：倒地隊友有掩護；救援者看得到 18 格（`reviveCloseThreat`）外的敵人，該敵人不是打倒隊友的人、也不在隊友旁邊，並正在射擊救援者。`crisis()` 成立 → 依清單順序挑戰術 → `doRevive` 贏過 `doCombat` → 蹲著看向舊兇手位置，不還手。沒中彈時則是戰鬥與救援每約 2 秒切換一次。

**改法**
- 非瀕死時，看得到敵人（`target != null && (target.visible || now - target.seenTick < 80)`，同 `overwatch` 約 761）就讓 `tick` 回傳 false，不進 `holdPost`。三處共用一個判斷，建議直接放在 `holdPost` 的呼叫前。
- 瀕死搶拉（`dying(info)`）不受影響，維持「看得到敵人也扶」。
- 655 行的 `reviveDanger` 是上一份規劃 F2 加的；保留「不開始扶」，但遇到的是敵人或中彈時改回傳 false，讓戰鬥接手。雷、火、毒同樣回傳 false，讓閃避流程處理。

**驗收**：救援者等待中被 25～40 格的敵人射擊，1 秒內還擊或進掩體；敵人消失後回來救援；不出現站起蹲下來回切換。

## S2 狙擊應變中沒人丟救援煙
**位置**：`AiRescue.tick` 約 535。

**現況**：「讓位狙擊」判斷在丟煙邏輯（`smoker`，約 577）之前就 return。`antiSniper` 每次中彈或掠過都延長 100 tick，持續被狙時到隊友瀕死前都不封煙。另外 `overwatch → hideFromSniper` 用 `engage(..., false)` 進入應變，本意是「煙留給救援」，實際上下一 tick 就被上述判斷擋掉。

**改法**：這個判斷只擋「走過去扶」（`walkTo`／`travel` 到倒地點、`startReviveByKey`），丟煙照常執行。可改成設一個區域變數 `approachBlocked`，在走向倒地點之前檢查。

**驗收**：隊友倒在空地、狙擊手持續開火，有煙的 AI 會在數秒內封煙，煙擋住後再去扶。

## S3 共用掩體沒看威脅方向
**位置**：`AiSupport.moveToCover`（約 745）。

**現況**：躲狙、打藥、反制、突襲、露天躲藏、救援躲狙共用 `cover`，`coverUntil` 內一律沿用，不比對 `coverThreat`。換方向的威脅呼叫時，會先走向擋不到的舊掩體，走到了才重找。

**改法**：新威脅相對自己的方向與 `coverThreat` 夾角超過 45°（放 `AiTuning`）時作廢舊掩體、重找。同時確認 `findCover` 的分幀掃描在兩個呼叫端交替時不會一直重頭開始；若會，需讓掃描沿用到完成。

**驗收**：打藥躲 A 方向時被 B 方向狙擊，AI 直接換到能擋 B 的掩體。

## S4 微操蓋掉躲狙
**位置**：`AiMicro.apply`、`jiggle`。

**現況**：不檢查 `antiSniper.active()`。附近另有一個剛躲起來的敵人（5～25 格）時，「閃身騙槍」可能把正在躲狙的 AI 推出掩體。

**改法**：`antiSniper.active()` 時跳過 `jiggle` 與 `spacing`。換彈蛇行與近距繞背保留（近距威脅比狙擊急）。

## S5 一條共通規則
任何「只站著等」的行為，看得到敵人時要讓出控制權。實作時檢查其他呼叫 `holdStill()` 後回傳 true 的戰術與目標，有違反的先列出來回報，不要順手改。

## S6 除錯輔助
- `ai_debug` 監控器顯示目前控制中的戰術名稱。
- 同一 AI 1 秒內戰術切換超過 3 次時寫一筆除錯紀錄（開關放 `AiConfig`，預設關）。只收統計，不影響決策。

---

## 選做（影響小）
- 同一 tick 呼叫兩次 `snapLook` 會轉兩次：`snapTick == now` 時第二次不再轉（`snapLookPrecise` 不受限）。
- `AiHearing.evadeBlast` 沒有反應延遲，各強度一樣快：改走 `AiReactionHelper.survivalDelay`。

## 交付方式
1. 先做 S1、S2，等使用者實測；再做 S3～S6。
2. 行為有變時同步更新 `CLAUDE.md` 與 `GEMINI.md` 第 3 節（內容相同）和 `docs/HANDOFF.md`。
3. 程式與本文件描述不符時，以程式為準，並在回報中說明。
