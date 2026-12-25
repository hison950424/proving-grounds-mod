# 18 需要瞄準的特殊道具維持「按鍵＋右鍵」，其餘按鍵直接使用

## 現況
批 13（commit `c6446e2`）起：按特殊道具鍵（預設 Q）只把道具拿到手上，再按右鍵施放；投擲類按住預備、放開丟出。AI 直接呼叫 `SpecialUse.useNow`。

## 目標
- **需要瞄準類**（丟出的，以及靠準心指定位置的）：維持現在的流程與預覽。
- **其餘全部**：按特殊道具鍵立刻使用。**炸彈包屬於直接使用**（按一下丟出、再按一下引爆）。

## 需要瞄準類（27 個）

### A. 丟出（20 個，按住右鍵預備、放開丟出）
即 `SpecialPreviewSpec.isThrowable` 扣掉炸彈包：

| 分類 | 道具 |
|---|---|
| 可反彈的球 | 臨時雪牆、擊退風暴彈、毒氣彈、定身球、磁人手榴彈、臭臭彈、龍息彈、緩速球 |
| 一直反彈到落地 | 升空風場、彈簧跳板、快乾水泥、冰凍彈、靜電線圈 |
| 直飛 | 傳送珠、火焰鑽頭、微型黑洞 |
| 碰到就停 | 震盪聲波彈、閃光絆線、震盪絆線、定身絆線 |

### B. 準心指定位置（7 個，右鍵點一下施放）
雷神錘、雷神錘加強版、多人重新跳傘指定器、阿拉花瓜、火牆、鉤索、穿牆術。

## 直接使用類
不在上面兩表的全部，包含炸彈包、致盲珠（只朝面向推出，不指定位置）、地雷類（放在腳下）、假箱類（放在面前地面）、煙幕彈、假聲產生器。其中有範圍框的幾種，改為直接使用後**不再顯示預覽**。

## 改法
1. 新增 `SpecialPreviewSpec.needsAim(type)`：`(isThrowable(type) && type != BOMB_PACK)` 或 B 表七種。`isThrowable`、`stopsOnHit`、`throwSpeed` 保留原意（彈道模擬仍在用）。
2. `special/client/SpecialPreviewClient.handleUseKey`：`needsAim` 為 false 時，先 `ClientGunAim.cancelForClimb(p)`，送 `SpecialUsePacket.KEY`，不進入拿起狀態；true 維持現狀。
3. `special/SpecialUse.onAction`：
   - `KEY`：`needsAim` 為 false 且 `blockReason` 通過 → `interruptProgress`、`GunCompat.cancelGunAction`、`p.stopUsingItem()`、`useNow(p)`。
   - `HOLD`：伺服器只接受 `needsAim` 的類型，其他回 `reject`。
   - 引爆、衝撞、傳送、無人機的跟進動作分支不變。
4. 冷卻維持；多次型道具不會因按鍵重複觸發而連用（確認 `consumeClick` 行為）。
5. 封包格式不變（`KEY` 已存在），不用升版本。
6. 文字：`GuideBookScreen`（約 629、718 行）分兩類說明；CLAUDE.md／GEMINI.md 第 3 節同步。

## 預覽框
需要瞄準類保留原本的軌跡與範圍框；直接使用類不顯示。

## 要測
三類各抽數個；炸彈包按一下丟、再按引爆；傳送珠丟出後再按傳送；鉤索三次使用；持槍開鏡／換彈中直接使用；扶人中用急救針；佔點整場道具冷卻；AI 使用不受影響。
