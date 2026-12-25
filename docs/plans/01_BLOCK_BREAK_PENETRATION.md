# 01 方塊破壞與孔洞穿透

## 使用者已決定
- 有孔洞的方塊：只有打在**空洞**上才穿過；沒打在洞上就停下、累積傷害、達到硬度後破壞。
- 鐵門、鐵活板門：**窗洞可穿透，本體打不壞**。
- **玻璃**：子彈**穿過並打破**，繼續往後飛，不再停在玻璃上。
- 迷宮樹葉（見 27）：**穿過並扣耐久**。
- 原版樹葉：**穿過並扣耐久**（耐久 12），詳見 31。

## 現況（已確認）
- TaCZ `BlockRayTrace` 用 `ClipContext.Block.COLLIDER`。子彈碰到方塊即停，送 `AmmoHitBlockEvent` 後消失。
- TaCZ 內建標籤 `tacz:bullet_ignore`＝鐵柵欄、所有柵欄、所有柵欄門、所有樹葉 → **整格忽略**，打實體部分也穿過，且不觸發命中事件（打不壞）。
- 有窗的門、活板門：碰撞形狀是 3 像素實心板，窗洞只是貼圖，目前穿不過。
- 原版柵欄碰撞形狀沒有橫桿間的縫，不能直接拿來當子彈形狀。
- 可沿用：`compat/TaczGunAdapter.registerBlockHitListener` → `events/GlassEvents.onBulletHit`（附顯示傷害）、`core/BlockProtection`、`data/BlockLedger`（賽後自動還原）、`RopeLadderDamage.toHpDamage`。

## 改法
### A. 子彈形狀（新類別 `core/BulletShapes`）
- `VoxelShape shape(BlockState)`：回傳「子彈會撞到的部分」，沒有定義就回 null（用原本行為）。
  - 柵欄：中柱（6～10 像素）＋朝連接方向的兩條橫桿（y 6～9、12～15，寬 2 像素）。
  - 柵欄門：兩側立柱＋橫桿；開啟時照開啟後的模型。
  - 鐵柵欄：依貼圖的直桿與橫框。
  - 有窗的門／活板門：實心板挖掉窗洞。每種門（含鐵門、鐵活板門）洞位置不同，建「方塊 ID → 洞的像素矩形」表，再依 facing／hinge／open／half 旋轉。表裡沒有的門（含模組門）視為沒有洞。
- 寫成純函式，附單元測試（每種方塊：洞中心穿過、實體處命中、四個朝向）。

### B. 接進 TaCZ（新 Mixin）
- 目標：`com.tacz.guns.util.block.BlockRayTrace` 的 private static `getBlockHitResult(Level, ClipContext, BlockPos, BlockState)`，`@Inject(at = RETURN, cancellable = true, remap = false, require = 0)`。
- 有自訂形狀時用 `shape.clip(from, to, pos)` 取代回傳值；沒打到就回 null，射線會繼續，**後面的人照常打得到**。
- 啟動時若沒套用成功要記警告。
- **不要**用取消 `AmmoHitBlockEvent` 的方式穿透：該 tick 方塊後方不會再找實體，會漏判。

### C. 移除整格忽略
- 新增 `src/main/resources/data/tacz/tags/blocks/bullet_ignore.json`：`{"replace": true, "values": [ …30 的 36 個穿透戰術玻璃 id… ]}`（不再包含樹葉；樹葉走 D2）。
- `mods.toml` 對 tacz 的相依設 `ordering="AFTER"`，確認覆蓋順序生效。
- 正式伺服器 `tacz-common.toml` 的 `PassThroughBlocks` 要是空的。

