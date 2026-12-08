# 更新紀錄

版本號規則與舊編號對照見 [docs/VERSIONS.md](docs/VERSIONS.md)。最新的在最上面。

## 0.52.15（2026-12-08 沉浸式預設無準心、微音彈殼、32m 槍口真實紅外線、85% 移速／身法延長與第三人稱動作同步）
- **預設隱藏準心與紅外線準心雙開關（`PGClientConfig` / `ClientGunHudAndAds` / `ClientInteract` / `ClientForgeEvents` / `CrosshairEditorScreen` / `HudEditScreen` / `tools/deploy.ps1`）：**
  - 新增 `showCrosshair`（`show_crosshair_v1`，預設 **`false`**）與 `showCrosshairWithLaser`（`show_crosshair_with_laser_v1`，預設 **`false`**），並在準心／HUD 設定面板提供切換按鈕，同時於整合包模板預設寫入 `provinggrounds-client.toml` 確保開局即套用預設無準心體驗；當啟用紅外線且 `showCrosshairWithLaser = false` 時自動隱藏螢幕準心。
- **彈殼掉落極微音量優化（`ClientGunEffectsRenderer` / `sounds.json`）：**
  - 將黃銅彈殼碰撞地面音效調降為 `SHELL_DROP_VOLUME = 0.08f`（`0.06f ~ 0.10f` 環境細節微音範圍）並於 `SHELL_DROP_MAX_RANGE = 3.5` 格內隨距離線性衰減（超過 `3.5m` 為 `0.0f`），同步調降 `sounds.json` 基礎音量至 `0.22`。
- **真實槍口物理方向紅外線系統（`ClientLaserRenderer` / `ClientGunAnim` / `WeaponTransformHelper`）：**
  - 紅外線射線起點嚴格綁定配件雷射發射口世界座標（`laserEmitterSocket`），方向改採實際槍管前向（`transformDirectionToHudCamera`，完全隨衝刺左傾、換彈側舉與後座力動態偏轉），最大射程鎖定為 **`MAX_LASER_RANGE = 32.0` 格**，光束與光點隨距離由 `MAX_BEAM_ALPHA = 0.75f` 線性衰減至 `32.0m` 處 `0.0f`。
- **大逃殺 85% 移速與蹬牆跳／飛撲距離＋持續時間雙重校準（`PGConfig` / `BRMovement` / `SpecialSpeed` / `WallMovementMath` / `WallClimb`）：**
  - 大逃殺移速基準鍵更新為 `speed_multiplier_v3 = 0.85`（以原版 `VANILLA_BASE_SPEED = 0.10000000149011612` 為基準透過 `ADD_MULTIPLIED_BASE -0.15` 實測精準鎖定為 **85%（~0.085）**，並清除殘留修飾器與非大逃殺異常覆寫）。
  - `WALL_JUMP_TARGET_DISTANCE` 由 `2.5` 提升至 **`3.5` 格**（+1.0 格），`DIVE_TARGET_DISTANCE` 由 `3.5` 提升至 **`4.5` 格**（+1.0 格）。
  - 修復牆面窺探（`PEEK_MAX_SECONDS = 5.0` / `PEEK_MAX_TICKS = 100`）與貼牆滑行（`WALL_SLIDE_MAX_SECONDS = 5.0` / `WALL_SLIDE_MAX_TICKS = 100`）僅約 1.5 秒即提前墜落之雙端不同步問題（穩定 `tickPeek`／`tickSlide`／`applyClientSync` 寬容機制與方塊接縫 `hasSlideWallBeside` 檢查）。
- **第三人稱戰術動作與姿勢輕量同步系統（`TacticalThirdPersonPose` / `C2STacticalPosePacket` / `S2CTacticalPosePacket` / `ClientTacticalPoseSync` / `HumanoidArmsMixin`）：**
  - 建立涵蓋 `IDLE_HOLD`（雙手托槍＋步行擺動）、`SPRINT`（武器橫收胸前、槍口朝左上抬高約 `40°`）、`ADS`（視線齊平據槍追蹤上下俯仰角＋微側頭貼腮）、`THROW_HOLD`（雙手胸前內收端持）、`THROW_READY`（主手高舉向後蓄力＋副手前伸平衡＋投出快速揮臂）、`MEDICAL_HOLD`／`USE_MEDICAL`（胸前並攏握持＋低頭約 `18°` 注視治療）、`MELEE`（單手預備與清楚斜向揮砍擺動）之第三人稱模型動作與即時網路同步。

## 0.52.14（2026-12-08 手臂半徑幾何補償 ＆ 底部中心交疊托握修正）
- **扣除原版手臂半徑（`0.125m`）徹底消除手臂夾靠滑套兩側（`ClientGunAnim`）：**
  - 將 `mainPalmTarget.y` 再下沉至 `p.y() - Mth.lerp(ads, 0.24f, 0.52f)`、`offPalmTarget.y` 下沉至 `p.y() - Mth.lerp(ads, 0.29f, 0.60f)`，確保手臂上邊緣嚴格低於扳機護弓底緣（`-0.0909m`）與握把中段（`-0.14m`），距離滑套下緣（`+0.0317m`）保留超過 `17cm` 乾淨空隙。
- **底部中心「右手握把、左手托底」交疊持槍構圖：**
  - 將 `mainPalmTarget.x` 收攏至 `0.0f`、`offPalmTarget.x` 設為 `-side * 0.015f` 並對齊 `mag_baseplate` 前下緣（`p.z() + 0.105f`），讓開鏡與腰射時雙手完全退居握把最底端下方托握，畫面中央 100% 乾淨呈現格洛克 17 全槍。

## 0.52.13（2026-12-08 精準校準與雙軌槍聲修復：實測握把下段對位、本機非衰減槍聲與貼牆穩定性）
- **依實測 `glock_17` 64 元件幾何精準對位握把下段（`ClientGunAnim`）：**
  - 依 `grip_core`（`Y = -0.121 .. -0.259m`）與 `guard_bottom`（`Y = -0.091m`）實測座標校準雙拳接觸點（右手主握 `+0.032f / -0.080f / +0.025f`，拳頂低於 `slide` 下緣 `+0.0317m` 達 `0.16m`；左手前移 `-0.045 Z` 並自左下以 `~38°` 內轉斜向托護），徹底杜絕拳頭夾靠滑套兩側。
- **修復玩家移動開槍時自身槍聲方向與音量飄移 Bug（`PgWeaponFireService` / `S2CLocalGunshotAudioPacket` / `ClientSpatialAudio` / `PGNetwork`）：**
  - 改採雙軌音效分離：開槍者本人收取 `S2CLocalGunshotAudioPacket`，由 `ClientSpatialAudio.createLocalShooterFireSound` 以 `SoundInstance.Attenuation.NONE` ＋ `relative = true`（頭部中心 `(0, 0, 0)`）播放第一人稱專屬槍聲，高速橫移／跳躍皆正中且音量恆定；周圍觀察者維持 `level.playSound(sp, ...)` 世界 3D 空間定位音效並排除開槍者重複播音。
- **持續納入並測試驗證開鏡向上前推＋`easeOutCubic` FOV 縮放、貼牆滑行主動跳躍觸發及眼睛空氣位置最低環境光保底。**

## 0.52.12（2026-12-07 實機手感與視覺精修：TACZ 不對稱握姿、居中精巧比例、Ease-Out 開鏡前推與貼牆修復）
- **重構雙手為「右手主握槍把 ＋ 左手左下斜向輔助包覆」不對稱立體握姿（`ClientGunAnim`）：**
  - 右手於握把正下方偏右後方貼合握持、手腕對齊槍管軸線；左手自畫面左下側以 **~38° 內轉偏航** 並前移 `-0.048` 格（總體較右手靠前 `~0.18` 格），自左前下方斜向包覆右指與護弓底緣，消除對稱雙柱感。
- **腰射往畫面中央靠攏並推遠縮小畫面佔比（`generate_gun_models.py` / `glock_17.json` / `WeaponTransformHelper`）：**
  - `glock_17` `firstperson_righthand` 調整為 `translation=[-4.0, 2.8, -7.0]`、`scale=0.78`，使腰射槍身自然落於畫面水平 **~60.8%** 黃金位置並大幅推遠縮小螢幕面積，視野全面開闊。
- **向上抬升＋前推開鏡 ＆ 遞減式（Ease-Out Cubic）FOV 縮放（`WeaponTransformHelper` / `ClientGunHudAndAds`）：**
  - 開鏡（ADS）執行明顯向上抬升（`+0.213m`）與前推（`-0.200m`），並對 `adsProgress` 與 `ViewportEvent.ComputeFov` 套用 `easeOutCubic` 緩動曲線，實現快啟柔停的 TACZ 式開鏡節奏。
- **貼牆滑行改為「主動按下／按住跳躍鍵」才觸發（`ClientWallClimb`）：**
  - 新增 `shouldTriggerWallSlide(onGround, jumpDown, jumpPressed)` 閘道，必須在滯空（`!onGround`）且玩家主動按下／按住跳躍鍵時才啟動貼牆滑行，避免平時走位擦牆誤觸吸附。
- **修復貼牆滑行時第一人稱手部變純黑色 Bug（`ClientGunAnim` / `ClientWallClimb`）：**
  - 新增 `resolveEyeAirPackedLight` 與 `applyAmbientLightFloor`（最低環境光保底 `block>=5, sky>=6`），改以玩家眼睛所在空氣位置為採樣基準渲染第一人稱手部與武器，貼牆滑行與攀爬時手部亮度完全正常。

## 0.52.11（2026-12-07 幾何重構：TACZ 相機底部水平前伸手臂構圖 ＆ 換彈手袖防反轉鎖定）
- **改採 TACZ「相機底部水平前伸（Camera-Bottom Forward Reach）」幾何結構（`ClientGunAnim`）：**
  - 將左右手臂肩膀樞紐大幅壓低並置於相機後方（`mainSh = (+0.44, -0.74, +0.26)` / ADS `(+0.24, -0.82, +0.18)`，`offSh = (-0.22, -0.82, +0.20)` / ADS `(-0.26, -0.84, +0.12)`），使原版 `1.0` 等比手臂從胸口下方以 **Pitch ≈ -76° ~ -82°** 近乎水平向前伸出，取代原本垂直豎立在鏡頭前方的巨大柱狀手臂。
  - 在 `hudFov = 70°` 視錐下，整段手臂與紫色袖子 100% 沉入螢幕底端之下被畫面下緣裁切，腰射與開鏡僅露出左右兩隻拳頭最前端 **2.5 ~ 3.5 像素** 從正下方外緣輕托握把。
- **左右拳 X 軸清楚分開 ＆ 中央視野 100% 淨空：**
  - 主手拳頭略偏右下（`+0.110f` / ADS `+0.140f`）、支援手拳頭略偏左下（`-0.125f` / ADS `-0.142f`）且開鏡時再下沉於槍身左右下方邊緣，畫面中央 100% 完整呈現格洛克 17 滑套、護弓與照門準星。
- **修正換彈手袖防反轉鎖定（`ClientGunAnim`）：**
  - Phase 1 收手錨點 `offPouchLocal` 改以相機空間 `(-0.20f, -0.78f, -0.66f)` 精準計算並校準進匣與滑套釋放高度（`mwY` / `srY`），確保全三段換彈期間「拳頭端永遠向前朝槍、紫色袖口與肩膀端永遠退後沉於螢幕底端之外」。

## 0.52.10（2026-12-07 實機錄影校正：格洛克 17 持槍距離比例、拳頭下移見全槍 ＆ 換彈／衝刺視野淨空）
- **校準 `glock_17` 第一人稱顯示視距與比例（`scripts/generate_gun_models.py` / `glock_17.json` / `WeaponTransformHelper`）：**
  - `firstperson_righthand` 調整為 `translation=[-1.6, 3.8, -4.6]`、`scale=0.85`（`ads_eye_offset=[0.0, 0.092, 0.0]`），讓格洛克 17 與原版 `1.0` 比例手臂呈現正確比例，且於腰射、開鏡、換彈與衝刺時推離鏡頭、不再被後方手臂吞沒。
- **下放拳頭接觸至握把底緣（`ClientGunAnim`）：**
  - 將主手拳頭接觸點再下放至 `p.y - 0.105f`、支援手 `p.y - 0.115f`，確保只有拳頭上緣包覆握把下半部，腰射與開鏡 100% 完整露出滑套、護弓與照門準星。
- **換彈與衝刺構圖去遮擋（`WeaponTransformHelper` / `ClientGunAnim`）：**
  - 換彈期間槍身前推（`-0.14f`）並維持低視位側舉，`glock_17_mag` 抬升至左拳上方 `+0.110m` 清晰可見；衝刺姿態維持適度低位前推，露出斜跨槍身輪廓而不被雙臂遮住中央畫面。

## 0.52.9（2026-12-07 緊急視覺修正：仿 TACZ 開鏡前推視距 ＆ 底部陡角托握幾何）
- **仿 TACZ 開鏡前推法則（`WeaponTransformHelper` / `WeaponDefinition` / `glock_17.json`）：**
  - 開鏡（ADS）時將 `baseZ` 改為往鏡頭前方前推 **`-0.18` 格**（`ads_eye_offset.z = 0.0`），讓格洛克 17 照門與雙手推離眼睛至舒適據槍視距，徹底消除照門與手臂貼臉放大壓迫。
  - 無瞄具機械瞄準（Iron Sights）FOV 倍率調為 `0.847`（約 **`1.18x`** 清晰視野放大），完全由攝影機 FOV 提供瞄準放大。
- **手臂底部陡角托握幾何（`ClientGunAnim`）：**
  - 維持原版 `1.0` 等比尺寸不壓扁，將手臂前傾角限制在 **`37°~44°`** 斜向上托握（遠離水平貼臉角度），並將 `PALM_Y_OFFSET` 設為 `+10.0/16` 使僅拳頭末端貼合 `main_hand_grip` / `off_hand_hold` 握把下緣，手臂中後段自然沉入視錐下緣被裁切。
  - 腰射完整露出整把格洛克 17，開鏡中央 100% 乾淨呈現照門與綠色準星。

## 0.52.8（2026-12-07 仿 TACZ 底部托握構圖、三段獨立換彈與呼吸滾轉精修）
- **仿 TACZ 底部內收托握構圖（`ClientGunAnim`）：**
  - 將第一人稱原版 `1.0` 雙手肩膀樞紐大幅下沉至視錐底緣之外並向畫面中央下方內收，徹底消除「八字手臂擋畫面」問題；腰射與開鏡時僅於螢幕最下方露出拳頭與手腕前緣從正下方托住握把。
- **TACZ 級三段獨立換彈動畫（`WeaponTransformHelper` / `ClientGunAnim`）：**
  - `0%~30%` 槍身向右上微舉並向左側翻 `38°` 清晰展示右側滑套與拋殼窗，於握把底部物理掉落 `glock_17_mag_empty` 同時左手獨立退出畫面；
  - `30%~72%` 左手獨立托舉顯示黃銅子彈的 `glock_17_mag` 從畫面左下角升起對準彈匣井推入，觸發清脆向上卡榫頓挫與金屬卡榫音；
  - `72%~100%` 空倉換彈時左手上移以拇指撥動 `slide_release_pos` 滑套釋放鈕（`p=0.80` 與滑套解鎖回彈精準同步），隨後平順回正。
- **靜止呼吸微動與連射 ±1.2° 隨機滾轉（`WeaponTransformHelper` / `ClientGunAnim`）：**
  - 腰射靜止加入細微呼吸起伏節奏（開鏡 ADS 時維持 100% 零晃動鎖定）；每發開火依隨機 `±1.2°` 產生微幅橫向滾轉（Roll）。

## 0.52.7（2026-12-07 實機手感、原版 1.0 手臂比例與空中身法突破上限精修）
- **鎖定原版 `1.0` 手部等比模型與比例規範（`ClientGunAnim`）：**
  - 移除所有針對手臂寬度與長度（`widthScale` / `lengthScale` / `ps.scale`）的非等比變形，第一人稱雙手全面鎖定 Minecraft 原版 `PlayerModel` `1.0` 等比尺寸，自動尊重玩家皮膚的標準臂（4px）或纖細臂（3px）設定。
- **統一父節點消除切槍手槍分離並淨空開鏡視野（`ClientGunAnim`）：**
  - 取消原版 `RenderHandEvent` 與 `vanillaEquip` 分離位移，從切槍第 `0` 幀起槍身與雙手即共用同一條 `applyAnimationTo` Gun-Root 父節點矩陣一起抬起並完成 `22°` 戰術甩槍。
  - 開鏡瞄準（`adsProgress > 0`）期間在維持 `1.0` 原版手部尺寸下依進度動態將雙肩基準點下沉外推，雙臂退居畫面底緣左右兩角，徹底消除「八字形」擋視野。
- **調高衝刺跑槍高度與節奏擺動（`WeaponTransformHelper`）：**
  - 大幅提高戰術衝刺姿勢（Tactical Sprint）Y 軸高度並前推 `-Z`，使視角中下方清楚呈現雙手斜跨握槍隨步伐斜向擺動與上下起伏。
- **修正近戰武器刀柄握持點與「手臂＋武器」共同父節點揮砍（`ClientMeleeAnim` / `generate_tactical_3d_items.py`）：**
  - 校正戰術匕首、爪刀與棒球棍的 `mainHandGripFor` 握持中心至刀柄中段並外傾 `fp_rot=(-14, -10, 0)`，確保拳頭穩握刀柄、刀刃完整伸出拳頭前方。
  - 切刀出鞘、三段輕攻擊連招與重擊動畫統一驅動「原版 `1.0` 主手臂＋近戰武器」共同父節點，揮砍時整隻手臂帶動刀身同步出招。
- **跳躍空中反方向／側向輸入（Air Strafe / Counter-Strafe）突破速度上限（`AirStrafePhysics` / `ClientAirStrafe`）：**
  - 滯空期間（`!onGround()`）輸入與水平速度夾角 `> 90°` 的反方向鍵或進行側向轉向時解除原版速度上限鉗制（最高突破至 `0.54` 格／tick）並於空中平滑維持動量至落地前；落地後由雙端同步依戰術摩擦力自然衰減回正常跑速。

## 0.52.6（2026-12-07 第一階段：實機動畫與物理細節精修）
- **槍械第一人稱雙手肩部樞紐與 ADS 視野淨空（`ClientGunAnim` / `glock_17.json`）：**
  - 將雙手渲染肩膀樞紐轉換至固定身體胸肩攝影機空間並大幅下沉外推（`±0.78~0.84, -1.06~-1.08`），移除繞拳心施加的 X/Z 傾斜並調降 `main_hand_grip` / `off_hand_hold` 與前臂寬度比例（`0.33~0.35`），確保腰射右手穩握聚合物握把下方、開鏡（ADS）手臂退居畫面下緣兩側不呈現「八字形」擋視野。
- **修正空倉換彈拉滑套穿模（`WeaponTransformHelper` / `ClientGunAnim`）：**
  - 降低空倉換彈翻轉角並於拉滑套區段自動回穩槍身（`cantAtten`），且支援手改採槍身外側弧線路徑移動至滑套後鋸齒，徹底消除槍身斜插穿過左臂之問題。
- **「彈匣拍擊（Mag Slap）」二次動作 ＆ 3D 空彈匣物理掉落與落地聲（`ClientGunAnim` / `ClientGunEffectsRenderer`）：**
  - 退匣瞬間於 `mag_well_pos` 生成使用 `glock_17_mag_empty` 的 3D 空彈匣實體，具備重力、旋轉滾動、方塊表面彈跳、聚合物／金屬落地碰撞聲與 6 秒淡出。
  - 新彈匣推入停頓後新增「掌底向上補拍（Mag Slap）」二次動作關鍵幀，同步觸發槍身／鏡頭向上頓挫反衝與卡榫咬合聲。
- **近戰武器單臂持握與「手心轉刀」出鞘（`ClientMeleeAnim` / `ClientForgeEvents`）：**
  - 持拿近戰武器時強制隱藏副手，僅顯示主手單臂並將拳心精準鎖定於刀柄握把中心（`handlePivot`）；切刀改為手腕平順上抬＋刀身繞手心原地旋轉出鞘，解決飛向右上角懸空與雙臂高舉穿模問題。

## 0.52.5（2026-12-07 全面戰鬥手感、3D 道具與實機緊急修復）
- **分段式機械操作動畫與機械接觸掛點（`WeaponSockets` / `ClientGunAnim` / `WeaponTransformHelper`）：**
  - `glock_17.json` 匯出真實幾何座標 `mag_well_pos`、`slide_grip_pos`、`slide_release_pos`；換彈與上膛導入「快速就位 → `45~60ms` 接觸停頓施力 → 機械卡入反作用力頓挫」三段式物理張力曲線。
- **多層體積感高溫槍口火光（`generate_tactical_3d_items.py` / `ClientGunEffectsRenderer`）：**
  - 生成 4 張 `128x128` 火焰貼圖（`textures/particle/muzzle_flash_0..3.png`），雙端與世界空間同步渲染 3 層縱向噴射火舌＋2 層交錯薔薇氣流片（`entityTranslucentEmissive` 全亮雙面繪製），消音器自動轉為微弱淡煙火花。
- **格洛克 17 複合配件外顯與 19 項戰術道具全面真 3D 化：**
  - `items/glock_17.json` 改為 `minecraft:composite`，即時合成 `pg_mounted_*`（紅點鏡、補償器、消音器、雷射、垂直/斜角握把、擴容彈匣）模型於第一/三人稱與 GUI 3D 圖示；所有投擲物、醫療包、4 段護甲電池、近戰武器與彈藥盒升級為多元件 `.bbmodel` + MC 3D 模型與 `display.gui` 3D 圖示。
- **鏡頭與戰術持槍優化（`ClientGunAnim` / `GameRendererBobMixin` / `WeaponTransformHelper`）：**
  - 雙肩原點下放至畫面下緣兩側呈現自然夾肘戰術姿態；ADS 開鏡瞬間完全關閉 `bobView` 與走路晃動（零偏移瞄準）；加入 8 字步行微晃與 Non-Blocking 胸前橫置戰術衝刺姿勢。
- **專屬近戰武器動畫系統（`ClientMeleeAnim`）：**
  - 實作戰術匕首、爪刀與棒球棍之切刀／握把手臂同步、3 段獨立軌跡輕擊連招（斜劈 → 反手挑斬 → 直刺／迎頭重砸）與右鍵蓄力重擊動作。
- **緊急 Bug 與操作流暢度修復：**
  - 修復所有投擲物實體生成時於 `defineSynchedData` 期間讀取未定義 `DATA_KIND` 導致伺服器當機的嚴重錯誤（`PgThrowableEntity`）。
  - 修復 `PgAttachmentScreen` (`Z` 鍵配件面板) 在 MC `26.3` SDL3 左鍵常數（`MOUSE_BUTTON_LEFT == 1`）不相容及伺服端同步，並支援背包物品雙向左/右鍵拖放裝卸配件（含創造模式）與 `QUICK_CRAFT` 拖曳分發。
  - 修復無縫 18 色玻璃子模型缺少 `particle` 貼圖鍵導致碎裂紫黑塊、大廳破壞保護、16 階樓梯／半磚上坡減速問題（`EntityRampStepMixin` + `StairMovement`），並新增護甲電池中央進度條 HUD 與無甲／滿甲防呆中斷保護。

## 0.52.4（2026-12-07 統一座標鏈與戰術拔槍精修）
- **統一 `WeaponTransformHelper` 第一人稱／世界特效座標鏈**：
  - 由 `models/item/<gun_id>.json` 直接載入 `display.firstperson_righthand` 的 `translation` / `rotation` / `scale`，確保 `ClientGunAnim`（雙手與持槍姿態）、第一人稱 3D 槍口火光與 `ClientGunEffectsRenderer`（拋殼窗彈殼與曳光起點）共用完全同一條「動畫姿態 → `applyItemArmTransform` → `ItemTransform` → 局部掛點」矩陣鏈。
  - 第一人稱槍口火光改於 `RenderHandEvent` 當幀共用的 `PoseStack` 與 `hudProjection` 渲染（並增加正面星芒與縱向火舌雙面幾何），徹底消除與世界 FOV 不一致造成的錯位；世界空間彈殼與曳光起點加入 `hudFov (70°) ↔ worldFov` 透視等比校正。
  - 修正手掌指關節基準偏移（`PALM_Y_OFFSET = 9.2/16`）與戰術臂寬比例（`0.44~0.45`），讓左右拳頭紮實握住握把與護弓下方。
- **移除多餘武器檢視按鍵並重做 Non-Blocking 戰術拔槍動畫**：移除獨立檢視鍵綁定與 Press Check 狀態，升級預設切槍甩槍動作（`22°` 腕部側傾旋動＋慣性上揚頓點），且於開鏡（右鍵）或開火（左鍵）瞬間平滑融出、絕不影響操作手感。

## 0.52.3（2026-12-07 更新）
- **通用武器模板「全掛點自動幾何對齊（Auto-Socket Calibration）」**：`scripts/generate_gun_models.py` 改由實際旋轉後 Blockbench 幾何邊界框精確計算並輸出 `glock_17.json` 的 `muzzle_pos`、`ejection_pos`、`main_hand_grip` 與 `off_hand_hold` 局部座標（同步 `WeaponSockets` 預設），根治雙手偏高、拋殼位置偏移與槍口火光懸浮問題，且空彈殼改由右側拋殼窗向右上後方彈出。
- **寫實槍械金屬機械換彈與檢視音效**：全面重寫 `scripts/generate_audio_assets.py` 的換彈與拉套聲響合成（多頻段金屬共鳴帶通濾波＋毫秒級鋼鐵撞擊瞬態＋滑軌摩擦噪聲），覆蓋 `reload_tactical.ogg`、`reload_empty.ogg`、`reload_complete.ogg`，並新增 `weapon/press_check.ogg`（`PgSounds.WEAPON_PRESS_CHECK`）。
- **戰術動作張力曲線與 `I` 鍵檢視上膛（Press Check）**：
  - `ClientGunAnim` 導入「快啟動 → 急停頓點 → 阻尼過衝回正」張力曲線，並加入 `ViewportEvent.ComputeCameraAngles` 微幅第一人稱鏡頭震動回饋。
  - 新增「戰術切槍甩槍（約 `18°` 腕部翻轉甩出）」、「高張力空倉拍擊／拉套換彈（側傾甩匣、上拍裝填、拍擊釋放滑套）」以及按 `I` 鍵（`key.provinggrounds.inspect`）執行的 **Press Check**（拉開滑套檢視膛室＋側轉展示髮絲紋不鏽鋼滑套＋回彈鎖定清脆機械聲）。

## 0.52.2（2026-12-07 實機手感與彈道視覺精修）

**通用手掌拳心基準點與前握把動態換姿覆寫、創造模式無限備彈、高溫冷卻彈孔與單向槍口曳光修正。**

- **手掌拳心基準點與前握把配件動態換姿（`ClientGunAnim` / `WeaponDefinition` / `AttachmentDefinition`）：**
  - 修正手臂從肩膀樞紐先平移補償至手掌拳心（`PALM_Y_OFFSET = 8.5/16`）並調校握持座標，確保右手緊握握把、左手自然托槍不懸浮於滑套上方。
  - 新增 `HandGripPreset` / `HandGripAnchor`（含 `pos` 與三軸腕角 `rot`）及配件可選 `off_hand_override`；裝上 `vertical_grip`（直立環抱握姿）或 `angled_grip`（45° 斜握）時平滑切換支援手姿勢，拆下則自動復原。
- **創造模式備彈無限機制（`PgReloadManager` / `ClientGunHudAndAds`）：**
  - 創造模式下執行戰術／空倉換彈無需背包攜帶彈藥且不消耗備彈即可補滿彈匣，右下角槍械 HUD 備彈欄顯示為 `∞`（彈匣餘彈仍正常倒數以便測試換彈與上膛）。
- **實體方塊高溫冷卻漸變彈孔（`S2CImpactDecalPacket` / `PgBulletBallistics` / `ClientGunEffectsRenderer`）：**
  - 僅於子彈未穿透並停在實心方塊表面時依撞擊點與外推法線（`+0.003f`）生成彈孔（穿透玻璃／柵欄不留彈孔），支援 128 上限環形緩衝池與 0~1.2s 高溫橘紅 → 1.2~3.5s 冷卻焦黑 → 15s 淡出動畫。
- **修正曳光彈道起點與單向前向延伸：**
  - 第一人稱槍口座標依實時開鏡 ADS、28° 下蹲側傾與左右手鏡像精準計算，並嚴格將曳光光條尾端截斷於槍口起點前方（`Clamped Tail`），徹底消除向後穿透槍身問題。

## 0.52.1（2026-12-07 緊急實機視覺修正）

**第一人稱雙手座標對齊、143 張 `128x128` 寫實道具 Alpha 通道修復與彈匣／彈殼物品精簡。**

- **第一人稱雙手渲染修復（`ClientGunAnim`）：**
  - 診斷並修正 MC 26.3 `FirstPersonHandsAndItemsRenderer` 中 `RenderHandEvent` 傳入之 `PoseStack` 尚處於相機原點 `(0, 0, 0)` 而未疊加原版手臂平移 `(±0.56, -0.52, -0.72)` 與物品 `display` 偏移，導致舊版雙手被置於鏡頭後方 `+Z` 而不可見的問題。
  - 在繪製主副手及獨立彈匣前推入精準槍枝中心偏移 `(±0.435, -0.345, -0.876)` 並校正 `glock_17.json` / `WeaponSockets` 局部座標，同時使用 `RenderTypes.entityTranslucent` 搭配 `playerState.avatarRenderState.skin` 與袖口可視同步，讓雙手含袖口穩定握住握把與護木。
- **隱形道具貼圖徹底修復（`scripts/upgrade_textures_128.py`）：**
  - 修復原腳本合成畫布 Alpha 通道維持 `0.0..1.0` 浮點覆蓋率未乘上 `255.0`、轉成 `uint8` 後全數變成 `Alpha = 1`（`0.39%` 近全透明）的嚴重錯誤，重繪全數 143 張道具並加入 `max_alpha >= 200` 自動防呆驗證。
- **精簡物品註冊（僅保留動畫模型資產）：**
  - 從 `PGBlocks.java` 與創造模式分頁移除 `glock_17_mag`、`glock_17_mag_empty`、`ammo_9mm`、`shell_9mm` 實體物品註冊，保留 3D `.json`／`.png` 資產並改以 `DataComponents.ITEM_MODEL` 供換彈動畫與 3D 拋殼特效呼叫。

## 0.52.0（2026-12-07 更新）

**Master Weapon Template 單一資料驅動槍械架構、128x128 寫實貼圖重繪、物理雙手與 3D 實景特效里程碑（Minecraft 26.3）。**

- **Master Weapon Template 與防切槍取消上膛狀態機：**
  - `WeaponDefinition` 與 `GunDefinitionRegistry` 新增純資料驅動 `WeaponSockets`（`muzzle_pos`、`ejection_pos`、`ejection_vel`、`main_hand_grip`、`off_hand_hold`、`ads_eye_offset`、`canted_angle_deg` 與彈匣/彈藥/彈殼 ID）、`AnimationProfile` 與 `BallisticsHeatProfile`（零單槍硬編碼），並以 `glock_17` 作為基準範例。
  - `PgDataComponents.GunState` 與 `PgReloadManager` 實作持久化 `chambered` / `needsBoltCycle` / `barrelHeat`：空倉換彈直到 100% 完成才設定 `chambered = true`；中途切槍保留未完成標記，切回強制接續補上膛／拉栓動作後方可開火。
- **128x128 Glock 17 四件組與全道具寫實貼圖升級：**
  - `scripts/generate_gun_models.py` 產出 61 零件、`128x128` UV 圖集 `glock_17.bbmodel` 及 `glock_17_mag`、`glock_17_mag_empty`、`ammo_9mm`、`shell_9mm` 完整模型與物品註冊；`scripts/upgrade_textures_128.py` 將全模組剩餘 143 張非方塊道具貼圖全部重繪為無黑框寫實 `128x128` PNG。
- **半透明彩色連接玻璃與部署日誌淨化：**
  - `PgTacticalGlassBlock` / `PgTacticalGlassPaneBlock` 18 色玻璃中心改為均勻半透明色調（Alpha `82`～`94`）；`tools/deploy.ps1` 過濾 Windows 無害 Netty `kqueue`/`epoll` 原生載入洗版紅字（完整日誌仍保留於 `logs/deploy-server.log`）。
