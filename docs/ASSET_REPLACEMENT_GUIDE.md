# 《Proving Grounds》商業美術與音效資產替換手冊（ASSET_REPLACEMENT_GUIDE）

> **版本基準：** `v0.52.0`（Master Weapon Template 單一模板架構 ＋ 128x128 寫實圖標全面升級 ＋ Blockbench `.bbmodel` 管線 ＋ 全原創 Mono 44.1kHz 音效）  
> **使用方式：** 所有 3D 模型之原始 Blockbench 專案已置於 `assets_src/bbmodel/*.bbmodel`，可由 `scripts/generate_gun_models.py` 參數化重建或直接以 Blockbench 開啟微調並覆蓋匯出；其餘 2D／半寫實道具圖標可透過 `scripts/upgrade_textures_128.py` 全面重建為 `128x128` 寫實貼圖；音效則可由 `scripts/generate_audio_assets.py` 重建。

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
| `provinggrounds:tactical_*_glass_pane` (全 18 色玻璃片) | `assets/provinggrounds/blockstates/tactical_*_glass_pane.json` | `assets/provinggrounds/models/block/pane/*.json` | `assets/provinggrounds/models/item/tactical_*_glass_pane.json` | 共用純淨透明框線貼圖 `textures/block/tactical_*_glass.png` |
---

## 2. 原生槍械、配件與彈藥（Weapons, Attachments & Ammo — 單槍精雕 `glock_17` ＋ 14 種配件）

### 2.1 原生示範槍械四件組（`provinggrounds:glock_17` ＋ 彈匣／子彈／空彈殼）
| # | 武器 / 部件 ID (`id`) | 類別 | 幾何參考原型 | Blockbench 原始檔 (`assets_src/bbmodel/`) | 物品模型 JSON (`models/item/`) | 128x128 貼圖 (`textures/item/`) |
|---|---|---|---|---|---|---|
| 01 | `glock_17` | `PISTOL` | Glock 17 戰術雙色手槍（Master Template 基準範例） | `glock_17.bbmodel` (61 元件) | `glock_17.json` / `glock_17_slide_back.json` | `glock_17.png` (`128x128`) |
| 02 | `glock_17_mag` / `glock_17_mag_empty` | 彈匣部件 | 實彈顯露彈匣 / 空彈匣高可視橘托彈器 | `glock_17_mag*.bbmodel` | `glock_17_mag*.json` | `glock_17_mag*.png` (`128x128`) |
| 03 | `ammo_9mm` | `9x19mm` 彈藥 | 獨立 3D 黃銅彈殼＋銅尖彈頭子彈模型 | `ammo_9mm.bbmodel` | `ammo_9mm.json` | `ammo_9mm.png` (`128x128`) |
| 04 | `shell_9mm` | 空彈殼 | 中空開口黃銅彈殼（供物理拋殼渲染使用） | `shell_9mm.bbmodel` | `shell_9mm.json` | `shell_9mm.png` (`128x128`) |

> **註：** `glock_17` 與 14 種配件（`pg_att_*`）及四件組均使用 `128x128` UV 圖集，全數由 `scripts/generate_gun_models.py` 生成。

