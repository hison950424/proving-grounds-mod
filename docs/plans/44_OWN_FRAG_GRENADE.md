# 44 自製投擲物與近戰武器：第一步「手榴彈」

目標：逐步用本模組自己的物品取代 `lrtactical` 的投擲物與近戰武器。本份只做**破片手榴彈**，並把架構做成之後的閃光、煙幕、燃燒瓶、觸發式手雷能沿用。

## 授權（能不能直接拿）
| 來源 | 程式碼 | 模型／貼圖／動畫 |
|---|---|---|
| lrtactical | GPL-3.0 | **保留所有權利**（readme：`Art Assets: All Rights Reserved`；jar 內 `gunpack_info.json` 也寫 All Right Reserved） |
| TaCZ | GPL-3.0 | CC BY-NC-ND 4.0（不可商用、不可改作） |

結論（這是閱讀授權文字的判斷，不是法律意見）：
- **lrtactical 的模型、貼圖、動畫不能放進我們模組**，改色、改模型也不行。音效 readme 沒有單獨寫，一律當作不能用。
- **TaCZ 的素材也不要放**：不可改作。
- **程式碼不要複製或反編譯照抄**：GPL-3.0 的程式放進來，整個模組散布時就得用 GPL-3.0，而我們 `mods.toml` 寫的是 MIT。`state_machine` 的 lua、索引 JSON 也一樣不要複製。
- 可以做：參考玩法、手感、數值與資料格式的概念，程式與素材全部自己寫。
- 要用他們的素材只能取得作者（LesRaisins Studio）書面同意。CurseForge 頁面標「Custom License」，那一頁沒讀到，若要申請可一併確認。

來源：https://github.com/LesRaisins-Studios/LesRaisins-Tactical-Equipements （readme 與 LICENSE，1.20.1 分支）、https://github.com/MCModderAnchor/TACZ

## 物品設計
每種投擲物一個獨立物品（`provinggrounds:frag_grenade`），不沿用「一個物品＋NBT 區分」。共用基底類別（拿起、按住、放開、掐雷、實體）。寫法可參考現有的 `item/RopeLadderItem`／`RopeLadderProjectile`。

建議數值（參考現行 M67，讓手感不變）：
| 項目 | 值 |
|---|---|
| 準備時間 | 5 tick |
| 引信 | 50 tick，可掐雷（準備完繼續按住會扣引信，扣完在手上爆） |
| 出手速度／重力 | 1.1／0.07 |
| 反彈 | 保留 70% 速度 |
| 爆炸半徑／中心傷害 | 3.5／185，距離線性衰減（衰減公式是我們自訂，需實測對照） |
| 直擊傷害 | 6 |
| 堆疊／容量重量 | 2／15 |
| 破壞方塊 | 物品本身不破壞，由 `BlockProtection` 依模式決定（照現況） |

擋牆判定：爆炸中心到目標有完整方塊擋住就不受傷（含道具臨時地形 `DeployedStructures.shielded`）。

## 外觀與動畫
建議：**原版 JSON 物品模型**（Blockbench 或 `tools/` 腳本產生）＋貼圖自製；第一人稱拉環／舉手動畫用程式做（`ui/ClientForgeEvents.onRenderHand`，電池已有先例）；第三人稱用舉手姿勢。飛行中直接畫物品模型。
- 不加新相依。若之後要骨架動畫再考慮 GeckoLib（MIT），那要多裝一個模組。
- 不建議借用 TaCZ 的渲染器（反射內部類別，改版就壞）。
- 音效（拉環、彈跳、爆炸）用腳本合成或 CC0 素材，來源登記到 `docs/CREDITS.md`。

## 要接上的現有系統（漏一個就會出問題）
| 位置 | 要做的事 |
|---|---|
| `registry`／`SpecialRegistry` | 註冊物品、實體、音效、創造分頁 |
| `tags/items/throwable.json` | 加入新物品（第 5 格、輪盤、右鍵不互動） |
| `data/br/loot_tables`（airdrop、pools）、`arena/shop.json`、`arena/gk.json` | 把 `lrtactical:m67` 換成新物品 |
| `PGConfig` 預設清單（約 690 行） | 換成新物品；**設定鍵要換新名字**，舊設定檔才會生效 |
| `ArenaClass.Kits` | 職業配備 |
| `modes/br/Capacity` | 重量與堆疊 |
| `modes/br/ai/AiItems`（`EXPLOSIVES`）、`AiCombat`（`COOK`、`startThrow`、`releaseReady`） | AI 目前用 NBT `ThrowableId` 辨認；改成能認新物品，AI 假玩家走同一套按住／放開流程 |
| `AiBallistics`、`AiHearing.scanThrown` | 生成時解彈道、AI 要看得到新實體並閃躲 |
| `core/BlockProtection` | 現在用套件名 `me.xjqsh.lrtactical.` 判斷「投擲物爆炸」，要加上自己的 |
| `events/FriendlyFireEvents`、擊殺歸屬 | 爆炸要帶投擲者，隊友傷害與擊殺訊息正確 |
| `core/DiveLock` | 身法中不能丟 |
| 全反擊護盾等會彈開投擲物的特殊道具 | 確認對新實體有效 |
| `CLAUDE.md`／`GEMINI.md` 第 3 節 | 新增說明 |

`compat/LrGrenades`（閃光絆線用閃光彈）本階段不動。

## 分期
1. 物品、實體、爆炸、佔位外觀，創造分頁可拿；`lrtactical:m67` 照舊。
2. 模型、貼圖、動畫、音效。
3. 接 AI。
4. （待使用者實測後決定）掉落表、商店、職業改用新手雷。`lrtactical` 仍需安裝（近戰、醫療品、盾牌還在用），完全移除是很後面的事。

## 要測
拋物線與反彈、掐雷手上爆、隔牆不受傷、隊友傷害、擊殺訊息、大逃殺與大廳的破壞方塊設定、死亡或倒地時正在掐雷、第三人稱與其他玩家看到的動作、AI 會丟也會閃、多人同時丟的效能。

## 使用者已決定
1. 素材**自己做**，不向原作者要授權。
2. 外觀用**原版模型＋程式動畫**，不加 GeckoLib。
3. 數值**照現行 M67**。
4. 做好後場上的 M67 要不要全部換掉，**先測試再決定**。

因此第 4 期（掉落表、商店、職業改用新手雷）**先不做**：前 3 期做完、使用者實測後再定。測試期間用創造分頁或指令取得新手雷，`lrtactical:m67` 照舊。

RGN 是否之後做成「觸發式手雷」：尚未決定。