- **第一人稱雙手、物理阻尼、側傾、鏡像、3D 特效與 HUD / 自訂準心：**
  - `ClientGunAnim` 實作主副手雙手握持（`main_hand_grip` / `off_hand_hold`）、阻尼出槍與後座曲線、下蹲非開鏡 28° 戰術側傾（腰射散布 `* 0.75`）與左右手選項即時鏡像；新增 `S2CBulletTracePacket` 與 `ClientGunEffectsRenderer` 渲染 3D 星芒火光、槍管積熱煙霧、物理拋殼（`shell_9mm` + `weapon.shell_clink` 落地音效）與 WYSIWYG 長條方柱曳光軌跡。
  - 槍械 HUD 改為低干擾半透明霧面樣式（僅低於 10% 彈匣量亮紅）；新增 `CrosshairConfig` + `CrosshairEditorScreen`（RGBA、動態/描邊、預設與 `PGXH:v1:...` 分享代碼）；簡化 `HudEditScreen` 分頁並預設開啟「鄰近聚焦」（拖曳時僅顯示半徑 120px 內 HUD 與對齊線）。

## 0.51.0（2026-12-07 更新）

**單槍精雕 `glock_17` ＋ 14 種配件、戰術紅外線雷射指示器、Mono 44.1kHz 全原創音效與透明連接玻璃（Minecraft 26.3）。**

- 精簡武器庫為高細節 `glock_17`（含空倉滑套後定變體 `glock_17_slide_back`）搭配 14 種可裝配配件；新增 `laser_sight`（`V` 鍵開關、`C2SToggleLaserPacket`、`ClientLaserRenderer` 3D 雙重射線不穿牆紅光束與牆面光斑）。
- 以 `scripts/generate_audio_assets.py` 合成全套原創 Mono 44.1kHz `.ogg` 音效，移除 `sounds.json` 所有原版 `event` 回退；修正 `PgGunItem` 開火不重舉防抽搐與無損戰術玻璃／玻璃片六向無縫連接；新增 `一鍵部署.bat` 自動清理桌面舊檔與同步覆蓋 Prism Launcher 26.3。

## 0.50.0（2026-12-06 更新）

**MC 26.3 實機體驗問題全面修復工程（Minecraft 26.3）。**

- 修復大廳管理員特殊道具欄容器攔截（26.3 `ContainerInput` API）、地圖選單突破 5 張顯示上限、隊伍名稱補齊 `0xFF` Alpha 通道與管理員地圖右鍵功能選單防止點擊穿透。
- 修復開局 `AiManager` 召喚流程與嵌入式管道相容、槍枝開火與換彈自訂音效觸發、第一人稱持槍握把校正與命中準心回饋。

## 0.49.0（2026-12-06 更新）

**Minecraft 26.3（NeoForge 26.3.0.119 / Java 25）核心遷移架構（`feat/upgrade-mc26` 分支）。**

- 全面遷移至 NeoForge 26.3 強型別 `DataComponents`（`PgDataComponents`）、`CustomPacketPayload`＋`StreamCodec`（`PGNetwork`）、`GuiGraphicsExtractor` 與 26.3 `items/*.json` 物品分派模型。

## 0.48.0（2026-12-06 更新）

**單一獨立模組化里程碑完成：達成 100% 零外部模組依賴可獨立打包商業發布、全品項原創模型／貼圖／音效管線就緒，並通過 Minecraft `26.x.x` 跨版本架構密封審計。**

### 獨立化與去外部依賴工程（計畫書 v0.48.0）
- **Stage 1 — 建置依賴清除、獨立模組宣告與殘留戰術道具原生化（`48-01` ～ `48-02`）：**
  - 移除 `build.gradle` 的本機 `libs/` 倉庫與外部 `lrtactical` 依賴，`mods.toml` 僅保留 `minecraft` 與 `forge` 兩個核心依賴，並更新 `mod_version=0.48.0`；強化 `checkGunModIsolation` 禁止任何第三方依賴匯入。
  - 新增原生醫療品 `PgMedkitItem`（`ai2`／`carfak`／`surv12`，保留單擊右鍵自動讀條與醫護兵加速／共享）、原生投擲物 `PgThrowableItem`＋`PgThrowableEntity`（`m67`／`rgn`／`molotov`／`flash_grenade`／`smoke_grenade`，完整接軌 `IncendiaryAttributionTracker` 燃燒歸因與 `SmokeTweaks`／`AiBallistics`）、原生戰術閃光盾 `PgFlashShieldItem` 與原生近戰武器 `PgMeleeItem`＋`PgMeleeOps`（`tactical_dagger`／`karambit`／`baseball_bat`，維持 `2.25` 格破窗與 `1.75` 格近戰判定）。
  - 全面移除 `LrBot`、`LrMedical`、`ClientMedicalAnim`、`GrenadeSoundFix`、`FlashShieldTweaks`、`assets/{lrtactical,variantbarrels}` 及 5 個舊外部 Mixin，所有戰利品表、`shop.json`、`gk.json` 與職業預設裝備全數切換為 `provinggrounds` 原生 ID。
- **Stage 2 — 原創模型貼圖、護甲電池多段電量、統一音效事件與替換手冊（`48-03` ～ `48-04`）：**
  - 補齊 30 個方塊與 175 項註冊物品（含新醫療品、投擲物、閃光盾、近戰武器）之原創模型 JSON 與 `16x16` 像素 PNG 貼圖，並為 `armor_battery` 實作 `provinggrounds:charge_level` 四段殘餘電量圖示切換（`low`／`mid`／`high`／滿電）；新增 `Stage2AssetIntegrityTest` 自動檢核零缺失模型與貼圖。
  - 新增 `PgSounds` 註冊表與完整 `assets/provinggrounds/sounds.json`（涵蓋各類槍械開火／消音／換彈／開鏡、投擲物拔銷引爆、電池充能／碎甲／進化、戰術身法與玻璃碎裂），並產生對照清單 [docs/ASSET_REPLACEMENT_GUIDE.md](docs/ASSET_REPLACEMENT_GUIDE.md) 供後續 Blockbench／Audacity 熱替換。
- **Stage 3 — `26.x.x` 跨版本架構密封審計與獨立 JAR 驗證（`48-05` ～ `48-06`）：**
  - 建立統一資料存取層 `data/helper/PgItemDataHelper`（含 `GunDataHelper` 底層委託），收斂全專案所有 `ItemStack` NBT 讀寫，消除業務邏輯中散落的直接標籤操作。
  - 將 `BRMovement`、`AdminPanelPacket`、`WallClimbSyncPacket`、`KnockbackShieldItem` 的客戶端相依抽離至 `ClientPacketHandlers`、`KnockbackShieldClientExt` 與客戶端 Hook，通過 `Stage3MigrationReadinessTest`（資料層密封、雙端隔離與全配置驅動三項審計；26 套件 86 項單元測試全數通過），並產出無外部混入的獨立 `provinggrounds-0.48.0.jar`。
- **靜態自我稽核與雙端邊界補強（[docs/STATIC_SELF_AUDIT_CHECKLIST.md](docs/STATIC_SELF_AUDIT_CHECKLIST.md)）：**
  - 完成全專案 6 大項目靜態稽核，將 `ClientActionSound` 由 `compat/` 搬遷至 `client/` 並更新 `ActionSoundSyncPacket`、將 `DiveLock.onClientTick` 封裝至 `@Mod.EventBusSubscriber(..., value = Dist.CLIENT)` 內部類別 `DiveLock.ClientEvents`，並將 `PgGlassHelper.isExternalConnectedGlass` 更名為 `PgGlassHelper.isLegacyExternalGlass`。
  - 確認 `33` 項音效鍵（`PgSounds` `32` 項＋`SpecialRegistry.GAS_COUGH`）、`77` 個網路封包、`8` 把槍械／`13` 種配件 JSON、`30` 個方塊狀態與 `186` 項物品模型零缺失，產出稽核報告文件。

## 0.47.0（2026-12-06 更新）

**網路版本 51：單一獨立模組化核心里程碑——以 100% 原創 JSON 驅動槍械與配件引擎徹底取代 `TACZ`，無外掛槍械依賴即可編譯與啟動雙端。**

### 原生 JSON 驅動槍械與配件引擎（取代 TACZ，計畫書 v0.47.0）
- **Stage 1 — JSON 資料驅動定義層與物品註冊（`47-01` ～ `47-02`）：**
  - 新增原生物品 `PgGunItem`（`provinggrounds:pg_gun`，耐久條動態顯示彈匣余彈與 Tooltip 戰術資訊）、五大槽位 `PgAttachmentItem`（`pg_scope`、`pg_muzzle`、`pg_grip`、`pg_magazine`、`pg_stock`）與四大彈藥 `PgAmmoItem`（`light_ammo`、`heavy_ammo`、`sniper_ammo`、`shotgun_ammo`），並加入專屬創造模式分頁 `itemGroup.provinggrounds.weapons` 與 15 張原創 `16x16` 像素圖示。
  - 建立統一封裝層 `GunDataHelper`（隔離 NBT 讀寫細節，為未來 Minecraft `26.x.x` Data Components 升級鋪路）、`GunDefinitionRegistry` 與 `GunJsonReloadListeners`，內建 8 把武器預設 JSON（`m4a1`、`akm`、`mp5`、`vector`、`mk14_ebr`、`awm`、`m870`、`glock19`）與 13 種配件預設 JSON（紅點／`2x`／`4x`／`8x` 瞄具、消音器、補償器、垂直／三角握把、擴容／彈鼓／精密彈匣、雙槍托），並透過 `S2CGunDefinitionsSyncPacket` 於玩家登入與 `/reload` 時同步至全體客戶端。
- **Stage 2 — 雙端射擊管線、高頻彈道與 APEX 四部位護盾結算（`47-03` ～ `47-04`）：**
  - `ClientGunInput` + `PgWeaponFireService`：攔截左鍵挖方塊與空揮手臂，實作全自動（`AUTO`）／三連發（`BURST`）／單發（`SEMI`）節拍與 `B` 鍵切換射擊模式、平滑視角後座力、伺服器 RPM 冷卻底線校驗、輪盤／換彈／動作鎖定檢查與消音器音距縮放。
  - `PgBulletBallistics`：4 子步長拋物線彈道模擬（含首發第 0 步即時命中判定、身法散布連動與距離衰減）；射線經過 `PgGlassHelper.isBreakableTacticalGlass` 原生玻璃時立即紀錄並擊碎穿透（接軌 `15` 秒復原排程）。依目標 AABB 高度比例判定 `HEAD`（`>=0.82`）／`CHEST`（`0.45..0.82`）／`LEGS`（`0.18..0.45`）／`FEET`（`<0.18`），無縫寫入 `ArmorEvents` 與 `EvoShieldSystem` 扣除對應部位護盾並處理溢出穿血，同步傳送 `S2CHitMarkerPacket` 與 `PgHitMarkerHud` 顯示命中色標與音效。
- **Stage 3 — 雙軌換彈、開鏡 FOV 與 `Z` 鍵配件改裝介面（`47-05` ～ `47-06`）：**
  - `PgReloadManager`：區分**戰術換彈**（余彈 `> 0`，`tactical_reload_ticks`）與**空倉換彈**（余彈 `== 0`，`empty_reload_ticks`），倒數完成才扣除背包備彈補滿；切槍、按 `Q` 掏出特殊道具、攀爬／飛撲或動作鎖定時立即中斷並保留原剩餘彈藥。
  - `ClientGunHudAndAds` + `PgAttachmentScreen`：右鍵按住平滑縮放相機 FOV（高倍鏡 `4x`/`8x` 自動繪製十字準線遮罩，持槍右鍵不誤開門箱），即時渲染身法動態散布準心與右下角武器彈藥／換彈 HUD；新增 `R` 鍵換彈與 `Z` 鍵五大槽位快速改裝選單（卸下擴容彈匣時自動將溢出子彈退回背包）。
- **Stage 4 — 全專案管線切換與清除 `TACZ` 依賴（`47-07` ～ `47-08`）：**
  - `crates/{low,mid,high,airdrop}.json`、`pools/{general,high,attach}.json`、`shop.json`、`gk.json`、`ArenaClass`、`RespawnKit`、`AirdropLoot`、`LootSimulator`、戰術 AI（`PgGunOps` + `BulletWatch` 槍口火光偵測）與第一人稱附身觀戰系統全面切換至原生槍械 ID 與彈道／換彈管線。
  - 徹底清除 `build.gradle`、`mods.toml`、`provinggrounds.mixins.json`、資源包與全部 Java 程式碼中的 `com.tacz`／`tacz:` 引用（刪除 9 個舊相容類、8 個 TACZ Mixin 與 `assets/tacz/`），版本號正式更新為 `0.47.0`（產出 `provinggrounds-0.47.0.jar`）。

## 0.45.0（2026-12-06 更新）

**單一模組化 Phase 1：以原創原生無縫連接戰術玻璃取代 `connectedglass`、`supermartijn642corelib` 與 `fusion`，並整合戰術身法與進化護甲體驗。**

### 原生可擊碎無縫連接戰術玻璃（計畫書 AZ）
- 新增 18 種原創無縫連接玻璃方塊 `PgTacticalGlassBlock`（`tactical_clear_glass`、`tactical_tinted_glass` 及全 16 種染料色），透過去除同類相鄰內部面的 `skipRendering` 與 `RenderType.cutout()` 呈現無邊框落地窗效果，內建 `16x16` 原創像素貼圖。
- 新增 `PgGlassHelper.isBreakableTacticalGlass` 與 OP 指令 `/pg migrate_glass <半徑 | loaded | br:<id> | arena:<id>>` 無損遷移地圖玻璃；完整支援空手揮拳與 `2.25` 格近戰擊碎、子彈穿透擊碎、`BlockLedger` 回合修復及 `GlassRestore` 活體佔格安全延遲 `15` 秒復原，並徹底移除 `connectedglass`、`supermartijn642corelib`、`fusion` 相關資產與依賴。

### 戰術身法、物品輪盤延遲切換與四部位護甲整合（Phase A/B/C + AV～AY）
- 牆面窺探／攀爬／貼牆滑行整合（含 `180°` 牆面視角鎖、`5.0s` 懸掛計時、斜角牆面滑行、空白鍵垂直落牆與全方位推牆蹬牆跳）；飛撲前衝與高速攀爬防抖動鏡頭、3D 長方體特效、`Q` 鍵長按預瞄特殊道具。
- 新增 `PendingWheelSwitchManager` 物品輪盤延遲切換佇列（使用醫療品、護甲電池、投擲物或換彈射擊中選裝不中斷目前動作）；摔落傷害減半並優先扣除靴子護盾；調整部分遊戲規則於非 BR 與大廳體驗一致化。

## 0.44.0（2026-12-04 更新）

**網路版本 44：伺服器與客戶端要一起換成 0.44.0。截至 `98074c3` 的所有項目皆已完成編譯並通過遊戲內交接實測；下方標記「待重新編譯」者為本次最新改動。**（原 0.43.1 的內容已併入本版。）

### 團隊死鬥重生點保護區設定優化與即時世界預覽（待重新編譯）
- **管理員控制台體驗全面重做**（`AdminPanelScreen` / `AdminPanelPacket`）：
  - 點擊「套用儲存」、切換場地（`經典場地`／`黑曜地堡`）或調整四邊／半徑時**不再強制關閉視窗**，右側立即顯示**即時 2D 俯視尺寸圖**（紅藍保護框比例、重生點位置、自己站位綠點與確切總寬×深／半徑直徑數值）與「已套用／未套用」狀態燈。
  - 新增**「以目前站位一鍵設定」**：無論圓形半徑或方形北(-Z)／南(+Z)／西(-X)／東(+X) 四邊，站在想畫邊界的位置即可直接顯示對應格數並一鍵套用（另提供「一鍵抓目前站位」自動判斷所在隊伍與方向）；方形並新增 `180° 對角鏡像` 與 `四邊統一` 按鈕，數字框支援滑鼠滾輪 ±1（按住 Shift ±5）。
- **世界 3D 即時預覽框**（`ArenaCampPreview` / `ArenaWorldRenderer` / `/pg arena map preview`）：
  - 開啟「團隊場地」設定時世界內會同步顯示合併後不重疊的紅／藍半透明保護牆、地板與二樓高程外框，以及懸浮尺寸與 `北(-Z) / 南(+Z) / 西(-X) / 東(+X)` 方位距離標籤；可開啟「關窗保留世界框」飛到場地實際檢查。
  - `/pg arena info` 一併列出目前場地的重生點保護形狀與各邊格數。

### AI 全系列特殊道具行為支援（計畫書 L，已測試通過）
- 新增 `AiGadgetEvaluator`：把新道具分成保命、掩體、擾亂、欺敵、趕路增益五類，`AiSupport.canUse` 一併放行（AI 才會撿）。
- 第一批：快乾水泥（沒近掩體時往敵人前方 2 格）、升空風場與彈簧跳板（血量 < 45% 或被圍，丟腳下）、睡眠（8 格內且附近沒隊友或血量較高）、大頭（18 格內開火前）、閃光絆線（室內無敵人時連丟兩個節點）、幽靈化（血量 < 40% 或被牆擋住 3 秒）。
- 第二批：欸你看／蟑螂／被害妄想／顯示干擾器／敵我不分（兩人以上）／123木頭人（血量 > 55% 且對方在移動）。欸你們看只在被圍或殘血時用。
- 第三批：穿牆術（僅大逃殺，牆厚 ≤ 5）、傳送珠、回溯點與強化版（先記位置，殘血才回）、三種假箱、殘影分身、假聲產生器、隱形斗篷、擬態、信號槍（安全區無敵人）、彈簧鞋／靜音靴／兩種溜冰鞋（移動中）、賭徒釣竿兩種（安全區無敵人，用到沒次數）。
- 跳傘器三種與領域展開不收：AI 不撿、不用。

### AI 槍法強度分級（計畫書 M，已測試通過）
- 新增 AI 強／中／弱三段槍法，只決定瞄準部位：強 90% 頭（身體 7%、腳 3%）、中 60%（28%、12%）、弱 30%（49%、21%）；預設中。未打中完全交給槍械原本的散布與後座力，沒有人為打偏。
- 大廳主選單 AI 區新增「AI 槍法強度」（全場）與「選取 AI 強度」（單一 AI：跟隨全域／弱／中／強），右欄名單以 [弱][中][強] 標示單體覆寫；對局結束或移除 AI 時清除覆寫。

### AI 名稱強度標籤（計畫書 N，已測試通過）
- AI 的頭頂名條、擊殺播報、大逃殺記分板、選單右欄名單、連殺終結廣播，名字後面附上目前生效強度：[強] 紅、[中] 黃、[弱] 綠；切換強度時即時更新。只改顯示，名條可視距離與視線規則不變。

### AI 惡夢難度與首發反應時間（計畫書 O，已測試通過）
- AI 強度新增第四階「惡夢」：100% 鎖頭；名稱後綴 [惡夢]（深紫）。其餘三階機率不變。
- 首發反應時間（從未鎖定到首次發現後開第一槍）依強度：弱 12～16、中 8～10、強 4～6、惡夢 0～2 tick；持續交火不重複套用。

### AI 戰術行為重構與診斷擴充（計畫書 P，已測試通過）
- 撤退補血：先找 10 格內實心掩體；撤退前 1.5 秒敵人還看得到時，槍口對著敵人側身後退並點射壓制，不背對逃跑；到了掩體並確認與已知敵人之間視線被擋住（`AiCoverEvaluator`）才掏藥。空地沒掩體：腳下丟煙再打；沒煙就不站樁，改邊退邊打（2 秒內不重進撤退）。
- 狀態機遲滯鎖：對槍／進攻／警戒駐留至少 35 tick，只有血量 < 25% 或敵人 4 格內可打破。中遠距（> 12 格）接敵先對槍；側翼只給被指派的側翼手，或敵人殘血／補血換彈／隊友已正面架槍時。搜刮開箱時每 5 tick 聽 24 格內腳步與槍聲，有就中斷。
- 倒地：AI 倒地爬行搜尋範圍加到 15 格；倒地隊友在室內，或與已知敵人視線被實心方塊擋住且 14 格內無敵人時，救援者沒煙也直接扶。
- 小隊：殘血（< 40%）或補血／換彈的敵人標成優先集火目標（4 秒，25 格內看得到的隊友優先轉火）；兩人以上對同一目標時，離掩體最近的人正面架槍，側翼最多 2 人。
- 診斷 JSON 新增 `meta`、`retreatHealBreakdown`、`combatAndGadgets`、`topStateOscillations`、`stuckHotspots`，原有欄位不動。

### 手榴彈預備 1 秒與 AI 預先掐雷（計畫書 Q，已測試通過）
- 24 型柄式手榴彈與集束手榴彈 `prepare_time` 改為 20 tick（原 37.4）；集束補上 `cookable: true`（槍包資料，伺服器與客戶端槍包都要換）。
- AI 對 M67、24 型、集束手榴彈估算拋物線飛行時間，握住 預備 + max(0, 引信 − 飛行 − 4) tick 才放開；飛不到或時間不夠就 T_cook = 0。掐雷中倒地或震暈就鬆手掉落。

### 24 型與集束手榴彈 5 tick 預備、引信 55 tick（計畫書 R，已測試通過）
- Suffuse 槍包（兩個伺服器資料夾＋Prism 客戶端 `tacz`）`m24`、`m24_cluster`：`prepare_time` 改 5、`entity.life_time` 改 55；預備動畫 `unlock_safe`（原 1.8667 秒）等比例壓到 0.25 秒（`unlock_safe_loop` 等其他片段不動）。不改 `.jar`。
- AI 掐雷表同步（預備 5、引信 55）；新增轉向保底：24 型、集束、M67 放手前準心要對準（偏差 ≤ 8°），否則握到第 10 tick；等轉向期間引信照燒，再等會爆在半空就直接放手。

### 燃燒彈擊殺歸因修復（計畫書 S，已測試通過）
- 新增 `IncendiaryAttributionTracker`：lrtactical 燃燒瓶留下的火焰雲（`SpEffectCloudEntity`，有投擲者）每 5 tick 掃描，站在雲裡而且著火的生物記下「投擲者＋5 秒（100 tick）到期」，每次接觸刷新。
- 死亡時（最高優先，比大逃殺與團隊模式的死亡處理都早）若死因是沒有攻擊者的火傷、記錄沒過期、投擲者在線上且不是本人也不是同隊，改用帶投擲者的火傷來源重新判定死亡，後面的計分、經濟、排行榜、擊殺播報與擊殺圖示都走一般擊殺管線。被第三者直接打死、超過 5 秒、自己燒死自己、同隊誤傷都不算燃燒彈擊殺。對局結束與登出會清表。

### AI 彈藥持有上限、同口徑均分與無用彈藥丟棄（計畫書 U，已測試通過）
- 新增 `AiAmmoManager`（集中所有子彈邏輯）：AI 只撿兩把主武器用得到的口徑，單一口徑備彈上限 = 彈匣容量 × 6（讀不到彈匣容量用 30）。箱子裡的堆疊超過剩餘額度就只拿剩餘的，其餘留在箱內；地面掉落物在已滿或口徑不對時直接不撿（玩家不受影響）。
- 每秒整理背包時（不在交戰、打藥、投擲、開箱、16 格內無敵人），用不到的口徑整組丟在腳下、同口徑超額部分丟掉（附近有缺的隊友會改成帶去給他；自己 30 秒內不撿回）。
- 脫戰且隊友在 6 格內、同口徑：富餘方 > 2 彈匣、缺彈方 < 1 彈匣時，富餘方轉出 `(富-缺)/2` 發（不超過缺彈方上限）；先扣來源再寫入接收端，放不下就落在接收端腳下，總量守恆。雙方 3 秒冷卻，換局清空。

### 體型倍率、救援統一與大逃殺大地圖（計畫書 V，已測試通過）
- 新增 `EntityScaleManager`：巨大化 30、縮小化 1/30、大頭 3 倍的唯一數據源；碰撞箱／眼高、模型渲染、爆頭判定框都讀它。縮小化／巨大化結束若卡在方塊裡，先推到半徑 3 格、上方 2 格內最近的空位，並給 1 秒（20 tick）窒息免疫。
- 新增 `ReviveConfigHelper`：大逃殺扶起 160 tick（8 秒），團隊死鬥、槍王之王、佔點、迷你死鬥 107 tick（5.35 秒）。團隊模式改用大逃殺同款讀條（新封包 `ReviveProgressPacket`），拿掉舊的 ActionBar 文字。
- 大逃殺大地圖：標點縮小一半並改成菱形＋準星，標籤 `[標記] 玩家名稱 (距離m)`；同隊隊友陣亡位置顯示骷髏與 `[陣亡] 玩家名稱`（新封包 `MapDeathMarkSyncPacket`，只送同隊，復活、墓碑消失、對局開始／結束時移除）；隊友與敵人箭頭加雙層高對比外框。

### 穿牆術厚度上限 12 格（已測試通過）
- `PHASE_TUNNEL` 穿牆術可穿的牆厚度由 5 格改為 12 格（搜尋距離同步加長；說明文字、提示訊息一併更新）。

### 附身觀戰快照、快捷欄 HUD 與跑酷塔隊友觀戰選單（計畫書 Y，已測試通過）
- 新增 `SpectatorPossessManager`：任何模式只要觀戰者的相機鎖在玩家或 AI 身上，就自動綁定，每 2 tick 只對這位觀戰者單點送出目標的 9 格快捷欄、副手、選中格、血量、護甲、槍膛與備彈（`SyncPossessedTargetPacket`）；沒人附身零封包。
- 客戶端 `PossessHud`：附身時隱藏原版旁觀者快捷欄，畫出對方的快捷欄、副手、選中框、血量／護甲／彈藥與「正在觀看」提示（唯讀）。
- 大逃殺跑酷塔：按 H 開啟隊友觀戰選單（只列同隊存活隊友），選了就附身；蹲下脫離、沒有隊友可看時同一 tick 傳回跑酷塔並恢復冒險模式。

### 附身觀戰補完：第一人稱手持物、陣亡自動附身隊友、M 鍵選單（計畫書 Y v2，已測試通過）
- 新增 `GameRendererPossessMixin`：附身時不再跳過第一人稱手臂渲染；`PossessClientState.tickProxy` 把對方的快捷欄／副手／選中格暫時代理到本地背包，所以看得到對方手上的東西。移除右下角臨時圖示。
- 大逃殺競技模式陣亡時隊友還活著：直接附身隊友（不傳跑酷塔）；蹲下脫離同一 tick 送進跑酷塔；全隊團滅才全員進跑酷塔。統一入口 `SpectatorPossessManager.sendPlayerToParkourTower`。
- 移除 H 鍵，觀戰隊友／前往跑酷塔／返回觀戰隊友全部在 M 鍵選單。

### 遠距狙擊應變、雷射防穿牆與強化、攀爬取消衝刺、AI 倒地通報（計畫書 Z，已測試通過）
- **Z-01 遠距狙擊應變：** 新增 `AiAntiSniper`（全難度一致）。AI 被超過 45 格、或超出手上槍有效射程（衝鋒槍／霰彈槍／手槍 30 格、步槍與機槍 55 格）的敵人打到或子彈擦身時，5 秒內禁止原地對點：往最近的實心掩體跑（沒有就背離狙擊方向橫向跑），Z 字蛇行每 6～10 tick 換邊、每 12～25 tick 跳一下、趴下避頭線（趴 30 tick 後立刻站起，之後隔 20 tick 才能再趴）；離掩體超過 10 格就朝視線中軸封煙（煙霧彈／煙幕特殊道具）或放雪牆、快乾水泥、反彈護盾。自己有狙擊槍或精準射手步槍而且血量 ≥ 70% 時不躲。
- **Z-02 TACZ 雷射：** 新增 `LaserBeamMixin` ＋ `compat/ClientLaserBeam`：雷射光束重畫，最長 8 格、遇實心方塊在碰撞點截斷（不穿牆）、可打破的玻璃與玻璃片（`BlockLedger.isMeleeBreakable`）可穿透、0～5 格完整不透明、5～8 格線性漸隱到 0。
- **Z-03 攀爬取消衝刺：** 大逃殺攀爬中按 A／S／D 取消的瞬間，移速 +100%（2.0 倍）持續 12 tick、無冷卻；起手水平推力同步加倍（`WallClimb.cancelServerByInput`、`BRMovement.applyDash`）。
- **Z-04 AI 倒地通報：** 隊友倒地時記下攻擊者距離與槍種並喚醒同隊 AI；決策前兇手位置即時鎖定，第一位啟動下一步決策的隊友依距離與武器分流（遠距封煙防狙擊、近距閃光彈／手榴彈逼退並反打、中距 2 人以上分工壓制與封煙、只剩 1 人先找掩體周旋），並立即結束追蹤、把兇手位置轉成半徑 12 格、200 tick 的小隊危險區域（`TeamDangerZoneMap` 區域現在各自有半徑）。
- **Z-05 雷射配件強化：** 伺服器、客戶端與 `run` 三處 `tacz` 槍包的 10 個帶雷射配件（5 個預設雷射、垂直握把 Ranger、4 個 Suffuse 雷射）正面屬性強化 3 倍、負面屬性不動。乘數類的「減幅」乘 3（例如擴散 ×0.7 → ×0.1），並設下限 ×0.05。

### 多模式規則重構、道具平衡與機動武器限制（計畫書 AP，已測試通過）
- **開局清場（AP-01）：** 大逃殺與團隊模式開局清掉所有維度的掉落物、飛行中投射物、效果雲、lrtactical 投擲物與爆炸小村民（`core/MatchStartCleanup`）；開局時沒載入區塊裡的舊掉落物在載入時擋掉。
- **阿拉花瓜（AP-02）：** 在標點上方 10 格召喚 5 支（中心＋四方各 1.2 格），物品描述同步。
- **近戰距離（AP-03）：** 統一 2.25 格（眼睛到目標碰撞箱），lrtactical 射線／扇形／方框判定、原版攻擊、AI 揮刀、近戰破玻璃都套用。
- **槍王之王（AP-04／05）：** 固定 9 階：每人各抽 7 把不重複隨機槍、第 8 階復刻其中一把、第 9 階近戰（無任何特殊道具滿 15 秒補 1 個、移速 +100%）；死亡重生無特殊道具補 1 個。
- **非大逃殺（AP-06／07）：** 道具池排除圈外庇護、信號槍（含假信號槍）、跳傘器、硫酸雨；團隊模式全部套用大逃殺跳躍高度，基礎移速維持原版。
- **團隊死鬥重生保護（AP-08）：** 出生在己方重生區內無敵且不能開火，踏出即永久失效到下次重生；取代原本的計時重生保護。
- **機動武器限制（AP-09～11）：** 飛撲碰地後 5 tick 不能用武器（修訂 AN-02；原計畫 10，已依指示調整）；翻爬與翻爬／窺探衝刺滯空不能用武器，落地當 tick 解除；飛撲與衝刺滯空水平速度上限 13 格／秒（原計畫 3.5，已依指示調整）。
- **閃光絆線：** 觸發後閃光彈投出位置由面前 1.5 格改為 2.5 格（面前有牆則停在牆前），引爆延遲由 1 秒改為 0.5 秒。
- **閃光絆線次數與距離：** 可使用 4 次（2 條絆線、4 個節點）；第一條放置失敗全額返還、第二條失敗返還一半（都是退回該條用掉的 2 次，佔點整場道具同樣適用）；兩節點有效距離 5 格改為 10 格。
- **新增特殊道具：震盪絆線、定身絆線。** 機制同閃光絆線（4 次、2 條、10 格、失敗返還），觸發時改在觸發者腳下往下丟出震盪聲波彈／定身球；佔點為中階（+12%）、大逃殺特殊道具掉落表權重 6，AI 也會佈置。雷射線與節點顏色分別為紫、青。
- **絆線雷射外觀：** 三種絆線的雷射由扁平緞帶改為正長方體光束（截面 0.06×0.06 格，含兩端端蓋）；鉤索繩與毛線外觀不變。
- **翻爬／窺探手部（AP-12，重作）：** 翻爬＝雙手往前伸、按上牆頂後往下施力撐起；窺探＝雙手往前伸並撐在牆頂上。第一人稱改為直接繪製手臂模型（不再受第三人稱姿勢干擾），第三人稱與 Hitbox 手臂同步調整。