### 2.2 14 種原生配件與四類彈藥（透過 `provinggrounds:attachment_id` 獨立分派，全 `128x128`）
| # | 配件 / 彈藥 ID | 槽位 (`AttachmentSlot`) | 對應主物品 | Blockbench 原始檔 (`assets_src/bbmodel/`) | 模型 JSON (`models/item/`) | 64x64 貼圖 (`textures/item/`) |
|---|---|---|---|---|---|---|
| 01 | `red_dot` | `SCOPE` (1x 紅點) | `pg_scope` | `red_dot.bbmodel` | `pg_att_red_dot.json` (`pg_scope`) | `pg_att_red_dot.png` |
| 02 | `scope_2x` | `SCOPE` (2x 全息倍率) | `pg_scope` | `scope_2x.bbmodel` | `pg_att_scope_2x.json` | `pg_att_scope_2x.png` |
| 03 | `scope_4x` | `SCOPE` (4x 戰術稜鏡) | `pg_scope` | `scope_4x.bbmodel` | `pg_att_scope_4x.json` | `pg_att_scope_4x.png` |
| 04 | `scope_8x` | `SCOPE` (8x 遠距狙擊鏡) | `pg_scope` | `scope_8x.bbmodel` | `pg_att_scope_8x.json` | `pg_att_scope_8x.png` |
| 05 | `suppressor` | `MUZZLE` (戰術消音器) | `pg_muzzle` | `suppressor.bbmodel` | `pg_att_suppressor.json` (`pg_muzzle`) | `pg_att_suppressor.png` |
| 06 | `compensator` | `MUZZLE` (槍口制退補償器) | `pg_muzzle` | `compensator.bbmodel` | `pg_att_compensator.json` | `pg_att_compensator.png` |
| 07 | `vertical_grip` | `GRIP` (垂直前握把) | `pg_grip` | `vertical_grip.bbmodel` | `pg_att_vertical_grip.json` | `pg_att_vertical_grip.png` |
| 08 | `angled_grip` | `GRIP` (三角快瞄握把) | `pg_grip` | `angled_grip.bbmodel` | `pg_att_angled_grip.json` | `pg_att_angled_grip.png` |
| 09 | `laser_sight` | `GRIP` (**戰術紅外線雷射指示器**) | `pg_grip` | `laser_sight.bbmodel` | `pg_att_laser_sight.json` (`pg_grip`) | `pg_att_laser_sight.png` |
| 10 | `extended_mag` | `MAGAZINE` (擴容彈匣 +10) | `pg_magazine` | `extended_mag.bbmodel` | `pg_att_extended_mag.json` (`pg_magazine`) | `pg_att_extended_mag.png` |
| 11 | `drum_mag` | `MAGAZINE` (大容量彈鼓 +20) | `pg_magazine` | `drum_mag.bbmodel` | `pg_att_drum_mag.json` | `pg_att_drum_mag.png` |
| 12 | `precision_mag` | `MAGAZINE` (精密彈匣 +3) | `pg_magazine` | `precision_mag.bbmodel` | `pg_att_precision_mag.json` | `pg_att_precision_mag.png` |
| 13 | `tactical_stock` | `STOCK` (戰術穩定槍托) | `pg_stock` | `tactical_stock.bbmodel` | `pg_att_tactical_stock.json` (`pg_stock`) | `pg_att_tactical_stock.png` |
| 14 | `lightweight_stock` | `STOCK` (輕量化折疊槍托) | `pg_stock` | `lightweight_stock.bbmodel` | `pg_att_lightweight_stock.json` | `pg_att_lightweight_stock.png` |
| — | `light_ammo` / `heavy_ammo` / `sniper_ammo` / `shotgun_ammo` | 四類彈藥 | 各類彈藥物品 | — | `models/item/*_ammo.json` | `textures/item/*_ammo.png` (`128x128`) |

> **註：** 若需由外部照片進一步精修各武器側面造型，執行 `py scripts/generate_gun_models.py` 或以 Blockbench 開啟 `assets_src/bbmodel/<id>.bbmodel` 編輯即可，第一人稱 ADS 瞄具基準皆對齊 `(x=8.0, y=10.7)`。

---

## 3. 醫療品、護甲電池多段圖示、投擲物與近戰（Medical, Battery, Throwables & Melee）

