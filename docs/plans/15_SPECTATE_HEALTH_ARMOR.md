# 15 附身玩家或 AI 時顯示血量與護甲

## 現況（已確認）
- `network/SpectateInvPacket` 只給物品、背包、特殊欄（按背包鍵看）。
- 護盾完整數值 `ArmorShieldSyncPacket.ownerFull` 只送本人，其他人只拿到破損遮罩。

## 改法
- `EvoShieldSystem` 同步時，把 `ownerFull` 也送給「旁觀中且 `getCamera()` 是該玩家」的人；剛附身時立即補送一次。
- `client/ClientArmorState` 要能依 entityId 保存他人完整資料（確認目前是否只存自己）。
- HUD：`ArmorPaperDollHud`／`HUD` 在 `mc.getCameraEntity()` 是其他玩家時顯示目標面板：名字、血量數值與條、各部位護盾、護甲階級、倒地狀態。血量用實體同步的 `getHealth/getMaxHealth`（確認最大生命加成有同步到客戶端）。
- 唯讀背包畫面頂端同樣加一行血量／護盾。
- 權限：只有伺服器端旁觀且合法附身者收到；存活玩家拿不到（防作弊）。競技淘汰者只看得到隊友（既有限制）。
- 改封包格式就升 `PGNetwork.VERSION`。
- HUD 位置納入 `HudLayout`（可選）。

## 要測
附身真人與 AI；中彈即時更新；換目標不殘留舊值；離開附身回到原 HUD。