### 大逃殺以外的「窺探（Ledge Peek）」掛邊偵察（計畫書 AO，已測試通過）
- **分流：** `WallClimb.startServer`／`findClimbTarget`（大逃殺參賽者，完整翻爬不變）與 `findPeekTarget`／`startPeekServer`（其他人：大廳、訓練場、團隊死鬥、佔點、槍王之王等；大逃殺進行中的參賽者與已淘汰者、創造模式不套用）。牆高、距離、±45° 面朝角度的偵測抽成 `detectLedge` 兩邊共用。
- **AO-01：** 貼著牆面（離面 0.31 格）懸掛，眼睛高出牆頂 0.30 格，牆頂上方要有 1 格空間；5 tick 平滑就位，最多 100 tick，鬆手後 15 tick 內不能再掛。受擊擊退取消、客戶端每 tick 固定位置。第一人稱不畫手與物品，沒有文字提示；第三人稱用翻爬扣牆緣的固定姿勢（Hitbox 同步），可自由轉頭。
- **AO-02：** 只認新按下的鍵：空白／W → 垂直掉落（`WallClimbPacket.drop()`）；S／A／D → 跟翻爬取消完全同一段推力與 12 tick +100% 移速（衝刺到期規則改成大逃殺以外也能用）。
- **AO-03：** 狀態沿用翻爬表，`ActionLock` 擋開槍、攻擊、使用物品（含投擲物）、特殊道具；`DiveLock` 同時涵蓋窺探，沿用計畫書 AN 的開鏡／客戶端開火／近戰攔截。解除當 tick 恢復，不重播切槍動畫。窺探中不能趴下。
- **清理：** 死亡、重生、換維度、切遊戲模式、登出、被傳送（偏離 1 格以上）、倒地、對局開始或重置時清掉。封包格式與網路版本不變。

### 飛撲滯空期間禁止開槍、收鏡、鎖非投擲道具（計畫書 AN，已測試通過）
- **唯一狀態源：** 新增 `core/DiveLock.locked(entity)`：伺服器查 `ProneManager.isMidairDiving`（AM-01 的飛撲旗標），客戶端查同步下來的 `ClientDiveData.diving()`；沒有另外的計時器。落地／入水／攀爬／載具是即時判斷，當 tick 解禁。原地跳趴不受限。
- **進入飛撲當下：** 收鏡、取消換彈、中斷非投擲道具的讀條（`ProneManager.tryStartDive`；客戶端 `ClientDive`）。
- **開火／換彈／槍托：** `GunCompat` 阻擋器加上 `DiveLock`，`TaczGunAdapter` 多掛 `GunFireEvent`（連發後續子彈）；客戶端 `TaczDiveClientShootMixin` 在 TACZ `LocalPlayerShoot.shoot／chargeShoot` 最前面擋（沒有空槍音效、動畫、後座力）。
- **開鏡：** `TaczDiveClientAimMixin`、`TaczDiveAimMixin`（伺服器）擋 `aim(true)`；`ClientGunAim` 每 tick 收鏡，落地時還按著開鏡鍵就當 tick 開鏡。按住開火鍵（含半自動）落地當 tick 擊發。
- **道具與近戰：** `DiveLock` 事件擋非投擲道具的使用與讀條、拿道具點方塊、左鍵攻擊／挖掘；特殊道具欄整個擋（`SpecialUse.onKey`，含無人機引爆、傳送珠、擊退盾衝撞）；lrtactical 近戰用 `LrDiveMeleeMixin`／`LrDiveClientMeleeMixin`。`provinggrounds:throwable` 標籤（lrtactical:throwable）放行。
- **AI：** `TaczBot` 的開火／開鏡／換彈、`LrBot.swing`、`AiSupport` 三個開始打藥入口在飛撲中直接拒絕。
- **遙測：** `JUMP_PRONE_DIVE_PEEK` 的 `spottedAndFired` 3 秒窗口改從落地起算。

### 移動方向飛撲 3.0x 與 2.0x 重力（計畫書 AM，已測試通過；取代 AH-01 的數值與方向）
- **順帶修掉 AH-01 的缺陷：** 伺服器端玩家的 `getDeltaMovement()` 不反映客戶端移動，AH 版幾乎都落到「沿視角、基準 0.1」的分支（這就是飛撲朝準星的原因）。現在移動資訊由客戶端回報，玩家的移動規則也改由客戶端套用。
- **分支：** `ProneManager.tryStartDive`：有水平移動（水平速度 > 0.05、方向鍵輸入或起跳時在移動；AI 用速度或指定的移動方向）→ 飛撲：鎖定世界方向、水平＝基準×3.0（基準＝當下水平速度，限制在 0.2158～0.40 格/tick）、可自由轉頭。原地垂直起跳 → 非飛撲：不鎖向，額外再給一份原版空中加速度（2.0x 操控；`xxa/zza×0.02`，趴姿輸入本來就是 0.3 倍）。兩者每 tick 多 -0.08 垂直速度（2.0x 重力）；落地／入水／攀爬／載具當 tick 停止。
- **套用位置：** 玩家＝新封包 `DiveStatePacket`（註冊在最後）→ `ui/ClientDive` 逐 tick 套用（移除原本每 tick 的動量封包）；AI＝`ProneManager.applyAirPhysics`。`ProneTogglePacket` 增加 `moving／dx／dz／speed` 欄位。
- **伺服器速度上限：** 專案沒有自訂移動校驗；3.0x（最大約 1.2 格/tick）遠低於原版「moved too quickly」門檻（100 格²），所以沒有改白名單。
- **AM-03：** 轉角跳趴前方立足地面檢查拉出點起 1、2、3.5 格，不足改跳拉；撤退飛撲查 1.5／2.5／3.5 格；兩者都用 `ProneManager.setMoveIntent` 指定飛撲方向。AI 穿孔洞（AE-04）跳趴完全不套本規則。

### AI 圈外跑圈優先、防卡頓、撤退掩護、遙測 V2（計畫書 AL，已測試通過）
- **AL-01：** `AiBrain.zoneRunUrgent()`：圈外（或圈正在收、跑到下一圈＋4 秒打藥超過收縮倒數），血量 < 跑圈預計損血（距離＋2 格 ÷ 5 格/秒 × 每秒圈傷）＋4 → 中斷打藥、`doZoneRun` 最高優先全速跑圈；`AiSupport.startHealing／startZonePriorityHeal／startHealHere／tickHealing` 同步禁止原地讀條。沒有做「邊跑邊用瞬發補品」：專案醫療品都有讀條時間。
- **AL-02：** `AiNavigator.corridorAim`：樓梯／半磚／門框路段，若目標點只有一側有牆，往空側偏 0.35 格；`AiBrain.microUnstick`：移動中連續 10 tick 水平位移 < 0.15 格（排除架點、讀條、使用物品、開箱、趴下、翻爬）→ 小跳＋垂直側移 0.35 格，冷卻 20 tick。
- **AL-03：** 仲裁器首次切入 `RETREAT` 時呼叫 `AiBrain.onRetreatStart`：先丟煙（`combat.throwSmoke`，80 tick 內不重複）；丟不了且敵人 25 格內可見、可趴（AH-02）、頭頂與前方 1.5／3 格安全 → 朝掩體（沒掩體就遠離敵人）跳起、1～3 tick 空中趴下觸發 AH-01 飛撲。
- **AL-04 遙測 V2（`AiMatchStatsTracker`，只在記憶體累加、對局結束寫入 JSON、新局清零）：** `retreatHealBreakdown` 增 `diedByZoneDamage`／`diedInCoverSplashOrWallbang`／`diedNoCoverFound`；新增 `deathCauses`、`peekStats`（五種身法 triggers／spottedAndFired／killsWithin3s／deathsWithin3s＋midairDiveTriggers）、`combatMetricsV2`、`squadAndGearMetrics`。
  - 定義限制：「掩體內被炸／穿射」＝爆炸或燃燒傷害，或倒地時正在有遮蔽讀條階段（木柵欄穿射無法單獨辨識）；碎甲＝耐久已用 ≥80% 的防具突然從身上消失（只算 AI）；`flankedWithoutAlertCount`＝扇區警戒中、5 秒沒挨打、被 >60° 側後方打到；`sectorWatchActiveTicks` 以每隻 AI tick 累加。

### AI 轉角拉出新增「拉出後蹲下」與五向權重（計畫書 AK，已測試通過）
- `AiCornerPeek` 新增 `PEEK_THEN_CROUCH`：露頭取得視線（或抵達露身點）瞬間蹲下 30～50 tick（`wantsCrouch()`，由 `AiBrain` 套蹲下時併入），目標消滅／失去視線超過 5 tick／AI 死亡就提早解除；不走 ProneManager，不受 AH-02 冷卻。
- 權重（直接／跳拉／蹲下／趴下／跳趴）：惡夢、強 近中距 20×5，遠距 45/10/25/15/5；中 近中距 45/10/25/15/5，遠距 65/5/20/10/0；弱 100% 直接。
- 降級鏈：跳類被頭頂 1 格或前方 2 格立足地擋住、趴下類被 AH-02 冷卻擋住 → 優先降成蹲下（前方有立足地才行，否則直接拉出）；跳趴只有冷卻擋住時降成跳拉。
- 與計畫書不同：計畫書「蹲下需前方 2 格立足地」沿用同一個地面檢查；蹲下型沒有另外的頭頂檢查。

### 蹲下鍵不觸發趴下／趴下按蹲下切蹲下（計畫書 AJ，已測試通過）
- **AJ-01：** 全專案搜尋（`keyShift`／`isShiftKeyDown`／連按、雙擊、tap 計時欄位）沒有任何「連按蹲下→趴下」的程式或殘留計時器，趴下只來自獨立趴下鍵（`ClientModEvents.PRONE` → `ProneTogglePacket`）、AH-01 空中趴下與 AI 狀態機，所以**沒有東西可移除、沒有改動**；蹲下鍵本來就只有原版站立⇄蹲下。若實機仍會連按變趴下，請回報按鍵設定（可能是別的模組）。
- **AJ-02：** `ProneTogglePacket` 新增 `toCrouch` 欄位（獨立趴下鍵仍是 `false`）；客戶端 `ClientForgeEvents` 在「趴著、在地面、蹲下鍵剛按下」時送 `toCrouch=true`（250ms 節流）。伺服器 `ProneManager.toggle(p, true)`：沒趴著直接忽略（蹲下鍵不會讓人趴下）；走 AH-02 同一套起身閘門（落地、起身冷卻）；頭頂要有蹲下姿態 1.5 格淨空（`hasRoomFor(p, CROUCHING)`），否則提示「上方空間不足，無法切換為蹲下」；通過後解除趴下並進入 AH-02 第二段（站穩才起算再趴下冷卻）。蹲下鍵若還按著就是原版蹲下姿態，放開恢復站立。

### AI 轉角橫向側移拉出與四種身法（計畫書 AI，已測試通過）
- 新增 `modes/br/ai/AiCornerPeek`（仲裁器 `search` 階段，排在聽聲預瞄 `AiPro.corner` 之前）：看不到敵人但 25 格內有情報（親眼 80 tick 內、隊友分享、近距聲音 40 tick 內）、AI 不殘血（≥40%）、不用藥／換彈、有槍時，向左或右 1.5／2.25／3.0 格找得到對敵視線的拉出點（路徑掃描無碰撞、腳下有立足面、非岩漿、`zoneSafe`），全程 `snapLook` 面朝敵人胸頭高度、垂直視線橫移；取得視線時仲裁器自然交給交戰模組開火。
- 四種身法：直接拉出／跳拉（距拉出點 0.4～1.0 格起跳）／拉出後趴下（抵達露身點或取得視線瞬間趴）／跳趴拉出（離地 1～2 tick 內空中趴下，沿橫移方向吃 AH-01 的 +100% 飛撲）。趴下一律走 `ProneManager.toggle`，AH-02 冷卻同一套。
- 權重：惡夢／強 近中距（≤15）25/25/25/25、遠距 55/15/25/5；中 近中 55/20/20/5、遠 75/5/20/0；弱 100% 直接拉出。降級：`ProneManager.canProneNow` 為否→不趴；頭頂不足 1 格或拉出點前 2 格無立足面→改直接拉出。每次拉出後 40～60 tick 冷卻。
- 趴下壓制由 `AiBrain` 套用姿勢時併入 `peek.wantsProne()`（持續 40 tick）。

### 空中跳躍趴下飛撲加速與兩段式起臥冷卻（計畫書 AH，已測試通過）
- **AH-01 飛撲：** `core/ProneManager.tryStartDive`：站立／蹲下起跳、在空中按趴下的當下，記下當前水平移動方向（沒有水平速度就取視角朝向、基準速度 0.1），水平速度 ×2（+100%），之後每 tick 在 `ProneManager.tick` 重設水平速度維持（保留 Y 軸重力），落地／入水／攀爬／上載具／站起當 tick 終止、不加滑行。已趴地起跳（`GROUND_PRONE`）、飛行、鞘翅、攀爬、水中不觸發；與其他水平加速取較大值（不相乘）。玩家額外送 `ClientboundSetEntityMotionPacket` 同步客戶端，AI（`AiPlayer`）直接改伺服器動量。AI 穿孔洞跳趴（AE-04）用 `ProneManager.suppressDive` 排除。
- **AH-02 兩段式冷卻：** 同一個 `ProneManager.toggle`（玩家按鍵與 AI 共用）：(1) 趴下中必須接觸地面（或水中／梯子）才能站起；空中進入趴下時 `AIR_PRONE` 凍結起身冷卻，落地當 tick 才開始倒數；(2) 站起後進入 `STANDING_UP`，姿勢恢復站立（STANDING／蹲下）才開始倒數再趴下冷卻（`REPRONE_AT`），站穩前不能再趴下，逾時 3 秒保險放行。死亡、旁觀、登出、`clear()`（對局開始／結束）同 tick 清空全部旗標。
- 冷卻秒數沿用既有 `prone.cooldown_seconds_v2`（預設 0.5 秒＝10 tick），與計畫書預設 15 tick 不同。

### 槍王之王投擲物階段
- `arena/gk.json` 的「投擲物」分類移除燃燒瓶，只留爆炸類（M67、RGN、M24、M24 子母彈）。
- 開局清地板物品：原本只以紅藍重生點為中心清，現在另外涵蓋所有槍王重生點周圍 80×40×80 範圍（`GkMode.clearGkFloorItems`，已測試通過）。

### 防具耐久 ×0.4、煙霧盤點、滿包卸配件、AI 四面八方警戒（計畫書 AG，已測試通過）
- **AG-01 防具耐久：** `ItemStackMixin.getMaxDamage`（原本就有全域倍率 `armor_durability_multiplier`，預設 2.0）新增「大逃殺進行中」分支：伺服器用 `BattleRoyaleMode.isRunning()`、客戶端用同步下來的 `ClientBRState.active()`（兩邊都是「對局階段不是閒置」），防具最大耐久改為 `max(1, round(原版耐久 × armor_durability_multiplier × 0.4))`（現行耐久＝原版×全域倍率，預設 2.0，再 ×0.4；**修訂 7841802 原本取代倍率的做法**；非大逃殺維持原本倍率）；護甲修復包的 +25% 仍疊在後面。涵蓋所有 `ArmorItem`（頭、胸、腿、腳，含擴充模組的防具）。
- **AG-02 lrtactical 煙霧（修訂，查到根因並修復）：** 玩家與 AI 手上的煙幕彈本來就是 lrtactical 真物品（`lrtactical:throwable{ThrowableId:"lrtactical:smoke_grenade"}`），沒有問題。壞的是**特殊道具煙幕（`SpecialWorld.addSmoke` → `PlanGSpecials.spawnLrGrenade`）**：0.44.0 的 cb14e9c 寫成 `ForgeRegistries.ITEMS.getValue("lrtactical:smoke_grenade")`，但 lrtactical 0.4.3 的物品註冊表只有 `lrtactical:throwable`／`consumable`／`melee` 等（用 javap 查 `ModItems` 確認），沒有 smoke_grenade 這個物品 → 查到空氣 → 函式回傳 false → 一律退回我們自製的 `ZoneFx` 圓柱煙（`SOLID_CYL`），所以看到的不是 lrtactical 煙霧。沒有任何 Mixin／事件監聽器攔截 lrtactical 煙霧（`provinggrounds.mixins.json` 沒有目標 lrtactical 煙霧的項目；`SmokeTweaks` 只調引信與壽命）。修法：改成建 `lrtactical:throwable` 物品並寫入 `ThrowableId`，優先反射呼叫 lrtactical 自己的 `IThrowable.of(stack).getThrowableIndex(stack).createEntity(stack, thrower)`（帶入引信 10 tick、壽命 400 等資料），沒有投擲者或失敗才用 `SmokeGrenadeEntity` 實體類型＋`setItem`。同一個 bug 也影響絆線閃光彈（`flash_grenade`），一併修好。無版本／渲染卡點；但客戶端若有 EntityCulling／Embeddium 之類改動粒子或實體顯示的模組，仍需實測確認 `smoke_cloud` 粒子正常（已測試通過）。
- **AG-03 滿包卸配件：** 新增 `mixin/AttachmentUnloadDropMixin`（`@Pseudo`，目標 TACZ `ClientMessageUnloadAttachment`）：把伺服器端處理卸除時的 `Inventory.add(配件)` 換成「放得進就放；放不進就把剩下的配件生成在玩家腳下（Y+0.1、水平速度 0、`setPickUpDelay(15)`），仍回報成功讓 TACZ 把配件從槍上拆掉」。配件不會被吞也不會複製（拆槍動作在 add 之後）。
- **AG-04 AI 四面八方警戒：** `TeamBlackboard` 新增警戒扇區分配（`noteWatching/noteEngaged/sectorYaw`）：同隊至少 2 名「警戒中且沒交戰」的存活 AI，依 UUID 排序、依警戒人數 N（N≥2）動態均分 `360°/N` 扇區（2 人 0／180、3 人 0／120／240、4 人 0／90／180／270），基準軸＝警戒隊員中心指向最近交火點→隊友通報點→下一個圈中心（都沒有就 0）。`AiBrain.sectorWatch`（在 `apply()` 一開始）讓每人看自己的扇區，並在中心 ±35° 內每 25～45 tick 換一次微調角；任何隊員看到敵人、被打或收到通報就 `noteEngaged`，之後 60 tick 內不分散。有扇區時不再做原本的左右 45° 擺頭。

### 大逃殺第 2 圈縮圈起 AI 保底彈藥（計畫書 AF，已測試通過）
- **生效窗口：** `BattleRoyaleMode.aiAmmoFloorActive()`：對局進行中且圈已縮完 1 階段並正在縮第 2 階段（`completedStages()==1 && isShrinking()`），或已縮完 2 階段以上（0 起算的階段索引 1 ＝ 計畫書的「第 2 圈」）；第 1 圈、第 2 圈縮圈前、對局結束（`circle` 清空）都不生效。只在大逃殺有 AI，其他模式沒有。
- **發放：** `AiAmmoManager.guaranteeFloor`（`AiBrain.tick` 每 tick 呼叫、內部每 20 tick 巡一次；手上槍空膛時每 5 tick）：快捷欄每把 tacz 槍，用 `AmmoCategories.fullStackFor`（沿用既有的槍→彈藥 ID 與堆疊上限查詢，新增整組版本）取得該口徑一整組；整個背包同口徑備彈（`AiItems.reserve`，不含槍膛）不到一組就直接給一整組。同口徑多把槍只給一次；查不到口徑的槍略過。
- **滿格：** `HotbarRules.insert` 先合併／放空格，放不下才丟一個非關鍵雜物（保留槍、任何彈藥、補品、投擲物、近戰、背包、特殊物品、盾）再放，還是放不下就掉在腳下（不吞掉）。
- **和既有邏輯共存：** 只加不減，搜箱、撿墓碑彈藥、隊友均分（U-03）都沒動。`AiAmmoManager.cap`（備彈上限）在生效窗口內把快捷欄所有槍的口徑都納入、上限至少兩組，避免保底給的子彈被「超額／用不到」清理立刻丟掉。

### 木柵欄穿透、無實體墓碑、補品限定互動鍵、AI 跳趴與炸牆（計畫書 AE，已測試通過）
- **AE-01 木柵欄子彈穿透：** 子彈是否被方塊擋住由 TACZ 的方塊標籤 `tacz:bullet_ignore` 決定（命中就直接穿過，傷害不衰減）。我們槍械包 `immersive_ballistic` 的這個標籤（`replace:true`）加入 `#minecraft:wooden_fences` 與 `#minecraft:fence_gates`（伺服器與兩個 Prism 客戶端實例的檔案，不在 git 裡）；鐵欄杆原本就在清單（2026-11-25 使用者決定），地獄磚柵欄與石牆沒加。AI 視線：`BlockLedger.isBulletPassable`（同樣兩個標籤）由 `AiSenses.canSee`（`AiVisibilityHelper` 也走這支）一併放行。
- **AE-02 墓碑：** `TombstoneBlock.getCollisionShape` 改為空（玩家、AI、投擲物與子彈直接穿過；互動外框 `getShape` 保留，開啟與重力掉落、爆炸免疫照舊）。`Tombstones.findSpot` 防重疊：先照舊往上找 8 格（但不疊在既有墓碑上），否則以死亡點為中心螺旋搜尋半徑 1～5 格（由近到遠），每個水平位置依序試同高、上 1、下 1，取第一個「空氣／可取代、沒有墓碑、下方有支撐」的位置。客戶端改由新增的 `ui/TombstoneRenderer`（方塊實體渲染器，`getRenderShape = ENTITYBLOCK_ANIMATED`）畫：準星指著或眼睛／腳離中心 ≤ 2.5 格時不透明度 0.30，否則 1.00。
- **AE-03 補品限定互動鍵：** `InteractEvents.block` 把「主手拿補品（`HotbarRules.Kind.HEALING`）」和「拿槍」同樣處理：右鍵不和方塊／實體互動（取消後結果 PASS，原版接著走使用物品＝打藥讀條），開門、開箱、開墓碑要按專案互動鍵（`ClientInteract.INTERACT`，預設 F；與拿槍時同一條 `InteractKeyPacket` 路徑）。空手、拿刀、拿投擲物不受影響。
- **AE-04 AI：** ① 1x1 孔洞：`AiPathfinder` 允許從站立格跳進「離地 1 格、目的格需趴下」的格子；`AiNavigator.holeJumpProne` 先站著起跳，身體升到入口高度（差 ≤ 0.3 格）才切趴下並給前向推力，穿出後由原姿勢規則站起（`ProneManager` 檢查頭頂淨空）；`AiBrain` 的低天花板禁跳規則對這一步放行。② 炸牆：`AiBreach.wallBang`（沿用爆破脫困的牆體搜尋、投擲與退避流程）——敵人線索在 3～12 格、這 tick 看不到、中間隔著 1～2 格可破壞薄牆、手上有爆破手榴彈、`BlockProtection` 允許投擲物炸方塊時，經 `AiReactionHelper` 新通道 `WALL_BREACH` 的難度反應時間後朝牆腳投雷，之後走既有退開躲爆，牆炸開後由原追擊路線穿過。

### AI 自主開停火與掩體後壓制（計畫書 AD，已測試通過）
- **AD-01 移除固定開火上限（`AiCombat`）：** ① `fire()` 裡「30 格以上步槍／精準射手／衝鋒槍／機槍每 3～5 發強制停 6～9 tick」的遠距點射（`burst/burstLimit`）整段移除；② 掩體探頭的固定連射時限（`AiConfig.peekBurstTicks` + 隨機 8，約 1.2～1.6 秒）不再在「仍在交火」時強制縮回，只有打空、換彈或敵人已經 2 tick 沒看到才縮回；③ 舊的「遠距敵人縮回後補 2～3 發」（`suppressLeftover`）移除。保留的只有技術性停頓（拔槍、射擊失敗重試）與首發反應時間（`AiReactionHelper`）。
- **掩體後短暫壓制（`suppressiveTail`）：** 剛才還在交火的敵人整個縮回掩體（`c.visible=false`）後，朝最後可見部位（含重力補償）再壓 10～20 tick（每次最後看到抽一次長度）：彈匣 > 25%、沒換彈、不是火箭筒、射線沒有隊友才壓；期間敵人再探出就由 `fight()` 接手（AC 偏好部位 0 tick 轉移）。共享情報與粗略位置的線索不壓制。目標切換或 `abort()` 重置計時。
- **AD-02 壓槍盤點：** AI 專案內沒有任何另外的壓槍補償。TACZ 的 `LivingEntityShoot.shoot(pitch, yaw, ts)` 在伺服器端直接用傳入的俯仰／偏航發射，後座力是客戶端相機效果，不會累積到 AI 的朝向；而 `fire()` 每 tick 都重新計算瞄準角（`leadPoint` → 俯仰），等於逐 tick 閉環回正。因此不新增第二套壓槍補償，長連射的穩定性待實測。

### AI 偏好部位無延遲動態轉移（計畫書 AC，已測試通過）
- `AiVisibilityHelper.findFirstVisibleHitboxPoint` 改為「偏好部位優先」：每隻 AI 對每個目標有本次交戰的偏好（惡夢固定頭部中心；強／中／弱依各自爆頭率抽頭或胸口，交戰中固定，斷線超過 60 tick 才重抽），每 tick 依序檢查偏好部位 → 另一個（胸口／頭）→ 腳踝 → 其餘 6 點。偏好部位一探出，當 tick 回傳值就換成它；縮回就退到次優，整個過程不經過任何反應時間倒數（首發反應時間綁在 `Contact.since`，不受瞄準點切換影響）。
- `AiCombat.tierAim` 不再另外抽「頭／身體／腳」並縮放高度（以前身體／腳是用頭的位置縮放出來的點，可能沒檢查可見度），直接用 helper 已驗證可見的點；移除 `aimPart` 相關欄位。長距離頭部下壓改只看 `aimHead`。
- 取捨：原本「抽到腳」的機率改為打胸口（計畫書偏好只有頭／胸口兩種）。

### 非管理員直入模式、AI 局部露出鎖定、附身第一人稱修復（計畫書 AB，已測試通過）
- **AB-01：** 非管理員（`isOp=false`）在大廳按「開始遊戲」直接進入伺服器目前模式的頁面，不再先看模式選擇；該頁的返回鍵回到首頁。管理員行為不變。
- **AB-02：** 新增 `AiVisibilityHelper`：頭、胸、腳踝三點先測，都被擋才補測腹、雙肩、雙膝、雙腳踝共 9 點，依碰撞箱高度寬度取點（相容 30 倍／1 倍／30 倍／大頭）；任何部位露出就視為可見並鎖定，瞄準點用露出的那一點（非頭部時不做爆頭預判與頭部下壓）。看不見的結果快取 5 tick。可擊碎玻璃（`BlockLedger.isMeleeBreakable`）視為可穿透視線。開火仍受 `AiReactionHelper` 的遇敵反應時間限制。移除原本「只露部分身體」的 0.6 警覺懲罰。
- **AB-03：** 附身第一人稱：手持物代理改成差異式（內容沒變不再每 tick 重設，主副手高度不再上下抖動）；第一人稱手臂改畫被附身目標的皮膚（`PlayerSkinMixin`）；`SyncPossessedTargetPacket` 結尾追加 `aiming／aimingProgress／reloading`（伺服器端用 `GunCompat.aimProgress` 與新增的 `isReloading` 反射），客戶端每 tick 補間並用 `ViewportEvent.ComputeFov` 依進度縮小視角（最多 -35%）。結束附身、切換目標、死亡、對局結束時清空進度並還原背包。封包格式有變，網路版本維持 44（開發版需伺服器與客戶端同批更新）。

### AI 即時戰術決策反應時間統一階梯（計畫書 AA，已測試通過）
- 新增 `AiReactionHelper`（`modes/br/ai`）：全系統唯一的反應時間入口。四檔：惡夢 0～1、強 15～20、中 30～35、弱 45～50 tick；八個獨立通道（遇敵開火、遠距狙擊、破玻璃、倒地通報、受擊轉向、手榴彈閃避、切換目標、保命道具），每通道非重置倒數：刺激第一次出現才抽樣，連續受擊或每 tick 重複偵測不會歸零，刺激消失（或 10 tick 沒人再呼叫）才回閒置。
- 已接入：首發開火（`AiCombat.firstShotDelay`，`AiDifficultyResolver.Tier` 的數值改引用這裡）、受擊轉向（`AiCombat.investigateAlert`）、手榴彈閃避（`AiHearing.tickEvade`）、切換目標（`AiCombat.chooseTarget`）、保命道具（`AiSupport.trigger`：雪牆、煙幕、水泥、反彈護盾與保命／掩體類）、遠距狙擊應變（`AiAntiSniper`）、破玻璃（`AiBrain.breakGlass`）、倒地通報決策（`AiRescue.tick` 的 `decide` 之前）。
- 維持 0 tick 的安全例外：毒圈撤離、卡牆脫困、縮小化結束防窒息推擠、倒地救援讀條本身。

### 版本號
- 模組版本與顯示字串改為 0.44.0；網路版本維持 44。

### 槍械擊殺時間（無甲、100 血、打身體）
- 突擊步槍與射手步槍改為約 1.5 秒打死、衝鋒槍約 1.3 秒、輕機槍約 1.55 秒（原本都是 2.2 秒，所以比之前快）。例：射速 710 的步槍每發 5.6、18 發；射速 810 的衝鋒槍每發 5.6、18 發。
- 彈匣太小的幾把會更快：SKS 約 1.1 秒、Vector 約 0.95 秒、SPR-15 約 1.2 秒（一個彈匣一定打得死一個人）。
- 維持原本數值：栓動與半自動狙擊槍（含爆頭 2.4 倍）、手槍、霰彈槍每發傷害、爆破武器。
- 霰彈槍全額傷害距離由 10 格改為 8 格。
- 槍的物品提示新增「實際傷害」兩行（身體、爆頭、無甲幾發）；槍械模組原本的數值欄仍是槍包原始值。
- AI 掩體探頭一次連射改為 1.2～1.6 秒。
- 新設定在 [weapons.balance]（各類目標時間、整體倍率、白名單、狙擊爆頭上限、霰彈全額距離）。

### AI 安全救援
- 救人前先檢查：沒有任何已知敵人看得到倒地位置，而且 3.5 格內有掩體或煙擋住威脅方向（或倒地者回報已完全隱蔽）才過去。
- 倒在開闊處時，由身上有煙幕彈的人先丟煙，煙擋住視線後才讓一人進去扶；沒煙又沒掩體就先打或撤，等倒地者爬進掩體。
- 防下水餃：救援者在趕路或讀條時被打倒，周圍 12 格列為救援禁區 15 秒（威脅清掉或被煙蓋住提早解除）。
- 全隊同一時間只有一人救援（血多、離得近、沒在包抄的優先）；大隊伍最多 2 人留在旁邊掩護。18 格內看得到敵人時先打再救。
- 救援相關的 AI 血量低又沒藥時不逃跑，就地架槍。
- 倒地 AI 爬到身體完全被擋住的位置才停，被繞側翼會再換點。
- 監控器多一列 `[救援判定]`／`[救援鎖定]`／`[倒地狀態]`；新設定在 [battle_royale.ai] revive_*。

### AI 邊界防護與微調
- 假掩體過濾：半磚、樓梯、柵欄、矮牆、活板門、門、樹葉、玻璃、鐵欄杆不再算掩體；要兩格高的完整實心方塊（用在救援檢查、倒地爬行、孤狼空地判斷、掩體對槍找點）。
- 貼臉解鎖：8 格內突然出現看得到的敵人、或敵人瞬間繞到背後，AI 立刻解除戰鬥狀態鎖定反打（0.5 秒內不重複觸發；撤退中不打斷）。
- 救援看煙更嚴格：煙要引爆展開完成、還能維持 5 秒以上、且以實際半徑的 85% 計算，才算擋住視線。
- 新設定在 [battle_royale.ai]（cqc_*、revive_smoke_*）。

### AI 戰術除錯分析儀與統計
- 新管理員道具「AI 戰術除錯分析儀」（創造模式 Proving Grounds 分頁）：右鍵看全場 AI 統計、對 AI 右鍵看單隻診斷、蹲下右鍵切換開關、蹲下左鍵匯出 JSON 戰報並歸零。
- 統計狀態時間占比、切換頻率、擊殺死亡與死亡時狀態、卡住脫困、救援成功／中斷／放棄原因；對局結束自動匯出到伺服器 logs/provinggrounds/ai_stats/。
- 新開關在 [battle_royale.ai]：enableMicroOverlays、enableCqcLockBreak、enableSafeRevive、autoExportStatsJson。

### AI 邏輯錯誤修正（批次 2）
- 兩名敵人距離相近時不再反覆換目標：近距敵人記住 1.5 秒，換目標要新敵人近 2 格以上。
- 掩體裡躲藏或探頭時，近身繞圈與閃身不再把 AI 推出掩體，只原地瞬蹲。
- 警戒架角只架槍掃視、不自動追人；追擊搜剿改由進攻狀態執行。掩體對槍會先找 14 格內掩體並衝進去再開火，找不到時監控器顯示 OPEN_FIELD_STRAFE 並往較遠掩體靠。
- 煙幕已蓋住倒地隊友時，旁邊的半磚、矮牆不再讓 AI 誤判成沒掩護。

