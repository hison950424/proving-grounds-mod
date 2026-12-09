# 交接文件（新對話先讀這份）

> 最後更新：2026-12-09（批次 A：擴容彈匣綁彈匣骨骼、寫實配件白名單、動態副手握把錨點）。專案根目錄：`C:\mcdatapack\proving-grounds-mod`（Windows）。
> 平常不用讀：`HANDOFF_ARCHIVE.md`（1.20.1 時期）、`HANDOFF_FULL_2026-12-09.md`（本檔精簡前全文，含各項成因與實作細節）、`CHANGELOG_ARCHIVE.md`（0.49.0 以前）。

## 1. 目前版本
- 分支 `feat/upgrade-mc26`；Minecraft `26.3`／NeoForge `26.3.0.119`；`mod_version=0.52.15`；通訊協定 `PGNetwork.VERSION = "59"`（本輪配件／sockets 封包加欄位）。
- 先前多輪改動已本機提交（…`201e58c`、`b05d3f1`、`093a329`、`c4085ee`）；`01a30db`（步態同拍）、`e547f4e`（開鏡喀噠聲）、`308b58b`（音效管線）、`431fb2f`（創造分頁）、`d96f6fd`（M416 第 1 批）；本輪（批次 A，第 4 節）也已本機提交。
  **未推送、未部署**。不要 stash／reset／切分支。這些改動還沒寫進 `CHANGELOG.md`。
- 產物：`build\libs\provinggrounds-0.52.15.jar`（2026-12-09 本輪重建）。固定驗證指令通過，354 項測試 0 失敗。之後有人改檔要重建。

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
- 身法：窺探、複合牆、低矮空間、貼牆滑行、蹬牆跳翻越、階梯（`V064`）。窺探高度與蹬牆跳翻不上的成因**未確認**。
- 第一人稱：飛撲收手、動畫防回朔、Glock 後座與連射疊加、全動畫阻尼回正（`V066`、`V068`、`V071`）。調槍身後座動畫要同改 `generate_gun_models.py` 與 `client/anim/RecoilContinuity`。
- 切槍只播 `raise`（鎖定 0.4s）；空倉換彈才上膛，中途打斷仍是 0 發、備彈不扣（`V070`）。第三人稱：持槍／開火／換彈／衝刺／身法、槍 scale 0.44（`V069`、`V071`；只看過本人 F5 截圖，多人未測）。
- 道具與介面：配件紫黑方塊修正與背包立體模型（開發版截圖看過）、繩梯可打壞、滿血可用醫療包、創造模式拖曳刪除與特殊物品欄、下樓腳步聲、停用成就／教學彈窗、移除原版迷霧（`V067*`）。
- 未實機看過：開鏡抬手臂 `ProceduralBlendLayer.ADS_*_ARM_*`（`V053`）；開火滑套 `slide_blowback`＝Java `ProceduralBlendLayer.slideBlowback`（`ea75fca`、`V074`，兩邊同改後重烘）；
  重量限速 `client/anim/WeightSlew`（`3ed947d`、`V075`；槍身／右手 80 px/s、480°/s，其餘 240 px/s、900°/s，開火後座等不限）。

### 開鏡按鍵雙模式＋強制無邊框全螢幕（`201e58c`、`V076*`；**未進遊戲看過**）
- 「按住開鏡」（預設右鍵＝`InputConstants.MOUSE_BUTTON_RIGHT`＝3）與「點一下開鏡」（預設未綁定），`ClientGunInput.pollAdsInput` 讀取。
- 互斥：`ClientGunInput.enforceAdsKeyExclusivity`（規則 `gun/AdsKeyExclusivity`）剛改的保留、另一個清成未綁定。點一下開鏡：衝刺、換彈、切槍、沒拿槍、翻爬自動解除（`gun/AdsInputState`）；拉栓、選單、定身只暫停。右鍵與原版「使用」同鍵（紅字衝突，原本就這樣）。
- 無邊框：26.3 視窗後端是 **SDL3 不是 GLFW**：`SDL_SetWindowBordered(false)`＋對齊主螢幕；`client/BorderlessWindowEnforcer`，`mixin/WindowFullscreenMixin` 擋掉獨占全螢幕。開發測試要一般視窗：JVM 參數 `-Dprovinggrounds.windowed=true`。
- 無邊框多 1 像素防閃爍（`c4085ee`、`V079`；未進遊戲看過）：`BorderlessWindowPolicy.target`＝高度 +1，避免被 Windows 當獨占全螢幕；單次套用閘門（`093a329`、`V078`）不變；仍強制所有人無邊框（使用者決定）。**待使用者實機確認載入畫面／主選單是否還閃**。

