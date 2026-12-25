# 大逃殺 AI 修正與優化規劃（給實作 AI）

> 撰寫日期：2026-12-25　基準：`main` `576132a`，`mod_version 0.55.2`
> 前一輪規劃：`docs/AI_IMPROVEMENT_PLAN.md`（三批已實作，本文件是複查結果）。
> 依據：靜態閱讀本輪全部 AI 差異與相關段落。**沒有編譯、沒跑測試、沒進遊戲**，動手前請先讀該段確認。
> 行號是基準版本的行號，改過後會位移，請用方法名稱定位。
> 以下路徑省略 `src/main/java/com/provinggrounds/modes/br/ai/`。

## 0. 必守規則（`CLAUDE.md` 優先於其他文件）
- 全程繁體中文，註解也是。
- **不要執行** `./gradlew build`、`runServer`、`runClient`、部署腳本。改完只列修改檔案清單。
- 在 `main` 上做，不切分支、不 push、不 reset。
- AI 不可直接讀敵人座標，不寫入玩家永久數據。
- 不要恢復「30 格以上瞄準點下移」。
- 戰鬥行為加進 `AiArbitrator` 的狀態或變體。
- 純規則寫成靜態方法並補測試。

## 做的順序
| 批次 | 內容 | 說明 |
|---|---|---|
| A | F1～F4 | 不先修，強度差異與救援的實測結果會不準 |
| B | F5～F8 | 生存判斷的漏洞 |
| C | R1～R4 | 上一輪只做了部分的項目 |
| D | O1～O6 | 優化與清理 |

一次做一批，做完等使用者實測回報。

---

## A 批

### F1 轉角上限對開槍無效
**位置**：`AiCombat.fire`（約 588）、`AiBrain.snapLook`（約 1739）、`AiBrain` 每 tick 轉向段（約 1918～1943）

**現況**
- `fire()` 由目標點算出 yaw／pitch 直接交給 `TaczBot.shoot`，不看 AI 目前面向。弱 AI 可瞬間朝背後射中。
- `snapLook` 依 `Tier.maxTurn` 轉一次後，同一 tick 的轉向段又以 `TURN_RATE = 40` 再轉一次。弱實際 55°/tick，惡夢 110°/tick。

**改法**
1. `snapLook` 設「本 tick 已轉」旗標（或改成只記目標與轉速，由轉向段統一轉一次），每 tick 總轉角不超過 `Tier.maxTurn`。非戰鬥的 `lookAt` 維持原轉速。
2. `fire()` 開頭檢查目前視線與 `aim` 的夾角，超過容許值就不開槍。容許值建議 8°，6 格內放寬到 20°（可調，放 `AiTuning`）。
3. 檢查所有 `fire()` 呼叫端（`suppressLeftover`、`fight`、`suppress`、`shootRpg`、`fireAtPoint` 等）在呼叫前都有 `snapLook`。
4. 注意 `fire()` 用子彈出膛高度算角度，和眼睛視線略有差，容許值不可設太小。

**驗收**：弱 AI 背對時被打，看得出轉身後才還擊；惡夢明顯較快；模型面向與彈道一致。

### F2 瀕死搶拉被「遇險放手」打斷
**位置**：`AiSupport.reviveDanger`／`tickReviveLock`（約 816～858）、`AiRescue`（約 589、635）

**現況**：`reviveDanger` 沒有瀕死例外。25 格內看得到敵人或 10 tick 內中彈就中斷並 `delayRevive(40)`；瀕死放寬又要求 `!reviveDelayed()`，因此反覆開始、放手。一般救援也會：開始條件不檢查「25 格內看得到敵人」，中斷條件有。

**改法**
- 倒地者瀕死（剩餘流血時間 ≤ `AiConfig.emergencyBleedTicks()`）時，只有手榴彈、著火、中毒會中斷；「看得到敵人」「剛中彈」不中斷。
- `AiRescue` 在 `startReviveByKey` 之前呼叫同一個危險判斷，開始與中斷條件一致。

**驗收**：15 格有敵人、隊友快死且旁邊有掩體時，能扶完；不出現扶一下放一下。

### F3 沒有敵人時，空地倒地者要等到快死才扶
**位置**：`AiRescue.safeToRevive`（約 373）、`quiet`、`onDowned`、`DownedAlertInfo`

**現況**：沒有已知威脅時仍要求「受擊方向有掩體或煙」。毒圈、摔落打倒時沒有來源，方向是預設 `(0,0,1)`。

**改法**
- `DownedAlertInfo` 加旗標 `enemyCaused`：`onDowned` 一開始依 `source.getEntity()` 是否為敵方玩家判定。**不可用 `attacker == null` 代替**，消音遠射也會把它清成 null。
- `enemyCaused == false` 且沒有已知威脅：不要求遮蔽。
- `enemyCaused == true`：維持要求遮蔽，但 `lastDanger` 超過 200 tick（10 秒，可調）後不再要求。

**驗收**：隊友在空地摔倒或被毒圈打倒、附近沒敵人，4 秒左右就扶。

### F4 狙擊分類蓋掉對狙判斷
**位置**：`AiArbitrator.desired`（約 258）、`AiAntiSniper.canDuel`

**現況**：中強度以上，`lanes.main == SNIPER` 一律回 `COVER`，持續約 10 秒，不看 `canDuel` 與血量。

**改法**：這一行加條件，只有「不能對狙或血量 < 70%」才回 `COVER`。和 `shouldDodge` 共用同一個靜態判斷，避免兩處規則分歧。

