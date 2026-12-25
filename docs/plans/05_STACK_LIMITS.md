# 05 堆疊上限：小 4、大 2

## 目標
| 物品 | 現在 | 改為 |
|---|---|---|
| AI-2 | 4 | 4 |
| CAR（中型） | 2 | 2（假設，使用者只說小／大） |
| Surv12 | 1 | 2 |
| 小型電池 | 2 | 4 |
| 大型電池 | 2 | 2 |

## 改法
- `compat/LrMedical.SPECS`：surv12 堆疊 2。
- `registry/PGBlocks`＋`ArmorBatteryItem`：上限依大小型分開（`props.stacksTo(large ? 2 : 4)`），移除共用 `MAX_STACK=2` 的用法，改用 `stack.getMaxStackSize()`（`readCharges`、`writeCharges`、`canMerge`、`mergeInto`、`handleMenuClick`）。
- `BatteryCharges.splitChargeList` 目前要求剛好 2 顆 → 改成 2～4 顆：左鍵拿最低殘量一顆，右鍵拿最高一顆，其餘留下（回傳型別要改成清單）。
- **注意**：`finishUsingItem` 用掉一顆後 `removeTagKey(TAG_CHARGES)`，堆疊變大時會把其他殘量電池重置成滿電。改成只移除用掉的那一筆再 `writeCharges`。
- 檢查 `HotbarRules.insert/merge`、`AirdropLoot`（小電 2 顆照舊可行）、`ArenaMode.ensureOneBattery`、`Backpack`。
- 更新 `ArmorBatteryTest`、`LrMedical` 檔頭註解、CLAUDE.md。

## 要測
撿取合併、背包拖曳、左右鍵拆分、用掉一顆後其餘電量、客戶端顯示數量一致。