| 遊戲內 ID | 類別 | 模型 JSON 路徑 | 貼圖 PNG 路徑（建議解析度） |
|---|---|---|---|
| `provinggrounds:ai2` | 醫療品（AI-2） | `assets/provinggrounds/models/item/ai2.json` | `assets/provinggrounds/textures/item/ai2.png` (`128x128`) |
| `provinggrounds:carfak` | 醫療品（CAR） | `assets/provinggrounds/models/item/carfak.json` | `assets/provinggrounds/textures/item/carfak.png` (`128x128`) |
| `provinggrounds:surv12` | 醫療品（Surv12） | `assets/provinggrounds/models/item/surv12.json` | `assets/provinggrounds/textures/item/surv12.png` (`128x128`) |
| `provinggrounds:armor_battery` | 護甲電池（滿電 / 主體） | `assets/provinggrounds/models/item/armor_battery.json` | `assets/provinggrounds/textures/item/armor_battery.png` (`128x128`) |
| `provinggrounds:armor_battery` (<=25%) | 護甲電池（低電量紅條） | `assets/provinggrounds/models/item/armor_battery_low.json` | `assets/provinggrounds/textures/item/armor_battery_low.png` (`128x128`) |
| `provinggrounds:armor_battery` (~50%) | 護甲電池（中電量黃條） | `assets/provinggrounds/models/item/armor_battery_mid.json` | `assets/provinggrounds/textures/item/armor_battery_mid.png` (`128x128`) |
| `provinggrounds:armor_battery` (~75%) | 護甲電池（高電量藍條） | `assets/provinggrounds/models/item/armor_battery_high.json` | `assets/provinggrounds/textures/item/armor_battery_high.png` (`128x128`) |
| `provinggrounds:m67` | 投擲物（M67 破片） | `assets/provinggrounds/models/item/m67.json` | `assets/provinggrounds/textures/item/m67.png` (`128x128`) |
| `provinggrounds:rgn` | 投擲物（RGN 碰炸） | `assets/provinggrounds/models/item/rgn.json` | `assets/provinggrounds/textures/item/rgn.png` (`128x128`) |
| `provinggrounds:molotov` | 投擲物（燃燒彈） | `assets/provinggrounds/models/item/molotov.json` | `assets/provinggrounds/textures/item/molotov.png` (`128x128`) |
| `provinggrounds:flash_grenade` | 投擲物（閃光彈） | `assets/provinggrounds/models/item/flash_grenade.json` | `assets/provinggrounds/textures/item/flash_grenade.png` (`128x128`) |
| `provinggrounds:smoke_grenade` | 投擲物（M18 煙霧彈） | `assets/provinggrounds/models/item/smoke_grenade.json` | `assets/provinggrounds/textures/item/smoke_grenade.png` (`128x128`) |
| `provinggrounds:flash_shield` | 副戰術裝備（閃光盾） | `assets/provinggrounds/models/item/flash_shield.json` | `assets/provinggrounds/textures/item/flash_shield.png` (`128x128`) |
| `provinggrounds:tactical_dagger` | 近戰武器（戰術匕首） | `assets/provinggrounds/models/item/tactical_dagger.json` | `assets/provinggrounds/textures/item/tactical_dagger.png` (`128x128`) |
| `provinggrounds:karambit` | 近戰武器（爪刀） | `assets/provinggrounds/models/item/karambit.json` | `assets/provinggrounds/textures/item/karambit.png` (`128x128`) |
| `provinggrounds:baseball_bat` | 近戰武器（球棒） | `assets/provinggrounds/models/item/baseball_bat.json` | `assets/provinggrounds/textures/item/baseball_bat.png` (`128x128`) |

---

## 4. 四階 APEX 進化護甲、背包、降落傘與管理工具

> **四階進化護甲系統說明（`EvoShieldSystem`）：** 目前護甲穿戴實體沿用原版四階裝備並搭配自訂 HUD 戰術人形與盾值系統；若需獨立重製 2D 圖示與 3D 護甲層貼圖，可使用資源包覆寫下列對應路徑：
> - T1 白甲：`minecraft:leather_{helmet,chestplate,leggings,boots}`｜T2 藍甲：`minecraft:iron_*`｜T3 紫甲：`minecraft:diamond_*`｜T4 紅甲：`minecraft:netherite_*`

| 遊戲內 ID | 用途 | 模型 JSON 路徑 | 貼圖 PNG 路徑 |
|---|---|---|---|
| `provinggrounds:backpack_1` ~ `_3` | 一至三級戰術背包 | `assets/provinggrounds/models/item/backpack_{1,2,3}.json` | `assets/provinggrounds/textures/item/backpack_{1,2,3}.png` (`128x128`) |
| `provinggrounds:parachute` / `_canopy` | 降落傘與傘衣 | `assets/provinggrounds/models/item/parachute*.json` | `assets/provinggrounds/textures/item/parachute*.png` (`128x128`) |
| `provinggrounds:revive_card` | 隊友復活牌 | `assets/provinggrounds/models/item/revive_card.json` | `assets/provinggrounds/textures/item/revive_card.png` (`128x128`) |
| `provinggrounds:ai_tactical_analyzer` | AI 戰術分析儀 | `assets/provinggrounds/models/item/ai_tactical_analyzer.json` | `assets/provinggrounds/textures/item/ai_tactical_analyzer.png` (`128x128`) |
| 管理員工具（共 12 種） | 建築／出生點／箱子工具 | `assets/provinggrounds/models/item/<tool_id>.json` | `assets/provinggrounds/textures/item/<tool_id>.png` (`128x128`) |
| 特殊道具（共 103 種） | BR／佔點特殊戰術道具 | `assets/provinggrounds/models/item/<special_id>.json` | `assets/provinggrounds/textures/item/<special_id>.png` (`128x128`) |