### AI 分級掩體、敵情記憶與封煙救援（批次 3）
- 掩體分三級：全身掩體（兩格高實心）、蹲姿掩體（照視線幾何判定，蹲著時平地約需一格半高；倒地者一格高即可）、僅遮視線。躲在矮掩體後打藥、拉人時會強制蹲下。打藥與撤退找掩體也套用同一套判定。
- 小隊共享敵情表：看到、聽到槍聲、受擊、隊友被打倒都會記下大概位置，保留約 18 秒、信心值逐漸下降。救人前檢查所有約 14 秒內的敵情，敵人躲起來幾秒不再讓 AI 直接衝出馬路。
- 掩護煙丟在倒地隊友往威脅方向 1.5 格、投擲初速降低；煙要真的罩住人才進場，丟歪可補一顆。
- 新設定在 [battle_royale.ai]（cover_*、intel_*、revive_smoke_*）。

### AI 跳傘分流（C-2）
- 所有 AI 小隊共用落點登記表：選定的落點別隊 160 格內不能再選；全被占滿才挑離別隊最遠的房區。
- 優先挑航線兩側 60～140 格、離飛機 180 格內的房區，飛到離落點最近處才跳，各隊跳機錯開。
- 遠處全速滑翔，進到落點 25 格內收傘快速下降。取消原本依其他玩家降落傘改道的行為。
- 新設定在 [battle_royale.ai] drop_*。

### AI 優勢壓上、角色分工與救援路徑（批次 4）
- 看到或近距聽到敵人倒地、打藥、換彈，或人數占優且全隊血量夠時，全隊 5 秒內集體壓上；交戰中指揮官也持續更新大方向。
- 交戰時分配突擊包抄、火力壓制、救援後衛角色（鎖定 5 秒）；隊友中彈時壓制手朝同方向開火；隊友太近會側向分開；正門有人時改走窗戶。
- 兩人以上撤退時往同一個背離敵人的掩體撤。
- 救援會先檢查走過去的路，長段暴露就先丟煙或等待；讀條中煙快散或敵人看得到時主動中斷；倒地者剩 5 秒時放寬條件搶救。
- 新設定在 [battle_royale.ai]（advantage_*、role_lock_ticks、squad_spacing_distance、revive_*）。

### 墓碑
- 墓碑不會被任何爆炸摧毀，爆炸也炸不掉墓碑正下方那一格（墓碑不會掉進炸出來的洞）。

### 物資箱
- 低、中、高階箱主要物品抽取次數 2～7 改為 2～8；空投箱的投擲物 1～2 改為 1～3。
- 背包權重 +25%（空箱權重不變，實際出現率約多一成半）；各種瞄準鏡權重 +25%（相對其他配件的出現率約多一成七）。

### AI 戰鬥重構
- 感官（看到人、槍聲、消音冷槍、子彈掠過、受擊、腳步聲）統一彙整成一份威脅情報，分「精準目標」與「懷疑區域」，附 0～100 威脅等級並分享給小隊。
- 戰鬥時只會處於 4 個狀態之一：撤退打藥、掩體對槍、進攻、警戒架角；切換後至少維持約 1.5～2 秒，只有重創、血量跌破 45%、沒槍被貼臉可以打斷。
- 撤退打法：假撤退反殺、往左丟煙往右撤、健康隊友殿後 2 秒再跟上。
- 對槍打法：3.5～4 秒或被打中換一側探頭、兩人角度太近時一人橫移、35 格外 3～5 發點射並對剛縮回的敵人補 2～3 發。
- 進攻打法：一人上高處俯射（立體夾擊）、閃震彈破點後切刀衝房、煙牆推進、沉默摸背倒數集火、正門被架住時破窗進屋。
- 身體微操：撤退蛇行、換彈蛇行或蹲低、打空且敵人 15 格內正對時切副武器、8 格內弧形繞背加瞬蹲、閃身騙槍、依距離切遠近武器。
- 管理員監控器（`/pg debug ai`）多一列：`[主狀態] | [情報] | [微操]`。
- 新的伺服器設定在 [battle_royale.ai]（狀態鎖定時間、各打法權重、微操距離與機率）。
- 原本的「假攻誘敵」戰術移除。

### AI 受創懷疑區域與反制
- AI 挨打太多（單發 25、3 秒累計 30、或血量剩 50 以下）會推出「懷疑威脅區域」（沒消音半徑 12 格、有消音 22 格），不直接知道你的位置；依狀況背向撤退打藥、進掩體架那一區、或正面壓制並派隊友側翼包抄。15 格內開火或被親眼看到才精準鎖定。

### 空投箱保底戰利品
- 每個空投箱固定有 AI-2×4、CAR×2、Surv12×1、三級背包、一支高倍鏡、一把空投槍加 2～3 組子彈、全套鑽石甲（每件 25% 升級獄髓），另有一件配件與投擲物；數量與機率在 [battle_royale.airdrop]。

### 開局防卡頓、狙擊槍強化、孤狼與跳傘排程
- 大逃殺開局倒數時分批預熱航線與物資點區塊；倒數結束後分批登機（真人先、AI 後）；對局中關閉生物自然生成。
- 射手步槍／半自動狙擊身體傷害 +20%、爆頭倍率 2.4；栓動狙擊爆頭倍率 2.4。
- 孤狼 AI 在空地不再停下架槍，衝向最近的建築；兩側有遮蔽才架點。
- AI 小隊依航線時間表分段跳傘（10%～88%），落點互斥提高到 240 格（或地圖寬度 22%）。

### 大廳雙欄分隊、槍王之王玻璃復原
- 娛樂大逃殺大廳名單分成左「玩家分隊」、右「AI 分隊」；玩家可自己開新隊，管理員可建立多支 AI 隊、增減與拖移 AI。真人與 AI 不能混隊，單隊不限人數。
- 超過 4 人的 AI 隊分組落在相鄰建築，進攻時多的人留二線架槍。
- 槍王之王的玻璃打破後自動復原（有人站在那一格會晚點復原，結束時全部還原）；團隊死鬥改用同一個秒數設定（預設 15 秒）；手榴彈也能炸破對戰場地的玻璃。

### 舔包、掩體、視野與消音器
- 戰後只指派一人舔包、其他人外圍警戒，超時或走不到就解除。
- 倒地 AI 爬到身體完全被遮住的位置；被繞側翼會再換點。
- 小隊起跳錯開前後 3.5 秒。
- 子彈從身邊掠過會讓 AI 警覺；消音槍聲只在 20 格內聽得到，遠距消音冷槍不會讓 AI 立刻知道你在哪。
- AI 視野改成主視錐加餘光（共 150 度），發現敵人需要時間累積；8 格內、看到槍口火光立即發現。
- 小隊進攻戰術：雙線夾擊、投擲物破點、煙幕推進。

### AI 高分段戰術與規則衝突修復
- 靜步蹲走與對槍蹲射分開控制；開闊處交火每 0.2～0.35 秒蹲起並橫移。
- 瞄準加回移動提前量（含子彈飛行時間，變向有短暫延遲）與隨距離放大的小偏移。
- 掩體探頭改成一套動作：探出、連射 1.2～1.6 秒、縮回；單次掉血超過 25% 或護甲破掉立刻縮回。
- 聽聲預瞄轉角、倒地補殺或架屍等救援者、決賽圈忍耐不開火等勸架時機。
- 新設定都在伺服器設定 [battle_royale.ai]。

### 突襲應變、跳傘分散、場地規則
- AI 被打、16 格內看到敵人、14 格內槍聲時立刻放下搜刮；沒槍時搶槍、蛇行逃向掩體或貼身近戰。
- AI 小隊落點互斥加大到 96 格（逐步退到 64、48），優先挑離別隊最遠的房區；起跳時間拉開到前後 2.5 秒，開傘後避開同向的別隊。
- AI 靜步只在室內或牆後、10 格內有看不到的敵人時使用；孤狼與雙人會撤離轉點、提早進圈、狀態好時繞側翼。
- 修正槍王之王最後一殺伺服器崩潰（Index 9 out of bounds）。
- 訓練場打得中但不扣血、不吃負面效果；迷你死鬥照常扣血、死亡不掉落、立刻重生並拿回配裝。

### AI 防震盪與防死循環
- 搜刮建築、掉落物、物資箱、空投、高點與掩體一律先過安全區（內縮 3 格；下一圈快到時也要在下一圈內）；縮圈後落到圈外的舊目標作廢。
- 非戰鬥移動 3 秒沒有進展，目標列入 20 秒黑名單，改做次要的事。
- AI 切到一個行動後至少做 2 秒；只有被打中、敵人貼臉 6 格、毒圈逼近與保命反應能打斷。

### 大廳提示、跑酷方塊、偵測器、AI 微操
- 大廳左下角顯示「按下 [M] 打開選單」（跟著按鍵設定）；競技模式淘汰後在跑庫塔等結算期間隱藏提示、鎖住選單鍵。
- 加回跑酷方塊並重做：起點、檢查點、返回、終點四種，含排行榜；修正幽靈方塊與踩終點的問題。
- 偵測器：被偵測者整隊看不到任何方向箭頭，只收到「有隊友已被偵測」警告（6 種型號都會警告）。
- AI：敵人躲起來後架槍鎖住探頭點、換彈退掩體、同一側打 4 秒換邊；投擲物依真實物理解算彈道，躲超過 3 秒投擲逼走位（避開隊友）；貼臉打空立刻切副武器；5 格內腳步聲中斷開箱與整理；14 格內有敵人時蹲走摸近。

### 煙幕彈
- 丟出 0.5 秒冒煙，持續時間 +3 秒、半徑 +2 格（設定 [battle_royale.smoke_grenade]，所有模式）。
- AI 丟煙改為蹲下低拋，掩護點在自己或倒地隊友身邊的槍線上。

### AI 負面狀態與進屋搜刮
- AI 受閃光彈致盲、耳鳴、震盪暈眩、毒氣與燃燒影響，並有應急反應；監控器顯示狀態。
- 取消隔牆找箱子：AI 先走向建築入口，進屋後親眼看到物資箱才去開，搜完換下一棟。
- 路線離牆稍遠、貼牆時沿牆滑開。

### AI 倒地救援
- 倒地瞬間向小隊報點（攻擊方向與兇手位置），倒地者爬向掩體。
- 隊友先搜索清點、放煙或繞側翼，附近沒敵人且有遮蔽才指派一人扶起，其他人架槍掩護。

### AI 彈道修正
- 修正中遠距離子彈從頭上飛過：原本沒算到伺服器的全域彈速倍率，下墜補得太多；改為直接量實際射出子彈的初速、重力與阻力。
- 30 格以上改瞄上胸、站定點射。

### 指揮官大方向、空投與落點
- 指揮官改為只發布戰略大方向（房區發育、就地重整、推進安全區、關注交火區、撤離高危區、爭奪空投），隊員自主行動、不被打斷。
- 空投提前：第 1 階段縮圈結束起每個階段依機率投下（預設 65%，之後遞增），落點挑開闊處、落地持續冒煙。
- AI-2 急救包回血改為 20 HP（所有模式）。
- AI 小隊落點改為加權隨機並互相避開，跳機時間錯開。

### AI 小隊指揮官、圈邊與背包
- 兩人以上的小隊有一位指揮官發號施令（移動、集火、勸架、撤退、舔包、救援），隊員照指令行動；指揮官倒下會自動接任。監控器顯示編制與連線。
- 撤退、掩體與包抄點不會超出安全區（保留 2 格邊距）。
- 毒圈扣血不再打斷打藥；圈外血量低於 55% 會優先補血，被看著時先放煙。
- AI 每秒整理背包：丟掉不合口徑的子彈、淘汰裝備、超量藥品與投擲物、雜物；30 秒內不撿回自己丟的東西。合用子彈不再設上限。

### AI 存活模式、祭壇與空降
- 依站著的隊友人數切換戰術：滿編壓制、雙人協同、獨狼潛行；監控器顯示目前模式。
- 祭壇復活讀條期間站定鎖視角，不再被其他行為打斷；沒有武器彈藥時先搜刮再去。
- 看得到的敵人直接瞄頭部中心，不加移動提前量。
- 被打跑的區域列為熱區（預設 45 秒），搜刮、尋路、高點與祭壇都避開（新設定 danger_zone_cooldown_seconds）。
- 開傘後持續操控滑翔，落點擁擠時改道，同隊分散降在不同屋頂。
- 屋簷下退後起跳、翻上屋頂後往內踩實；爬不上的屋頂 3 秒後放棄。

### AI 分層架構與小隊戰術
- 交叉火力分工（正面壓制＋側翼包抄）、倒地救援先放煙、依距離換槍並裝倍鏡與擴容彈匣、轉角提前開火。
- AI 主循環改為戰略／戰術／執行三層，加入黑板鎖定時間、尋路排隊、走不到的目標暫時黑名單與 10 秒卡死看門狗。

### AI 聽覺與戰術
- AI 聽得到槍聲、爆炸、打藥、拉手榴彈、破窗開門翻爬與腳步聲（蹲走、趴行、靜走聽不到）；只知道大概位置。
- 落點避開人群、落地 15 秒速發育；滿裝滿血時會勸架；打完仗分工舔包與警戒。
- 殘血邊打邊退、補滿後換角度反打（新設定 [battle_royale.ai] kite_hp_threshold_ratio，預設 0.5）；被夾擊時放煙撤離。
- 中後期沿圈邊推進，決賽圈搶高地並在縮圈時用投擲物封路。

### AI 13 項更新
- 取消 AI 難度，全部用最強戰術；大廳改為直接設定 AI 人數。
- 小隊分物資：代拿裝備丟給隊友、分享箱子位置；AI 會撿地上更好的裝備、搜空投。
- AI 開箱比照玩家（4.5 格、無遮擋、準心對準）；視野 180 度、不再搖頭。
- 樓梯只能從正面入口與上方出口進出。
- 裝備齊全後搶制高點；毒圈跑不回去時原地打藥。
- 被封住時用手榴彈炸牆脫困，隊友可從外面爆破救援。
- 復活牌發光只有同隊存活隊友看得到。
- 觀戰附身按背包鍵查看目標物品（唯讀）。
- 管理員新道具「AI 行為除錯監控器」與指令 /pg debug ai。

### 地雷
- 所有地雷（偵查、一般、燃燒、震爆）的觸發半徑由 2 格增加為 3 格（設定 mine_trigger_radius_v2）；效果半徑不變。

### 大逃殺 AI（跳落、瞄準、移動）
- 沒有摔落傷害時，AI 會從任意高度直接跳下。
- 一律瞄準頭部中心（頭被擋住才打露出的部位）。
- 沒掩體時持續開火；血量低於 35% 有煙幕彈就丟煙補血，沒有就打到底。掩體探頭持續開火，打空時邊換彈邊撤回。
- 被矮處擋住會自動蹲下、趴下；門口對齊中心、先開門、不亂跳；室內打轉會找出口，必要時打破窗戶。
- 修正走路原地繞圈與武器欄快速切換（統一仲裁、1 秒切換冷卻）。
- 修正 AI 在旋轉樓梯掉下去又重爬的循環：樓梯與轉角逐格走中心、步行、不橫移、邊緣防踩空；中途摔落後 8 秒內避開那座樓梯。
- 卡點判定放寬：1.5 秒內都在 2 格範圍迂迴就換路線（原本 0.5 格；蹲、趴時仍用 0.5 格）。

### 大逃殺 AI 強化與修正
- 跨樓層找路：高度差權重提高，會先找樓梯、梯子或門再前往；卡住 1.5 秒自動換路。
- 樓梯走中央、順著樓梯方向，上下樓不再滑落重爬；支援 1.5 格蹲下通道與 1 格趴下通道。
- 交戰時邊打邊找掩體、探頭射擊；空曠處不規則橫移加蹲起。
- 扶人與被扶時雙方定住；倒地後只找掩體躲藏。
- 瞄準含彈道提前量與下墜、超過 8 格開鏡；會推測撤退方向、卡出口與窄口。

### AI 決策收斂、效能與地下室脫困（批次 5）
- 戰鬥行為只剩一層鎖定：維持多久、什麼能打斷（貼臉新敵人、被繞背、重創、掩護煙散掉要停止拉人、隊友快流血死要搶拉）都由戰鬥仲裁器決定；原本戰術清單另外的 2 秒鎖定只用在非戰鬥行為。
- 各戰鬥打法改成同一種介面，換打法時一定先收掉上一個（掩體、暫存路線、閃身與蹲下鎖），再開始新的。
- 效能：煙幕清單與小隊名單每 tick 只整理一次；找掩體、倒地爬行找遮蔽、打法高點掃描改成每位 AI 每 tick 最多約 12 條射線，沒找完下一 tick 接著找，結果快取半秒。
- 撤退中、或左右都是牆的窄通道裡，不再被隊友斥力側推；撤到集結點後如果擠在一起，會分散到相距約 1.75 格的站位。
- 地下室與封閉建築脫困：受毒圈壓力、撤退或長途轉點時，先找走得到的露天出口（找不到就往上一層的樓梯或門），不管安全區在哪個方向；貼牆磨 1 秒就改找反方向。走出建築後 15 秒內照常尋路。
- 新設定在 [battle_royale.ai]：cover_ray_budget_per_tick、cover_search_cache_ticks、indoor_exit_radius、indoor_exit_up、indoor_exit_max_nodes、indoor_dead_end_ticks。

### AI 撤退打藥掩體（批次 6）
- 撤退、打藥、躲避用的掩體要讓敵人原地與左右橫移 1.2 格都看不到才算（三條射線；也考慮小隊敵情表裡信心高的其他威脅）。
- 停靠點往掩體內側縮 0.55 格，後面站不下就留在原格；到 0.75 格內算到位，沒遮全最多再往內挪一次，然後蹲下。
- 撤退找掩體超過 2.5 秒：目前位置沒有被直視、或已知敵人都在 18 格外，就原地蹲下打藥。
- 打藥讀條中 6.5 格內出現看得到的敵人：立刻中斷打藥反打（有槍對射，沒槍有刀就衝上去）。
- 新設定在 [battle_royale.ai]：cover_fan_offset、cover_inset_depth、cover_arrive_radius、cover_threat_min_confidence、retreat_heal_timeout_ticks、heal_safe_distance、heal_breach_cancel_range。

### 特殊道具對 AI 生效
原本靠玩家客戶端產生的效果，AI 現在也會中：
- 走火詛咒：持槍就一直開火。
- 一雙溜冰鞋：滑行加速，高速撞牆受傷。
- 定身球：不能移動、跳、翻爬。
- 欸你看／欸你們看：抬頭約 1～1.5 秒，期間看不到人、開不了槍。
- 洗腦工具：不能切快捷欄（打藥、丟投擲物、切槍）、不能開箱與扶人，開槍時準心會漂。
- 被害妄想症：朝假的受擊方向與假腳步聲反應。
- 顯示干擾器：收不到偵測器與隊友情報，準心變不準。
- 敵我不分：反應變慢、不避開擋線的隊友，看到同樣中招的隊友有 35% 機率認成敵人開槍。
- 毒氣彈：視野縮到約 12 格。
- 擬態：AI 看不出箱子是人。
- 殘影分身：本人沒被看到時，AI 會把分身當真人開火。

### 當機修正（2026-12-01 實際崩潰紀錄）
- 伺服器當機（StackOverflowError）：競技場模式丟出不能丟的裝備、背包又滿時會無限重丟。現在放不下就生成只有本人撿得起來的掉落物。
- 客戶端當機：剛加入伺服器、地圖清單還沒同步時打開大廳選單會當掉。
- 槍王之王加上武器階級保底：索引一律夾在範圍內、武器做不出來就給上一階或保底手槍、跳過離線玩家。

### 地雷跨模式與對局時段
- 地雷在團隊死鬥、佔點、槍王之王、迷你死鬥與訓練場也會觸發；同陣營不觸發；放下 1.5 秒後才啟動；主大廳會自動清除。
- 只有大逃殺的地雷會炸壞方塊；團隊模式重生點 5 格內不能放地雷。
- 佔點每回合開始清掉上一回合的地雷、假箱、煙霧與道具效果（其他模式開局與結束本來就會清）。
- AI 被閃光彈會依面向判定：正面失明 4 秒、側面約 2 秒、背對不受影響；失明時只對 8 格內亂射。電磁干擾類效果會讓 AI 收不到隊友情報；反胃、緩速、虛弱讓它打不準；分析儀會列出異常狀態與剩餘秒數。
- AI 跑圈或搜刮時在同一點連續脫困 3 次：把那個目標封 10 秒，改走側邊繞路。
- 大廳新增「對局時段」：白天、黃昏、晚上、隨機（伺服器設定 match_time_of_day）；晚上 AI 看得比較近（0.75 倍）。伺服器與客戶端要一起重新編譯更新。

### AI 大隊伍分散搜刮與物資箱防卡死（2026-12-02，已測試通過）
- 排查結果：沒有找到「小隊同時搜刮人數上限」的硬性規定。可能的原因是 5 人以上都挑「最近的同一棟」建築、屋內又都走向同一批房間，後面的人互相擠在一起或原地轉頭等；改成先避開隊友正在巡的建築、同棟屋內避開隊友旁邊的房間，找不到才放寬；搜刮中站著不動超過 2 秒會強制放棄這棟換別棟。
- 瘋狂開關箱：AI 開箱後要 15 tick 才第一次取物，期間只要別的目標（靠攏、跑圈等）呼叫 `interrupt()` 就會把箱子關上，下一 tick 又重開，永遠拿不到。現在：開箱前先看箱內有沒有現在拿得了的東西（沒有就不開）；同一個箱子連續開 2 次都沒拿到東西 → 加進個人 30 秒黑名單並離開；全場排他鎖（同一時間只有一個 AI 開同一個箱）。黑名單、失敗次數、排他鎖每局開始清空。

### 特殊道具修復二：擊殺表現與大逃殺交互（2026-12-02，已測試通過）
- 跳傘器（重新跳傘器三種）只能在大逃殺使用：團隊模式強度表一律 0，非大逃殺使用時直接拒絕。
- 大逃殺：毒圈傷害不再重置祭壇讀條；被敵人打到會中斷扶人與祭壇讀條。
- 煙幕彈修正 lrtactical 煙霧彈的壽命（之前被縮成 2 tick，煙霧來不及產生）；硫酸雨改用原版雨貼圖、深綠色（20,120,30）、只在頭上沒遮蔽處下；升空風場半徑 +1、高 17 格、結束送停止音效封包；移除所有貼身圓形光環（ZoneFx.body 停用）。
- 阿拉花瓜：被打死不計擊殺／不播音效／不出旗幟；落地跑速＝玩家；降落傘階段下落 +50%。視角互換：隱藏快捷欄與第一人稱手。
- 無人偵察機：蹲下改為垂直下降（不再退出）；遙控中再按特殊道具鍵 → 1 秒後閃光＋半徑 3 格爆炸並回到本體。
- 爆頭擊殺旗幟中央加紅色空心圓環；擊殺提示音音調 ×0.65。

### 特殊道具修復、視覺重製與移除清單（2026-12-02，已測試通過）
- 移除：換彈癌發作、子彈時間（道具、效果、貼圖、戰利品、翻譯全部拿掉）。
- 改名與數值：冷凍彈→冰凍彈（新說明）、反彈護盾→全反擊護盾（5 秒、客戶端畫變色盾牌）、無人機偵察機→無人偵察機（遙控時本體強制蹲下不動）、火牆 15 格／每秒 8 格／成形後 12 秒、彈簧跳板多彈 7 格、毒氣彈範圍 +2 格、震盪聲波彈螢幕震盪 3 秒＋耳鳴 10 秒。
- 機制：死屍偽裝結束或開槍／用物品時假墓碑一併消失；阿拉花瓜移速 -10%、降落傘只在第一次降落出現；視角互換時隱藏所有人的 ID；急救針滿血也能用；溜冰鞋反向輸入改成平順煞車、不再反向彈射；GO TO SLEEP 強制趴下；升空風場客戶端自動加速升空；快乾水泥任意水平角度、無縫 4×2；臨時雪牆 1 格厚、斜飛不留縫。
- 視覺：舊道具專屬貼圖 23 張；煙幕彈改用 lrtactical 原版煙霧彈實體；龍息彈用原版龍息雲；硫酸雨範圍內深綠雨絲；暴雪雪花 ×3；大頭模式也套用村民與阿拉花瓜；第一人稱隱藏火焰畫面與自身特效；幽靈化／無人機鏡頭卡進方塊時畫面塗黑。

### 計畫書 H（優化，分批進行中）
- 已做：X 光延長到 20 秒；炸彈包彈飛半徑 4 格；微型黑洞移速 5.5 格/秒、半徑 8.5 格、吸力 2 倍；升空風場與彈簧跳板拿掉緩降（升空風場水平自由、離柱就掉）；改名：液態氮冷凍彈→冷凍彈、呼叫空炸雞→阿拉花瓜；信號彈的名稱與說明改成跟信號槍完全一樣；視角互換期間擋掉攻擊／使用鍵（避免被伺服器以「試圖攻擊無效實體」踢出）。
- 第二批：可反彈道具碰到地板一律立刻觸發；無人機遙控時隱藏手、物品、Hotbar、血量等（只留準心）；視角互換時玩家自己被當成攻擊目標的封包由伺服器直接忽略（新 Mixin `InteractSelfMixin`）；死屍偽裝的假陣亡改用大逃殺標準擊殺資訊封包（假擊殺者隨機取敵人）。
- 第三批：閃光絆線放第二個節點失敗 → 兩個節點清掉並返還 1 個道具；敵人碰到線觸發後整條（兩節點與雷射）立刻銷毀；冷凍彈範圍內改套用溜冰鞋滑行（不再緩速）；兩種溜冰鞋反向輸入時的拉扯力道降為 55%；穿牆術改用 3D 視線（支援斜向、上下斜角），通道寬 2 高 2、只通知客戶端不更新鄰近方塊，並跳過地毯、按鈕、壓力板、火把、紅石線、軌道、拉桿等附著物。
- 第四批：火牆改成客戶端自己畫的不透明牆（熔岩貼圖打底＋火焰貼圖斜向輪流流動、雙面、Alpha 1.0），不再用伺服器粒子（新增 `ClientFireWall`、封包種類 `SpecialFxPacket.WALL`）。換彈癌發作經檢查已是真換彈（只讓彈匣少 1 發再叫 TACZ 換彈），換彈中 TACZ 本身就不能開槍，所以沒有額外改動。
- 第五批：阿拉花瓜的 12 隻不再用原版雞，改成自訂實體 `BoomMelonEntity`（30 血、不走原版生成管線，不會被禁怪攔截），外觀是縮小一半的村民、空中時頭上有紅白降落傘與傘繩（`BoomMelonRenderer`）；拿掉雲朵粒子。
- 第六批：閃光絆線觸發時改用 lrtactical 原版閃光彈實體（Forge 註冊表＋反射，1 秒短引信、沿敵人朝向低拋；反射失敗自動退回舊的模擬）；微型黑洞坍縮瞬間送停止音效封包。
- 第七批（收尾）：
  - 快乾水泥改成以落點為中心、總寬精準 4 格、高 2 格。
  - 計畫書 G／15 的特殊道具不再用伺服器粒子：新增 `ZoneFx`＋客戶端 `ClientZones`，用半透明光柱、球體、地面圓盤與雷射緞帶取代（升空風場青白光柱、黑洞核心與牽引球、冷凍彈冰霜圓盤、彈簧跳板、子彈時間結界、反彈護盾、靜電線圈、臭臭彈／緩速球／龍息／暴雪／硫酸雨區域、鉤索繩、毛線、閃光絆線雷射、阿拉花瓜標記光柱）；飛行軌跡粒子與各種爆炸粒子也移除。
  - 每個新特殊道具（35 種）都有專屬貼圖（`tools/make_special_icons.py` 的程式繪製形狀）。
- 較早期道具逐個補上客戶端外觀（`ZoneFx` 新增爆發球 BURST、衝擊波環 RING、幾乎不透明的 SOLID_CYL／SOLID_SPHERE、包身體的外殼）：衝擊波與各種爆炸（風彈、炸彈包、阿拉花瓜、巨大化）、洗腦波、定身藤蔓圈、火焰鑽頭扇形火焰、回溯點光柱與傳送閃光、賭徒輪盤、雷神錘電弧圈、磁力手榴彈吸引波、空間交換閃光、溜冰鞋撞牆、過熱詛咒與燃燒中的火焰外殼、無實體化外殼、護盾泡泡與圖騰爆發、假箱子爆炸、黑霧（近乎不透明）、煙霧柱、毒氣團、殘影分身消散、地雷（偵查波、爆炸、火焰圈）、穿牆術入口出口閃光、閃光爆閃，以及所有投擲物的飛行拖尾小光球。
- 沒做的部分：二-14 的互動距離放寬。
- 其餘項目見 docs/PLAN_v0.44.0_H.md 與 docs/HANDOFF.md。

### 計畫書 G：陷阱與道具（進行中，分批提交）
- AI 救援：倒地隊友旁邊 2.5 格內有掩體時，先到掩體後方再讀條；掩體只有 1 格高就趴下救援，2 格以上蹲姿救援。
- 可反彈的投擲物：撞牆、天花板一律彈性反彈（不提前引爆），彈到地板（垂直速度夠慢）才觸發，最多彈 5 秒；臨時雪牆維持舊規則。
- 地雷：有 10 點生命，任何傷害都能打掉（不會爆炸）；部署 1 秒後對敵人隱形，敵人靠近到觸發距離 +1 格時只有他永久看得到（AI 會記進自己的避障），其他人還是看不到；偵測改成每 tick 用移動線段判定，高速衝刺也不會漏掉。
- 新增這不是我的視角、無人機偵察機（共 103 種，計畫書 G 全部道具完成）：視角互換改用客戶端換攝影機（鍵盤滑鼠仍控制自己的身體）；無人機用原版小精靈當機身（75 血，可被打爆，1 秒後閃光＋爆炸），遙控時本體不能動、潛行鍵退出，鏡頭內敵人標記發光 1 秒（只有自己與隊友看得到）；AI 用無人機會自動飛向最近的敵人。
- 新增信號彈（共 101 種，只有大逃殺能用）：召喚外觀、通知都跟真的信號槍空投一樣的假空投，敵人打開不掉物資，而是噴出臭氣區域與三顆閃光。
- 新增呼叫空炸雞（共 100 種）：標記 25 格內一點，天上降下 12 隻有降落傘（雲朵粒子）的爆炸雞（原版雞改 30 血），落地追最近的敵人，貼身自爆（擊飛＋傷害 30；只有大逃殺炸地形）；自爆前被打死就消失。
- 新增閃光絆線（共 99 種）：投兩個節點黏在方塊上，5 格內連成雷射線（用地雷系統：隱形、單一發現者顯形、可打掉任一端拆除整條）；敵人碰到線，在他面前 1 秒後炸出一顆閃光彈（正面致盲 4 秒、側面約 2 秒）。
- 新增 2 種道具（共 98 種）：死屍偽裝（假墓碑＋假陣亡播報＋隱身 5 秒、移速 +40%；敵人打開假墓碑發光 3 秒並震盪）、X 光透視眼鏡（隔牆看到 20 格內移動中的人的發光輪廓，輪廓顏色是各隊顏色；黑白畫面與隱藏名牌尚未做）。
- 新增 5 種道具（共 96 種）：火牆（8 格長 4 格高、擋 AI 視線、穿過灼燒）、穿牆術（水平開 5 格內的牆 8 秒、時間到原方塊復原）、靜電線圈（用地雷系統做，一樣隱形、可打掉；電弧領域每秒電人並打斷打藥與救援）、反彈護盾（正面 ±60 度傷害全部反彈給攻擊者）、領域展開:子彈時間（結界內投射物進來時減速 80%，沒做純射線槍的延遲命中）。
- 新增 6 種部署類道具（共 91 種）：升空風場、快乾水泥（灰色混凝土矮牆）、彈簧跳板、液態氮冷凍彈（冰面緩速；換彈時間加倍與真的結冰方塊尚未做）、假聲產生器、微型黑洞；前四種是「一直反彈到碰地板才觸發」的球。
- 新增 8 種道具（共 85 種）：大頭模式、你的鍵盤進水了、GO TO SLEEP、震盪聲波彈、盲狙大師、這把槍太重了、你媽有告訴你你忘記換彈了嗎、換彈癌發作；玩家、AI、村民都會中。（鍵盤進水的「靜走↔趴下」互換、這把槍太重了的開鏡變慢以「按住 0.6 秒才開鏡」近似。）

