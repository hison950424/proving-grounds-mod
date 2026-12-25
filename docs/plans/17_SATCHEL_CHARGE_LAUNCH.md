# 17 炸彈包彈不遠（飛一小段就像撞牆停住）

## 現況
`special/AssaultSpecials.detonate`：半徑內目標速度設為水平 2.0、垂直 1.0（格／tick），`hurtMarked=true` 送給客戶端。

## 原因（靜態閱讀確認，未實測）
`ui/ClientAirStrafe` 的跳躍空中限速：
1. 被炸起的第一 tick 移動約 2 格。
2. 下一 tick 偵測到「剛離地且 vel.y > 0.02」，當成自己起跳（`captureTakeoff`）。
3. `afterTravel` 把水平速度壓到 `airSpeedCap`，上限 `MAX_SYSTEM_AIR_SPEED = 0.44`。
- 原本的例外只有 `p.hurtTime > 0`（受擊擊退不限速）。炸彈包不造成傷害，所以吃到限速。
- 在空中（自己跳起後）被炸也一樣被壓。

## 改法
1. 增加「被彈飛中」狀態：伺服器彈人時對該玩家送通知（沿用 `SpecialFxPacket` 加一個 LAUNCH 種類）。
2. 客戶端 `ClientAirStrafe.isExcluded` 在彈飛中回 true，直到落地（至少先經過 5 tick 才允許判定落地），或進入水、攀爬、飛撲；最長 5 秒保險。
3. 同一 tick 也要清掉 `active`／`jumpedThisAir`（現有排除分支已會做）。台階高度歸零也因此解除。
4. 寫成共用方法（例如 `SpecialHooks.launch(target, velocity)`），其他「不造成傷害的推力」一起改用：`Engines`、`NewSpecials`、`Plan9Specials`、`Plan15Specials`、`PlanGSpecials`（風場、跳板）、`KnockbackShield`、`AssaultSpecials` 其他推力。逐一確認是否也被限速，鉤索與 DASH 已有自己的處理的不要重複。
5. AI：確認 `AiNavigator`／`AiMicro` 在被彈飛後的滯空期間不會覆寫水平速度；會的話同樣在落地前不下移動指令。

## 距離調整
解除限速後，依原版空氣阻力估算水平可飛約 15～20 格。若太遠，調 `detonate` 的 2.0／1.0，並放進設定檔。

## 要測
站著、跳起中、蹲著被炸；自己炸自己跳高台；AI 被炸；落地後空中限速恢復正常；一般跳躍手感不變；專用伺服器上沒有「moved too quickly」回拉。