**驗收**：滿血持狙的強 AI 被狙後仍會對狙；持衝鋒槍的 AI 進掩體。

---

## B 批

### F5 救援沒有讓位給狙擊應變
**位置**：`AiBrain.doRevive`（約 730，排在 `doCombat` 之前）、`AiRescue.tick`

**改法**：`antiSniper.active()` 且倒地者未瀕死、且倒地處沒有擋住射手方向時，不開始扶、也不走向暴露的倒地點（改守掩體或丟煙）。`AiRescue` 約 694 在空曠處呼叫 `antiSniper.engage` 的行為保留。

### F6 兩處方向情報太準
1. `AiBrain.onWhiz`（約 1603）：消音且射手距離 > `AiSuppression.CONFUSE_RANGE` 時，槍線改用 `AiTuning.silencedError`，目前用的是 `whizError`。
2. `AiRescue.onDowned`（約 78）：超過 15 格的報點保留了射手的精確距離（`d.scale(距離)`）。改用固定 20 格。消音情況目前偏轉兩次，改成只偏轉一次。15 格內精準的規則保留。`range`、`weapon` 欄位是原有設計，不動。

### F7 露天目標躲起來後可能起身走掉
**位置**：`AiCombat.engage`／`watchHidden`（約 273、288）、`AiArbitrator` 掩體狀態（約 345、653）

**現況（靜態推測，請先實測確認）**：露天超過 30 tick 後 `engage` 回傳 false，但仲裁器在 80 tick 內仍選 `COVER`，做不出事就落到搜刮或巡邏。

**改法**：露天且目標剛躲起來時，先用 `AiSupport.findCover` 找掩體，走進去後架槍（`findCover` 回 null 要看 `coverPending()`）。找不到掩體時蹲低並橫移，80 tick 內不可放給 `doGoal`。這也是上一輪 2-6「有掩體先進掩體再架」。

### F8 躲雷比設定慢
**位置**：`AiBrain.think`（約 419、453）、`AiHearing.tickEvade`（約 124）

**現況**：戰術每 5 tick 重評一次，掃描又限偶數 tick，看到雷最多要約 0.5 秒。只有聲音會觸發緊急中斷。

**改法**：在 `think` 的 `interrupt` 判斷加「看到會傷到自己的投擲物」，每 2 tick 掃一次（以實體 ID 錯開各 AI），一發現就啟動 `GRENADE_DODGE` 計時，到時間立刻執行。`tickEvade` 改讀同一份掃描結果。注意實體掃描成本。

**驗收**：雷丟在腳邊，惡夢幾乎立刻跑，弱約慢 0.7 秒。

---

## C 批（上一輪只做部分）

### R1 爆炸類威脅沒有對應動作
`ThreatLanes` 有分出 `EXPLOSION`，但沒有任何地方使用。被爆炸傷到（含 RPG）後，朝爆點反方向移動約 30 tick，並換離目前位置。放在仲裁器或既有的閃避流程，只靠帶誤差的方向。

### R2 扶人時沒有掃視、隊友沒有架槍
扶人中可小幅轉視角掃描（不可破壞讀條）；沒有扶人的隊員朝主要威脅方向架槍。先確認現有 `overwatch` 實際是否有觸發。

### R3 第 3 批強度驗收
F1 完成後重測：同一場景弱與惡夢的反應差距要看得出來；弱 AI 仍會找掩體、打藥、救人。

### R4 `AiPathScheduler.PER_TICK`
上一輪未調（顧伺服器負擔）。只有實測看到隊伍多時 AI 常原地等路線，才考慮調高。

---

## D 批：優化與清理

| # | 位置 | 內容 |
|---|---|---|
| O1 | `AiSupport.coverCandidate` 與兩個找掩體流程 | 多方向槍線時幾乎無法全擋，會掃完所有候選點。改為：找到至少擋住兩筆的掩體後，再多看一圈沒有更好的就回傳 |
| O2 | `ThreatLanes.note` | 超過上限時只丟最舊的，新的一般槍掠過會擠掉狙擊槍線。改為先丟優先序最低者，同級才看時間；補 `ThreatLanesTest` |
| O3 | `AiHearing.scanThrown` | 煙幕用註冊名稱含 `smoke` 判斷，改用 `compat/SmokeTweaks.isSmoke` |
| O4 | `AiRetaliate` 約 225 | 剩一處固定節拍 `(now / 30) % 2`，改用 `SideSwitch` |
| O5 | 死碼 | `AiAntiSniper` 的 `dropUntil`／`nextDrop`／`DROP_TICKS`／`DROP_GAP` 區塊、`AiReactionHelper.Channel.GLASS_BREACH`、`AiSenses` 的 `Contact.react`、`AiTuning.HURT_DIR_ERROR`。刪前先全專案搜尋確認沒人讀（含測試） |
| O6 | 文件 | `docs/HANDOFF.md` 多筆都標「最新」，只留一筆；第 3 批之一關於轉角上限的描述在 F1 完成後更正 |

---

## 交付方式
1. 一次一批，做完列出修改檔案清單與待實測項目。
2. 行為有變時同步更新 `CLAUDE.md` 與 `GEMINI.md` 第 3 節（內容相同）和 `docs/HANDOFF.md`。
3. 新門檻盡量放 `AiConfig` 或 `AiTuning`。
4. 程式與本文件描述不符時，以程式為準，並在回報中說明。