### 道具調整與村民
- 所有道具效果現在也作用在村民（含流浪商人）身上：傷害、緩速、擊退、傳送、定身、看天看地板、暈眩亂走、溜冰、偵測器與鉤索選目標、地雷觸發等；村民一律算敵人。雷達與偵查地雷讓村民直接發光（所有人看得到）。
- 你的褲子脫線鉤到我的鞋子了：附近沒有敵人也能使用。
- 緩速球：改成持續 10 秒的區域（半徑 5 格），裡面的人緩速 IV。
- 臭臭彈：改成持續 10 秒的臭氣區域。
- 欸伺服器卡了：視角也固定不能動，走路晃動暫時關掉。
- DASH：改成像彈簧鞋的高速衝刺（不是瞬移），距離約 10 格。
- 無實體化改名「幽靈化」：只能水平穿牆、不限厚度；結束時卡在方塊裡會傳送到最近的空曠處。
- 臨時雪牆：改成兩格厚。

### 團隊死鬥與佔點的特殊道具
- 團隊死鬥：死亡重生時，上一個沒用掉的特殊道具會銷毀，換一個新的隨機道具。
- 佔點：賭徒釣竿贏了會把道具掉在地上，可以撿起來用（暫時換掉你選的道具，用完自動換回，原本的冷卻照算；比賽結束收回）；最大生命的增減整場保留（換回合、重生、重新連線都在），比賽結束才清掉。

### 新增 15 種特殊道具（共 77 種；玩家與 AI 都會中、AI 也會撿來用）
- 高敏手感好：半徑 20 格所有人（含自己）10 秒滑鼠靈敏度拉到最高（結束自動恢復，你原本的設定值不會被改）；AI 轉頭一直甩過頭、打不準。
- ㄟ你踩到...地板了：最近的敵人視角鎖看地板 1 秒。
- 臭臭彈（2 次）：反彈球，半徑 5 格反胃 5 秒。
- 巨大化：10 秒體型 30 倍、最大生命 10 倍回滿、移速 -50%。大逃殺會炸掉半徑 15 格內腳下地板以上的方塊，走到哪撞到哪；其他模式只震飛敵人、不破壞建築（身體可以穿過牆，結束時卡住會回到最後站得下的位置）。
- 縮小化：10 秒體型三十分之一、最大生命十分之一、移速與起跳速度各 +200%、不受摔傷，結束回滿血。
- 這是我50年不洗頭為你積的一場雪：半徑 50 格大暴雪 15 秒，玩家與 AI 都看不遠（約 24 格）。
- 龍息彈（2 次）：反彈球，留下 8 秒火場（半徑 3.5 格，每 0.5 秒 6 傷害），AI 會跑出去並繞開。
- DASH（2 次）：往水平方向衝 5 格，撞牆就停。
- 炸彈包（2 顆）：丟出（會黏住）→ 再按一次引爆，可以這樣做兩輪（物品顯示剩 4 次）；引爆把半徑 3 格內的人彈飛（不扣血、不晃畫面、不炸方塊）。
- 緩速球（2 次）：半徑 5 格緩速 II 1 秒。
- 鉤索（耐久 3）：15 格；鉤中敵人拉到面前、鉤索用掉；落空扣 1 次。
- 這不是外掛?：7 秒內開鏡自動鎖定 50 格內最近敵人的頭（穿牆）；AI 版拿槍時鎖頭。
- 你的褲子脫線鉤到我的鞋子了：15 秒內地上畫線通到 45 格內最近敵人（只有你和隊友看得到）；AI 版直接知道位置追過去。
- 硫酸雨：半徑 35 格 12 秒，頭上沒遮蔽的人每 0.5 秒 2 傷害；AI 會找屋頂躲。
- 欸伺服器卡了：場上對戰中的所有人 5 秒不能操作、照最後方向一直走，時間到傳回原位並跳出「剛剛伺服器延遲了5秒，請按下ALT+F4修復伺服器」（只是文字）。
- 所有狀態在到期、死亡、倒地（體型）、登出、回合結束時都會還原。佔點模式也能選這些道具；箱子會抽到。貼圖是占位圖。

## 0.43.0（2026-12-01）

**網路版本 43：伺服器與客戶端要一起更新。**

### 地圖標點
- 大地圖左鍵點一下標點，按住拖曳移動地圖。
- 按 X 標點時地圖同時標點；畫面標點照舊消失，地圖標點會一直留到這局結束。
- 每人最多一個地圖標點，只有自己與隊友看得到；標點上顯示該玩家的隊內編號。
- 非對局中，一般玩家也能在大地圖上方下拉選單切換預覽任一張大逃殺地圖（不影響大廳選定的地圖）。

### 大逃殺 AI 敵人
- 打破玻璃比繞路近時，AI 會拿刀打破玻璃（含玻璃片；鐵欄杆不打，AI 會繞路）。
- 近戰武器不再能打破鐵欄杆（玩家與 AI 相同）；玻璃與玻璃片照舊。
- 大逃殺「一般」模式改名為「娛樂」模式（大廳、教學）。
- 管理員可在大廳開啟「AI 敵人」。娛樂模式：逐位指定弱／中／強後按「加入 AI 敵人」，可分批加入與移除；競技模式：難度固定「強」，依排位類型加入滿編 AI 隊伍。AI 只和 AI 組隊，最多 40 位。
- AI 是完整的玩家角色：外觀、受擊部位、防具、欄位與背包規則、倒地、墓碑、復活牌、擊殺與本場數據都和真人相同；開局第 3 格是隨機近戰武器、不發手槍；彈藥與道具只能搜刮取得。
- AI 不透視：只靠視野內親眼看到或被打到的方向行動，脫離視線後只用最後位置與移動方向推算；中／強會在小隊內分享情報。
- 行為：同隊一起跳傘、搜刮物資箱、換裝備、轉點切刀、低血撤到掩體治療、扶人與撿復活牌上祭壇、投擲物／爆破掩體、特殊道具、強難度分工包抄與分享物資。
- AI 使用自製尋路：走樓梯與半磚、跳上跳下、翻爬高牆、爬梯子、開木門與柵欄門、避開岩漿與火。
- AI 會搜看得到的墓碑；會使用敵人偵測器、爆破偵測器、雷達脈衝、偵查地雷，拿到的資訊跟玩家畫面一樣多。
- AI 不會寫入永久戰績與排行榜；真人的擊殺與競技積分照算（AI 隊伍計入隊數）。

### 醫療用品重製
- 三階單次消耗醫療品，使用後沒有冷卻、按一下右鍵開始使用（再按取消）：AI-2（2 秒回 15，疊 4）、CAR（5 秒回 50，疊 2）、Surv12（8 秒回 100，疊 1）。
- 大逃殺箱子與空投的舊醫療品（凡士林、CMS 等）換成這三種。
- 修正醫護兵使用補品瞬間完成：現在是一般讀條的 75%。

### 團隊模式
- 初始手槍統一為 CZ75（所有職業相同，不在商店販售），強度調整為沒穿甲打身體 15 發死。
- 商店手槍由弱到強、價格漸進：Glock 17 $90（13 發）→ 犀牛 .357 $120（5 發）→ P320 $150（8 發）→ B93R $180（14 發、射速快）→ 沙漠之鷹 $220（4 發）。所有模式通用（設定 pistol_shots_v2）。
- CZ75 準確度稍微降低：腰射散布 ×1.3、開鏡散布 ×1.5（設定 cz75_hip_spread_v1、cz75_aim_spread_v1）。
- 旁邊的人現在聽得到使用醫療用品（12 格內）與投擲物預備（16 格內），聲音跟使用者第一人稱聽到的一樣、有方向與遠近；距離在設定 [battle_royale.action_sounds] 可調。
- 醫療品使用動畫的速度跟讀條時間一致（醫護兵也會跟著變快）。
- 修正佔點開局拿到兩把初始手槍；手槍固定放第 3 格。
- 團隊死鬥重生時身上沒有任何槍，自動補發初始手槍。
- 身上補品最多 4 個，超過銷毀並提示。支援兵補給時，隊友補品已滿只給投擲物。

### 大逃殺與道具
- 翻爬分三種動作（低牆跨翻／雙手撐起／高牆攀拉）；滯空 0.5 秒以上一律用高牆動作。
- 鞘翅滑翔最高速度 73.4 格/秒（原版約 78.4，設定 glide_max_speed_v1）。
- 地雷爆炸依大廳「炸毀方塊」設定炸掉方塊（全部或投擲物時；物資箱、祭壇、墓碑保留，賽後復原）。
- 6 種敵人偵測器改為 HUD 方位提示 5 秒（不再發光透視）：基本＝方位；一般＝加水平距離；加強版＝再加高度差。爆破系列全場都看得到。
- 修正 24 型柄式手榴彈、集束手榴彈爆炸沒有聲音。

### 數據
- 主選單新增「查看伺服器數據」：個人數據與全服排行榜，涵蓋所有模式（分項數據從這版開始累計）。
- 數據看板的全服排行新增四種競技牌位排行（蹲下＋右鍵切換）。

## 0.42.1（2026-11-28）

### 修復
- **修復電梯按跳躍上樓會立刻取消搭乘的問題，取消冷卻時間並將團隊模式統一套用大逃殺電梯機制**（`ElevatorEvents`）：大逃殺與團隊模式對戰中皆採 1.8 秒啟動讀條＋出發／到達提示音與粒子（受擊或水平離開方塊中斷，原地跳躍不中斷），並移除 6 秒冷卻時間。

### 調整
- **全面重做內建團隊地圖「黑曜地堡」（`obsidian_bunker`）為三大主題戰區 × 三層立體結構**（`ObsidianBunkerBlueprint` / `ArenaMapGenerator`）：
  - 徹底打破舊版四象限重複方格走廊，維持紅藍兩隊前往 A / B / C 據點距離完全公平的同時，將北／中／南三路重塑為截然不同的戰術風格：
    - **北區 Point A「潔淨實驗室與觀測穹頂」**：白色石英與青色玻璃無塵實驗室風格、八角切角挑高穹頂、交錯氣閘繞後道與 y=4 觀測夾層（可擊破玻璃壓制或由中央開口空降 A 點）。
    - **中區 Point B「反應爐立體中庭與懸空天橋」**：三層立體核心戰場（y=1 反應爐底池、y=4 東西雙側俯瞰平台、y=7 懸空玻璃環形天橋），搭配東西中路高低分流與 2 座對角戰術電梯井（y=1 ↔ y=7）。
    - **南區 Point C「工業貨運碼頭與集裝箱堆場」**：磚牆、黃黑警戒框與橘／青／黃三色大型貨櫃，包含東西錯位「中空可穿越貨櫃」、可攀爬屋頂對槍的 y=4 貨櫃群連橋、y=7 裝卸天車桁架與南側近戰管線溝。
- **競技模式淘汰直返改為傳送至「跑庫塔」並免疫邊界傷害**（`BattleRoyaleMode` / `VenueManager`）：競技模式孤狼死亡或隊伍全滅後直接傳送至跑庫塔（`parkour` 場地）等候結算，且非大逃殺存活參賽者完全不受世界邊界傷害。
- **全面重寫並細分遊戲內「圖文教學」為 8 大章節**（`GuideBookScreen`）：
  - 將按鍵教學拆分為「1. 移動與姿態按鍵」「2. 戰鬥與槍械按鍵」「3. 介面與資訊按鍵」，動態讀取玩家實際按鍵設定，逐一詳列所有按鍵與快捷欄 1～9 專用格用途。
  - 新增並同步更新至 `v0.42.0` 最新規則：「4. 大逃殺與競技排位」「5. 團隊模式玩法」「6. 團隊九大職業」「7. 道具・護甲・射程」「8. 管理員工具與指令」，左側章節清單並支援滑鼠滾輪捲動。

## 0.42.0（2026-11-27）

### 修復
- **修復背包已滿時按 Z 卸下槍械配件或裝卸彈匣退彈，物品跑進快捷欄專用格的問題**（`PlayerInventoryMixin` / `HotbarRules` / `HotbarEvents`）：攔截 `Inventory.add` 改走快捷欄規則，背包滿時卸下配件不會塞進第 1～5 專用格或鎖定背包格；卸彈退出的子彈若無合法空位則同 tick 即時整理或掉在腳邊並同步畫面。

### 新增
- **競技大逃殺全面改版：規則鎖定、戰術道具池分流與四排位段位積分系統**（協定版本 `36 → 37`）：
  - **競技規則鎖定**：切換至競技模式後固定為 **慢速縮圈（`SLOW`）**、**友軍誤傷開**、**全部爆炸破壞方塊**、**開啟戰術型特殊道具池**（`br:special_competitive`，過濾整人與過度誇張的道具，僅保留煙霧、雪牆、腎上腺素、致盲球、靜音靴、護甲修復、急救針、基礎／標準掃描器、各式地雷、毒氣彈、安全區庇護、誘餌、空投信標）。
  - **嚴格四排位滿員開局**：大廳可選 **單排（1 人）／雙排（2 人）／三排（3 人）／四排（4 人）**，單排禁止組隊，雙／三／四排每一隊皆須剛好滿編才可開始。
  - **競技淘汰直返大廳**：競技模式下孤狼死亡後、或有隊友的隊伍全滅後，直接還原狀態並送回大廳（防報點，本局結束仍會自動結算排位積分）。
  - **四種獨立排位積分（RP）與 7 段位**（`RankSystem` / `PlayerDataManager`）：青銅（0）、白銀（500）、黃金（1000）、白金（1600）、鑽石（2300）、大師（3100）、戰神（4000+），入場門票 `0 / -10 / -20 / -30 / -40 / -50 / -60`（含 1 場降段保護）；總隊數 `≥ 4` 隊為 `100%` 正常積分，`3` 隊 `75%`、`2` 隊 `50%`、`1` 隊不計分；新增 `/pg rank [玩家]` 隨時查詢四種排位段位與積分。

### 調整
- **雙端 32 區塊（512 格）實體追蹤／渲染鎖定＋TACZ 依槍種放大射程**（`EntityTrackingRangeMixin` / `EntityRenderRangeMixin` / `TaczRangeScaler`）：
  - 強制鎖定玩家與 TACZ 子彈實體的雙端追蹤與渲染距離至 **32 區塊（512 格）**。
  - 依槍種放大 TACZ 子彈最遠射程（保留原生傷害衰減與下墜）：狙擊槍／重武器 **`512 格`**、機槍 **`256 格`**、步槍 **`220 格`**、衝鋒槍 **`120 格`**、手槍 **`80 格`**、散彈槍 **`48 格`**。
- **團隊模式九大職業全面平衡＋投擲物攜帶上限（一般 3 個／支援兵 4 個）**（`ArenaClass` / `ArenaData` / `ClassCombatEvents` / `ArenaMode`）：
  - **突擊兵**：移速加成 `+20% → +12%`。
  - **自由人**：商店折扣 `8 折 → 9 折`（維持全武器解鎖）。
  - **重裝兵**：血量 `110 → 125 HP`、正面減傷 `-10% → -15%`、移速懲罰 `-15% → -10%`。
  - **狙擊手**：移除命中發光，改為 **擊殺／助攻／擊倒金錢 +30%**（發育加速）。
  - **偵察兵**：新增 **擊中敵人使其發光 0.5 秒**（隊友可見），自動掃描最近敵人冷卻 `20 秒 → 15 秒`（發光 1 秒）。
  - **醫護兵**：光環擴大為 `6 格`、回血 `1 → 2 HP/秒`，新增 **使用補品時間 -25%** 且 **用補品後 6 格內隊友同步回復醫護兵回血量的 50%**。
  - **支援兵**：投擲物攜帶上限 `4 個`（其餘職業上限 `3 個`）、重生直接贈送 `1 顆隨機投擲物`、陣亡後清空投擲物；每 `20 秒` 給予自己 `1 隨機投擲物＋1 醫療用品`，並給予 `6 格` 內隊友 `1 隨機投擲物或 1 醫療用品`。
- **攀爬精準高度判定（1.5～3.0 格）＋速度提升 50% ＋強化第一人稱撐起動畫**（`WallClimb` / `ClientWallClimb`）：
  - 依起跳地面高度判定，僅翻爬 `1.5 ～ 3.0` 格高方塊（1 格高方塊不再誤觸發）。
  - 翻爬時間由 `18 → 12 tick`（速度 +50%）、收手 `4 → 3 tick`，第一人稱改為更鮮明的三段「前伸扣牆 → 大幅下壓撐起 → 推離平台」雙手動作。
- **柵欄／石牆碰撞高度統一為精確每格 1.0 格**（`BlockCollisionMixin`）：將石牆矮段（原本 `0.875` 格）與堆疊兩層的柵欄／石牆碰撞箱一律對齊至每格 `0.0～1.0` 高度，可順利從 1 格高石牆／柵欄直接跳上 2 格高石牆／柵欄。

## 0.41.6（2026-11-27）

### 調整
- **大逃殺物資箱被破壞時不再掉落物品**（`CrateBlock` / `BlockProtection`）：無論被爆炸或玩家破壞，物資箱均直接清空內容物且不掉落箱內物品與方塊本體。
- **攀爬高度上下限各調高 1 格**（`WallClimb`）：可觸發翻爬的目標頂面高度由相對腳底 `0.35 格 ～ 頭頂 +0.05 格` 調整為 **`1.35 格 ～ 頭頂 +1.05 格`**，避免低矮方塊誤觸發同時能翻上更高一格的牆面／平台。

## 0.41.5（2026-11-27）

### 修復
- **修復半磚走上 1 格實心方塊或連續上兩階半磚（雙層半磚）時被反推回去導致上不去的問題**（`BlockCollisionMixin`）：緊鄰下半磚的實心方塊與雙層半磚在提供平滑斜坡碰撞箱（`SlabRampShapes`）時，原本 `isSuffocating` 仍回傳 `true`，導致 Minecraft 客戶端 `LocalPlayer.moveTowardsClosestSpace` 誤判玩家腳部卡在實心方塊內而持續往後推回；現改為比照原版樓梯回傳 `isSuffocating = false`，走上 1 格方塊與連續兩階半磚不再被推回。

## 0.41.4（2026-11-27）

### 修復
- **修復半磚走上 1 格方塊與連續上兩階半磚卡住的問題**（`SlabRampShapes`）：改為低端前 0.5 格平滑爬升、後半 0.5 格保留平坦頂部平台，讓半寬 0.3 格的玩家碰撞箱在接觸下一階前已穩站頂部高度，不再因高度差超過 0.6 卡牆。
- **修復團隊死鬥／佔點玩家倒地後自然流血（或放棄）死亡未計擊殺的問題**（`ArenaDowned` / `ArenaManager`）：最終死亡前強制清除無敵幀並保留擊倒者歸屬，流血致死、長按 F 放棄或環境補刀皆 100% 計入擊倒者擊殺、分數與獎金。

### 調整
- **取消團隊模式套用大逃殺移動速度（保留跳躍規則）**：團隊死鬥不再套用 `BRMovement` 的降速移動倍率，維持原版＋職業移動速度，跳躍高度與取消疾跑前衝規則保留。
- **全面升級「倒地／擊殺／助攻」旗幟與音效（Apex／三角洲爽感＋高區別性）**：
  - 大逃殺與團隊模式擊倒敵人時皆顯示專屬橘金色向下箭頭「擊倒／爆頭擊倒」旗幟並播放破甲碎盾＋頓點音效。
  - 擊殺改為鮮紅／爆頭金色雙刃交叉戰術旗幟，搭配厚實低頻重擊＋雙層高亮金屬鐘鈴音效（連殺音階上升、爆頭加破甲高音，整體音量提高更清晰）。
  - 助攻採用青藍色十字星旗幟與輕快清亮雙音，三者視覺與聽覺徹底區分。
- **團隊死鬥與佔點新增助攻（50%）與擊倒（25%）收入，並平衡佔點戰鬥／站點經濟（`_v2`）**：
  - 團隊死鬥與佔點：助攻獲得擊殺獎金的 `50%`，開啟倒地時擊倒敵人獲得擊殺獎金的 `25%`。
  - 佔點模式（DOM）：擊殺獎金由 `12 → 60`（對應助攻 `30`、擊倒 `15`）、首殺額外獎金調整為 `120`（合計 `180`）、據點站點每秒收入由 `2 → 5`（站滿 13 秒 `65`），保留原本回合勝敗與金錢上限框架。
- **團隊死鬥階段比例改為 20% 前期／30% 中期／50% 後期並平衡金錢倍率（`_v3`）**：
  - 階段切換點由 `33% / 67%` 改為 `20% / 50%`（10 分鐘場為前 2 分鐘前期、2～5 分鐘中期、5～10 分鐘後期）。
  - 基礎獎金調為擊殺 `35`、陣亡補貼 `25`、落後補貼 `10`，階段倍率調整為 `×1 / ×2 / ×4`（擊殺獎金依序 `35 / 70 / 140`，助攻減半 `17 / 35 / 70`），進入中期／後期落後隊伍補貼同步微調為 `600 / 1200`。
- **全模式倒地血量與流血調整（`_v2`）＋團隊模式長按 F 放棄**：
  - 所有模式倒地血量改為 **`50 HP`**、每秒流血 **`0.5 HP`**（流血總時間維持 100 秒，補刀更俐落）。
  - 團隊模式倒地時可 **長按 `F` 3 秒**（顯示即時進度條）選擇放棄並直接死亡進入重生，擊殺照常歸屬給擊倒者。
- **團隊死鬥特殊道具改為充能與重生補給制**：死亡後重生給予 1 個特殊道具；擊殺敵人充能 **1 格**、助攻充能 **0.5 格**，充能滿 **2 格**自動給予 1 個特殊道具，每次給予道具後一律從充能 `0` 開始重新計算。
- **團隊死鬥重生點保護二樓可見＋每張場地獨立圓形／方形與大小**：
  - 修復防蹲點紅牆高度與高度判定（紅牆改為 `y-4 ~ y+20`、高度判定放寬至 `±16` 格），二樓與高台也能清楚看到敵方重生區邊界。
  - 支援每張團隊場地獨立選擇 **圓形（`circle`）或方形（`square`）**；方形保護支援 **紅隊／藍隊各自獨立調整北（-Z）、南（+Z）、西（-X）、東（+X）四邊長度**（管理員面板內附一鍵「東西鏡像／南北鏡像→另一隊」），並獨立儲存至該地圖（黑曜地堡預設採用方形）。
- **裝備抗彈率平衡微調（`v5`）**：小幅拉開中高階甲體感（皮革／海龜 `8%`、鎖鏈／金 `12%`、鐵 `18%`、鑽石 `28%`、獄髓 `36%`）。
- **奔跑時可立即開槍並瞬切擺正槍口（開鏡仍強制切走路）**（`TaczInstantFire` / `ClientMovement`）：消除 TACZ 奔跑收槍延遲（`sprintTimeS`），奔跑中按左鍵可零延遲開火，並於開槍瞬間將奔跑歪槍動畫（`run` / `run_end`）0 秒瞬切回正對前方的 `idle` 姿勢且短暫鎖住自動奔跑（300ms），避免槍身未擺正就射出子彈；奔跑中按右鍵開鏡依然強制切換為走路模式。
- **團隊死鬥與佔點玻璃可破壞並自動復原**：
  - **團隊死鬥（TDM）**：子彈與近戰皆可打破玻璃，每一塊被打破的玻璃於 **10 秒後**獨立自動復原。
  - **佔點模式（DOM）**：子彈與近戰皆可打破玻璃，每回合開始時自動復原全部被破壞的玻璃。

## 0.41.3（2026-11-27）

### 新增
- **管理員大地圖支援直接切換預覽地圖**：管理員開啟大地圖（非對局中）時，上方工具列提供地圖下拉選單，可直接選擇任意一張已登記的大逃殺地圖切換預覽（即時同步俯視圖、復活祭壇、大區域名稱，並支援右鍵傳送與命名大區域）。
- **管理員控制台底部常駐「取消目前作業」按鈕**：任何分頁皆可於右下角即時一鍵取消進行中的建圖、光照修復、俯視圖繪製、團隊地圖生成或 marker 掃描作業。
- **獨立「修復無形方塊」功能（與光照修復分開）**：於控制台「大逃殺地圖」與「系統維護」分頁新增瞬間「修復無形方塊」按鈕，直接重送已載入區塊消除幽靈方塊／空氣牆，無需等待耗時的光照重算；「修復光照」則專注於重建天空與方塊光照。

### 調整
- **優化大逃殺三種縮圈預設的每階段縮小比例（`v4`）**：補上「準決賽圈」過渡，消除中大型地圖（500～700 格）最後直接從百格斷崖縮到 11.5 格的問題：
  - 快速：`0.52 → 0.24 → 0.09 → 0`
  - 標準：`0.62 → 0.36 → 0.18 → 0.07 → 0`
  - 慢速：`0.72 → 0.50 → 0.32 → 0.17 → 0.07 → 0`
  - 自訂方案維持獨立冪次曲線公式計算，不受影響。

## 0.41.2（2026-11-27）

### 修復
- **修復地圖重製／生成後部分陰影處出現幽靈方塊（玩家走不過去、會被推回來）的問題**：
  - `BRMapGenerator.generateTerrainChunk` 直接改寫區塊節後立即向已載入該區塊的玩家同步完整區塊（`ClientboundLevelChunkWithLightPacket`），不再留下客戶端未同步的幽靈方塊。
  - `MapRelightJob`（光照修復）同步階段升級為重送「完整區塊方塊＋光照」，執行光照修復即可同時消除殘留陰影與任何客戶端幽靈方塊／空氣牆。
  - 提高局部區域重製的上方清除高度上限至 `max(160, sy + 64)`，避免高樓或燈塔頂端殘留方塊投下陰影。
- **根治鐵柵欄與玻璃片穿入地底問題**：
  - `BuildingCanvas.set` 加入底層防護，禁止任何鐵柵欄與玻璃片（`IronBarsBlock`）放置於 `ly <= 0` 地底位置。
  - 局部區域重製的地下還原深度加深至地表下 6 格（`sy - 6`），可一併清掉舊版地圖曾插到地底的鐵柵欄與玻璃片殘留。

### 新增
- **管理員控制台新增「查看大地圖」按鈕**：於「大逃殺地圖」分頁選取任一張地圖即可直接開啟該張地圖的完整大地圖預覽（含俯視圖、復活祭壇、區域名稱、右鍵傳送與區域命名），無需先切換大廳選單。
- **道具說明依效果性質分段著色**：物品 Tooltip、道具圖鑑與佔點特殊道具選單的效果文字自動依性質區分顏色（**綠色＝正面效果、黃色＝異常／干擾效果、紅色＝負面效果**）。
- **修復團隊模式突擊兵血量顏色**：職業選擇列表與詳情面板改以標準 `100 HP` 為基準（大於 100 顯示綠色、小於 100 如突擊兵 `90 HP` 正確顯示紅色）。

## 0.41.1（2026-11-27）

### 調整
- **重新設計管理員控制台 UI（`AdminPanelScreen`）**：改為乾淨清晰的 **4 分頁介面**（「大逃殺地圖」「團隊場地」「建圖工具」「系統維護」），消除原本三欄按鈕擁擠混亂的問題
- **整合全部既有管理工具至控制台**：新增「建圖工具」分頁，整合浮空文字（新增／刪除／復原）、物資點（顯示切換／舊標記轉換／繪製俯視圖／單獨領取放置與移除工具）與建築工具（選藍圖／復原／領取放置器），只需帶一顆控制台即可操作
- **支援指定單張地圖重製**：於「大逃殺地圖」分頁左側可直接選擇單張大逃殺地圖（或「全部 5 張預設地圖」）進行重製、修復光照或重繪俯視圖，不再強制 5 張一起重作
- **支援自由勾選重製區域**：新增 4 個獨立勾選開關（`大區域`、`小區域`、`野區微據點`、`小掩體`），可單獨或任意組合重製指定圖層
- **重製前先清除相同區域再重作**：局部區域重製會先刪除選定區域的舊建築、殘留方塊、非玩家實體與該範圍內的舊物資點並還原對應地表（自動保護未勾選區域與祭壇），再重新生成新建築並更新光照與俯視圖
- **新增「傳送至此地圖」與「刪除選定地圖」選項**：管理員控制台「大逃殺地圖」分頁可直接一鍵傳送至選定地圖中央，或透過 4 秒二次防誤觸確認刪除選定地圖（同步移除戰利品點位、祭壇紀錄並即時更新大廳清單）

## 0.41.0（2026-11-27）

### 修復
- 修復部分建築窗戶玻璃片插到地底的問題（修正 `WildStructures` 窗戶座標參數與 `BuildingCanvas` 最低高度限制）
- 修復有海晶燈的建築會覆蓋吃掉樓梯的問題（天花板燈改為自動避開樓梯與上方通行淨空）
- 修復建築樓梯最底部沒有預留上樓空間的問題（樓梯入口前 2 格自動淨空並防止家具／物資箱堵路）
- 修復更改「藥水效果」HUD 位置後，按下 TACZ `Z` 鍵開啟槍械配件改裝畫面出現偏移無法使用的問題（開啟任何介面時暫停位移藥水效果並補齊矩陣還原保護）
- 修復團隊模式（死鬥／佔點／槍王）死亡等待重生時會有一瞬間閃回大廳的問題（死亡時將原版重生座標暫時鎖定於場內，重生後自動還原）
- 修正大廳全員皆已準備時不該再顯示「管理員強制開始」按鈕的問題，並區分自然全員準備與管理員強制開始的倒數副標題

### 新增
- 新增 **UI 圖文教學與道具圖鑑**（主選單首頁「圖文教學與道具圖鑑」按鈕，隨時可查閱）：
  - **圖文教學**：5 大章節（大逃殺流程、團隊模式玩法、操作與快捷鍵、特殊道具機制、管理員建圖工具），搭配真實物品圖示、按鍵徽章與戰術示意圖
  - **道具圖鑑**：收錄全模組基礎裝備、方塊、62 種特殊道具與 11 種管理工具，支援分類篩選與中英文即時搜尋
- 新增 **管理員控制台工具**（`admin_panel`，創造模式「Proving Grounds」分頁或 `/pg give tool admin_panel`）：右鍵一鍵操作生成 5 張大逃殺地圖、原地升級、光照陰影修復、生成黑曜地堡、重繪俯視圖、重載設定與取消任務
- 新增 **大地圖大區域命名功能**：建圖時自動套用各城區名稱；管理員於大地圖按右鍵可新增、修改或刪除區域名稱（亦支援 `/pg map label add|remove|list`）
- 新增 **團隊模式場地選擇器**：大廳設定頁的團隊死鬥／據點爭奪／槍王之王可直接切換「經典場地（設定檔）」或「黑曜地堡」等自訂團隊場地
- 新增 **背景作業即時進度條 UI**：所有非瞬間完成的建圖、原地重建、光照修復、俯視圖繪製、團隊地圖生成與 marker 掃描皆會在畫面上方顯示目前階段與百分比進度條
- 新增 **Windows 非打字時自動鎖定英文輸入法**（`WindowsImeLock`，聊天／告示牌／輸入框打字時自動恢復中文輸入法；可於 `config/provinggrounds-client.toml` 的 `[gui] ime_lock_enabled_v1` 開關）

### 調整
- 大廳預覽地圖同步顯示「重生祭壇」位置（紫色十字）與「大區域名稱」
- 開啟 UI 介面時同步支援 **靜走、蹲下、趴下**（原本僅支援方向鍵與跳躍）
- 大逃殺建築朝向改為四方向多樣變化，不再全部面向同一邊
- 擴充小房區建築由 8 種增至 **14 種**、野區微據點由 4 種增至 **8 種**、野外掩體增至 **8 種**
- 大逃殺小房區與野區改為「非均勻聚落分布」並適度降低總量，保留戰術留白與高張力熱點
- 優化大城區地板與道路生成：區域廣場邊緣與周邊地形自然漸層銜接，道路會止於城區與小聚落廣場外緣而不再直接插入地板

## 0.40.1（2026-11-27）

