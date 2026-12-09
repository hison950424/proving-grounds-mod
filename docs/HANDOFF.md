# 交接文件（新對話先讀這份）

> 最後更新：2026-12-09（Glock 17 插匣 Magwell Indexing＋`magwell_scrape` 輕刮聲；前一輪 M416 第 2 批）。專案根目錄：`C:\mcdatapack\proving-grounds-mod`（Windows）。
> 平常不用讀：`HANDOFF_ARCHIVE.md`（1.20.1 時期）、`HANDOFF_FULL_2026-12-09.md`（本檔精簡前全文，含各項成因與實作細節）、`CHANGELOG_ARCHIVE.md`（0.49.0 以前）。

## 1. 目前版本
- 分支 `feat/upgrade-mc26`；Minecraft `26.3`／NeoForge `26.3.0.119`；`mod_version=0.52.15`；通訊協定 `PGNetwork.VERSION = "60"`（本輪 sockets 加 `optic_eye_offsets`）。
- 先前多輪改動已本機提交（…`201e58c`、`b05d3f1`、`093a329`、`c4085ee`）；`01a30db`（步態同拍）、`e547f4e`（開鏡喀噠聲）、`308b58b`（音效管線）、`431fb2f`（創造分頁）、`d96f6fd`（M416 第 1 批）、`025c58d`（批次 A）、`4a2530a`（批次 B）、`167a06d`（M416 第 2 批）；本輪（Glock 插匣手感，第 4 節）也已本機提交。
  **未推送、未部署**。不要 stash／reset／切分支。這些改動還沒寫進 `CHANGELOG.md`。
- 產物：`build\libs\provinggrounds-0.52.15.jar`（2026-12-09 本輪重建）。固定驗證指令通過，368 項測試 0 失敗。之後有人改檔要重建。

