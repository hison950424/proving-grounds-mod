# 08 未滿堆疊自動合併

## 現況
- `HotbarRules.insert` 撿取時只在部分區域合併；拆分或拖曳後可能留下兩疊未滿。
- `events/HotbarEvents.onPlayerTick` 每 tick 呼叫 `autoRefill`、`normalize`；`merge()` 已支援電池合併。

## 改法
- 新增 `HotbarRules.compact(ServerPlayer)`，每 10 tick 呼叫一次（只在 `HotbarRules.active`，AI 同樣適用）。
- 範圍：快捷欄 0～8、可用背包格。鎖定格、防具、副手、特殊道具欄不碰。
- 目的格優先序：第 4／5 專用格 → 手上那格 → 其他快捷欄 → 背包。把後者併入前者。
- 條件：同物品同 NBT（電池用 `canMerge`／`mergeInto`，可部分移動），數量受 `getMaxStackSize()` 限制。
- **不要合併的時機**：玩家開著任何容器／物品欄（否則剛拆開又合回）、游標拿著東西、正在使用該物品、`autoRefill` 同一 tick。關閉畫面後下一輪才合併。
- 有改動才 `broadcastChanges()`。
- 子彈是否合併：同物品同 NBT 即可合併，確認 TACZ 彈藥盒（NBT 不同）不受影響。

## 要測
撿取、箱子取物後關閉、拆疊時不立刻合回、使用中不被換走、電量不遺失（與 05 一起測）。
