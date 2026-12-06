# 《Proving Grounds》商業美術與音效資產替換手冊（ASSET_REPLACEMENT_GUIDE）

> **版本基準：** `v0.48.0`（獨立打包無外部依賴）  
> **使用方式：** 使用 Blockbench 匯出模型 JSON、貼圖 PNG，或用 Audacity 匯出 `.ogg`（單聲道 44.1kHz Vorbis）直接覆蓋下列對應路徑與修正 `sounds.json`，即可熱替換為最終商業美術與音效，**無需修改任何 Java 程式碼**。

---

## 1. 原生方塊與戰術玻璃（Blocks & Tactical Glass）

| 遊戲內 ID | Blockstate JSON | 方塊模型 JSON | 物品模型 JSON | 貼圖 PNG（建議 16x16 / 32x32） |
|---|---|---|---|---|
| `provinggrounds:crate_low` | `assets/provinggrounds/blockstates/crate_low.json` | `assets/provinggrounds/models/block/crate_low.json` | `assets/provinggrounds/models/item/crate_low.json` | `assets/provinggrounds/textures/block/crate_low.png` (`16x16`) |
| `provinggrounds:crate_mid` | `assets/provinggrounds/blockstates/crate_mid.json` | `assets/provinggrounds/models/block/crate_mid.json` | `assets/provinggrounds/models/item/crate_mid.json` | `assets/provinggrounds/textures/block/crate_mid.png` (`16x16`) |
| `provinggrounds:crate_high` | `assets/provinggrounds/blockstates/crate_high.json` | `assets/provinggrounds/models/block/crate_high.json` | `assets/provinggrounds/models/item/crate_high.json` | `assets/provinggrounds/textures/block/crate_high.png` (`16x16`) |
| `provinggrounds:crate_airdrop` | `assets/provinggrounds/blockstates/crate_airdrop.json` | `assets/provinggrounds/models/block/crate_airdrop.json` | `assets/provinggrounds/models/item/crate_airdrop.json` | `assets/provinggrounds/textures/block/crate_airdrop.png` (`16x16`) |
| `provinggrounds:altar` | `assets/provinggrounds/blockstates/altar.json` | `assets/provinggrounds/models/block/altar_lower.json & altar_upper_*.json` | `assets/provinggrounds/models/item/altar.json` | `assets/provinggrounds/textures/block/altar.png` (`16x16`) |
| `provinggrounds:tombstone` | `assets/provinggrounds/blockstates/tombstone.json` | `assets/provinggrounds/models/block/tombstone.json` | `*(純世界方塊)*` | `assets/provinggrounds/textures/block/tombstone.png` (`16x16`) |
| `provinggrounds:stats_board` | `assets/provinggrounds/blockstates/stats_board.json` | `assets/provinggrounds/models/block/stats_board.json` | `assets/provinggrounds/models/item/stats_board.json` | `assets/provinggrounds/textures/block/stats_board.png` (`16x16`) |
| `provinggrounds:elevator` | `assets/provinggrounds/blockstates/elevator.json` | `assets/provinggrounds/models/block/elevator.json` | `assets/provinggrounds/models/item/elevator.json` | `assets/provinggrounds/textures/block/elevator.png` (`16x16`) |
| `provinggrounds:parkour_start` | `assets/provinggrounds/blockstates/parkour_start.json` | `assets/provinggrounds/models/block/parkour_start.json` | `assets/provinggrounds/models/item/parkour_start.json` | `assets/provinggrounds/textures/block/parkour_start.png` (`16x16`) |
| `provinggrounds:parkour_checkpoint` | `assets/provinggrounds/blockstates/parkour_checkpoint.json` | `assets/provinggrounds/models/block/parkour_checkpoint.json` | `assets/provinggrounds/models/item/parkour_checkpoint.json` | `assets/provinggrounds/textures/block/parkour_checkpoint.png` (`16x16`) |
| `provinggrounds:parkour_function` | `assets/provinggrounds/blockstates/parkour_function.json` | `assets/provinggrounds/models/block/parkour_function.json` | `assets/provinggrounds/models/item/parkour_function.json` | `assets/provinggrounds/textures/block/parkour_function.png` (`16x16`) |
| `provinggrounds:parkour_end` | `assets/provinggrounds/blockstates/parkour_end.json` | `assets/provinggrounds/models/block/parkour_end.json` | `assets/provinggrounds/models/item/parkour_end.json` | `assets/provinggrounds/textures/block/parkour_end.png` (`16x16`) |
| `provinggrounds:tactical_clear_glass` | `assets/provinggrounds/blockstates/tactical_clear_glass.json` | `assets/provinggrounds/models/block/tactical_clear_glass.json` | `assets/provinggrounds/models/item/tactical_clear_glass.json` | `assets/provinggrounds/textures/block/tactical_clear_glass.png` (`16x16`) |
| `provinggrounds:tactical_tinted_glass` | `assets/provinggrounds/blockstates/tactical_tinted_glass.json` | `assets/provinggrounds/models/block/tactical_tinted_glass.json` | `assets/provinggrounds/models/item/tactical_tinted_glass.json` | `assets/provinggrounds/textures/block/tactical_tinted_glass.png` (`16x16`) |
| `provinggrounds:tactical_white_glass` | `assets/provinggrounds/blockstates/tactical_white_glass.json` | `assets/provinggrounds/models/block/tactical_white_glass.json` | `assets/provinggrounds/models/item/tactical_white_glass.json` | `assets/provinggrounds/textures/block/tactical_white_glass.png` (`16x16`) |
| `provinggrounds:tactical_light_gray_glass` | `assets/provinggrounds/blockstates/tactical_light_gray_glass.json` | `assets/provinggrounds/models/block/tactical_light_gray_glass.json` | `assets/provinggrounds/models/item/tactical_light_gray_glass.json` | `assets/provinggrounds/textures/block/tactical_light_gray_glass.png` (`16x16`) |
| `provinggrounds:tactical_gray_glass` | `assets/provinggrounds/blockstates/tactical_gray_glass.json` | `assets/provinggrounds/models/block/tactical_gray_glass.json` | `assets/provinggrounds/models/item/tactical_gray_glass.json` | `assets/provinggrounds/textures/block/tactical_gray_glass.png` (`16x16`) |
| `provinggrounds:tactical_black_glass` | `assets/provinggrounds/blockstates/tactical_black_glass.json` | `assets/provinggrounds/models/block/tactical_black_glass.json` | `assets/provinggrounds/models/item/tactical_black_glass.json` | `assets/provinggrounds/textures/block/tactical_black_glass.png` (`16x16`) |
| `provinggrounds:tactical_blue_glass` | `assets/provinggrounds/blockstates/tactical_blue_glass.json` | `assets/provinggrounds/models/block/tactical_blue_glass.json` | `assets/provinggrounds/models/item/tactical_blue_glass.json` | `assets/provinggrounds/textures/block/tactical_blue_glass.png` (`16x16`) |
| `provinggrounds:tactical_light_blue_glass` | `assets/provinggrounds/blockstates/tactical_light_blue_glass.json` | `assets/provinggrounds/models/block/tactical_light_blue_glass.json` | `assets/provinggrounds/models/item/tactical_light_blue_glass.json` | `assets/provinggrounds/textures/block/tactical_light_blue_glass.png` (`16x16`) |
| `provinggrounds:tactical_cyan_glass` | `assets/provinggrounds/blockstates/tactical_cyan_glass.json` | `assets/provinggrounds/models/block/tactical_cyan_glass.json` | `assets/provinggrounds/models/item/tactical_cyan_glass.json` | `assets/provinggrounds/textures/block/tactical_cyan_glass.png` (`16x16`) |
| `provinggrounds:tactical_red_glass` | `assets/provinggrounds/blockstates/tactical_red_glass.json` | `assets/provinggrounds/models/block/tactical_red_glass.json` | `assets/provinggrounds/models/item/tactical_red_glass.json` | `assets/provinggrounds/textures/block/tactical_red_glass.png` (`16x16`) |
| `provinggrounds:tactical_orange_glass` | `assets/provinggrounds/blockstates/tactical_orange_glass.json` | `assets/provinggrounds/models/block/tactical_orange_glass.json` | `assets/provinggrounds/models/item/tactical_orange_glass.json` | `assets/provinggrounds/textures/block/tactical_orange_glass.png` (`16x16`) |
| `provinggrounds:tactical_yellow_glass` | `assets/provinggrounds/blockstates/tactical_yellow_glass.json` | `assets/provinggrounds/models/block/tactical_yellow_glass.json` | `assets/provinggrounds/models/item/tactical_yellow_glass.json` | `assets/provinggrounds/textures/block/tactical_yellow_glass.png` (`16x16`) |
| `provinggrounds:tactical_lime_glass` | `assets/provinggrounds/blockstates/tactical_lime_glass.json` | `assets/provinggrounds/models/block/tactical_lime_glass.json` | `assets/provinggrounds/models/item/tactical_lime_glass.json` | `assets/provinggrounds/textures/block/tactical_lime_glass.png` (`16x16`) |
| `provinggrounds:tactical_green_glass` | `assets/provinggrounds/blockstates/tactical_green_glass.json` | `assets/provinggrounds/models/block/tactical_green_glass.json` | `assets/provinggrounds/models/item/tactical_green_glass.json` | `assets/provinggrounds/textures/block/tactical_green_glass.png` (`16x16`) |
| `provinggrounds:tactical_purple_glass` | `assets/provinggrounds/blockstates/tactical_purple_glass.json` | `assets/provinggrounds/models/block/tactical_purple_glass.json` | `assets/provinggrounds/models/item/tactical_purple_glass.json` | `assets/provinggrounds/textures/block/tactical_purple_glass.png` (`16x16`) |
| `provinggrounds:tactical_magenta_glass` | `assets/provinggrounds/blockstates/tactical_magenta_glass.json` | `assets/provinggrounds/models/block/tactical_magenta_glass.json` | `assets/provinggrounds/models/item/tactical_magenta_glass.json` | `assets/provinggrounds/textures/block/tactical_magenta_glass.png` (`16x16`) |
| `provinggrounds:tactical_pink_glass` | `assets/provinggrounds/blockstates/tactical_pink_glass.json` | `assets/provinggrounds/models/block/tactical_pink_glass.json` | `assets/provinggrounds/models/item/tactical_pink_glass.json` | `assets/provinggrounds/textures/block/tactical_pink_glass.png` (`16x16`) |
| `provinggrounds:tactical_brown_glass` | `assets/provinggrounds/blockstates/tactical_brown_glass.json` | `assets/provinggrounds/models/block/tactical_brown_glass.json` | `assets/provinggrounds/models/item/tactical_brown_glass.json` | `assets/provinggrounds/textures/block/tactical_brown_glass.png` (`16x16`) |
---