### 調整
- 決賽圈擴大：決賽圈固定半徑由 `7.5` 格再增加 4 格為 **`11.5` 格**（直徑 23 格）
- 縮圈邊界平滑移動：縮圈期間提高伺服器邊界同步頻率並加入客戶端逐幀線性平滑插值（`ClientBRState.smoothCircle()`），世界白牆與大小地圖安全區邊界全程滑順收縮不再一格一格跳動
- 容器介面替換背包放回原容器：在箱子、物資箱、墓碑等其他物品介面以 Shift+左鍵直接拿取背包或拿取後點擊自己背包欄替換時，換下來的舊背包會直接放回該其他物品介面中（不再留在自己背包或掉在腳邊）
- HUD 介面設定側邊面板支援收起與展開（收起後僅在角落保留「展開設定／完成」按鈕，調整原本被面板遮住的 HUD 元件不再被擋住）
- 大地圖標題（含大廳「地圖預覽」名稱）移至地圖左側顯示，不再與上方「HUD 設定」按鈕重疊
- 5 張主題大逃殺地圖升級為三層高密度佈局（大幅改善空曠感）：
  - 在原有 4～9 個大城區之間自動補滿大量 **「第二層：小型衛星房區」**（新增 8 種無木箱 2 層民宅／加油站／碉堡／鐵皮倉庫／和風町家／農舍／沙漠院落／極地研究艙，每個聚落 2～3 棟＋院牆與鄉間支線小路）
  - 新增 **「第三層：野區戰術微據點」**（路障檢查哨、野戰營地、可穿行貨櫃堆、斷垣廢墟，每處含 3 個掩體旁物資點）
  - 野外掩體密度提高近 3 倍，改採 **成片樹林叢帶＋倒木、多格巨石／冰丘／砂岩柱群、長條戰術矮牆、軍車、沙包陣與貨櫃**
- 修復大逃殺 5 張新地圖部分區域地板殘留奇怪陰影／黑塊的問題（建圖與重建後會自動完整重建天空與方塊光照並同步給玩家；已生成的地圖也可直接用 `/pg map relight` 原地快速修好）

### 新增
- 新增 `/pg map relight [all|<地圖編號>]`（原地快速重建大逃殺地圖所有區塊的光照層，立即清除既有地圖上的殘留陰影）
- 新增 `/pg map generate regen`（自動原地升級重建先前已生成的 5 張同名地圖並更新物資點／祭壇／俯視圖；亦可指定 `/pg map generate regen <地圖編號> <預設>`）
- 新增雙層室內近距團隊地圖 **「黑曜地堡」(`obsidian_bunker`)**，適用於 **團隊死鬥、佔點模式與槍王之王**（走道最大 4 格寬、高密度沙包／機櫃／貨櫃／防爆牆掩體、4 座 3 格寬樓梯與 2F 環形天橋）：
  - 執行 `/pg arena map generate` 即可自動建造完成並直接啟用（紅藍各 3 個重生點、6 道基地屏障、佔點 `A/B/C` 三據點、44 個槍王重生點全部預先設好，無須手動調整設定即可直接開局）
  - 支援 `/pg arena map list`、`/pg arena map select <default|obsidian_bunker>`（保留原經典場地可隨時切回）、`/pg arena map tp [id]` 與 `/pg arena map regen`

## 0.40.0（2026-11-27）

### 新增
- 一鍵生成 5 張區域密集主題大逃殺地圖（`/pg map generate`）：
  - 新增 5 張尺寸梯度地圖（半徑 **300 / 400 / 500 / 600 / 700 格**），每張具備鮮明區域分區與高密度街廓建築群（沿用 52 棟無木箱建築＋自動登記大量物資點）：
    1. `harbor`（`300` 格）：**鐵灣港城**（4 區、17 棟、5 座復活祭壇）
    2. `desert`（`400` 格）：**赤砂帝國**（5 區、22 棟、7 座復活祭壇）
    3. `arctic`（`500` 格）：**極光要塞**（6 區、30 棟、9 座復活祭壇）
    4. `imperial`（`600` 格）：**緋櫻古城**（7 區、38 棟、11 座復活祭壇）
    5. `continent`（`700` 格）：**萬象大陸**（9 區、55 棟、13 座復活祭壇）
  - 支援 `/pg map generate all` 依序全數建造並自動繪製俯視圖（或單張指定 `/pg map generate 300` 等），自動分配各區復活祭壇、放射／外環公路、跨河橋樑與野外戰術掩體
- 大廳大逃殺地圖預覽：大廳處於大逃殺模式時，所有玩家皆可從主選單（按 M →「預覽大逃殺地圖」或大廳分頁地圖設定下方）開啟目前選定大逃殺地圖的俯視預覽，查看地形與邊界範圍（支援滾輪縮放與左鍵拖曳）
- 管理員右鍵地圖傳送：權限管理員（OP）在大地圖或大廳地圖預覽任意位置按右鍵可開啟選單，點選「傳送到此處 (X, Z)」即可直接傳送至該位置地表上方（自動同步載入區塊並計算安全落地高度），亦提供「重設全圖視角」

## 0.39.0（2026-11-27）

### 調整
- 半磚平滑移動與平地等速：走上半磚（下半磚、上半磚、以及半磚緊鄰完整方塊的高低接縫）時對生物改採平滑斜坡碰撞並依真實坡度補償水平輸入，使上下半磚無抖動、不懸空，且 3D 實際移動速度與晃動節奏皆與平地相同（保留子彈與掩體方正碰撞箱）
- 建築系統物資點位置優化：現有建築物內走廊與大廳中央的物資點已移往兩側牆面、柱子、櫃台或掩體旁，並於建造定型階段自動檢查把開闊地物資點貼近鄰近掩體且避開門口通道（保留每棟建築物資總數）

### 新增
- 建築總覽由 28 棟擴充為 **52 棟**（八大風格各新增 3 棟，均採無木箱、寬樓梯多動線與完整室內掩體設計）：
  - **現代都會**：消防分局與車庫、都會警政總局、電視台攝影棚大樓
  - **工業廠區**：鐵路調車機庫、大型淨水處理廠、汽車總裝廠房
  - **日式和風**：劍道道場院落、神社拜殿與社務所、武家城堡兵舍
  - **近未來科幻**：深空雷達陣列站、低溫冷凍研究庫、軌道發射整備平台
  - **公共設施**：市立中央圖書館、地下捷運轉乘站、商業銀行與金庫大樓
  - **中世紀**：城塞修道院、海防關隘堡壘、中世紀雙層市集大廳
  - **沙漠遺跡**：絲路商隊大驛站、峽谷砂岩哨站、半沉沒古城遺跡
  - **海事生態**：海岸燈塔與碼頭倉庫、貨輪甲板與貨艙區、極地冰川觀測站

## 0.38.2（2026-11-27）

### 調整
- 樓梯移動速度改為與平地完全一致（1:1）：不再直接套用固定減速，而是依玩家實際移動方向量測 45° 樓梯坡度做 3D 速度等比補償，並同步修正視野晃動與腳步聲節奏；無論直上、直下、斜走、橫走階梯或在平地平台轉彎，體感與真實速度都跟在平地上行走／疾跑相同，不會按起來特別快或特別慢。
- 攀爬動作速度減慢 100%（耗時加倍為約 1.1 秒：收起物品 4 tick + 攀爬 18 tick），讓攀爬手感與過程更明確；攀爬途中隨時按下後退（`S`）、左（`A`）或右（`D`）即可中斷攀爬，並朝按下方向輕推離牆與立即舉回武器／道具。
- 大逃殺決賽圈半徑增加 5 格（從半徑 `2.5` 格擴大為 `7.5` 格，直徑 `15` 格），停留指定秒數後再縮到 0。

### 修正
- 近戰打碎玻璃／玻璃片／鐵欄杆改為依照每把刀各自的真實揮刀命中時機判定，不再所有刀共用同一組固定冷卻時間：現在會完全貼合每把刀自己的拔刀時間、左鍵／右鍵與連段揮刀前搖以及攻擊冷卻（輕刀出手快就破得快，重型武器前搖長就等刀真正揮到那一下才碎）。

## 0.38.1（2026-11-27）

### 調整
- 翻爬（跳起來再按空白鍵爬上方塊）只有大逃殺能用；大廳、團隊死鬥、佔點、槍王之王按空白鍵就是普通跳躍。

### 修正
- 翻爬完重新舉槍：舉槍動畫一播完就能馬上開鏡、開槍。以前伺服器把「收起槍」的時間也算進去，動畫結束後還要多等一下。

## 0.38.0（2026-11-27）

### 樓梯 45° 斜坡碰撞箱＋柵欄石牆 1 格高＋跳躍二段空白鍵無抖動翻爬（v0.38.0）

- **跳躍後再按空白鍵翻爬前方方塊（±45°、零抖動、第一人稱雙手撐起＋重新切刀／切槍）**：
  - **觸發條件**：離地跳躍狀態下，面向（**±45° 內**）任意有碰撞箱且最高**不超過自身頭部高度**的方塊（建築牆緣、貨櫃、石牆、柵欄等，頂端與上升路徑需淨空）再按一次**空白鍵**，即可平順爬上頂端（連爬冷卻 0.5 秒；跳傘與趴下時不會誤觸發）。
  - **徹底修復劇烈抖動**：將客戶端翻爬推進改在 `LivingEntity.travel` 當下執行並取消原版重力／碰撞擠壓，且伺服器不再每 tick 強行覆寫座標回扯，軌跡採「先垂直拉起過頂面、再跨上平台」避免擦到牆面，第一人稱視角完全平順無抖動。
  - **第一人稱雙手撐起＋武器重取動畫**：先迅速收起手上物品（同時中斷開鏡、換彈與補血／使用並鎖定動作，左右轉頭限制 **±45°**），接著第一人稱出現**雙手前伸抓邊＋向下撐起**的手臂動畫，爬上平台後重播原版舉起以及 **lrtactical 刀械重切刀**與 **TACZ 槍枝重舉槍**動畫（同步重置伺服器拔刀加速計時）。
  - **第三人稱與 Hitbox 同步**：第三人稱與伺服器／`F3+B` 判定框全程維持「雙手上抓撐起＋雙腿交替提膝＋身體前傾」與空手外觀同步。
- **正放樓梯改為 45° 平滑斜坡碰撞箱**：
  - 雙端所有正放樓梯（直階與內／外轉角）改用 **16 階微斜面（每階 0.0625 格）**碰撞形狀，搭配上下樓梯減速 **30%** 與下樓梯貼地降階，上下樓梯如同滑過 45° 斜坡完全不抖動。
- **柵欄與石牆碰撞高度改為 1 格高**：
  - 所有木柵欄、石牆與關閉中的柵欄門碰撞高度改為與外觀一致的 **1.0 格**（打開中的柵欄門維持可通過），一般走跑直接起跳就能跨越。
- **網路協定版本 33**（`big` 版本更新）：更新翻爬同步與封包版本，伺服器與客戶端需同步更新。

## 0.37.0（2026-11-27）

### 近戰右鍵破壞玻璃／鐵欄＋柵欄／石牆攀爬完整手感與跳傘優化（v0.37.0）

- **近戰武器右鍵重擊也能破壞方塊**：
  - 持任何近戰武器（`provinggrounds:melee`）在大逃殺允許破壞範圍內（或大廳允許記帳的玻璃），除了原本左鍵輕擊，現在**按右鍵重擊**也能直接打破玻璃、玻璃片與鐵欄杆（冷卻 14 tick，大廳玻璃照常於賽後或開局自動修復）。
- **柵欄／石牆空白鍵翻爬（收起物品、動作鎖定、視野限制與同步 Hitbox）**：
  - **視野面向檢查**：貼近任意木柵欄、石牆（或關閉中的柵欄門）且**視野大致面向牆面（±55° 內）**按下空白鍵才會觸發翻爬，不會在背對或側對牆面時誤爬。
  - **收起物品再攀爬與舉起演出**：手拿槍械、近戰武器或任何物品翻爬時，會先收起物品騰出雙手再翻爬上牆，第三人稱與第一人稱皆會暫時隱藏手持物品並取消開鏡／換彈；爬上牆頂後自動重播「切回該物品欄」的舉起動畫。
  - **翻爬期間禁用動作與左右轉頭限制**：翻爬全程禁止開槍、近戰攻擊、使用一般或特殊道具（正在吃藥／補血／喝藥水也會立刻中斷），並將左右轉頭角度硬鎖在牆面朝向 **±45°**（直接阻擋超出角度，乾脆卡住無橡皮筋回彈感）。
  - **動畫與 Hitbox 完全同步**：身體前傾＋雙手上抓撐起＋雙腿交替提膝上踏，伺服器與管理員 `F3+B` 部位判定框全程使用同一套攀爬姿勢矩陣。
- **跳傘操作與畫面優化**：
  - **鞘翅抬頭限制改為直接卡住**：滑翔抬頭到上限時直接在滑鼠輸入層擋住，不再有被往回拉動的橡皮筋感。
  - **修復下方提示重複堆疊**：提高大逃殺狀態提示欄高度避免與原版 ActionBar／物品名稱重疊，移除離地 50 格自動開傘時重複發送的第二行提示，並於跳離飛機後徹底清除殘留的「按下 Shift 離開」。
  - **落地立即結束跳傘狀態**：雙腳落地當下立即關閉降落傘／鞘翅並清除空中提示，同時保留 12 tick 摔落傷害免疫緩衝確保落地安全。
- **樓梯上下移動節奏一致化**：
  - 上、下樓梯時水平移動速度統一降低 **30%**（不中斷疾跑與視野不閃爍）。
  - 下樓梯新增自動貼地降階判定，即使高速跑步下樓梯也會穩穩踩過**每一個台階**而不飛越跳階，上下樓梯速度感完全相同。
- **網路協定版本 32**（`big` 版本更新）：擴充近戰破窗封包與新增攀爬同步封包，伺服器與客戶端需同步更新。

## 0.36.0（2026-11-27）

### 大逃殺電梯平衡＋8 大風格共 28 棟超大型高物資建築（v0.36.0）

- **大逃殺模式「電梯方塊」戰術平衡（大廳／創造／團隊模式維持原本即時傳送）**：
  - 大逃殺進行中且玩家非創造／旁觀模式時，踩電梯按跳／蹲需 **1.8 秒（36 tick）啟動讀條**，出發與目標兩層同步播放機械音與雲霧粒子讓附近敵人察覺。
  - 讀條期間**離開電梯方塊或受到傷害會立刻中斷搭乘**；成功到達後會發出明顯提示鈴並進入 **6 秒冷卻**。
  - 全 28 棟建築僅保留 4 棟超高建築設有單座電梯，其餘 24 棟改以多座寬 2～3 格安全樓梯攻防。
- **新增 4 大全新風格，共 8 種風格 × 28 棟超大型無木箱建築（UI 改為 2 列 × 4 欄分類分頁，每棟 34～52 個物資點）**：
  - **現代軍事 (4)**：聯合作戰指揮中心（36 點，保留單電梯）、都會大型購物中心（42 點）、綜合戰地醫院大樓（36 點）、**高戒備聯邦監獄要塞（45×35×20，48 點）**。
  - **工業倉庫 (4)**：超大型貨運物流中心（40 點）、重工業煉鋼鑄造廠（38 點）、渦輪發電廠主機房（36 點）、**重裝石油精煉廠園區（45×35×24，48 點）**。
  - **和風木造 (4)**：五重威嚴天守閣（38 點，保留單電梯）、大型和風溫泉旅館（38 點）、千本大佛殿與藏經閣（34 點）、**江戶二層連棟商店街（43×35×17，48 點）**。
  - **廢土科幻 (4)**：普羅米修斯生技實驗總部（42 點）、星際運輸艦巨型機庫（40 點）、反應爐能源要塞塔（38 點，改為單電梯）、**巨型機甲整備格納庫（45×35×25，50 點）**。
  - **都市地標 (3)**：**國立高級中學與體育館（49×35×19，52 點）**、**國際機場航廈與航管塔台（47×35×25，50 點，塔台保留單電梯）**、**四層立體環道停車場（41×33×23，44 點）**。
  - **歐式古城 (3)**：**哥德式雙塔大教堂（41×37×29，46 點）**、**十字軍王者石砌城堡（45×39×25，52 點）**、**巴洛克皇家大劇院（43×35×22，46 點）**。
  - **沙漠戰區 (3)**：**沙漠泥磚市集城寨（45×35×18，48 點）**、**荒漠黃金綠洲宮殿（43×37×22，48 點）**、**沙漠巨型階梯金字塔（43×43×24，46 點）**。
  - **海港極地 (3)**：**近海護衛驅逐軍艦（29×51×22，50 點）**、**穹頂生態溫室巨蛋（43×43×23，48 點）**、**極地雪山軍事基地（45×35×21，46 點）**。
- **網路協定版本 31**（`big` 版本更新）：伺服器與客戶端需同步更新。

## 0.35.0（2026-11-26）

### 大逃殺建築生成修復、大型無木箱建築重製與準星指向物資工具（v0.35.0）

- **修復玻璃片／石牆／鐵欄杆／柵欄與樓梯轉角連接**：
  - 生成建築結束後自動執行兩輪鄰接形狀更新（`updateFromNeighbourShapes`，含由上往下第二輪確保多層石牆與大片玻璃幕牆完全連接），不再出現單根不連接的方塊。
- **修復多樓層樓梯最後一階被挖空**：
  - 全數改用精準樓層連接樓梯（`staircaseZ` / `staircaseX`），最頂一階必定與上層地板齊平、上方淨空不卡頭，不再出現最後一階懸空或缺失；大型高樓並附設雙寬樓梯與電梯井。
- **重製 4 種風格各 3 棟（共 12 棟）大型／超大型高物資豐富內裝建築（每棟 28～36 個物資點，全程禁用木箱）**：
  - **現代軍事 (3)**：聯合作戰指揮中心（31×27×22，30 點）、都會大型購物中心（37×29×19，36 點）、綜合戰地醫院大樓（29×25×19，28 點）。
  - **工業倉庫 (3)**：超大型貨運物流中心（39×29×17，34 點）、重工業煉鋼鑄造廠（35×29×22，32 點）、渦輪發電廠主機房（31×27×19，30 點）。
  - **和風木造 (3)**：五重威嚴天守閣（31×31×27，32 點）、大型和風溫泉旅館（35×29×17，32 點）、千本大佛殿與藏經閣（33×27×21，28 點）。
  - **廢土科幻 (3)**：普羅米修斯生技實驗總部（37×29×20，36 點）、星際運輸艦巨型機庫（39×31×18，34 點）、反應爐能源要塞塔（29×29×25，32 點）。
  - 室內全面改以櫃檯、半磚掩體、工作桌椅、伺服器機櫃、花圃、病床、隔間玻璃牆與書架打造戰術交火掩體，**完全不使用任何木箱／木桶**；舊版工具手把上若殘留舊款 ID，右鍵會自動開啟選單重選。
- **「箱子生成點放置／刪除工具」改為準星指向判定＋即時 3D 預覽框**：
  - 拿在手上時自動顯示周圍黃色既有生成點，最遠可瞄準 **16 格**。
  - **放置工具**：瞄準處顯示**亮綠色 3D 預覽框**（若該格已有點位則改顯示**橘色提醒框**），右鍵精準放置在準星指向位置。
  - **刪除工具**：不會隔牆誤刪，瞄準黃框時該點放大為**亮紅色鎖定預覽框＋交叉線**，右鍵精準刪除。
- **網路協定版本 30**（`big` 版本更新）：更新建築藍圖清單與復原上限（10 筆），伺服器與客戶端需同步更新。

## 0.34.0（2026-11-26）

### 大逃殺「建築生成工具」（4 種風格 × 各 10 棟，共 40 棟）（v0.34.0）

- **新增管理員道具「建築生成工具」與「建築復原工具」**（創造模式 `Proving Grounds` 分頁或 `/pg give tool building_placer`、`/pg give tool building_undo`）：
  - **蹲下＋右鍵**（或未選定款式時右鍵）：打開分類選擇 UI，瀏覽 **現代軍事**、**工業倉庫**、**和風木造**、**廢土科幻** 4 種風格各 10 棟（共 **40 棟**），每棟均清楚命名並顯示佔地大小、物資箱數量與構造介紹。
  - **即時 3D 佔地預覽框**：手持工具時自動在前方空地畫出青色建築佔地大小與金色正門朝向指示框，飛行中也會自動對齊下方地面。
  - **右鍵直接生成＋自動登記物資點**：依你面向的方向旋轉擺放，在山坡／斜坡會自動往下補齊地基不懸空，並直接把建築內的物資箱點位登記進目前所在的大逃殺地圖。
  - **一鍵復原**：使用「建築復原工具」（或在選擇 UI 點「復原上一棟」／輸入 `/pg build undo`）可完整還原原本地形方塊並自動移除該次新增的物資點（最多保留最近 15 棟）。
- **網路協定版本 29**（`big` 版本更新）：新增建築工具雙向封包，伺服器與客戶端需一起更新。

## 0.33.3（2026-11-26）

### 分身、介面操作、同步轉身、斷線無敵修復與對戰模式調整（v0.33.3）

- **分身不顯示頭頂 ID**：殘影分身與掉線分身一律隱藏頭頂玩家名稱標籤。
- **修復打開 UI 介面無法跳躍**：開啟商店、背包、大地圖等介面時，除了前後左右移動外，現在按空白鍵也能正常跳躍（打字輸入框與聊天畫面仍自動暫停接管）。
- **站立／蹲下／趴下全面同步轉身**：取消原版站立時頭轉超過 ~45° 才帶動身體轉向的延遲，站姿與蹲姿現在跟趴下一樣，轉動視角身體與 Hitbox 即時同步轉向。
- **修復玩家斷線重連後不受任何傷害**：
  - 修復在迷你死鬥等 PvP 場地斷線後場地紀錄被清空、重連後被誤判為安全區而無敵的問題（重連依位置自動還原場地）。
  - 修復大逃殺與團隊模式斷線重連時殘留 `invulnerable`／原版登入無敵保護時間／殘留無實體化與保護計時的問題，並補齊大逃殺回歸時重新登記遊戲與同步隊伍。
- **佔點模式死亡不噴裝也不產墓碑**：玩家在佔點回合中陣亡時單純清空身上裝備與背包（整場特殊道具保留），地上不會掉落任何物品，也不會生成墓碑。
- **全面移除 C4**：移除商店與語系殘留中的 C4 項目。
- **團隊死鬥／佔點禁止拾取非本職業槍械**：非本職業限定槍種的槍械掉在地上時無法拾取（自由人無限制）。
- **「槍戰對決」改名為「槍王之王」**：大廳與介面顯示名稱統一改為「槍王之王」。
- **槍王之王丟棄槍械規則**：現在可以丟棄手上的槍械，但丟出的槍**只有丟棄者本人能撿回**（其他人無法拾取）；身上沒有武器滿 **5 秒**後會自動補發目前階段的武器，並同步清除剛剛丟棄在場上的武器。

## 0.33.2（2026-11-26）

### 蹲下 Hitbox 對齊、趴下手感與室內團隊特殊道具精簡（v0.33.2）

- **修復蹲下 Hitbox 整體偏高**：補上與原版 `PlayerRenderer.getRenderOffset` 相同的蹲下位移（`-0.125` 格），蹲下時 6 個部位框與人物模型完全重合。
- **趴下時禁止蹲下與靜走**：趴下與倒地爬行期間停用蹲下（潛行）與靜走按鍵，客戶端與伺服器同步阻擋，不會在趴姿觸發靜走降速／降音或蹲下狀態。
- **趴下動畫時間與冷卻各減半（-50%）**：移除原本放慢一倍的趴下過渡限制（由約 1.1 秒縮短為約 0.55 秒，伺服器與客戶端同步），趴下／站起冷卻預設改為 **0.5 秒**（設定鍵 `prone.cooldown_seconds_v2`）。
- **團隊模式移除不適合室內作戰的特殊道具**：從團隊死鬥隨機池（含賭徒釣竿掉落）與佔點選擇清單移除 6 種室內不合理道具——`重新跳傘器`、`多人重新跳傘器`、`多人重新跳傘指定器`（室內會傳到屋頂外）、`擬態`（團隊地圖沒有物資箱）、`雷神錘`、`雷神錘加強版`（室內天降與跨樓層落雷）；大逃殺模式不受影響。
- **殘影分身可用 2 次**：與臨時雪牆、地雷相同，殘影分身改為可使用 2 次（物品名稱顯示 `2／2` → `1／2` 與剩餘次數條）。
- **彈簧鞋改為可用 2 次（60% → 40%）**：第一次衝刺強度為原本的 **60%**，第二次為原本的 **40%**（在佔點模式中也支援同一回合內連續使用 2 次，用完 2 次才進冷卻）。
- **兩種護甲修復包調整**：
  - **護甲修復包**：修滿全身護甲耐久，並新增每件護甲**耐久上限 +25%（不可疊加）**。
  - **強化護甲修復包**：修滿全身護甲耐久，原本的耐久上限加成改為每件護甲**抗彈係數 +1.5%（不可疊加）**。
  - 已強化的防具在背包懸停提示會顯示「護甲強化：耐久上限 +25%」／「護甲強化：抗彈係數 +1.5%」。
- **佔點模式特殊道具依強度冷卻回合＋獨立調降商店加價**：
  - 使用後依強度冷卻：**弱 1 回合**（每回合皆可用）、**中 2 回合**（隔 1 回合）、**強 3 回合**（隔 2 回合）；快捷欄與選單同步顯示冷卻回合與剩餘回合數。
  - 大幅調降商店加價懲罰（原 10%／25%／50%），並為全部 51 種可用道具各自獨立定價（弱 **+2%～+8%**、中 **+8%～+16%**、強 **+18%～+28%**），管理員也可透過設定鍵 `arena.dom.gear.item_markup_overrides_v1` 單獨微調任何道具的加價比例。

## 0.33.1（2026-11-26）

### 趴下動畫重製與四肢／持槍 Hitbox 全面對齊（v0.33.1）

- **重製陸地趴下與爬行動畫**：修正原版趴下第一幀先垂直插進地板再慢慢躺平的問題，改為貼地平滑前傾趴下與起身，任何過渡幀都不會穿地；並取代原版在水裡的蛙式划水動作，改為低姿匍匐爬行與趴下持槍瞄準姿勢。
- **趴下身體即時跟著視角轉向**：取消原版視角轉超過 ~45° 才帶動身體轉向的延遲，趴下時轉動滑鼠身體立刻跟著轉向（伺服器端判定也同步）。
- **修復走路四肢 Hitbox 擺動方向相反**：改用與原版 Minecraft 渲染完全相同的 `Matrix4f` 變換鏈與樞軸算式，確保走路／跑步／蹲下／揮擊時手腳判定框與實際人物動畫方向 100% 一致。
- **修復趴下／站起過渡期間 Hitbox 瞬間切換**：Hitbox 改依 `swimAmount` 平滑曲線逐幀插值（伺服器與客戶端過渡速度同步），不再在按下趴下／站起瞬間直接瞬切。
- **修復持物、持槍與趴下爬行 Hitbox 不符**：同步支援手持一般物品、舉盾／拉弓／望遠鏡／長矛等使用動作、TACZ 第三人稱持槍與開鏡角度、開傘舉手，以及趴下爬行與趴下持槍姿勢；客戶端 F3+B 判定框與伺服器命中／防具部位判定全部共用同一套算式。

## 0.33.0（2026-11-26）

### 計畫書 10（流程、手感、物理、特殊道具與介面全面調整）

#### 大廳選角／選道具流程與選單升級
- 團隊死鬥與佔點改為：**大廳全員準備後強制跳出職業選擇畫面**；全員確認職業後（若是佔點且開啟特殊道具，會接著強制跳出特殊道具選擇畫面），全部選完才進入大廳 10 秒倒數，局內仍不可換職業。
- 移除大廳「我的職業」「我的特殊道具」下拉選單，改為「**更改職業**」「**更改特殊道具**」按鈕，點開專用介面選擇並瀏覽完整說明。
- 大廳中所有數字類設定（目標擊殺、時間、目標分數、擊殺倍率、隊數、自訂縮圈參數等）現在可以直接點中間輸入框鍵盤打數字（按 Enter 或點開即套用）。
- 商店 UI 新增「**職業介紹**」欄位，可隨時查看自己職業血量、限定槍種與全部 9 職業說明。

#### 職業血量、團隊補品與全模式助攻
- **職業血量調整**：自由人 100、突擊兵 90、重裝兵 110、狙擊手 80、工兵 100、偵察兵 100、支援兵 100、刺客 70、醫護兵 100。
- **團隊模式補品改版**：統一改為 **2 個 AI-2 急救包**，並在開局、**擊殺**、**助攻**與**死亡重生**時自動補滿。
- **全模式助攻旗幟與音效**：大逃殺、團隊死鬥、據點爭奪、槍戰對決與迷你死鬥在助攻時，準星下方會跳出青色「＋ 助攻」旗幟並播放專屬助攻音效。

#### 特殊道具調整與修復
- 兩把雷神槌半徑改為 **10 格**，普通版雷神槌每 0.2 秒隨機落下 **3 道雷**。
- 需要敵人的特殊道具（各式偵測器、欸你看、蟑螂、空間交換器、指定重新跳傘）在附近無敵人時也可以直接使用消耗，不會提示有沒有人受到效果。
- 兩個溜冰鞋在未撞牆時滑行速度會**線性加速**，速度過快撞牆會依速度比例受傷。
- `領域展開，但你沒抓到訣竅` 改名為 **`領域展開:刀戰`**，改為 95% 全員沒收除刀外物品、5% 抓到訣竅自己物品不沒收；並修復 15 秒歸還時連同領域展開本身一起歸還的 Bug；結界邊界改為實體碰撞（像撞到方塊一樣直接停下，不再有拉回感）。
- 擬態時會自動對準離自己最近的方塊正中心。
- 三個重新跳傘器在**非大逃殺模式**（大廳、團隊模式、場地等）也能正常使用與開傘降落。

#### 戰鬥、移動、Hitbox 與世界修正
- **空中即可趴下**：跳起來在空中就能直接按趴下鍵。
- **閃光盾閃光後自動銷毀**：長按右鍵觸發閃光後閃光盾自動損毀消失。
- **傷害指示器方向偏移**：指示方塊不再永遠以真實方向為正中央（消音器偏移更大），避免面向紅條正中直接鎖定消音敵人。
- **電梯方塊冷卻提示**：冷卻期間使用電梯會顯示剩餘秒數提示。
- **大逃殺與團隊死鬥移動規則**：大逃殺基礎移速改為原版 **85%**，團隊死鬥全面套用大逃殺移動規則（跑速、拔刀加速、跳躍高度與取消疾跑跳前衝）。
- **四肢動畫 Hitbox 與趴下 F3+B 修復**：玩家精準判定框的四肢會隨走路／跑步／攻擊／蹲下動畫擺動，且修復趴下時 F3+B 不顯示 hitbox 的問題。
- **標點縮小 50%**：標點記號與距離文字整體縮小一半。
- **爆炸方塊破壞增強**：爆炸武器或投擲物在允許炸毀方塊時，可炸掉爆炸範圍內爆炸抗性 1000 以下的任何可破壞方塊。
- **網路協定版本 28**：伺服器與客戶端必須一起更新。

## 0.32.1（2026-11-26）

### 修正
- 團隊死鬥、佔點、槍王之王結束（以及開局）時，會清掉場上所有特殊道具效果（地雷、煙霧、雪牆、領域展開…），跟大逃殺一樣。以前比賽結束時如果剛好在領域展開裡，被沒收的東西會在回到大廳後才還回來。
- 領域展開沒收的東西也會存進玩家資料：伺服器當掉、或領域結束時你不在線上，下次登入會自動歸還，不會不見。

## 0.32.0（2026-11-26）

### 計畫書 9（大型更新：職業重製、商店精簡、友軍誤傷、標點修復、17 種新特殊道具）

#### 友軍誤傷與爆炸物
- 所有模式（大逃殺、團隊死鬥、據點爭奪、槍戰對決）的大廳管理員設定新增「友軍誤傷：開／關」（預設關），只控制槍械子彈與近戰的友軍傷害。
- 任何投擲物與爆炸物一律對自己與隊友造成傷害，不受友軍誤傷開關影響。

#### 標點修正與倒地調整
- 修正標點沒有標在準星瞄準方向的問題。
- 標點會略過玩家與實體，直接標記到方塊上；標點提示音量降低 75%。
- 倒地後的移動速度提升為原本的 2 倍（30% → 60%）；團隊模式開啟倒地時，扶起時間為 5.5 秒（醫護兵 2 秒），無復活牌。

#### 商店減法與配件同頁分類
- 每類槍械精簡為 5 把特色分明的選擇（共 7 類 35 把），只保留這些槍裝得上的配件。
- 拿槍打開商店的配件頁，預設進入「可裝手上的槍」並於同一頁面依配件類型分區排列。