### 瞄具去鏡片玻璃＋開鏡分級視覺（`b05d3f1`、`V077`；**只過建置與單元測試，未進遊戲看過，shader 未實際編譯過**）
- 模型（`generate_gun_models.py`，重烘所有槍械資產）：瞄具刪掉 `lens` 面片、atlas (2,2) 透明；4x／8x 筒身 `hollow()` 通透；瞄準點 `emissive=True` → `light_emission: 15`。
- 分級（純邏輯 `gun/AdsOpticTier`）：FOV 倍率 > 0.75 只縮放；≤ 0.75（2x、4x、8x）開鏡進度 > 0.85 後淡入 `post_effect/ads_blur_{1,2,3}.json`＋`shaders/post/ads_peripheral_blur.fsh`（周邊高斯＋暗角，圓環內不變），
  由 `mixin/GameRendererAdsBlurMixin` 加進 `requestedPostEffects`（shader 壞掉原版會略過）。
- HUD：高倍鏡改畫細暗圓環（2x 紅點、4x 以上十字刻痕）；客戶端設定 `[hud] ads_peripheral_blur_v1`（預設開）。

### 批次 A：配件寫實化（本輪、`V084`；**只過建置與單元測試，未進遊戲看過**）。下一步：批次 B（配件 512 寫實模型、5 款瞄具、型號命名）另開討論串
- 擴容彈匣：`BedrockGeoRenderer.renderFirstPersonRig` 多一個 `onMagazinePose`（走到 `magazine` 骨骼時呼叫），`ClientGunAnim.submitMountedAttachmentOverlays` 分兩組：
  彈匣類（`AttachmentModelIndex.followsMagazineBone`）在彈匣骨骼畫、其餘在 `gun_body`。只影響有 Bedrock 動畫的槍（目前 Glock）；M416 沒動畫，彈匣本來就不動。
- 白名單：配件 JSON 新欄位 `weapon_classes`（空＝不限），`WeaponDefinition.isAttachmentAllowed` 同時檢查武器清單與配件類別；舊存檔裝著不合規配件時保留在槍上可拆，但數值不生效（`GunDataHelper.resolveInstalledAttachmentDefs`）。
  手槍：`red_dot`（RMR）、`pistol_suppressor`、`compensator`、`laser_sight`、`pistol_extended_mag`（+16＝33 發）。M416：`compm4`、`holo`、2x／4x／8x、`suppressor`、`compensator`、垂直／斜握把、`laser_sight`、`extended_mag`（+10＝40 發）。
  新增 4 個配件 id（`compm4`、`holo`、`pistol_suppressor`、`pistol_extended_mag`）：圖示模型是暫時版、已加進戰利品池／商店／槍王之王。雷射與制退器手槍步槍共用。對照表在 `gun/AttachmentModelIndex`（新增配件同改產生器 `ATTACHMENTS`，`V084` 會檢查）。
- 副手握把錨點：武器 `sockets.grip_hand_anchor`（產生器 `long_gun_grip_hand_anchors` 依掛載握把模型算）；`resolveOffHandAnchor` 先找它、再找配件 `off_hand_override`、最後托護木。
  第一人稱走原本的平滑過渡；第三人稱 `TacticalThirdPersonPose.supportGripShiftPx` 平移副手肩膀（最多 4 px、衝刺不移，換算是估計值）。

### M416 第 1 批（`d96f6fd`、`V083`；未進遊戲看過）
- 拆 4 批：①模板＋模型＋數值（完成）②動畫（先做樣本）③5.56 音效（先做樣本）④後座手感。彈藥沿用重型彈藥。新長槍：加 `build_xxx()`、放進 `LONG_GUNS`／`WEAPONS`／`WEAPON_ID_DISPATCH`，Java `WeaponIdProperty` 給值。
- `items/glock_17.json` 外層依 `weapon_id` 分派（m416＝0.8），Glock 組合是 fallback。第一人稱是備援路徑（無 `geo/m416`），第三人稱無長槍姿勢；`gunsOfType("rifle")` 會抽到 M416。
- 更早（未進遊戲確認）：步態同拍（`01a30db`、`V080`）、開鏡喀噠聲（`e547f4e`、`V081`）、創造分類分頁（`431fb2f`、`V082`；`registry/PgCreativeCategory`）。

