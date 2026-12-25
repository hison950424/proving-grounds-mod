# 12 中彈擊退（玩家與 AI 會跳起）

## 現況（已確認）
- 設定 `attack_knockback=false`（開發環境與已部署伺服器都是）。
- `events/BulletHitEvents` 取消 `LivingKnockBackEvent`，並在 ServerTick END 清掉 `hurtMarked`。TaCZ 的 `KnockbackChange` 只改強度，不會解除取消。
- 設定 `bullet_knockback` 有定義但沒被使用。

## 原因（尚未找到，推測）
1. 某些傷害路徑在 END 之後才發生（封包處理時），`hurtMarked` 在下一 tick 被追蹤器送出。
2. 受傷事件在本模組記錄前就被取消，但原版仍 `markHurt()`，未被清除。
3. AI 的「跳」可能是**刻意行為**：`AiMicro` 閃身騙槍有 1/4 機率跳、`AiCombat` 撞牆時跳。

## 做法
1. 先確認現象：是位置真的離地，還是鏡頭晃動。加日誌：玩家受傷 tick 的 `hurtMarked`、`deltaMovement.y`。
2. 治本且不分時序：新 Mixin 在 `Entity.markHurt`（開發名與 SRG 名並寫，SRG 名請查對）HEAD 攔截：是玩家（含 AiPlayer）且 `noKnockback()` 且不在 `ALLOWED` → 取消。特殊道具推人是直接設 `hurtMarked=true`，不受影響。
3. 若確認是 AI 主動跳：受傷後 20 tick 內不讓 `AiMicro` 設 `jump`。

## 要測
步槍、狙擊、散彈、近戰、手榴彈打站立目標不位移；擊退盾、彈簧鞋、震盪波、墜落傷害照常。