#### 9 種職業重製與開局 10 秒選角 UI
- 取消局內換職業；團隊死鬥與據點爭奪在開局 10 秒準備期會自動跳出「職業／特殊道具」選擇畫面。
- 9 種職業各自限定可購買槍種與專屬被動：自由人（全開放、商店八折）、突擊兵（移速 +20%、擊殺回 20 血）、重裝兵（正面減傷 10%、移速 -15%）、狙擊手（狙擊命中發光 0.5 秒）、工兵（自帶手榴彈＋瞬爆彈、擊殺刷新、自身爆炸 +20%、被炸減半）、偵察兵（移速 +10%、每 20 秒發光最近敵人 1 秒）、支援兵（4 格內隊友含自己每 30 秒補隨機投擲物）、刺客（拿刀移速 +30%、背刺 ×3、走路聲音 -50%）、醫護兵（4 格內隊友每秒回 1 血、扶人 2 秒）。

#### 特殊道具更名、調整與新增 17 種
- 全面更名為「特殊道具」。
- 回溯點／回溯點加強版二次使用時間改為 20 秒；定身球範圍半徑 +2 格（4.5 格）；臨時雪牆、擊退風暴彈、毒氣彈、定身球、磁人手榴彈碰到側牆可反彈 1 次、碰到地面立刻觸發；火焰鑽頭會穿透最厚 7 格方塊從對面噴射扇形傷害。
- 團隊死鬥改為僅開局免費發 1 個特殊道具，之後每累積擊殺 3 人、或連死 3 次未獲得時補發 1 個。
- 新增 17 種特殊道具：欸你看、欸你們看、欸幹你手上有蟑螂、領域展開，但你沒抓到訣竅、敵我不分、被害妄想症、123木頭人、磁人手榴彈、走火詛咒、簡陋的空間交換器、空間交換器、一雙溜冰鞋、送大家一雙溜冰鞋、顯示干擾器、過熱詛咒、無實體化、擬態。
- 網路版本 27：伺服器與客戶端必須一起更新。

---

### 佔點、團隊死鬥的特殊道具改版（使用者回饋：上一版像是硬塞進去）
- 佔點恢復職業（跟團隊死鬥一樣）。上一版的「自選三個、冷卻、長按 5 輪盤、商店買一次性特殊道具」全部拿掉，長按 5 又是投擲物輪盤。
- 大廳「特殊道具模式」開著時：
  - **佔點**：大廳與開局準備畫面可選「我的特殊道具」，整場選一種；每一回合只能用一次（下一回合戰鬥開始時恢復），準備階段不能用；用過的格子會變暗、寫「下回合才能再用」。選的越強，自己在商店買東西越貴：弱 +10%、中 +25%、強 +50%。
  - **團隊死鬥**：見上方計畫書 9 規則（開局發 1 個，累積 3 殺或連死 3 次無獲得再拿 1 個）。
  - 佔點擊殺不掉特殊道具；團隊死鬥改為直接拿，不掉在地上；槍王之王照舊掉在地上。
  - 團隊模式隨機到的只會是用得到的特殊道具（不會有信號槍、假箱、圈外庇護、重新跳傘）。
- 伺服器設定 `[arena.dom.gear]`：markup_v1（加價 %）、tier_overrides_v1（改單一道具的強度）。

### 調整
- 近戰武器從背後打（對方面向的反方向左右各 60 度內）傷害雙倍（刺客為三倍；設定 melee_backstab_multiplier_v1）。

### 修正
- 靜音靴、強心劑、隱形斗篷的加速在大逃殺以外（大廳、團隊死鬥、佔點、槍王之王）沒有效果，現在都有。
- 跳起來（腳離地）時不能再趴下。

## 0.31.0（2026-11-26）

### 新功能：佔點的特殊物品裝備（取代職業）
- 佔點不再有職業。開局一律是基本裝備：CZ75、大補、血量 100（商店沒有八折）。團隊死鬥照舊有職業。
- 大廳選佔點時，「我的職業」換成「特殊物品 1／2／3」三個下拉選單，每個人自己選三個（不能重複）。選單上會寫強度（弱／中／強）和冷卻秒數。
- 佔點裡特殊物品用完**不會消失**，而是進入冷卻：弱 30 秒、中 60 秒、強 120 秒。特殊物品格會變暗並顯示剩幾秒。每回合戰鬥開始時冷卻全部歸零；準備階段不能用。
- **長按 5** 打開特殊物品輪盤，選要用三個裡的哪一個（冷卻中的會變暗），再按 Q 使用。佔點的投擲物輪盤改成**長按 6**（選好一樣放到第 5 格）。其他模式不變。
- 基地商店新增「特殊物品」分頁：上面可以換三個裝備（準備時間、在自己基地裡）；下面可以買**一次性**的特殊物品（弱 $150、中 $300、強 $600），用完就沒了、不進冷卻，最多帶 3 個，也從長按 5 的輪盤選。
- 佔點擊殺不再掉落特殊物品；賭徒釣竿掉出的特殊物品在佔點會直接變成一次性特殊物品。
- 強度、冷卻、價格都可以在伺服器設定 `[arena.dom.gear]` 調（cooldown_v1、price_v1、tier_overrides_v1、extra_max_v1）。
- 網路版本 25：客戶端要一起更新。

### 調整
- 標點改成畫在畫面最上層，不會再被方塊擋住；小地圖、大地圖上也會顯示標點（自己黃色、隊友藍色）。
- 致盲珠的黑霧推進速度加倍（每秒 5 → 10 格）。
- 閃光盾耐久改成 50。
- 強心劑使用時自己受到的 10 點傷害不會再讓你被擊退（衝刺不會被卡一下）。
- 槍械距離減傷改成兩段：近距離全額，超過門檻固定減少。步槍、機槍 40 格內全額、之後 80%；衝鋒槍、手槍 25 格內全額、之後 70%；霰彈槍 10 格內全額、之後 50%；狙擊槍不減。
- 墓碑受重力：下面沒有方塊時會往下掉，裡面的東西跟著走；墓碑照樣不會被挖掉或炸掉。

- 近戰武器傷害平衡：所有刀子左鍵每刀 20（原本 40，3 刀死 → 5 刀約 2.5 秒）、右鍵重擊每刀 55（原本 400 一刀死 → 兩刀死）。伺服器設定 melee_light_damage_v1／melee_heavy_damage_v1 可調。

### 修正
- 刀子打破玻璃要等武器冷卻（約 0.5 秒），不能一直連點左鍵狂打。

## 0.30.1（2026-11-25）

### 修正
- 防彈：v0.30.0 改成「只算被打中部位」時，多算了那一件的原版護甲值，子彈傷害被多減了一層；現在恢復成只算防彈率（數值見下面的調整）。中彈時也不會再扣全身四件的耐久，只扣被打中的那一件。

### 調整
- 隊友一律顯示藍色：不管你是哪一隊，頭上名字、地圖上的隊友箭頭、擊殺紀錄裡的名字、標點，隊友都是藍色（敵人照原本的隊伍顏色）。
- 所有防具的防彈率改為原本的 50%：皮革 6%、鐵 12.5%、鑽石 20%、獄髓 25%。
- 閃光盾耐久改為原本的 45%（75 → 34）。
- 刀子的攻擊距離從 2 格縮短成 1.75 格。
- 取消槍械的距離減傷：遠近傷害一樣。重新平衡：因為防具防彈率減半，步槍、衝鋒槍、機槍的目標擊殺時間從 2.0 秒調成 2.2 秒、手槍 2.4 → 2.6 秒，穿鐵甲時跟以前差不多（約 2.5 秒）。霰彈槍、狙擊槍不變。

## 0.30.0（2026-11-25）

### 新功能
- 標點：按 X（可以在按鍵設定改）在準星指的位置標點，自己和隊友看得到標點和「離自己幾公尺」，隔著牆也看得到。標點顯示 5 秒：前 2 秒清楚、後 3 秒半透明，之後消失；再標一次會取代上一個。不同隊看不到。
- TACZ 槍托近戰的按鍵從 X 改成 Y（第一次開新版時自動改；自己改過的不會被蓋掉）。
- 一行匯入地圖：`/pg map import auto <資料夾> <地圖名稱>`，自動偵測地圖大小、匯入、畫好小地圖與大地圖。

### 調整
- 防彈改成只算「被打中的部位」那一件防具：打頭只看頭盔、打身體或手看胸甲、打腳看護腿（腳的下段看靴子）。不會再把全身四件的護甲加在一起，耐久也只扣被打中的那一件。

### 移除
- 跑酷開始方塊、跑酷結束方塊（有嚴重 BUG）。地圖上已經放的會自動消失，上面的排行榜文字也會自動清掉。跑庫塔不受影響。

## 0.29.0（2026-11-25）

### 計畫書 7

**新功能**
- 大逃殺新增「決賽圈」：最後一階段圈縮到半徑 2.5 格，停留一段時間後再縮到 0（快速 30 秒、標準 45 秒、慢速 60 秒；自訂方案可以在大廳調）。決賽圈期間不再掉空投。
- 掉線分身（所有比賽模式）：比賽中掉線，原地會留下一個跟你一樣、不會動的分身，可以被打死。分身被殺就跟真的死掉一樣（大逃殺東西掉進墓碑）。在時限內回來而分身還活著，就回到分身的位置和血量繼續。超過時限（預設 5 分鐘）會被移出比賽。
- 團隊死鬥、佔點、槍王之王新增「倒地」開關（大廳設定，預設關）：開啟後受到致命傷會先倒地，隊友可以按 F 扶起；最終死亡才算擊殺。佔點全隊都倒地就算全滅。

**介面**
- 大廳與 HUD 介面設定裡「點一下換下一個」的設定（地圖、縮圈、玩法、槍械、特殊物品、炸毀方塊、分隊、倒地、我的職業、HUD 模式篩選、戰績面板開法）改成下拉選單：點一下展開全部選項，直接選。
- HUD 介面設定：每個元件的「文字透明度」和「背景透明度」分開調。
- 打開箱子的畫面改版：左邊是跟物品欄一模一樣的背包（玩家模型、防具、特殊物品欄、背包欄、副手），右邊是箱子；可以在箱子畫面裡直接穿防具、放特殊物品。兩塊的位置可以在 HUD 介面設定的「箱子畫面」拖曳。
- 墓碑畫面改版：左邊是自己的背包畫面（跟按 E 一樣，可以直接穿防具、放特殊物品），右邊是墓碑主人的背包畫面（東西在他死前的位置）。
- 大廳移除「開始」按鈕：開始遊戲只剩「全員準備」或管理員按「強制所有人準備」。
- 大逃殺取消「前置準備」：全員準備後直接 10 秒倒數登機（倒數中不會受傷）。
- 商店配件依類型分組（瞄具、槍口、握把、槍托、彈匣、雷射…），瞄具從低倍率排到高倍率。
- 商店防具改成格子（左到右：皮革、鐵、鑽石、獄髓；上到下：帽、胸甲、褲、靴），每一欄可以一鍵「購買整套」。

**特殊物品**
- 移除「假槍聲」（身上和箱子裡的會直接消失）。
- 雷神錘、雷神錘加強版：範圍半徑 5 → 20 格。
- 回溯點（含加強版）：記錄位置的特效所有人都看得到。
- 彈簧鞋：衝刺距離約 3 倍。
- 毒氣彈：不再有「失去方向感」；改成「不可控的洗腦工具」有失去方向感（15 秒）。
- 急救針：沒有倒地時使用，立刻回復 25 血。
- 多人重新跳傘器、多人重新跳傘指定器：範圍 3 → 5 格。
- 靜音靴：15 秒內移動速度 +100%（不和拿刀、強心劑疊加）。
- 腎上腺素改名「強心劑」：使用時自己受 10 傷害（不會致死）、移動速度 +50%；效果期間倒地的話，倒地後前 5 秒可以使用任何物品。
- 臨時雪牆與四種地雷都可以用 2 次（名稱後面顯示剩幾次）；地雷不再有放置上限。

**修正**
- 子彈可以穿過鐵柵欄、樹葉、木門、木製活板門、梯子、鐵鍊（原本槍械包把 TACZ 的「子彈穿過」清單清空了，連樹葉都會擋子彈）。客戶端模組包已同步更新。
- 電梯方塊：修正傳下去又被傳回上面、走上去什麼都沒按就被傳走（改成按鍵按下那一下才觸發，傳送後 1 秒冷卻）。
- 自訂縮圈的預估時間會跟著數值即時更新（含決賽圈）。

## 0.28.0（2026-11-24）

### 計畫書 6

**新特殊物品（12 個，箱子裡會開到）**
- 不可控的洗腦工具：自己半徑 25 格內所有玩家（包括自己）15 秒內不能開物品欄、不能按 F 互動、不能切換快捷欄。
- 定身球：丟出去，落地處半徑 2.5 格內所有玩家（包括自己）3 秒不能移動、不能跳，可以轉視角。
- 火焰鑽頭：丟出去不會往下掉，10 秒沒碰到方塊就消失；鑽進方塊後持續 7 秒，方塊後方扇形範圍（約 4×4×4）內的所有玩家每秒燒傷 5 點（持續 3 秒）。
- 回溯點／回溯點加強版：第一次用記錄位置（不會用掉），60 秒內再用一次回到那裡；60 秒沒用自動消失。加強版回去時血量也恢復成記錄時的值。記錄的位置有只有自己看得到的特效。
- 賭徒釣竿／沒救的賭徒釣竿：四種結果各 25%，可能掉出特殊物品並增加最大生命，也可能受到大量傷害、最大生命下降並震盪（沒救的版本數值兩倍）。最大生命的增減持續到這場結束。
- 雷神錘：準心指的地點水平 5 格內隨機落雷，每 0.2 秒一道、持續 5 秒。雷神錘加強版：範圍內每個玩家每 0.5 秒被雷打中一次、持續 5 秒。兩種都會打到自己。
- 重新跳傘器、多人重新跳傘器、多人重新跳傘指定器（大逃殺）：把自己／身邊 3 格內的玩家／準心地點 3 格內的玩家傳送到你上方 300 格，跟跳機一樣重新鞘翅滑翔。身上的胸甲落地後自動穿回去。

**新功能**
- 跑酷開始方塊、跑酷結束方塊：拿結束方塊右鍵開始方塊連結，再放下結束方塊；踩開始方塊計時、踩結束方塊停止，開始方塊上方顯示排行榜。
- 縮圈新增「自訂」方案：大廳可以調階段數、每階段等待與縮圈時間、圈速度、開場等待、最後一圈大小。
- 「炸毀方塊」改成四種：關／全部／只有槍械（爆炸彈）／只有投擲物。
- 跳傘改版：不再有降落傘物品、不鎖快捷欄（空白鍵開關傘、傘衣外觀照舊）；鞘翅滑翔、自由落體、開傘中都不能使用任何物品，落地後才能用。

**介面**
- 打開箱子的畫面改成左邊箱子、右邊自己的物品欄。
- 大逃殺也能按戰績鍵（Caps Lock）開戰績面板，看得到誰已經死亡、誰被復活祭壇救過。
- HUD 介面設定：新增「模式」篩選（大逃殺／團隊模式／全部）、每個元件的透明度、原版藥水效果圖示也能調位置大小與開關。
- 商店：先分大類再分小類，每種槍最多 10 把，防具照強度排；手上槍能裝的配件格子換顏色；新增垃圾桶（關閉商店時才真的刪掉，關之前都可以拿回來）。

**職業、補給、佔點**
- 修復團隊死鬥、佔點的職業選擇不見；開始前在大廳也能先選職業。
- 職業裝備照專用格發放（槍 1、2，近戰 3，補品 4，投擲物 5），團隊模式也能用輪盤切換；速補算補品。
- 補品、投擲物專用格用完時，先補同樣的物品，沒有就補同類型。
- 佔點拿掉烽火台光柱，只畫佔領範圍的邊框，站多遠看起來都一樣粗。

**修正與調整**
- 團隊死鬥、佔點的隊伍名單不再有「孤狼」。
- 拿掉上一版的補品／投擲物「互換」：改成專用格有東西、背包又滿時，可以放進快捷欄 6～9 格。
- 團隊模式獲勝音效音量減半；佔點每回合勝利／失敗都有音效。
- 擊殺圖示與擊殺音效對所有生物都有效。
- 近戰武器可以打破玻璃。
- 修復集束手榴彈爆炸沒有聲音；修復「炸毀方塊」開著時 M67 不會破壞方塊。
- 遊戲結束時關上地圖範圍內所有木門；物資箱會被炸掉，比賽結束修復地圖時不會修回來。
- 大地圖、小地圖下一圈的邊框加粗（白圈的 65%）。
- 修復開著介面時不能走動。
- 敵方重生區懲罰只在團隊死鬥有效，範圍加大 7 格。
- 毒氣彈：修復畫面整個變黑（改成模糊）；咳嗽音量 +50%。
- 隱形斗篷、靜音靴都不會產生腳步粒子。
- 震盪的畫面搖晃加倍。
- 煙幕彈半徑 +3，只有平放的圓柱範圍內是實心煙霧。
- 急救針說明改成「只有在扶起隊友時與自身倒地狀態時才能使用」。
- 扶起隊友、復活祭壇：要在範圍內、準心對著隊友／祭壇按 F 才開始讀條；準心離開就中斷，受傷、移動不會中斷。
- 「強制開始」改成「強制所有人準備」；所有模式全員準備後倒數 10 秒開始。
- 閃光盾：耐久減半、閃光效果時間減半（冷卻不變）。
- 移除 variantbarrels 木桶模組（客戶端模組包已同步拿掉）。地圖裡原本是它的木桶的位置會變成空氣，原版木桶不受影響。

## 0.27.0（2026-11-24）

### 修正與調整
- 比賽中也可以調整 HUD：大逃殺大地圖（M）上方、團隊模式商店底部多了「HUD 設定」按鈕。
- 修正子彈彈道常常消失：優化模組 Entity Culling 會把又小又快的子彈當成「看不到」而不畫，已把 TACZ 子彈、手榴彈、特殊物品投擲物列為一定要畫（客戶端模組包的設定）。
- 降落傘：自己第一人稱改用沒有傘繩的傘衣模型，傘繩不再擋住視野（別人看你照舊有傘繩）。
- 圈外傷害的受傷聲音量降低 75%。
- 大逃殺爆炸物（RPG、榴彈、手榴彈等）會炸毀地圖範圍內的方塊，大廳可以設定開關（「炸毀方塊」，預設開）。箱子、祭壇、墓碑不會被炸掉，被炸掉的方塊不掉落，比賽結束自動還原。
- 補品、投擲物的專用格（第 4、5 格）已經有別的物品時，在物品欄 Shift 點背包裡的補品／投擲物會直接互換（原本的放回背包），不再沒反應。

## 0.26.0（2026-11-24）

### 拔刀跑速
- 拿出近戰武器後，要等拔刀動畫播完才有跑速加成（所有模式）。每把武器的拔刀時間可在伺服器設定 melee_draw_ticks 調整。

### 效能
- 小地圖、指北針、大逃殺 HUD 改成一次送出整批繪圖，減少每幀送給顯示卡的指令數（spark 實測原本佔畫面時間約 6.5%）。
- 客戶端模組包加入 5 個優化模組（都來自 Modrinth、已核對檔案雜湊）：
  - Embeddium 0.3.31：重寫地形繪製（Sodium 的 Forge 版），FPS 提升最多
  - ImmediatelyFast 1.5.5：文字、HUD、物品圖示整批繪圖
  - Entity Culling 1.11.3：牆後看不到的實體、箱子不畫
  - FerriteCore 6.0.1：減少記憶體用量（伺服器也裝）
  - ModernFix 5.27.91：加快啟動、減少記憶體（伺服器也裝）
- 移除效能分析工具 Spark（伺服器與客戶端都拿掉，檔案移到 mods-backup）。
- 若發現畫面怪怪的（縮圈牆、據點光柱、降落傘、連接玻璃顯示不正常），回報後可以單獨拿掉 Embeddium 測試。

### 電梯方塊
- 新增「電梯方塊」：站在上面跳躍 → 傳送到正上方最近的電梯方塊；站在上面蹲下 → 傳送到正下方最近的電梯方塊（最遠 64 格，目標上方要有 2 格空間）。

### 準星
- 點狀準心縮小到原本的 65%，黑框加粗、加深，比較清楚；空手和拿槍時一樣大小。

### 介面大小與 HUD 自訂
- 固定原版「介面大小」為 3，本模組所有介面都以 3 重新排版：主選單、大廳、商店變得比較不擠，按鈕變小、間距加大；大廳的提示文字不會再被按鈕蓋住，設定太多時左欄可以用滾輪捲動。
- 新增「HUD 介面設定」（主選單首頁）：大逃殺與團隊模式的 HUD 元件（小地圖、存活人數、指北針、淘汰訊息、比分、擊殺紀錄、戰績面板…共 15 個）都可以拖曳移動、滾輪放大縮小、右鍵顯示／隱藏，畫面上有預覽方框。
- 同一個畫面的「其他」分頁可以調整點狀準心、擊殺音效與音量、受擊方向指示、佔點光柱、敵方重生區紅牆、戰績面板開法、提示文字大小。
- 版面設定存在每位玩家自己的 config/provinggrounds-hud.json。

### 降落傘
- 新增「降落傘」物品：從上飛機到落地，降落傘固定放在快捷欄第 9 格，快捷欄鎖在這一格，不能換格也不能丟掉。
- 開傘時頭上會出現傘衣、雙手舉高，自己抬頭也看得到；收傘時傘衣收起，恢復自由落體。開傘、收傘一樣按空白鍵。
- 開傘後就算不按方向鍵，也會朝面向的方向慢慢往前飄（設定 chute_drift，預設每秒 4 格），按後退可以停住。
- 落地、淘汰、比賽結束時降落傘會自動收回，快捷欄恢復正常。
- 開傘、收傘有明顯的音效（展開的「啪」聲、收起聲），附近的玩家也聽得到。

### 毒氣彈
- 視野模糊改成逐漸變模糊、逐漸恢復清晰。
- 咳嗽聲換成真人咳嗽錄音（公眾領域素材，4 種隨機、已過濾雜音），一陣咳 1～3 聲，不再像打噴嚏。
- 失去方向感改成：視角每 3～5 秒換一個隨機方向和速度，持續慢慢偏移；用滑鼠可以拉回來，不再強制移動。

### 其他修正
- 槍聲方向性：槍包裡的立體聲槍聲（Suffuse、TACZ 內建、CS2 刀包，共 1,074 個）轉成單聲道，所有槍聲都聽得出方向。（改在客戶端 tacz 資料夾，原檔備份在 C:\mcdatapack\backups\tacz_stereo_20261124）
- 管理員按 F3+B 時，會畫出精準命中判定的頭、身體、手腳框。
- 隱藏 TACZ 持槍時「按 [ ] 互動」的字樣。
- 大逃殺隊數 0 顯示「全體孤狼」。
- 從箱子拿一般物品時，先放背包，背包滿了才放快捷欄第 6～9 格。

## 0.25.0（2026-11-24）

### 互動與準星
- 新增互動鍵 F：開門、開箱、墓碑、祭壇、扶起隊友。拿槍時右鍵只開鏡，不會再誤開門、箱子、墓碑；空手時右鍵照舊能用。
- 扶隊友、啟動祭壇改成按一下 F 自動讀條，不用再蹲著。走出範圍、開槍、用物品、用特殊物品或受傷都會中斷。
- 準星下方會顯示「F 開啟」「F 扶起」之類的小字，開鏡時不顯示。
- 準心改成一個點。
- 槍托近戰從 F 改到 X。

### 提示不擋視野
- 畫面中央的大標題全部改成上方一行小字，約 3 秒淡出。
- 擊殺時準星下方會彈出小圖示，爆頭和連殺各有不同樣式。
- 擊殺有新音效，連殺越多音越高。
- 團隊模式和迷你死鬥的右上角有擊殺紀錄。

### 團隊死鬥／佔點／槍王之王
- 團隊死鬥和槍王之王死亡後倒數 3 秒才重生，重生後有 5 秒保護（開槍就結束）。
- 轉帳不再有冷卻。
- 掉線 5 分鐘內回來照原本狀態繼續，超過才會被移出比賽。
- 槍王之王：同時多出來的擊殺會帶到下一階段；隊伍人數變了，晉級門檻也跟著重算。
- 防蹲點改版：進入敵方重生點 18 格內，先警告 2 秒，之後每秒受傷（2、7、12…，最多 100）。接近時會看到半透明紅色邊界。
- 佔點：開放的據點有光柱、地面範圍框，顯示字母和距離。據點不在視野內時，畫面邊緣有箭頭指方向。
- 按住 Caps Lock 顯示戰績面板。
- 大廳可以開特殊物品，擊殺敵人會掉特殊物品。
- 商店上架所有槍，共 122 把。
- 管理員測試指令：`/pg arena debug`。

### 其他
- 迷你死鬥 10 連殺以上被終結時，全服公告。
- 新增跑庫塔計時，有個人最佳和前 3 名排行榜，管理員用 `/pg parkour` 設定起點、終點和排行榜位置。
- 大逃殺隊伍數可以設成 0，全員都是孤狼。
- 小地圖上自己的標記改成綠色加黑框。
- 網路版本 20，伺服器和客戶端都要換新版。
- 方塊還原：比賽結束後把地圖裡所有被破壞或放置的方塊（含箱子內容）改回原樣，不再只修玻璃；修正還原後玻璃片不會互相連接、變成一條一條的問題。
- 只有大逃殺會破壞方塊：其他模式和大廳裡，子彈打不破玻璃，爆炸不會炸掉方塊，燃燒彈不會放火（傷害照舊）。
- 新增匯入新地圖：把存檔放進 map_imports，用 `/pg map import` 在伺服器開著時匯入，自動放到相距 5000 格的空位並登記（步驟見 docs/MAP_IMPORT.md）。
- 方塊還原不會動到物資箱。
- 大廳裡所有人都按「準備」就自動開始遊戲，不用再按「開始遊戲」。
- 大逃殺倒地後的移動速度加快 50%（從原本的 20% 變成 30%）。
- 被任何攻擊打中都不會被擊退（子彈、近戰、槍托、爆炸、手榴彈）；只有衝擊波、擊退盾、彈簧鞋會推人。
- 任何模式都可以一個人開始（方便測試）。

## 0.24.0（2026-11-24）

### 回饋修正
- 空投改成高風險高回報：每個空投保底 1 把頂級主武器（栓動狙擊、重機槍、頂級步槍）、2 件鑽石／獄髓防具、1 個背包（三級 70%、二級 30%）、2～3 個高級配件（高倍鏡、擴充彈匣、消音器）、2～3 個高級補品、1～2 個投擲物、4～6 組子彈；特殊物品模式開著時再保底 1 件特殊物品（設定 airdrop_chance）。平均每箱約 10.5 件（高階箱約 4.9 件）。
- 戰利品表由 tools/make_airdrop_loot.py 產生，改清單後重新執行即可。
- 不死圖騰改版：觸發時回到 50 血、額外生命值 +25、恢復效果 I 10 秒；不再播螢幕中間的圖騰動畫，粒子保留、音效音量 50%（設定 totem_heal、totem_absorption、totem_regen_seconds、totem_sound_volume）。
- 被裝了消音器的槍打中時，受擊指示器寬 3 倍（只看得出大概方向）。
- 小地圖發現敵人改成要「真的看到」：64 格內（蹲下 40、趴下 24）、準星附近 25 度內（16 格內 45 度）、頭身腳三點至少看到兩點、連續看到約 0.5 秒才標記（設定 [spotting]）。
- 復活牌全隊共用：只要隊伍裡有一個活著的隊友撿到，其他存活隊友也都可以到祭壇復活（撿到時全隊會收到提示；右上角顯示全隊的復活牌數）。
- 縮圈時間重調：快速約 5 分鐘（3 階段、間隔 30 秒、圈速度最快是疾跑的 0.95 倍、開場多等 45 秒）、標準約 12 分鐘（4 階段、75 秒、0.6 倍、90 秒）、慢速約 20 分鐘（5 階段、112 秒、0.5 倍、90 秒）。每種方案的圈速度與開場等待現在各自設定（鍵名 _v3）。
- 新增管理員指令 /pg circle：查看三種方案的所有縮圈數值與估計時間；/pg circle set <方案> <ratios|interval|speed|first_wait> <值> 修改（寫回設定檔、下一場生效）；/pg circle reset <方案> 還原。
- 新增槍械模式（大廳「槍械」，可以和特殊物品模式同時開）：全部、手槍、霰彈槍、衝鋒槍、步槍、機槍、狙擊槍、爆炸性（火箭筒、榴彈發射器）、投擲物。箱子、空投、祭壇復活裝備裡不是這一類的槍換成同類隨機一把；投擲物模式把槍換成投擲物、拿掉子彈與配件。
- 大逃殺設定畫面簡化：分成「比賽」與「隊伍」兩區、一列一項（標籤＋值）；縮圈顯示估計時間；一般玩家只看文字、只有「準備」與「返回」按鈕，管理員才有設定按鈕與開始按鈕。
- M 選單首頁改成「開始遊戲」和「場地選擇」：開始遊戲 → 模式列表（大逃殺）；場地選擇 → 大廳、訓練場、迷你死鬥、跑庫塔，座標與舊版相同。場地寫在伺服器設定 [venues]（ID|名稱|旗標|座標），之後要加場地只要加一行。進場規則：大廳、訓練場是安全區；迷你死鬥可以互打、死掉在場內隨機重生；訓練場與迷你死鬥給無限彈藥箱；跑庫塔清槍；所有場地血量上限 100、恢復與飽食（同舊版）。
- 舊版的跑庫塔計時、迷你死鬥擊殺計分還沒移植（舊資料包沒有裝在模組版伺服器上）。
- 新模式：團隊死鬥、佔點、槍王之王（照舊版規則，機制模組化）。M →「開始遊戲」選模式，管理員可以調目標擊殺、時間、目標分數、擊殺倍率。金錢改用模組自己的系統，不再需要 gd656killicon。所有數值在伺服器設定 [arena]。
- UI 商店：對戰中在自己基地按 M 打開，214 個商品分類顯示（手槍、衝鋒槍…配件、近戰、投擲物、防具），自由人八折；也可以換職業、轉帳給隊友。
- 管理員指令 /pg arena start|stop|money|info。
- 網路版本 16 → 19，伺服器與客戶端都要換新版。
- 版本選擇：大版本（新增三個遊戲模式、UI 商店、管理員指令、槍械模式、大廳畫面改版）。

## 0.23.0（2026-11-23）

### 槍械平衡
- 不改槍械包，依每把槍的射速重新決定每發傷害：步槍、衝鋒槍、機槍沒穿甲約 2 秒、全套鐵甲約 2.5 秒（近距離、全部打身體）；手槍沒穿甲約 2.4 秒；栓動狙擊打身體 2 發、沒穿甲爆頭 1 發；霰彈槍近距離 2 發。需要的發數不會超過彈匣容量。
- 距離減傷統一：步槍、機槍 30 格外逐漸降到 70%（60 格）；衝鋒槍、手槍 20 格外降到 60%（40 格）；霰彈槍 5 格外降到 30%（15 格）；狙擊槍不減傷。
- 子彈不再吃原版護甲值，只算防彈係數（重新設定：皮革 12%、鎖鏈／金 18%、鐵 25%、鑽石 40%、獄髓 50%、海龜殼 12%，只減一般部分，穿甲部分照打），穿什麼甲慢多少對每把槍都一致；護甲耐久照樣會掉。
- 所有數值在伺服器設定檔 [gun_balance]、[bulletproof] 可以調。

### 墓碑
- 墓碑畫面改成跟物品欄一樣的分區：防具、副手、背包、特殊物品、背包 27 格、快捷欄 9 格（位置跟死前一樣），下面是自己的物品欄。
- 在箱子或墓碑裡 Shift+左鍵防具：自己那個部位空著就直接穿上。

### 回饋修正
- 假槍聲改成一定用手上那把槍的槍聲；手上沒有拿槍時不能使用（物品不會用掉）。
- 修正：假槍聲還是沒有聲音。改成跟 TACZ 自己開槍時送給其他玩家的槍聲完全一樣（第三人稱槍聲、帶這把槍的外觀），用 TACZ 的「送給附近玩家」功能播放。
- 修正：敵人也吸得到復活牌。撿牌時除了檢查我們自己的隊伍，也要求原版計分板隊伍相同，並在伺服器記錄寫下每次是誰撿的。

### 縮圈
- 三種模式的整體時間重新調整（地圖半徑 300～450）：快速約 8.5～10 分鐘（3 階段、間隔 60 秒）、標準約 14.5 分鐘（4 階段、間隔 95 秒）、慢速約 20.5 分鐘（5 階段、間隔 115 秒）；開場第一次縮圈前額外多等 90 秒；圈的移動速度上限是玩家疾跑的一半。設定鍵名改成 _v2，伺服器上的舊數值不會蓋掉新預設。

- 版本選擇：大版本（新的槍械平衡系統、墓碑畫面）。

