# 02 近戰右鍵重擊打拋繩梯

## 現況
- lrtactical 刀走 `mixin/MeleeGlassMixin`（接 `CombatProperties.postAttack`）→ `MeleeGlassPacket.tryBreakGlassAtAim`。
- 該方法固定 `heavy = false`（已確認）：右鍵即使打中也只算輕擊（預設 20，重擊應為 55；繩梯 50 血）。
- 使用者回報右鍵完全打不斷。靜態看 `postAttack` 左右鍵都會經過，**原因尚未確定**。

## 改法
1. Mixin 處理方法接收揮刀動作：`(@Coerce Object action, int count, List<?> targets, CallbackInfo ci)`，用 `((Enum<?>) action).name().equals("RIGHT")` 得出 heavy（不可 import lrtactical）。
2. `tryBreakGlassAtAim(ServerPlayer, boolean heavy)` 往下傳。
3. 先在此加 debug 日誌（動作、射線命中的方塊），進遊戲右鍵一次：
   - 沒有日誌 → 右鍵沒走到 `postAttack`（查該刀的重擊流程、客戶端 `AttackKeys.onSpAttack` 是否被取消）。
   - 有日誌但沒命中繩梯 → 重擊前搖期間視角位移或繩梯太薄（外框僅 3.5 像素）。可改為射線沿途檢查繩梯格（整格判定）。

## 要測
每把刀左鍵、右鍵各打繩梯（左鍵 3 下、右鍵 1 下應斷）；打玻璃行為不變；非 lr 近戰不受影響。