### D. 耐久與破壞（新類別 `core/BlockDurability`）
- 在 `GlassEvents.onBulletHit` 繩梯判斷之後呼叫；玻璃走下面的 D2。
- `Map<BlockPos, 剩餘值>`；一段時間（建議 10 秒）沒再中彈就回滿；比賽開始與結束清空。
- 只在 `BlockProtection.allowsDamage`（大逃殺範圍）生效；有方塊實體、物資箱、墓碑、祭壇、基岩一律排除。
- 門上下兩格共用（以下半格為鍵）。破壞用 `level.destroyBlock(pos, false)`，依附物（火把、梯子）掉落物要取消或接受由賽後清掃。
- 裂痕：`level.destroyBlockProgress(唯一 id, pos, 0..9)`。
- 硬度表放設定檔，加總開關（預設開）。建議起始值（單位＝顯示傷害）：

| 類別 | 硬度 |
|---|---|
| 樹葉（原版與迷宮） | 12 |
| 木活板門、柵欄門 | 100 |
| 柵欄 | 120 |
| 木門 | 150 |
| 木板、原木、木樓梯／半磚 | 200 |
| 鐵柵欄 | 400 |
| 鐵門、鐵活板門 | 打不壞（只有窗洞可穿透） |
| 石、磚、金屬塊、地形 | 不可破壞 |

數值要實測調整。

### D2. 穿透並扣耐久（玻璃、原版樹葉、迷宮樹葉）
在 B 的同一個 Mixin：判定「可穿透並破壞」的方塊時，**先記傷害，再回傳 null**，射線繼續。
- **拿得到子彈**：`getBlockHitResult` 的參數沒有子彈。要在呼叫端（`EntityKineticBullet` 做射線的那段）用 ThreadLocal 記住目前子彈，才知道傷害、射手與彈種。沒有子彈脈絡（其他用途的射線）時維持原行為。
- **去重**：同一顆子彈對同一格只算一次（射線可能每 tick 走多次）。
- 扣耐久只在伺服器；客戶端也要回 null，曳光才會穿過去。
- **爆炸彈（RPG 等）也穿透玻璃**：不在玻璃上引爆，繼續飛，在下一個實心方塊或實體上引爆。穿過時照樣打破那塊玻璃（30 的戰術玻璃除外）；之後爆炸半徑內的玻璃照爆炸規則破壞。一路沒打到東西時是否引爆，沿用 TaCZ 現行行為（實測）。原版與迷宮樹葉同樣穿過。
- 傷害套用沿用 `shownDamage` 的算式。

#### 玻璃與 TaCZ `DestroyGlass`
- 回傳 null 後不會有 `AmmoHitBlockEvent`，TaCZ 的 `DestroyGlass` **不會再執行**，破壞要本模組自己做：播原版破壞音效與碎片（`destroyBlock(pos, false)`），一發即破。
- 照現有權限：`BlockProtection.allowsGlassDamage` 成立才「穿過並打破」；不允許的地方維持現狀（停下、不破）。
- 原本在 `GlassEvents.onBulletHit` 做的事要一起搬：`BlockLedger.recordGlass`、`ArenaManager.onGlassBroken`（團隊場地定時復原）。
- 玻璃板只在打到板子形狀時算；打在旁邊空隙本來就穿過、不破。
- 判斷「是不是玻璃」用 `PgGlassHelper`。

#### 穿過後傷害
**不打折**（使用者決定）。

#### 戰術玻璃
- 新增的「戰術」穿透玻璃（30）：穿過、不破壞。
- 原有的 `PgTacticalGlass`（含 `/pg migrate_glass` 轉出的地圖玻璃）：比照一般玻璃，穿過並打破。待使用者確認。

## 要測
每種方塊打洞與打實體；穿玻璃打後方目標、連穿兩塊、爆炸彈穿玻璃後引爆位置、霰彈打玻璃、團隊場地玻璃復原、賽後還原；後方站人能否命中；四個朝向＋門開關；打到硬度後消失且賽後還原；大廳／團隊場地打不壞；AI 隔窗洞能看能打；散彈與爆炸彈。

## 風險
接的是 TaCZ 內部方法，升版可能失效。柵欄由「整格穿透」變「會擋子彈」是玩法改變（使用者已同意方向）。