## 0.22.1（2026-11-23）

### 回饋修正
- 修正：致盲珠會把使用者自己致盲。現在使用者本人不受自己的黑霧影響（隊友仍會）。
- 修正：護盾泡泡擋不住大傷害。原因是 TACZ 的部分子彈屬於「無視無敵」的傷害類型、而且穿甲傷害是分兩次扣的；現在泡泡觸發的那一下（同一發的所有部分）全部擋掉。
- 煙幕彈半徑改成 5 格，以自己為中心的圓形（圓頂）煙霧。
- 修正：假槍聲沒有聲音。TACZ 的槍聲只會綁在「活的實體」上播放，音源改成看不見的盔甲座。
- 切槍動畫跑完前不能開鏡（避免用開鏡取消切槍後搖）；一直按著開鏡鍵的話，動畫跑完會自動開鏡。
- 隱形的玩家不會出現在敵人的小地圖、大地圖上（含偵測器的強力發光）；隊友照常看得到。
- 防具 Shift＋左鍵：身上同部位已經有穿時直接互換（換下來的放回原本那一格）；背包、快捷欄、箱子都適用。
- 版本選擇：小版本（修正、數值）。

## 0.22.0（2026-11-23）

### 回饋修正
- 靜走時跟蹲下一樣，不會從方塊邊緣掉下去。
- 上飛機前的準備時間不會受到傷害；上飛機時自動回到滿血（100）；被淘汰後也保持滿血。
- 修正：射擊移動中的玩家要往前多瞄才打得到。原因是精準命中用目標「現在」的位置檢查，但 TACZ 會把目標往回推到開槍者看到的位置（延遲補償）；現在改成用目標最近 0.6 秒內的位置檢查。
- 新增：打開背包拿起配件，右鍵點槍就能直接裝上（只有相容的配件有作用；舊配件換到游標上）。
- 新增：對局中的地圖會顯示復活祭壇（紫色十字，冷卻中是灰色）。祭壇所在的區域載入過一次後就會記下來。
- 特殊物品在對局外（大廳）也可以使用，方便測試；對局中只有存活的參賽者能用。
- 版本選擇：大版本（新的裝配件方式、地圖祭壇標記）。

## 0.21.0（2026-11-23）

### 回饋修正
- F3 的功能只有管理員能用：一般玩家看不到 F3 除錯畫面（座標等），碰撞箱（F3+B）、區塊邊界（F3+G）也打不開。
- 一般玩家的進階顯示（F3+H：物品 ID、耐久數字）常駐關閉。
- 可以主動替換特殊物品欄的物品：在箱子或墓碑裡 Shift+左鍵另一個特殊物品會互換；物品欄畫面裡用滑鼠拿特殊物品點特殊物品欄也會互換。
- 創造模式的物品欄分頁也看得到並能使用背包欄與特殊物品欄（在盔甲欄右邊）。
- 版本選擇：大版本（新的權限限制與操作方式）。

## 0.20.0（2026-11-23）

### 回饋修正
- 特殊物品模式可以開關：大廳選單（管理員）或 /pg special mode on|off；關閉時箱子不出特殊物品、不能使用、不顯示特殊物品格。
- 背包可以放在物品欄裡帶著（可以拿去給隊友）；撿到更高級的會自動換上，舊的放進物品欄。
- 舉著擊退盾時移動速度 -25%（設定 shield_speed_penalty）。
- 修正：背包裡的防具按 Shift＋左鍵可以直接穿上。
- 除了擊退盾，特殊物品的效果都會影響自己和隊友（設定 friendly_fire）。
- 擊退盾的外觀改成跟原版舉盾一樣。
- 本模組所有物品都可以在創造模式的「Proving Grounds」分頁拿到。
- 特殊物品模式開啟時，快捷欄右邊多一格特殊物品格，上方提示要按的鍵（使用／衝撞／傳送）。
- 打掉殘影分身的人會發光 3 秒，所有人都看得到（設定 decoy_reveal_seconds）。
- 版本選擇：大版本（新的開關、介面、背包規則改變）。
- 網路版本 15 → 16，伺服器與客戶端都要換新版。

## 0.19.0（2026-11-23）

### 第四份計畫書 A：小修
- 第一次縮圈開始前沒有白色邊界：畫面上的白牆、地圖上的白圈都不顯示，也不扣圈外血；淺藍色的下一圈照常顯示。
- 隱形改版：看不到隱形者的人，連他的護甲、手上的槍都看不到；隊友照樣看到半透明。隱形時跑步沒有粒子，腳步聲保留。
- 飛機上所有人強制第三人稱，所有人的名條都隱藏；跳傘後回到第一人稱，才看得到隊友名條。
- 跳出飛機後 2 秒內維持隱形與無敵（設定 jump_invisible_seconds）。
- 登機後 5 秒內不能跳傘，畫面顯示倒數（設定 board_lock_seconds）。
- 非管理員任何時候都固定第一人稱（F5 沒反應），管理員不受限。
- 所有人任何時候都不能主動把物品放進副手（F 鍵、點副手格、拖曳都不行）。
- 煙霧彈消散聲音量減半（客戶端設定 smoke_dissipate_volume）。
- 版本選擇：大版本（新設定、視角與副手規則改變）。

### 第四份計畫書 B、C、D：特殊物品系統
- 物品欄的背包欄上方多一格「特殊物品欄」，只放得下特殊物品；其他格子（快捷欄、背包、副手、箱子）都不收特殊物品。
- 按「使用特殊物品」鍵（預設 Q，可在按鍵設定修改）使用，用完就消失。
- 按鍵預設改成：特殊物品 Q、丟棄 G、切換射擊模式 B、倍鏡倍率 V、趴下 C、物品欄（背包）Tab、靜走 Shift、蹲下 Ctrl。新版第一次開遊戲時自動套用一次，之後自己改的不會被蓋掉。

### 移動方式與腳步聲
- 按方向鍵往前走會自動奔跑（不用按疾跑鍵；開槍、瞄準、使用物品、蹲下時不會自動跑）。
- 新的「靜走」鍵（預設 Shift）：走得比較慢，腳步聲比較小；蹲下改成 Ctrl。按鍵都可以自己改。
- 奔跑的腳步聲比原版大、傳得比較遠；不同材質地面的聲音差異加大，比較好分辨。
- 新設定 [movement]：auto_sprint、quiet_walk_speed、step_volume_sprint／walk／quiet、step_material_contrast。
- 四種箱子都約每 10 箱出現 1 件，強力物品比較少見（權重在 data/br/loot_tables/special.json）。
- 動作鎖定：倒地時不能開槍、用物品、放置破壞方塊、開箱子，但可以丟、撿、切換快捷欄、使用特殊物品；隱形斗篷期間只能移動、撿、丟。
- 新增 34 種特殊物品：致盲珠、腎上腺素、隱形斗篷、彈簧鞋、6 種偵測器、臨時雪牆、擊退盾、擊退風暴彈、3 種假箱、4 種地雷、信號槍、煙幕彈、不死圖騰、護盾泡泡、傳送珠、靜音靴、毒氣彈、急救針、2 種護甲修復包、圈外庇護、雷達脈衝、假槍聲、殘影分身。
- 管理員指令：/pg special list、/pg special give <ID>、/pg special simulate <次數>。
- 設定：伺服器設定檔新增 [special] 區段（所有秒數、半徑、傷害、機率都可以調）。網路版本 14 → 15，伺服器與客戶端都要換新版。
- 物品貼圖目前是程式生成的占位圖。

### 聲音方向與命中判定
- 新版第一次開遊戲時自動打開原版的「方向性音訊」（HRTF），戴耳機時聲音的前後、上下方向更好分辨；之後自己關掉不會再被打開。
- 精準命中：子彈要打到人物模型（頭、身體、手、腳，會跟著身體方向轉）才算數，不再是比模型厚的方柱（站立、蹲下適用；趴下、游泳照舊）。設定 precise_hitbox、hitbox_tolerance。

## 0.18.1（2026-11-22）

### 回饋修正
- 受擊指示器確定為紅色細長方形：貼著螢幕邊緣，沿邊緣長度是原本的 125%、往畫面內的厚度是原本的 75%，不透明度較高。
- 版本選擇：小版本（只調整顯示數值）。

## 0.18.0（2026-11-22）

### 回饋修正
- 地圖上的空投標記縮小為原本的 35%。
- 新的空投箱外觀（原創的軍用補給箱：橄欖綠鋼框、側面橘黃警示條紋、頂面吊帶十字與白色標記），掉落中與落地後都套用。
- 修正：可以在使用補品或投擲物的過程中用輪盤換物品。現在長按 4／5 開輪盤時會中斷正在使用的物品（投擲物不會被丟出），輪盤開著時也不能使用物品。
- 第 3 格改為近戰武器專用；所有槍（包含手槍）都放第 1、2 格；開局時沒有自己帶近戰武器的玩家會隨機拿到一把（清單在設定 random_melee）。格子圖示改成刀。
- 受傷指示器更明顯：長度變 125%、寬度變 75%、更不透明。
- 最終圈直接縮到半徑 0。
- 縮圈速度變成原本的 75%。
- 地圖上 65% 的箱子生成點會生成箱子（原本 50%）。
- 設定變更：移除 pistol_guns、新增 random_melee；你的伺服器設定檔已一併改好（縮圈比例、縮圈速度、箱子機率）。
- 版本選擇：大版本（第 3 格規則改變、新設定）。

## 0.17.0（2026-11-22）

### 回饋修正
- 鞘翅滑翔的抬頭限制改為 75 度（從正下方算，最高只到水平線下 15 度）。你的伺服器設定檔已一併改好。
- 移除 lrtactical 近戰武器自帶的 +20% 移動速度（匕首、爪刀、棒球棍，以及 CS2 刀具包的刀）。拿近戰武器時的速度就是原版 100%。
- 指北針：取消半透明黑底、貼齊螢幕最上方、寬度減少 15%、高度減少 25%，顯示目前方位的三角形與角度改到方位條下方。
- 新增自動補位：第 4 格補品、第 5 格投擲物拿在手上用完時，會自動從背包或第 6～9 格找同一種物品補上。
- 版本選擇：大版本（新功能：自動補位）。
- 小地圖（與下方的縮圈資訊）貼齊左上角；存活與隊伍指示器縮小 35% 並貼齊右上角。
- 修正：站在圈外扣血時像被擊退。原因是原版受傷後會把伺服器的移動速度強制送回玩家，並讓畫面晃動；圈外傷害現在兩者都不做。
- 箱子主要物品抽取次數最高上限 +2（2～5 → 2～7 件），所有配件出現機率提高約 50%（模擬：每箱平均配件數 低階 0.66 → 1.20、中階 0.89 → 1.47、高階 1.42 → 2.29、空投 1.20 → 2.04）。

## 0.16.0（2026-11-22）

### 第三份計畫書 A～D ＋ 受擊方向指示器
- 縮圈牆更淡：目前圈的白色牆不透明度 15%、下一圈的淺藍環 7.5%（依你的指定，取代計畫書寫的 50%）。可在客戶端設定 circle_wall_opacity、circle_next_opacity 調整。
- 指北針：大逃殺中畫面上方中央顯示方位條，中央顯示目前面向的角度（1～360，正北是 360），條上標示每 30 度的角度與北、東、南、西（北是金黃色）。轉動時平滑捲動，方向和小地圖一致；開大地圖時與大廳中不顯示。可在客戶端設定關閉或調整大小、位置。
- 箱子不再刷出近戰武器（玩家開局自帶）；/pg loot simulate 會顯示近戰武器數量（應為 0），建置時也會檢查。
- 配件相容指示器：物品欄、箱子、墓碑等畫面中，滑鼠停在槍上時，能裝上它的配件格子變成半透明亮橘黃；停在配件上時，能裝它的槍變色。游標上拿著槍或配件時也會標示。子彈、補品等不會被標示。
- 新增受擊方向指示器：受傷時螢幕邊緣出現紅色漸淡方塊，代表攻擊來的方向（上 = 前、下 = 後、左右 = 左右），轉頭時會跟著移動，約 1.5 秒淡出。
- 新的客戶端設定：circle、compass、compat_highlight、damage_indicator 四個區段。
- 版本選擇：大版本（新功能與新設定）。網路版本沒變，但這些都是玩家端的功能，客戶端要換成新版才看得到。

## 0.15.0（2026-11-22）

### 修正：開著介面無法移動
- 開著物品欄、箱子、墓碑、地圖、選單等任何介面時，可以用移動鍵走動（打字時不會走）。
- 原因：v0.11.0 起客戶端與伺服器兩個開關的預設都是關閉，而且已存在的設定檔不會跟著預設值改。
- 修正方式：兩個設定改名（客戶端 enabled_v2、伺服器 ui_walk_allowed_v2），預設都開啟；舊設定檔裡的關閉值會被忽略，所以朋友的舊設定檔也會自動變成可以走。伺服器設定還沒同步時也視為允許。
- 你的伺服器（provinggrounds-server.toml）與 Prism 客戶端（provinggrounds-client.toml）的設定檔已經改成新的開啟設定。
- 新增 /pgwalk 指令：在聊天欄顯示會不會接管移動鍵，不會的話是什麼原因。
- 版本選擇：大版本（設定項目改名）。

## 0.14.0（2026-11-22）

### 測試回饋修正
- 飛機上所有人隱形、不會受傷、不能攻擊或開槍；同隊隊友看得到彼此的半透明身影。跳出飛機後恢復。
- 跳傘：鞘翅回到原版（取消速度上限），只限制抬頭角度；開傘後按空白鍵變成自由落體（原版掉落），再按又開傘，可以反覆切換（間隔 0.5 秒）；降落傘的水平速度提高 50%（每秒 8 → 12 格）。
- 近戰武器（lrtactical）可以放進第 3 格（手槍格）；開局與登機時清空物品但保留近戰武器放第 3 格；手上拿近戰武器時移動速度是原版的 100%。
- 移動速度改回原版的 80%（縮圈速度上限仍是疾跑速度的 65%）。
- 修正：狙擊槍（DVL-10、L115A3）、榴彈槍等打中人會擊退。原因是槍械包的爆炸彈藥開了爆炸擊退，已在伺服器的 TACZ 設定關閉。
- 修正：模組玻璃（例如連接玻璃）被打破後，開局不會修回去。
- 本場數據畫面改成回到大廳後才顯示（聊天欄的精簡版照舊在結束時出現）。
- 大廳也沒有飽食度，可以一直跑；畫面上不顯示飢餓條，護甲條移到右邊原本飢餓條的位置。
- 小地圖縮小 25%（顯示範圍不變）。
- 設定變更：新增 melee_speed_multiplier；移除 glide_max_speed；speed_multiplier 0.8、chute_horizontal 12（你的伺服器設定檔已一併改好）。
- 版本選擇：大版本（操作方式改變、新設定、網路版本 14，伺服器與客戶端都要換新版）。

## 0.13.2（2026-11-22）

### 修正
- 坐上飛機時不再顯示原版「按下 蹲下 離開」的提示（飛機上要按空白鍵跳傘，不能蹲下離開）。快捷欄上方「按 空白鍵 跳傘」的提示照常顯示。
- 版本選擇：小版本（介面修正）。這是玩家端的修改，客戶端要換成新版才有效。

## 0.13.1（2026-11-22）

### 平衡調整
- 縮圈速度上限改為玩家疾跑速度的 65%（約每秒 3.15 格，原本約 4.21 格）。你的伺服器設定檔已一併改好。
- 版本選擇：小版本（只改數值）。

## 0.13.0（2026-11-22）

### 平衡調整
- 背包每一排多開 2 格：一級 7 格、二級 14 格、三級 21 格（設定 backpack_columns，取代原本的三個格數設定）。
- 背包掉落機率提高（一級提高最多、三級最少）：低階箱 一級 18%；中階 一級 12%、二級 16%；高階 二級 20%、三級 17%；空投 二級 26%、三級 46%。
- 玩家移動速度提高 15%，縮圈速度維持原樣（縮圈速度係數同步調低）。你的伺服器設定檔已一併改好。
- 版本選擇：大版本（背包設定的結構改變）。

## 0.12.1（2026-11-22）

### 跳傘：抬頭角度修正
- 鞘翅滑翔的抬頭限制改成從正下方往上算：預設 85 度，也就是最高只能看到水平線下 5 度，不能拉高滑翔。
- 設定 glide_pitch_up_max 的意思跟著改（90 = 可抬到水平、180 = 原版可抬到正上方）。
- 版本選擇：小版本（修正數值的意思，沒有新功能或新設定）。

## 0.12.0（2026-11-22）

### 跳傘：鞘翅速度與抬頭限制
- 鞘翅滑翔的最高速度改為每秒 10 格（上下與水平合計）。
- 滑翔時視角最多只能往上抬 85 度。
- 新設定 [battle_royale.skydive]：glide_max_speed、glide_pitch_up_max，之後想調整可以直接改設定檔。
- 版本選擇：大版本（設定檔新增項目）。網路版本沒變，但限制是在玩家端執行，所以客戶端也要換成新版才會生效。

## 0.11.0（2026-11-22）

### 測試回饋修正
- 跳傘改用原版鞘翅：跳出飛機直接滑翔；按空白鍵或離地 50 格自動開傘，開傘後不能回到鞘翅。原本的自由落體速度公式移除。
- 修正落地判斷：落在樹葉等方塊上時一直被當成在空中（鞘翅不會刪除、不能趴下、輪盤不出現、可以無限開收傘）。
- 趴下修正：人物模型與第一人稱鏡頭都會趴下（原因是 TACZ 的匍匐功能每一刻都把姿勢清掉）。
- 槍放錯格子時，除了提示也會自動放回拿起來的那一格。
- 從箱子 Shift 拿到背包，背包格立刻解鎖，不用關掉畫面。
- 物品欄快捷欄第 1～5 格空著時顯示用途圖示（大型槍、手槍、補品、投擲物），鎖住的背包格顯示鎖頭。
- db_short 算手槍（設定 pistol_guns 可以再加其他槍）。
- 圈外傷害減半；所有縮圈方案的開場第一次縮圈都多等 1 分鐘。
- 新增墓碑：被淘汰不噴裝，身上所有物品（含背包）收進死亡位置的墓碑，任何人右鍵就能查看並拿取，拿空自動消失，一局結束全部清除。
- 開著任何介面都不能移動（伺服器設定 ui_walk_allowed，預設關閉，對所有玩家生效）。
- 新管理工具：箱子生成點刪除工具（刪最近的一個並閃紅框）、箱子轉換工具、地圖繪畫工具（右鍵選地圖、確認後執行）。
- 「PG 管理工具」分頁加入數據看板、四種箱子、祭壇、三種背包。
- 修正：復活牌有機會被當成一般物品放進背包。
- 設定變更：skydive 區段改為 auto_chute_height／chute_sink／chute_horizontal；新增 pistol_guns、first_wait_extra_seconds、ui_walk_allowed；圈外傷害預設改為 1.0／1.5（你的伺服器設定檔已一併改好）。
- 版本選擇：大版本（操作方式改變、新方塊、新設定、網路版本 13，伺服器與客戶端都要換新版）。

## 0.10.2（2026-11-22）

### A10 其他模組的繁體中文
- lrtactical 的醫療品、手榴彈、近戰武器、提示文字、設定介面全部改成繁體中文（原本只有簡體，繁中玩家看到的是英文）。
- 連接玻璃（connectedglass）、各種木桶（variantbarrels）的方塊名稱、Fusion 的警告畫面、TACZ 缺的兩個設定項目也都翻好了。
- 新增盤點腳本 tools/lang_audit.ps1：列出每個模組還缺哪些繁中翻譯。
- 末日裝飾（doomsday_decoration，1152 個方塊名稱）只有管理員布置地圖會看到，依計畫書「只做玩家常看到的」先不翻。
- 版本選擇：小版本（只有翻譯）。

## 0.10.1（2026-11-22）

### 整體檢查與優化
- 數據看板：文字只在數據更新或切換畫面時重新排版（所有看板共用一份），看板多時更省效能。
- 本場數據畫面：亮點與排行在開啟時計算一次，不再每一幀重算。
- 清掉程式裡沒用到的引用（不影響遊戲）。
- 遊戲內行為沒有改變。
- 版本選擇：小版本（效能優化與程式整理，沒有新功能、設定或存檔結構改變）。

## 0.10.0（2026-11-22）

### 計畫書 C：移植準備（為日後移除 TACZ／lrtactical、升級版本做準備）
- 新文件 docs/PORTING.md：列出所有用到 TACZ／lrtactical 的地方、所有 Forge 專屬功能，以及日後怎麼改。
- 建置時自動檢查：TACZ／lrtactical 的程式只能放在 compat/ 資料夾，放錯地方建置會失敗。
- 祭壇復活的基礎裝備（P320 手槍、兩個 AI-2）改寫在設定檔 [battle_royale.respawn_kit].items，日後換成自製物品只要改設定。
- 子彈傷害、戰利品模擬的分類改成用標籤判斷，不再寫死物品 ID。
- 已實測：開發環境拿掉 TACZ 與 lrtactical 後，伺服器仍能正常啟動（槍相關功能自動停用，箱子會是空的）。
- 遊戲內行為沒有改變。
- 版本選擇：大版本（設定檔結構改變：新增 [battle_royale.respawn_kit] 區段）。

## 0.9.0（2026-11-22）

### B6～B10 管理員工具物品
- 新的創造模式分頁「PG 管理工具」，或用 /pg give tool <名稱>（all = 全部五個）取得。只有 OP 或創造模式能使用，一般玩家右鍵只會看到「沒有權限」。不會出現在箱子裡。
- 浮空文字工具：右鍵開啟輸入畫面，輸入文字（可打中文、可 Ctrl+V 貼上，最多 100 字，支援 &6 這類色碼）後按確認或 Enter，在你頭上方建立一段永遠面向玩家的文字。重啟伺服器後仍然存在，開局／結束的清理不會刪到。
- 清除浮空文字工具：右鍵刪除 16 格內離你最近的一個浮空文字，聊天欄顯示刪掉的內容與距離。只會刪這個工具建立的文字。
- 箱子生成點放置工具：右鍵在你的位置新增生成點（跟 /pg loot add 同一套規則）：同一格不會重複、不在地圖範圍內會提示、大逃殺進行中不能新增。刪除請用 /pg loot remove。
- 箱子生成點顯示工具：右鍵顯示所有生成點（黃色方框，可穿牆看到，只畫 64 格內的），再右鍵隱藏。只有你自己看得到，新增或刪除點位時會即時更新，登出後自動關閉。
- 復原刪除文字工具：右鍵把最後刪掉的文字放回原位置，再按一次復原前一筆，最多保留 10 筆，重啟後仍在。指令 /pg text undo 效果相同。用 /kill 等其他方式刪掉的文字無法復原。
- 新設定 [admin_tools]：text_delete_range、text_undo_max、spawn_view_range。
- 版本選擇：大版本（新物品＋新設定區段＋網路版本 12，伺服器與客戶端都要換新版）。

## 0.8.0（2026-11-22）

### B5 數據看板
- 新方塊「數據看板」（創造模式「機能方塊」分頁）：放下後，方塊上方會浮空顯示大逃殺的累計數據（站在 32 格內才看得到）。只有 OP 或創造模式能擺放與破壞。
- 個人數據（預設）：每個人看到的都是自己的：名稱、等級與距離下一級還差多少 XP、場數、勝場、勝率、擊殺、死亡、助攻、K/D、單場最高擊殺、全服名次（勝場與擊殺各一）。
- 右鍵看板：切換到「全服排行」（前 10 名，自己不在前 10 名時最下面另外顯示自己的名次），再按一次切回。
- 蹲下＋右鍵：排行換排序（勝場 → 擊殺 → K/D → 等級 → 助攻）。切換只影響自己，不影響旁邊的人；重新登入回到個人數據。
- 每打完一場、升級時數字會自動更新；排行每 10 秒更新一次，只傳給站在看板附近的人，看板放很多個也不會增加負擔。離線的玩家也會出現在排行裡。
- 外觀先用暫時的黑色方塊，之後可以換美術。
- 版本選擇：大版本（新方塊＋網路版本 11，伺服器與客戶端都要換新版）。

## 0.7.0（2026-11-22）

### B4 本場數據
- 每場結束時自動開啟「本場數據」畫面：獲勝隊伍與玩家、本場時間；亮點卡片（MVP、最高擊殺、最高助攻、最高傷害、最長存活、扶起隊友最多、祭壇復活最多）；全體玩家排行表（名次、隊伍、擊殺、助攻、傷害、存活時間、XP），自己那一列會標亮，中途離線的人標「離線」。
- MVP 分數 = 擊殺×3 ＋ 助攻×1.5 ＋ 傷害÷100 ＋ 扶起×2 ＋ 祭壇復活×3 ＋ 獲勝隊伍 5 分，從所有人選；同分比擊殺、傷害、存活時間。權重在設定 [battle_royale.result] 可調。
- 某項全場都是 0 時顯示「無」；並列時最多列 3 人，其餘顯示「等 N 人」。
- 聊天欄同時輸出精簡版，畫面關掉也看得到；每個人另外收到一行自己的成績。
- 回到大廳時畫面自動關閉；也可以按 Esc 或「關閉」。
- 新指令 /pg result：所有玩家都能用，重看最近一場。其他 /pg 指令仍然只有 OP 能用。
- 玩家資料改成分模式記錄（目前只有大逃殺），舊存檔的擊殺、死亡、助攻、勝場會自動搬進大逃殺的數據，不會遺失；每場的數據也會累計進去（B5 數據看板會用到）。
- 版本選擇：大版本（存檔結構改變＋網路版本 10，伺服器與客戶端都要換新版）。

## 0.6.0（2026-11-22）

### B3 背包系統
- 物品欄畫面（E）新增「背包欄」，在副手格正上方，只能放一～三級背包。
- 主背包依背包等級開放：一級 5 格（最下列前 5 格）、二級 10 格、三級 15 格；沒有背包時全部鎖住。鎖住的格子蓋上灰色，不能放也不能拿。只在 BR 對局中生效，大廳與創造模式不受影響。
- 撿到（或從箱子拿到）比身上更高級的背包會自動換上，舊背包掉在腳邊；同級或較低級的拿不起來並提示。背包不能放在其他格子。
- 背包被拿下或換成低級時，鎖住格子裡的物品自動搬到還開著的格子，放不下的掉在腳邊，不會消失。
- 被淘汰時背包會跟著掉落；開局、祭壇復活時沒有背包。重新登入、重生後狀態保持一致。
- 舊版界伏盒背包已從箱子移除，改成每個箱子額外擲一次背包：低階 12%（一級）、中階 8% 一級／12% 二級、高階 15% 二級／15% 三級、空投 20% 二級／40% 三級。
- 新設定 [battle_royale.backpack]：backpack_level1_slots／level2／level3。
- 已知小問題：創造模式的物品欄分頁裡，背包欄會疊在快捷欄第 2 格上（只影響創造模式的管理員）。
- 版本選擇：大版本（新系統＋物品欄結構改變＋網路版本 9，伺服器與客戶端都要換新版）。

## 0.5.0（2026-11-22）

### B2 快捷欄規則與快捷輪盤
- 快捷欄專用格（只在 BR 進行中、參賽者、非創造模式時生效）：第 1、2 格大型槍、第 3 格手槍、第 4 格補品、第 5 格投擲物，第 6～9 格其他物品。槍不能放背包、第 6～9 格或副手。
- 從箱子 Shift 拿、從地上撿：自動放到對的格子。已有兩把大型槍／一把手槍時拿不起來並提示；可用滑鼠拿起箱子裡的槍、點自己同類的槍互換。
- 補品、投擲物：第 4／5 格放一種，其他種類或多出來的放背包；背包沒空間時提示「背包已滿」。
- 任何會違規的點擊（滑鼠、拖曳、數字鍵、F 鍵）都會被整筆還原，物品不會消失。`/give` 等其他方式拿到的違規物品每半秒自動整理，放不下的掉在腳邊。
- 長按快捷欄 4 開補品輪盤、長按 5 開投擲物輪盤（0.25 秒，跟著按鍵設定）：滑鼠指向、放開按鍵選取；可以邊走邊選，倒地時不能開。
- 祭壇復活落地時發：皮革全套、P320 手槍（第 3 格）＋一份手槍子彈、兩個 AI-2 小醫療包（第 4 格）。
- 新設定 [battle_royale.hotbar]：hotbar_rules_enabled、wheel_hold_seconds。
- 版本選擇：大版本（新系統＋新設定區段＋網路版本更新，伺服器與客戶端都要換新版）。

## 0.4.0（2026-11-22）

### B1 跳傘改版
- 跳出飛機改為按**空白鍵**（飛到航線尾端仍會自動跳出）。
- 跳出後自動穿上「跳傘翼裝」（無法脫下），落地、淘汰、斷線重登時自動移除。
- 自由落體：視角往下看越多掉越快（俯角 90 度＝每秒 30 格），越平越往前飛（俯角 0 度＝每秒前進 15 格、下沉 10 格），不能往上抬頭滑翔。
- 自由落體按空白鍵開傘：每秒下沉 5 格，WASD 控制方向（最多每秒 8 格）；再按空白鍵收傘。開／收傘 0.5 秒冷卻。
- 空中不會摔傷、不會被擊倒、不能趴下。
- 祭壇復活也走同樣的跳傘流程，基礎裝備改為落地後才發。
- 其他玩家自由落體時會顯示頭朝下的俯衝姿勢。
- 新設定（battle_royale.skydive）：俯角範圍、自由落體/開傘速度、冷卻秒數。
- 版本選擇：大版本（操作方式改變＋新增設定區段）。

## 0.3.0（2026-11-22）

計畫書 A 第三批。

- A7：鐵箱、金箱改成木桶造型（鐵色、金色），三種箱子都有開蓋狀態
- A11：開著任何介面（物品欄、箱子、地圖、選單…）時可用移動鍵走動；正在打字、按鍵設定等畫面不受影響。可在客戶端設定 `provinggrounds-client.toml` 關閉或排除特定畫面
- A12：容器畫面按住 Shift＋左鍵掃過格子，經過的每一格物品都會快速移動

為什麼是 0.3.0：改變玩家操作方式（介面中走動、Shift 拖移），並新增客戶端設定檔，依規則屬於大更新。

## 0.2.0（2026-11-22）

計畫書 A 第一、二批。

- A1：縮圈圈邊最快速度改為疾跑的 80%（`max_speed_factor` 0.8）；`/pg status` 顯示走路 3.2、疾跑 4.2 格/秒與縮圈上限
- A2：marker 匯入、地圖產生完成時聊天欄附上耗時
- A3：介面文字全部改走語言檔、全部繁體中文（大逃殺、即將推出、北…），取消全大寫加字距排版
- A4：登機、跳傘、開傘、祭壇復活的操作提示只剩 HUD 一條，不再重複
- A5：經驗值條隨時隱藏；血量一律用數字血條（大廳依實際最大血量 20）；飢餓條只在大逃殺隱藏
- A6：管理員拖移玩家名字換隊（或點名字再點隊伍）；登機倒數中可「取消準備」退出本局，人數不足時取消開局；已準備人數移到右側
- A8：所有箱子主 pool 抽 2～5 次；彈藥 pool 低階 1 次、中高階 1～2 次、空投 3～4 次；新增 `/pg loot simulate <階級> <次數>`
- A9：箱內彈藥數量為一組的 25%～100%
- A13：遊戲結束音效音量 0.5（`end_sound_volume`）
- A14：所有防具最大耐久 ×2（`armor_durability_multiplier`）

為什麼是 0.2.0：新增設定項目（設定檔結構改變）、改變管理員換隊的操作方式，依規則屬於大更新。

## 0.1.0（2026-11-22）

重新編號為測試版。內容等同舊編號 1.0.5，另加：

- 版本號改為單一來源（`gradle.properties` 的 `mod_version`），遊戲內主選單右下角與 `/pg status` 顯示版本。
- `/pg status` 顯示 BR 走路、疾跑速度與縮圈圈邊速度上限。
- 縮圈圈邊速度上限預設改為疾跑速度的 80%（`max_speed_factor` 0.8，約 3.4 格/秒）。
- `tools/release.ps1` 改為完整發佈流程：檢查、更新版本號與更新紀錄、建置、舊 jar 移到 `mods-backup`、提交、標籤、推送、GitHub Release。
- CI 不再在標籤上建立 Release（改由本機發佈腳本負責，避免重複）。

為什麼是 0.1.0：計畫書指定目前這批功能為 0.1.0 起點。

## 0.0.0 ～ 0.0.4（舊編號 1.0.0 ～ 1.0.4）

更早的測試版，對照見 docs/VERSIONS.md。