## 5. 待修／待補（尚未處理）
- 讀碼推斷：左手持槍時槍身倒角零件飄在照門上方；第三人稱槍口火光／拋殼是眼睛固定偏移；趴下沒換彈手勢、離地約 0.1 格（`PRONE_Y`）；身法中模型朝向牆面但伺服器部位判定用視角朝向。
- `mixin/CreativePickerMenuMixin` 沒有自動驗證證明有注入（`required=false`），要實機確認；創造「物品欄」分頁沒有拖到刪除格的手勢。
- 配件截圖缺三角握把，擴容彈匣被手擋住；背包無穿戴模型；護甲電池滿血規則未改；下樓腳步聲未處理半磚；「滑鏟」定案不新增；`inspect` 與握把近戰只能用 `/pganim` 看。
- 設計備忘：拉栓武器要有「開鏡拉栓」與「腰射拉栓」雙狀態（目前拉栓中只暫停開鏡）。`CLAUDE.md`／`GEMINI.md` 仍是 1.20.1 時期規則，與現況衝突。

## 6. 音效重製（開火第四版／換彈第五版，**等使用者實機試聽**；只過建置與單元測試）
- **scipy＋pedalboard 管線**（`308b58b`；Python 3.14.3；numpy 2.5.5、scipy 1.18.1、soundfile 0.14.0、pedalboard 0.9.26 已裝在本機）。
  `glock_acoustics.py` 有套件時 `glock19_fire` 主聲波走 `pb_impact`（Compressor -18dB 4:1 起音 4ms → Gain +5dB → Limiter -1dB），
  尾音改 `convolution_tail`＝乾聲前 60ms ⊛ 程式生成 IR `space_ir`（固定種子、不下載任何檔；`IR_DIFFUSE_GAIN=0.02`，調大會有哨音）。
  沒裝或加 `--stdlib` 退回舊配方。**只有 `glock19_fire.ogg` 音色變了（需試聽）**：尾音較長較亮（100～200ms -18.9dB，舊 -20.2）、
  胸腔低頻略少（70～180Hz 5.2%，舊 9.1%）、解碼峰值 0.95（舊 0.92）；其他時序與檔案不變。
- **外部素材匯入**：`raw_audio/`（原始素材不進 git，只提交 `import.json`）→ `py scripts/import_foley.py [--only 名稱] [--dry-run]`：
  讀 .wav（soundfile，其他格式 ffmpeg）→ 單聲道 44.1kHz → 偵測撞擊點對齊 `FOLEY_CUES`（開火用 `start`）→ 4 階高通 250Hz
  → pedalboard 寬 Q 峰值 EQ（3.5kHz、Q 0.6、+4dB）→ 4 階 7kHz 低通 → `.ogg`，量測值寫入 `audio_metrics.json`（`source: imported`）。
  `import.json` 中 `enabled: true` 的目標，`glock_acoustics.generate()` 會跳過不覆蓋（另可 `--skip a,b`）。範例項目預設關閉，尚未匯入任何真實素材。
- `V059`：`source: imported` 的項目改用寬鬆規格，合成音規格不變。
- 歷次回饋：雷射／哨音 → 低音鼓、敲玻璃杯 → 開火要炸開、尾音聽得見 → 換彈低頻太重像硬塑膠互敲。
  **音效禁用：掃頻／調頻、高頻孤立正弦、高 Q 帶通；換彈不可變回玻璃「ㄎㄧㄣ」。**
- 配方在 `scripts/glock_acoustics.py`「試聽樣本」區塊：`glock19_fire`（第四版）與 6 個 Foley（第五版）
  （`reload_tactical`／`reload_empty`／`reload_complete`／`equip`／`unload`／`unload_mag`）。
  仍是舊配方：`glock19_fire_b`／`_c`、`pistol_fire`、`dry_fire`。沒有檢視（inspect）音效檔。
