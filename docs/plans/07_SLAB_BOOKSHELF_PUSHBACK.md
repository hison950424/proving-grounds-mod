# 07 半磚走上書櫃有時被推回

## 現況
- `core/SlabRampShapes`：實心方塊只有在**四個水平鄰格**有下半磚時才改成斜坡。
- `mixin/BlockCollisionMixin` 只對這些「斜坡方塊」回報 `isSuffocating=false`。其註解已說明：否則客戶端 `moveTowardsClosestSpace` 會每 tick 反向推。

## 原因（推測，需重現）
1. 書櫃只與半磚**斜角相鄰**（轉角、L 形），或前方第二個書櫃不與半磚相鄰：腳還低於方塊頂時踏進該欄位就被推回。最符合「有時候」。
2. `AirStepHeightMixin`：伺服器仍記著 `airJumping`、台階高度為 0，客戶端卻是 0.6 → 伺服器拉回。（跳上半磚後立刻走時）
3. 上方有方塊時不產生斜坡（`pos.above().blocksMotion()`），頭頂空間不足。

## 做法
1. 先重現：找一個會推回的位置，記錄方塊排列；看伺服器日誌有沒有 `moved wrongly`。有 → 偏向 2；沒有、且是平滑往回推 → 偏向 1。
2. 針對 1：`isSuffocating` 的放寬改成「8 個水平鄰格（含斜角）有下半磚的完整方塊」，或另寫 `isNearRamp`。碰撞形狀不動。
3. 針對 2：伺服器 `shouldZeroServerStepHeight` 在玩家近幾 tick 曾落地時清掉旗標；`AirStrafeSyncPacket` 落地同步確認有送。
4. 加 `SlabRampShapes` 單元測試：直向、斜角、兩格連續。

## 要測
直走、斜走、衝刺、蹲走、跳上再走；樓梯與半磚原有手感不變。