---

## 5. 專屬音效事件表與來源授權清冊（`assets/provinggrounds/sounds.json`）

> 所有音效均已移除原版 Minecraft `"type": "event"` 回退占位，全面採用 **單聲道（Mono）、44100 Hz Ogg Vorbis** 自訂音檔；可透過 `scripts/generate_audio_assets.py` 重建（Glock 17 的開火與操作音效在 `scripts/glock_acoustics.py`，用 `py scripts/generate_audio_assets.py --glock-only` 重建，需 `tools/bin/ffmpeg.exe`）。

| SoundEvent ID | 來源與授權類型 | 實裝 OGG 檔案路徑（Mono 44.1kHz） |
|---|---|---|
| `provinggrounds:gas_cough` | CC0 實錄音軌 | `assets/provinggrounds/sounds/gas/cough1~4.ogg` |
| `provinggrounds:weapon.m4a1_fire` / `akm_fire` / `mp5_fire` / `vector_fire` / `mk14_fire` / `awm_fire` / `m870_fire` / `glock19_fire` | 原創 DSP 物理波形合成（Studio Original / CC0） | `assets/provinggrounds/sounds/weapon/{m4a1,akm,mp5,vector,mk14,awm,m870,glock19}_fire.ogg` |
| `provinggrounds:weapon.rifle_fire` / `weapon.smg_fire` / `weapon.sniper_fire` / `weapon.dmr_fire` / `weapon.shotgun_fire` / `weapon.pistol_fire` | 原創 DSP 波形合成（分類相容別名） | `assets/provinggrounds/sounds/weapon/{rifle_fire1~2,smg_fire1~2,sniper_fire,dmr_fire,shotgun_fire,pistol_fire}.ogg` |
| `provinggrounds:weapon.suppressed_fire` / `dry_fire` | 原創 DSP 波形合成（Studio Original / CC0） | `assets/provinggrounds/sounds/weapon/{suppressed_fire,dry_fire}.ogg` |
| `provinggrounds:weapon.reload_{tactical,empty,complete}` | 原創 DSP 雙軌換彈合成 | `assets/provinggrounds/sounds/weapon/reload_{tactical,empty,complete}.ogg` |
| `provinggrounds:weapon.ads_{in,out}` / `fire_mode` / `laser_toggle` | 原創 DSP 微動開關／機械音合成 | `assets/provinggrounds/sounds/weapon/{ads_in,ads_out,fire_mode,laser_toggle}.ogg` |
| `provinggrounds:weapon.attach_{equip,detach}` / `hit_{body,headshot}` / `shell_clink` / `press_check` | 原創 DSP 導軌鎖定／命中／彈殼／拉套檢視合成 | `assets/provinggrounds/sounds/weapon/{attach_equip,attach_detach,hit_body,hit_headshot,shell_clink,press_check}.ogg` |
| `provinggrounds:ui.button_{click,deny}` | 原創 DSP 介面反饋合成 | `assets/provinggrounds/sounds/ui/button_{click,deny}.ogg` |
| `provinggrounds:throwable.{pin_pull,throw,frag_explode,molotov_break,flash_explode,smoke_deploy,smoke_end}` | 原創 DSP 投擲物與爆震合成 | `assets/provinggrounds/sounds/throwable/*.ogg` |
| `provinggrounds:armor.{battery_start,battery_charge,battery_complete,shield_break,evo_upgrade}` | 原創 DSP 護甲能量／碎甲音效合成 | `assets/provinggrounds/sounds/armor/*.ogg` |
| `provinggrounds:movement.{wall_slide,wall_jump,dive,ledge_climb}` / `glass.shatter` | 原創 DSP 身法摩擦／戰術玻璃碎裂合成 | `assets/provinggrounds/sounds/{movement/*,glass/shatter}.ogg` |