- 換彈第五版：鋼件撞擊 `steel_click`／`steel_latch`、擦刮 `steel_friction`、`foley_filter` 高通、餘震 `steel_tail`（細節見 `HANDOFF_FULL_2026-12-09.md`）；實機太刺耳可再加 7kHz 兩級低通（未做）。
- **暫時狀態**：`sounds.json` 的 `weapon.glock19_fire` 只列一個檔（`_b`／`_c` 保留不播），`V056GunAudioTest` 期望 1 個。
- 指令 `py scripts/generate_audio_assets.py --glock-only`；需要 `tools/bin/ffmpeg.exe`（不進 git）。測試 `V059` 已改為第五版規格。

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
- [ ] 開鏡前臂：跟槍一起抬起、接近平行；照門／紅點不被擋、槍下方不像橫樑；後端無切面
  （左右手持槍、寬／細手臂皮膚、超寬螢幕、連射、跳躍中開鏡）。
- [ ] Glock 後座「踢上、頓、緩回」；連點不歸零、不抽動、不越疊越高；照門不抬太高。
- [ ] 開火滑套：一扣就瞬間拉到底、看得到槍管與拋殼、頓一下再「啪」彈回並帶槍身往前一震；開鏡／腰射、連點、最後一發停在後方；滑套不穿過槍管。
- [ ] 阻尼回正（換彈、退彈、切槍、舉槍、衝刺停下）：不等速、不像彈簧；空倉換彈與 `equip` 收尾是否太急。
- [ ] 步態同拍：走路與衝刺時每聲腳步正好是槍最低點、左右腳各擺到一側；不比腳步快；停下或跳起來平滑停住不晃。
- [ ] 衝刺收槍：槍內收胸前、槍口左上，雙手不變形；左右擺幅與滾轉加大後
  有衝刺感但不暈；手臂後端無破口、不擋畫面中央（左右手、寬／細皮膚、超寬螢幕）。衝刺中開槍舉回（現在有重量延遲）。
- [ ] 重量感：按 R 第一幀不再彈開、像鋼鐵有慣性起步；換彈拍匣、拉滑套仍有力；切槍抬起、開鏡進出、衝刺進出不瞬移；
  開鏡會不會太慢對準；高／低幀率（30、144 fps）手感一致；開火後座與滑套仍瞬間有力（不應被拖慢）。
- [ ] 腰射：每發瞬間被震上、往後、隨機扭一下再彈回（不像刻意擺手）；連射高頻震顫、方向跟彈著偏移一致；
  停火約 0.3 秒靜止；準心不動；開鏡、空槍不晃；多人延遲下彈道方向脈衝是否太晚。
- [ ] 切槍（有彈／空槍／剛補彈）只抬槍、只有輕握把聲，抬完即可開火。
- [ ] 剩彈換彈直接回待機；打空換彈最後拉滑套且聲音對齊；中途切槍再切回仍是空槍、備彈沒少。
- [ ] 開鏡喀噠聲（第 4 節最後）：音量是否太小／太大、是不是清脆金屬輕碰（不像布料或悶響）、無尾音；
  只在親手開鏡瞬間響一次，換彈結束自動回鏡、連射、點一下開鏡再點收鏡都不響；旁邊的玩家聽不到；收鏡已無聲音是否 OK。
- [ ] 第 6 節試聽（開火本輪改走 pedalboard 管線，衝擊感與尾音是否比上一版好）：開火第一瞬間有炸開感、不像低音鼓；尾音遠處聽得見、越來越悶；
  換彈／上膛／退彈清脆像鋼件咬合、沒有塑膠悶聲、不是玻璃聲、不會太刺耳太細；音量與動作對齊。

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
- [ ] 批次 A：Glock 換彈時擴容彈匣跟著彈匣拔出插回；Glock 裝不上握把與倍鏡、M416 裝不上 RMR 與手槍件；M416 裝垂直／斜握把時左手（第一、第三人稱）握在握把上、拆掉回護木；舊存檔不合規配件不生效且可拆。
- [ ] M416（第 1 批）：創造「槍械」頁有 M416、圖示是整把步槍；手持第一／三人稱槍身大小與位置合理、雙手不穿模（備援姿勢）；
  全自動按住連射、切單發；10 種掛載配件位置正確不穿模；格洛克外觀與手感完全沒變。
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
