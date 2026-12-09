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

更早版本（`0.0.0 ～ 0.49.0`）已封存至 [docs/CHANGELOG_ARCHIVE.md](docs/CHANGELOG_ARCHIVE.md)
