# 13 只有 AI 也能開局

## 現況（已確認的阻擋點）
1. `BattleRoyaleMode.start`：`!ais.isEmpty() && players.isEmpty()` 直接拒絕。
2. `LobbyManager.allReady`：沒有參賽真人回 false → 管理員按「強制所有人準備」也不會開始。
3. `withdraw`：剩下全是 AI 就取消整局。

## 改法
- 移除 1（人數下限 `minPlayersToStart` 仍含 AI）。
- `FORCE_START`：沒有真人參賽、AI 名單非空、操作者是 OP → 直接進 10 秒倒數。`tick` 中 `!all && countdownTicks >= 0` 會取消倒數，要以 `forcedCountdown` 排除「無真人」情況。
- `withdraw`：最後一位真人退出時照舊取消（他是在取消，不是想看 AI 打）。
- 僅限娛樂模式；競技維持需要真人（排位資料）。
- 觀戰者：開局後維持旁觀，可附身（見 09）。可選：開局把觀戰 OP 傳到地圖中心。
- 檢查 `publishResult` 的 `data.addMatch` 是否會把 AI 寫進永久資料（規則：AI 不寫玩家永久數據）。
- 檢查伺服器零真人時 AI 區塊仍在載入、比賽能正常結束與還原。
- TDM／DOM／槍王之王：本次只做大逃殺，若也要請另提。

## 要測
全 AI 開局到結束；中途管理員結束；伺服器沒人在線時的行為。