## 2. 原生槍械、配件與彈藥（Weapons, Attachments & Ammo）

### 2.1 槍械主物品與分類視覺模型（`provinggrounds:pg_gun`）
| 分類 / 武器 ID | 武器定義 JSON | 物品模型 JSON（Overrides） | 貼圖 PNG（建議 32x32 / 64x64） |
|---|---|---|---|
| `pg_gun` (`akm`, `AR`) | `data/provinggrounds/weapons/akm.json` | `assets/provinggrounds/models/item/pg_gun_ar.json` | `assets/provinggrounds/textures/item/pg_gun_ar.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`awm`, `SR`) | `data/provinggrounds/weapons/awm.json` | `assets/provinggrounds/models/item/pg_gun_sr.json` | `assets/provinggrounds/textures/item/pg_gun_sr.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`glock19`, `PISTOL`) | `data/provinggrounds/weapons/glock19.json` | `assets/provinggrounds/models/item/pg_gun_pistol.json` | `assets/provinggrounds/textures/item/pg_gun_pistol.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`m4a1`, `AR`) | `data/provinggrounds/weapons/m4a1.json` | `assets/provinggrounds/models/item/pg_gun_ar.json` | `assets/provinggrounds/textures/item/pg_gun_ar.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`m870`, `SG`) | `data/provinggrounds/weapons/m870.json` | `assets/provinggrounds/models/item/pg_gun_sg.json` | `assets/provinggrounds/textures/item/pg_gun_sg.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`mk14_ebr`, `DMR`) | `data/provinggrounds/weapons/mk14_ebr.json` | `assets/provinggrounds/models/item/pg_gun_dmr.json` | `assets/provinggrounds/textures/item/pg_gun_dmr.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`mp5`, `SMG`) | `data/provinggrounds/weapons/mp5.json` | `assets/provinggrounds/models/item/pg_gun_smg.json` | `assets/provinggrounds/textures/item/pg_gun_smg.png` (`16x16` 可升 `32x32`) |
| `pg_gun` (`vector`, `SMG`) | `data/provinggrounds/weapons/vector.json` | `assets/provinggrounds/models/item/pg_gun_smg.json` | `assets/provinggrounds/textures/item/pg_gun_smg.png` (`16x16` 可升 `32x32`) |

