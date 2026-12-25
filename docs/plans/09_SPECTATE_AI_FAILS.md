# 09 有時無法附身 AI

## 現況
- 附身靠原版：旁觀者左鍵點實體 → `setCamera`。
- 競技模式 `tickSpectators` 只允許看存活隊友（刻意，不要改）。
- 客戶端有多個 `InteractionKeyMappingTriggered` 監聽（`ClientDive`、`ClientSpecial`、`ClientPrank`、`SpecialPreviewClient`）。

## 原因（推測）
1. 準心沒選到：AI 伺服器端移動快、姿勢低（趴、蹲），伺服器 `canReach` 檢查失敗。
2. `ClientDive.onInteract` 等用死亡前殘留狀態取消了攻擊鍵（`DiveLock.fireLocked`）。
3. 伺服器已 `setCamera`，但客戶端尚未追蹤到該實體而忽略封包。
4. 旁觀者手上仍有槍（管理員 `/gamemode spectator`），TACZ 攔掉左鍵。

## 做法
1. 加日誌：客戶端按下時的準心目標、是否被取消；伺服器收到 interact 與 `setCamera` 結果。
2. 客戶端各監聽器一開頭 `if (p.isSpectator()) return;`（預覽、飛撲、干擾類都不該作用於旁觀者）。
3. 不依賴準心的備援：旁觀時按按鍵切「下一位／上一位」。新封包→伺服器挑合法目標（OP 任意、競技限隊友、AI 與真人皆可）→ 先把觀察者傳到目標旁 → 2 tick 後 `setCamera` → 若目標 id 改變重送。
4. 目標死亡／移除時自動切下一位或放回自由視角。

## 要測
站立、蹲、趴、跳傘中、遠距的 AI；死亡剛轉旁觀；競技限制仍有效。
