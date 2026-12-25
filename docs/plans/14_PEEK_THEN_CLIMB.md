# 14 窺探後無法攀爬（死亡後、創造模式）

## 原因（死亡後：已確認）
`core/WallClimb.climbModeAllowed`：
- 伺服器：`大逃殺存活者 || GameManager.isInLobby()`。`isInLobby` 是**全域**狀態：比賽進行中，已淘汰被送到大廳／跑庫塔的人、以及沒參賽的人都不算 → 只會進窺探、爬不上去。
- 客戶端（`ClientWallClimb`）：`selfState` 不是 NONE 就 false；淘汰等結算是 `SELF_DEAD`。
- 窺探的判定只排除創造模式，所以出現「能窺探不能爬」。

## 創造模式
程式上刻意排除（窺探與攀爬都擋）。依使用者要求開放：非飛行中的創造模式允許兩者。若開放前仍能窺探，代表客戶端與伺服器模式不同步，加日誌確認。

## 改法
- 伺服器改用「這個玩家是否在進行中的對局裡」：
  `允許攀爬 = BR 存活參賽者 || 不是任何進行中對局（BR／團隊場地）的參賽者`。旁觀模式仍排除。
- 客戶端：`SELF_ALIVE`、`SELF_NONE`、或 `SELF_DEAD 且 phase==NONE`（等結算、人在大廳）允許；最好由伺服器下發布林值避免兩邊規則分歧。
- `peekModeAllowed`／`climbModeAllowed` 移除 `isCreative` 排除（`abilities.flying` 已在 `canStartPosture` 擋掉）。更新「創造模式不介入」註解與相關測試。
- 另查：客戶端身法狀態只在登出時 `clearClient()`；死亡復活、切模式時也要清（自由落體鎖、冷卻）。

## 要測
競技淘汰後在跑庫塔、娛樂淘汰、沒參賽者在比賽中的大廳、創造模式、TDM／DOM 內行為不變。