### 2.2 五大槽位配件與四類彈藥
| 遊戲內 ID | 槽位 / 類型 | 模型 JSON 路徑 | 貼圖 PNG 路徑 |
|---|---|---|---|
| `provinggrounds:pg_scope` | 瞄具槽位（Scope） | `assets/provinggrounds/models/item/pg_scope.json` | `assets/provinggrounds/textures/item/pg_scope.png` (`16x16`/`32x32`) |
| `provinggrounds:pg_muzzle` | 槍口槽位（Muzzle） | `assets/provinggrounds/models/item/pg_muzzle.json` | `assets/provinggrounds/textures/item/pg_muzzle.png` (`16x16`/`32x32`) |
| `provinggrounds:pg_grip` | 握把槽位（Grip） | `assets/provinggrounds/models/item/pg_grip.json` | `assets/provinggrounds/textures/item/pg_grip.png` (`16x16`/`32x32`) |
| `provinggrounds:pg_magazine` | 彈匣槽位（Magazine） | `assets/provinggrounds/models/item/pg_magazine.json` | `assets/provinggrounds/textures/item/pg_magazine.png` (`16x16`/`32x32`) |
| `provinggrounds:pg_stock` | 槍托槽位（Stock） | `assets/provinggrounds/models/item/pg_stock.json` | `assets/provinggrounds/textures/item/pg_stock.png` (`16x16`/`32x32`) |
| `provinggrounds:light_ammo` | 輕型彈藥（SMG / Pistol） | `assets/provinggrounds/models/item/light_ammo.json` | `assets/provinggrounds/textures/item/light_ammo.png` (`16x16`) |
| `provinggrounds:heavy_ammo` | 重型步槍彈（AR / DMR） | `assets/provinggrounds/models/item/heavy_ammo.json` | `assets/provinggrounds/textures/item/heavy_ammo.png` (`16x16`) |
| `provinggrounds:sniper_ammo` | 狙擊彈藥（SR） | `assets/provinggrounds/models/item/sniper_ammo.json` | `assets/provinggrounds/textures/item/sniper_ammo.png` (`16x16`) |
| `provinggrounds:shotgun_ammo` | 霰彈彈藥（SG） | `assets/provinggrounds/models/item/shotgun_ammo.json` | `assets/provinggrounds/textures/item/shotgun_ammo.png` (`16x16`) |