## 2. 專案鐵律
- 嚴禁修改 `main` 分支與 `backups/` 目錄（含 `C:\mcdatapack\backups\`）與任何 1.20.1 舊目錄。
- 驗證指令固定：`./gradlew.bat clean check build --no-daemon --offline --console=plain`。
- 嚴禁自動執行 `一鍵部署.bat`、`tools/deploy.ps1`、`tools/release.ps1` 或任何打包部署腳本。
- 提交、推送要使用者開口才做；不提交機密與執行產物。下載任何東西前先問（檔名、來源、大小、用途）。
- `.json`／`.mcfunction` 一律 UTF-8 無 BOM。
- 槍械元件／插槽／第一人稱座標唯一來源是 `scripts/generate_gun_models.py`，Java 不寫死位置補丁。
- 使用者第一次做模組：用繁體中文，每步先白話說明；誠實區分「已實測／只編譯／未做」。可能由 Gemini 輪流修改：動手前先看 `git status`。
- 不可退步的手感：Glock 高握與 Thumbs-Forward、開鏡手臂低於滑套、開鏡 Cubic Ease-Out（手槍 FOV 0.88）、
  COD 式後座（開鏡槍身動畫；腰射依使用者要求縮為 0.4 倍）、換彈右傾 42°、預設無準心、
  衝刺＝戰術收槍 High-Ready（雙手握姿鎖死）＋步態與腳步聲同拍（`GaitPhase`）、腰射＝彈簧脈衝後座（沒開火完全不動）、
  第一人稱姿勢跳變一律經 `WeightSlew` 限速（開火後座、腰射脈衝、空中慣性除外）。

## 3. 協作方式（省 token）
- 一份計畫開一個新對話；做完更新本檔（150 行內）。一次 2～3 項同類工作；問題用「怎麼做 → 看到什麼 → 應該怎樣」描述，使用者改主意先停下。
- 音效／動畫先做樣本給使用者確認再做整套；上一輪未實機試玩，先提醒試玩再開下一輪。

## 4. 近期改動摘要（皆已本機提交；除另註明外只過建置與單元測試）
- 第一人稱：飛撲收手、動畫防回朔、Glock 後座與連射疊加、全動畫阻尼回正（`V066`、`V068`、`V071`）。調槍身後座動畫要同改 `generate_gun_models.py` 與 `client/anim/RecoilContinuity`。
- 切槍只播 `raise`（鎖定 0.4s）；空倉換彈才上膛，中途打斷仍是 0 發、備彈不扣（`V070`）。第三人稱：持槍／開火／換彈／衝刺／身法、槍 scale 0.44（`V069`、`V071`；只看過本人 F5 截圖，多人未測）。
- 未實機看過：開鏡抬手臂 `ProceduralBlendLayer.ADS_*_ARM_*`（`V053`）；開火滑套 `slide_blowback`＝Java `ProceduralBlendLayer.slideBlowback`（`ea75fca`、`V074`，兩邊同改後重烘）；
  重量限速 `client/anim/WeightSlew`（`3ed947d`、`V075`；槍身／右手 80 px/s、480°/s，其餘 240 px/s、900°/s，開火後座等不限）。

### 開鏡按鍵雙模式＋強制無邊框全螢幕（`201e58c`、`c4085ee`、`V076*`、`V078`、`V079`；**未進遊戲看過**）
- 「按住開鏡」（右鍵）／「點一下開鏡」（預設未綁定）互斥：`ClientGunInput.enforceAdsKeyExclusivity`、`gun/AdsInputState`。
- 26.3 視窗後端是 SDL3：`client/BorderlessWindowEnforcer`＋`mixin/WindowFullscreenMixin`；高度 +1 防閃爍；開發測試加 `-Dprovinggrounds.windowed=true`。**待確認載入畫面是否還閃**。

### 瞄具去鏡片玻璃＋開鏡分級視覺（`b05d3f1`、`V077`；**只過建置與單元測試，未進遊戲看過，shader 未實際編譯過**）
- 模型（`generate_gun_models.py`，重烘所有槍械資產）：瞄具刪掉 `lens` 面片、atlas (2,2) 透明；4x／8x 筒身 `hollow()` 通透；瞄準點 `emissive=True` → `light_emission: 15`。
- 分級（純邏輯 `gun/AdsOpticTier`）：FOV 倍率 > 0.75 只縮放；≤ 0.75（2x、4x、8x）開鏡進度 > 0.85 後淡入 `post_effect/ads_blur_{1,2,3}.json`＋`shaders/post/ads_peripheral_blur.fsh`（周邊高斯＋暗角，圓環內不變），
  由 `mixin/GameRendererAdsBlurMixin` 加進 `requestedPostEffects`（shader 壞掉原版會略過）。
- HUD：高倍鏡改畫細暗圓環（2x 紅點、4x 以上十字刻痕）；客戶端設定 `[hud] ads_peripheral_blur_v1`（預設開）。

### Glock 17 插匣「側緣滑入彈匣槽」＋`magwell_scrape`（本輪、`V087`；**只過建置與單元測試，未進遊戲看過、未試聽**）
- 動畫（`generate_gun_models.py` 的 `build_glock17_reload_clip`，戰術／空倉都改）：新彈匣（擴容彈匣跟骨骼）帶 0.35 px 側移＋2° 側傾（`MAG_INDEX_LATERAL`）上來 →
  插匣聲前 45ms（`MAG_INDEX_DWELL`）側緣碰井口、頓 45ms 只被壓進 0.06 px，槍身＋右手腕微顫一下（Impact）→ 35ms 順斜角滑正（側移／側傾歸零）→ 沿井軸推到 75%、蓄力拍到底（原節奏不變）。
  彈匣骨骼多了 rotation 軌（繞樞紐 `MAG_PIVOT`），左手掌心跟著傾斜的底板；戰術換彈 `aligned` 0.60 → 0.57。`V055` 的「彈匣不得左右偏」只在插匣側滑區間放寬。
- 音效（`glock_acoustics.py` 第五版配方）：`magwell_scrape` 1.8k～5.2kHz 顆粒噪音、20ms、2ms 起 5ms 衰減，增益 0.12（插匣喀噠 0.50），放在 `mag_insert` 前 45ms；獨立亂數種子，其他元件聲音不變。只重產 `reload_tactical`／`reload_empty.ogg`。
- Glock 模型、貼圖、開火聲、數值、彈道都沒動。

### M416 第 2 批：長槍第一／三人稱專用動畫（`167a06d`、`V086`；**只過建置與單元測試，未進遊戲看過**）
- 產生器新增 `LongGunRig`／`export_long_gun_fp`：輸出 `geo/m416.geo.json`＋`animations/m416.animation.json`，M416 改走 Bedrock 管線（不再是備援姿勢）。
  骨骼：標準手槍階層＋`sights_up`／`sights_folded`（Java 依 `mounted_scope` 隱藏另一組，同物品組合模型）、`slide`＝拋殼窗亮面槍機（行程 1.2 px）、`charging_handle`、可傾斜 `magazine`（樞軸在彈匣井口）。
- 軌道：idle／walk／sprint（長度與落地時間同 Glock，`GaitPhase` 依 walkDist 與腳步聲同拍、下半圓弧擺動）、equip（拉機柄上膛）、raise、holster_fast、fire／fire_last（槍機 58ms 往復、頂肩後座）、
  reload_tactical 2.2 秒／reload_empty 2.8 秒、unload／unload_mag、inspect、melee（槍托）、`support_vertical_grip`／`support_angled_grip`（前握把左手握姿）。
- 三段式插匣：新匣帶 14° 前傾＋側偏上來 → 進度 0.50（空倉 0.526）碰彈匣井外緣、45ms 頓點並把槍身＋右手撞偏一下 → 沿斜角回中心軸 → 0.64 推到底；空倉 0.858 左手掌拍槍機卡榫放槍機。時間比例同 `ReloadTimeline`（換彈音效與鏡頭震動沿用）。
- 開鏡：`sockets.optic_eye_offsets`（每個瞄具的眼點，準心中心解算到螢幕正中央；機瞄 `ads_eye_offset` 也改幾何解算），`WeaponSockets.adsEyeOffsetFor`。長槍開鏡槍身離眼約 0.36 m（機瞄後端 0.16 m）。
- 前握把：`ProceduralBlendLayer.retargetSupportHand`（左手在護木握位 1.5 px 內才吸附到握把，換彈抓匣時不吸附、回護木時平順接上）。空倉槍機停點改讀 `fire_last` 最後一幀。
- 第三人稱：`TacticalThirdPersonPose` 長槍握姿表（RIFLE_*）、副手前探 3.4 px、開鏡頭往槍托側傾、長槍換彈手勢；`HumanoidArmsMixin` 依槍種（非手槍）切換。角度是估計值。
- 手臂姿勢、眼距、衝刺抱槍角度全是讀碼估算，**一定要實機看**；要調只改 `generate_gun_models.py` 的 `LongGunRig`／`LG_*` 後重跑產生器。

### 批次 B：配件寫實模型與命名（`4a2530a`、`V085`；**未進遊戲看過**）
- 命名（只改語系，id 不變）：red_dot＝RMR、compm4＝CompM4、holo＝EXPS3、scope_2x＝2 倍稜鏡、scope_4x＝ACOG、scope_8x＝PM II、pistol_suppressor＝Osprey 9mm、
  suppressor＝SOCOM556、compensator＝SFMB、vertical_grip＝RVG、angled_grip＝AFG-2、laser_sight＝PEQ-15、pistol_extended_mag＝Glock 33 發、extended_mag＝PMAG 40；商店名稱同步。
- 瞄具（無玻璃、準心自發光）：RMR 斜面超薄護罩、2x 改稜鏡箱體＋短鏡筒、ACOG 加紅色 V 形＋測距刻度、PM II 加密位十字（中央留空＋密位點）；CompM4／EXPS3 沿用批次 A 新模型。
  4x／8x 周邊模糊沿用 `AdsOpticTier`（FOV ≤ 0.75，2x 也會模糊）。Glock 上的 RMR 掛載模型 `pg_mounted_red_dot` 沒重做。
- 全部配件圖示貼圖改 512×512＋`gunmetal` 冷鋼／深灰聚合物材質（只改材質，形狀除瞄具外不變）。
- M416：本體模型拆出照門，`m416_sights_up`／`m416_sights_folded` 由組合模型依 `mounted_scope`（≥ 0.5 放平）切換；
  彈匣下段改繞上段後下緣 `MAG_KNEE` 前彎（擴容彈匣同軸）；上機匣 slide 色 (104,110,120) → (88,93,102)。

### 批次 A：配件寫實化（`025c58d`、`V084`；未進遊戲看過）
- 彈匣類配件在 Glock 的 `magazine` 骨骼疊加（`BedrockGeoRenderer` 的 `onMagazinePose`），換彈時跟著彈匣走。
- 白名單：配件 JSON `weapon_classes`＋`WeaponDefinition.isAttachmentAllowed`；舊存檔不合規配件可拆但不生效。對照表 `gun/AttachmentModelIndex`（新增配件同改產生器 `ATTACHMENTS`）。
- 副手握把錨點：`sockets.grip_hand_anchor`（產生器 `long_gun_grip_hand_anchors`）；第三人稱 `TacticalThirdPersonPose.supportGripShiftPx`（最多 4 px，估計值）。

### M416 第 1 批（`d96f6fd`、`V083`；未進遊戲看過）
- 拆 4 批：①模板＋模型＋數值（完成）②動畫（先做樣本）③5.56 音效（先做樣本）④後座手感。彈藥沿用重型彈藥。新長槍：加 `build_xxx()`、放進 `LONG_GUNS`／`WEAPONS`／`WEAPON_ID_DISPATCH`，Java `WeaponIdProperty` 給值。
- `items/glock_17.json` 外層依 `weapon_id` 分派（m416＝0.8），Glock 組合是 fallback。第一／三人稱動畫見上方第 2 批；`gunsOfType("rifle")` 會抽到 M416。

## 5. 待修／待補（尚未處理）
- 讀碼推斷：左手持槍時槍身倒角零件飄在照門上方；第三人稱槍口火光／拋殼是眼睛固定偏移；趴下沒換彈手勢、離地約 0.1 格（`PRONE_Y`）；身法中模型朝向牆面但伺服器部位判定用視角朝向。
- `mixin/CreativePickerMenuMixin` 沒有自動驗證證明有注入（`required=false`），要實機確認；創造「物品欄」分頁沒有拖到刪除格的手勢。
- 配件截圖缺三角握把，擴容彈匣被手擋住；背包無穿戴模型；護甲電池滿血規則未改；下樓腳步聲未處理半磚；「滑鏟」定案不新增；`inspect` 與握把近戰只能用 `/pganim` 看。

## 6. 音效重製（開火第四版／換彈第五版，**等使用者實機試聽**；只過建置與單元測試）
- scipy＋pedalboard 管線（`308b58b`；套件已裝在本機）：`glock_acoustics.py` 的 `glock19_fire` 走 `pb_impact`＋程式生成 IR 尾音（`IR_DIFFUSE_GAIN=0.02`，調大會有哨音）；沒裝或 `--stdlib` 退回舊配方。只有 `glock19_fire.ogg` 音色變了。
- 外部素材匯入：`raw_audio/`（不進 git，只提交 `import.json`）→ `py scripts/import_foley.py [--only 名稱] [--dry-run]`；`enabled: true` 的目標產生器不覆蓋；尚未匯入任何真實素材。細節見 `HANDOFF_FULL_2026-12-09.md`。
- 歷次回饋：雷射／哨音 → 低音鼓、敲玻璃杯 → 開火要炸開、換彈低頻太重像硬塑膠互敲。**禁用：掃頻／調頻、高頻孤立正弦、高 Q 帶通；換彈不可變回玻璃「ㄎㄧㄣ」。**
- 暫時狀態：`sounds.json` 的 `weapon.glock19_fire` 只列一個檔（`V056GunAudioTest` 期望 1 個）。指令 `py scripts/generate_audio_assets.py --glock-only`（需要 `tools/bin/ffmpeg.exe`）。M416 目前沿用 Glock 換彈／開火音效（第 3 批做 5.56 音效）。

## 7. 待實機驗收（沒有使用者實機通過紀錄）
若動畫看起來沒變，先清掉 `provinggrounds_anim_override` 裡的舊檔。

啟動與身法
- [ ] 正式 jar 的客戶端與伺服器能啟動（只有開發版客戶端進過單人世界）；兩端都換新 jar（協定 59）。
- [ ] 持槍走路／衝刺鏡頭有起伏、槍不亂甩；開鏡時不晃。
- [ ] 不同高度、半磚與完整方塊牆緣，窺探視高一致。
- [ ] 複合牆（1 實心＋半格空氣＋半磚＋2 實心）能滑行但不能爬 4 格；滑到牆緣停在窺探。
- [ ] 滑行 → 蹬牆跳 → 窺探 → W＋空白能翻上去（單人、多人）。
- [ ] 低側／側面／背面翻樓梯：不抖、不被推、不卡；中途按 A/S/D 取消不卡進樓梯。
- [ ] 窺探：單按 S 不掉、空白鬆手、S＋空白後跳；1.0／1.5 格入口不卡。

第一人稱與射擊
- [ ] 腰射持槍靠中央：不擋準心、前臂後端無破口（左右手、寬／細皮膚、超寬螢幕、衝刺、各配件）。
- [ ] 腰射打牆（5／10／20 格）：首發貼近中心；快速連點時四面散開且逐漸變寬、有上限、停約 1 秒後恢復；視角不爬升。
- [ ] 開鏡打牆：彈著貼準心；連射視角上抬到上限、下壓可抵銷、停火回正不過頭。腰射槍身震動是否太小。
- [ ] 抬槍中不能開鏡開火；半自動一按一發；各姿勢與多人連線彈著點合理。
- [ ] 身法手臂、舉槍手感；飛撲落地雙手沉出畫面再抬槍，收手中不能開火開鏡。
- [ ] 快速連點、開鏡中換彈、換彈結束、衝刺中開槍：槍身不往回抽。
- [ ] 開鏡前臂：跟槍一起抬起、接近平行；照門／紅點不被擋、槍下方不像橫樑；後端無切面。
- [ ] Glock 後座「踢上、頓、緩回」；連點不歸零、不抽動、不越疊越高；照門不抬太高。
- [ ] 開火滑套：一扣就瞬間拉到底、看得到槍管與拋殼、頓一下再「啪」彈回並帶槍身往前一震；開鏡／腰射、連點、最後一發停在後方；滑套不穿過槍管。
- [ ] 阻尼回正（換彈、退彈、切槍、舉槍、衝刺停下）：不等速、不像彈簧；空倉換彈與 `equip` 收尾是否太急。
- [ ] 步態同拍：走路與衝刺時每聲腳步正好是槍最低點、左右腳各擺到一側；不比腳步快；停下或跳起來平滑停住不晃。
- [ ] 衝刺收槍：槍內收胸前、槍口左上，雙手不變形、有衝刺感但不暈、不擋畫面中央。衝刺中開槍舉回（有重量延遲）。
- [ ] 重量感：按 R 不彈開、有慣性起步；切槍、開鏡、衝刺進出不瞬移；30／144 fps 一致；開火後座與滑套仍瞬間有力。
- [ ] 腰射：每發瞬間被震上、往後、隨機扭一下再彈回；連射震顫方向跟彈著一致；停火約 0.3 秒靜止；開鏡、空槍不晃。
- [ ] 切槍（有彈／空槍／剛補彈）只抬槍、只有輕握把聲，抬完即可開火。
- [ ] 剩彈換彈直接回待機；打空換彈最後拉滑套且聲音對齊；中途切槍再切回仍是空槍、備彈沒少。
- [ ] 開鏡喀噠聲：音量、清脆金屬輕碰無尾音；只在親手開鏡瞬間響一次，旁人聽不到。
- [ ] 第 6 節試聽：開火有炸開感、尾音越來越悶；換彈清脆像鋼件咬合、不是塑膠或玻璃聲、不刺耳；音量與動作對齊。

第三人稱（F5＋另一位玩家看）
- [ ] 站、蹲、趴、開鏡、開火、換彈：槍在手上、副手貼槍、抬頭低頭不插進頭。
- [ ] 衝刺雙手胸前左右擺、副手不脫手、接縫不突兀。
- [ ] 槍大小合理，握把在手裡不穿模（左右手、各配件）。
- [ ] 別人看得到開火後座；自己開鏡時別人與 Bot 不會跟著開鏡。
- [ ] 窺探、滑行、翻越、蹬牆跳、飛撲姿勢正常，身法中看不到槍，結束後回來。
- [ ] 連帶啟用的功能：趴姿貼地、變身史蒂夫／護盾破碎隱藏防具、無實體化、特殊道具預瞄、開傘舉手、護甲電池手勢。

道具與介面
- [ ] 7 種配件逐一裝上：無紫黑方塊，腰射／開鏡／換彈位置合理。三種背包分得出等級。
- [ ] 繩梯打 4 槍或近戰 2 下整條消失；射到梯上的人不扣梯子。三種醫療包滿血可讀條並消耗。
- [ ] 批次 B：配件圖示與名稱、5 款瞄具準心置中發光、M416 裝鏡照門放平、彈匣轉折無階梯。
- [ ] Glock 插匣：新彈匣斜斜上來、碰井口邊緣頓一下（手腕微顫）、滑正再推到底，不穿模不瞬移；碰邊緣那刻聽得到很輕的刮聲、不刺耳；擴容彈匣同樣。
- [ ] 批次 A：Glock 換彈時擴容彈匣跟著彈匣拔出插回；Glock 裝不上握把與倍鏡、M416 裝不上 RMR 與手槍件；M416 裝垂直／斜握把時左手（第一、第三人稱）握在握把上、拆掉回護木；舊存檔不合規配件不生效且可拆。
- [ ] M416（第 1 批）：創造「槍械」頁有 M416、圖示是整把步槍；全自動按住連射、切單發；10 種掛載配件位置正確不穿模；格洛克外觀與手感完全沒變。
- [ ] M416（第 2 批）：腰射右手握把、槍托抵在右下肩窩、左手托護木不穿模；裝 RVG／AFG-2 左手在握把上、拆掉回護木；機瞄與 CompM4／EXPS3／2x／ACOG／PM II 開鏡準心在正中央、照門裝鏡放平；
  開火槍機往復＋5.56 彈殼；戰術／空倉換彈三段式插匣（碰外緣頓一下、滑正、推到底）、擴容彈匣跟著動、空倉拍卡榫放槍機；切槍拉機柄；走跑擺動與腳步同拍；第三人稱雙手持步槍、開鏡、開火、換彈。
- [ ] 創造分類分頁：六個分頁名稱與圖示正確、順序為槍械→配件→彈藥→醫療→戰術→管理；每把槍與每個配件都在、看不到傘衣模型、沒有物品重複或消失。
- [ ] 創造「物品欄」分頁：點特殊物品欄時讓滑鼠動一下也放得進；可取出、替換；重登後還在。
- [ ] 創造清單／搜尋分頁：按住掃快捷欄再移進清單區一起刪；沒移進去不多刪；Shift 掃過會清掉、防具不受影響。
- [ ] 下樓（走、衝、蹲、靜步）腳步聲連續不重複；跳下只有落地聲；別人聽得到。
- [ ] 沒有成就／配方／教學彈窗，按 L 不開成就畫面。
- [ ] 按鍵設定：把點一下開鏡綁到某鍵，按住開鏡立刻變未綁定（反之亦然）；重開遊戲仍只有一個。按住／點一下兩種開鏡、衝刺／換彈／切槍自動收鏡。
- [ ] 無邊框鋪滿主螢幕（1920x1081）、無標題列、只套用一次；Mojang 載入畫面與主選單不閃（本機與手機串流都看）；F11、Alt+Tab、多螢幕、125%／150% 縮放正常。
- [ ] 遠距、雨天、地獄、水下無霧；毒氣與暴雪的霧、失明效果仍正常。
- [ ] 紅點／2x／4x／8x 鏡框內無玻璃霧面、看得穿；瞄準點在暗處／逆光仍亮（手持、GUI 圖示、Glock 掛載紅點開鏡）。
- [ ] 紅點與機瞄開鏡只縮放不模糊；2x 以上開鏡到位才模糊＋暗角，圓環內完全清晰、圓環與模糊邊界對齊；關掉設定變純縮放；日誌無 shader 錯誤；fps 影響可接受。
