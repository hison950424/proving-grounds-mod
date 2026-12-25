# 10 開局先進地圖安全區、載完才放物資

## 現況（已確認）
`BattleRoyaleMode.start` → `PREPARING`：10 秒倒數，期間 `LootSpawner.tick` 分批放箱、`ChunkPreloadQueue` 預熱；玩家仍在大廳。倒數完且放完才 `beginPlane`。地圖資料 `MapRegistry.BRMap` **沒有**安全區座標。

## 新流程
`PREPARING` 分三個子階段（不必新增網路狀態值，用內部欄位）：
1. **傳送**：參賽者（真人、AI）傳到等待區。無敵、不掉飢餓、不能開火與用道具。
2. **載入**：等待區周圍與沿線區塊就緒（`preload` 佇列清空，且每位真人所在區塊已送出；最少 5 秒、最多 30 秒逾時）。
3. **放物資**：此時才開始 `loot.tick()`，完成後才進 10 秒登機倒數。

## 等待區
- `BRMap` 新增可選 `waitingPos`（NBT 舊資料相容），指令 `/pg map set waiting`。
- 沒設定時：地圖中心上空（地表最高點＋40，不超過建築高度）臨時生成屏障平台（要大到容納人數上限），比賽結束移除。建議用 `barrier`，確認 `BlockLedger.beginMatch` 之後才放，結束自動還原。

## 禁止開箱
`block/CrateBlock.use`（另查 `events/InteractEvents` 是否有其他開箱入口）：`BattleRoyaleMode.getPhase()==PREPARING` 時回 FAIL 並提示。AI 搜刮在此階段本來不跑，確認 `AiBrain.tick` 在 PREPARING 只待命。

## 其他要處理
- `withdraw`（倒數取消準備）要把人傳回大廳：`restore` 已做，確認位置正確。
- `onLogin/onLogout` 在此階段行為不變。
- `forceStop` 清平台。
- 客戶端 HUD 顯示「地圖載入中／物資擺放中 x%」（用現有 title／chat 即可，免改封包）。

## 要測
大地圖首次載入、低配客戶端、有人中途退出、管理員強制結束、沒設定等待區的舊地圖。