---

## 3. 醫療品、護甲電池多段圖示、投擲物與近戰（Medical, Battery, Throwables & Melee）

| 遊戲內 ID | 類別 | 模型 JSON 路徑 | 貼圖 PNG 路徑（建議解析度） |
|---|---|---|---|
| `provinggrounds:ai2` | 醫療品（AI-2） | `assets/provinggrounds/models/item/ai2.json` | `assets/provinggrounds/textures/item/ai2.png` (`16x16`/`32x32`) |
| `provinggrounds:carfak` | 醫療品（CAR） | `assets/provinggrounds/models/item/carfak.json` | `assets/provinggrounds/textures/item/carfak.png` (`16x16`/`32x32`) |
| `provinggrounds:surv12` | 醫療品（Surv12） | `assets/provinggrounds/models/item/surv12.json` | `assets/provinggrounds/textures/item/surv12.png` (`16x16`/`32x32`) |
| `provinggrounds:armor_battery` | 護甲電池（滿電 / 主體） | `assets/provinggrounds/models/item/armor_battery.json` | `assets/provinggrounds/textures/item/armor_battery.png` (`16x16`/`32x32`) |
| `provinggrounds:armor_battery` (<=25%) | 護甲電池（低電量紅條） | `assets/provinggrounds/models/item/armor_battery_low.json` | `assets/provinggrounds/textures/item/armor_battery_low.png` (`16x16`/`32x32`) |
| `provinggrounds:armor_battery` (~50%) | 護甲電池（中電量黃條） | `assets/provinggrounds/models/item/armor_battery_mid.json` | `assets/provinggrounds/textures/item/armor_battery_mid.png` (`16x16`/`32x32`) |
| `provinggrounds:armor_battery` (~75%) | 護甲電池（高電量藍條） | `assets/provinggrounds/models/item/armor_battery_high.json` | `assets/provinggrounds/textures/item/armor_battery_high.png` (`16x16`/`32x32`) |
| `provinggrounds:m67` | 投擲物（M67 破片） | `assets/provinggrounds/models/item/m67.json` | `assets/provinggrounds/textures/item/m67.png` (`16x16`/`32x32`) |
| `provinggrounds:rgn` | 投擲物（RGN 碰炸） | `assets/provinggrounds/models/item/rgn.json` | `assets/provinggrounds/textures/item/rgn.png` (`16x16`/`32x32`) |
| `provinggrounds:molotov` | 投擲物（燃燒彈） | `assets/provinggrounds/models/item/molotov.json` | `assets/provinggrounds/textures/item/molotov.png` (`16x16`/`32x32`) |
| `provinggrounds:flash_grenade` | 投擲物（閃光彈） | `assets/provinggrounds/models/item/flash_grenade.json` | `assets/provinggrounds/textures/item/flash_grenade.png` (`16x16`/`32x32`) |
| `provinggrounds:smoke_grenade` | 投擲物（M18 煙霧彈） | `assets/provinggrounds/models/item/smoke_grenade.json` | `assets/provinggrounds/textures/item/smoke_grenade.png` (`16x16`/`32x32`) |
| `provinggrounds:flash_shield` | 副戰術裝備（閃光盾） | `assets/provinggrounds/models/item/flash_shield.json` | `assets/provinggrounds/textures/item/flash_shield.png` (`16x16`/`32x32`) |
| `provinggrounds:tactical_dagger` | 近戰武器（戰術匕首） | `assets/provinggrounds/models/item/tactical_dagger.json` | `assets/provinggrounds/textures/item/tactical_dagger.png` (`16x16`/`32x32`) |
| `provinggrounds:karambit` | 近戰武器（爪刀） | `assets/provinggrounds/models/item/karambit.json` | `assets/provinggrounds/textures/item/karambit.png` (`16x16`/`32x32`) |
| `provinggrounds:baseball_bat` | 近戰武器（球棒） | `assets/provinggrounds/models/item/baseball_bat.json` | `assets/provinggrounds/textures/item/baseball_bat.png` (`16x16`/`32x32`) |

---

## 4. 四階 APEX 進化護甲、背包、降落傘與管理工具

> **四階進化護甲系統說明（`EvoShieldSystem`）：** 目前護甲穿戴實體沿用原版四階裝備並搭配自訂 HUD 戰術人形與盾值系統；若需獨立重製 2D 圖示與 3D 護甲層貼圖，可使用資源包覆寫下列對應路徑：
> - T1 白甲：`minecraft:leather_{helmet,chestplate,leggings,boots}`｜T2 藍甲：`minecraft:iron_*`｜T3 紫甲：`minecraft:diamond_*`｜T4 紅甲：`minecraft:netherite_*`

| 遊戲內 ID | 用途 | 模型 JSON 路徑 | 貼圖 PNG 路徑 |
|---|---|---|---|
| `provinggrounds:backpack_1` ~ `_3` | 一至三級戰術背包 | `assets/provinggrounds/models/item/backpack_{1,2,3}.json` | `assets/provinggrounds/textures/item/backpack_{1,2,3}.png` (`16x16`) |
| `provinggrounds:parachute` / `_canopy` | 降落傘與傘衣 | `assets/provinggrounds/models/item/parachute*.json` | `assets/provinggrounds/textures/item/parachute*.png` (`16x16`) |
| `provinggrounds:revive_card` | 隊友復活牌 | `assets/provinggrounds/models/item/revive_card.json` | `assets/provinggrounds/textures/item/revive_card.png` (`16x16`) |
| `provinggrounds:ai_tactical_analyzer` | AI 戰術分析儀 | `assets/provinggrounds/models/item/ai_tactical_analyzer.json` | `assets/provinggrounds/textures/item/ai_tactical_analyzer.png` (`16x16`) |
| 管理員工具（共 12 種） | 建築／出生點／箱子工具 | `assets/provinggrounds/models/item/<tool_id>.json` | `assets/provinggrounds/textures/item/<tool_id>.png` (`16x16`) |
| 特殊道具（共 103 種） | BR／佔點特殊戰術道具 | `assets/provinggrounds/models/item/<special_id>.json` | `assets/provinggrounds/textures/item/<special_id>.png` (`16x16`) |

---

## 5. 專屬音效事件表（`assets/provinggrounds/sounds.json`）

> 目前 `sounds.json` 已建立並透過原版基礎音效事件占位（零遺失警告）；製作自訂 `.ogg`（建議單聲道 44100Hz Ogg Vorbis）後，將對應音軌存入 `assets/provinggrounds/sounds/<ogg路徑>.ogg` 並把 `sounds.json` 該條 `type: "event"` 改為 `provinggrounds:<ogg路徑>` 即可。

| SoundEvent ID | 類別說明 | 建議替換 OGG 檔案路徑 |
|---|---|---|
| `provinggrounds:gas_cough` | 毒氣咳嗽（CC0 實錄音軌） | `assets/provinggrounds/sounds/gas/cough1~4.ogg` *(已內建)* |
| `provinggrounds:weapon.rifle_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/rifle_fire.ogg` |
| `provinggrounds:weapon.smg_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/smg_fire.ogg` |
| `provinggrounds:weapon.sniper_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/sniper_fire.ogg` |
| `provinggrounds:weapon.dmr_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/dmr_fire.ogg` |
| `provinggrounds:weapon.shotgun_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/shotgun_fire.ogg` |
| `provinggrounds:weapon.pistol_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/pistol_fire.ogg` |
| `provinggrounds:weapon.suppressed_fire` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/suppressed_fire.ogg` |
| `provinggrounds:weapon.reload_tactical` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/reload_tactical.ogg` |
| `provinggrounds:weapon.reload_empty` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/reload_empty.ogg` |
| `provinggrounds:weapon.reload_complete` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/reload_complete.ogg` |
| `provinggrounds:weapon.ads_in` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/ads_in.ogg` |
| `provinggrounds:weapon.ads_out` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/ads_out.ogg` |
| `provinggrounds:weapon.fire_mode` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/fire_mode.ogg` |
| `provinggrounds:weapon.hit_body` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/hit_body.ogg` |
| `provinggrounds:weapon.hit_headshot` | `weapon` 音效事件 | `assets/provinggrounds/sounds/weapon/hit_headshot.ogg` |
| `provinggrounds:throwable.pin_pull` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/pin_pull.ogg` |
| `provinggrounds:throwable.throw` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/throw.ogg` |
| `provinggrounds:throwable.frag_explode` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/frag_explode.ogg` |
| `provinggrounds:throwable.molotov_break` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/molotov_break.ogg` |
| `provinggrounds:throwable.flash_explode` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/flash_explode.ogg` |
| `provinggrounds:throwable.smoke_deploy` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/smoke_deploy.ogg` |
| `provinggrounds:throwable.smoke_end` | `throwable` 音效事件 | `assets/provinggrounds/sounds/throwable/smoke_end.ogg` |
| `provinggrounds:armor.battery_start` | `armor` 音效事件 | `assets/provinggrounds/sounds/armor/battery_start.ogg` |
| `provinggrounds:armor.battery_charge` | `armor` 音效事件 | `assets/provinggrounds/sounds/armor/battery_charge.ogg` |
| `provinggrounds:armor.battery_complete` | `armor` 音效事件 | `assets/provinggrounds/sounds/armor/battery_complete.ogg` |
| `provinggrounds:armor.shield_break` | `armor` 音效事件 | `assets/provinggrounds/sounds/armor/shield_break.ogg` |
| `provinggrounds:armor.evo_upgrade` | `armor` 音效事件 | `assets/provinggrounds/sounds/armor/evo_upgrade.ogg` |
| `provinggrounds:movement.wall_slide` | `movement` 音效事件 | `assets/provinggrounds/sounds/movement/wall_slide.ogg` |
| `provinggrounds:movement.wall_jump` | `movement` 音效事件 | `assets/provinggrounds/sounds/movement/wall_jump.ogg` |
| `provinggrounds:movement.dive` | `movement` 音效事件 | `assets/provinggrounds/sounds/movement/dive.ogg` |
| `provinggrounds:movement.ledge_climb` | `movement` 音效事件 | `assets/provinggrounds/sounds/movement/ledge_climb.ogg` |
| `provinggrounds:glass.shatter` | `glass` 音效事件 | `assets/provinggrounds/sounds/glass/shatter.ogg` |
