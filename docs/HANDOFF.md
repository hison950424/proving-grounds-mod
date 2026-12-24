# 交接文件（精簡版，上限 150 行）

> 最後更新：2026-12-24　目前版本：**0.44.0**（1.20.1 Forge 47.3.0＋TaCZ 1.1.8＋LR Tactical 0.4.3）
> 工作分支：`port/tacz-1.20.1`（從標籤 v0.44.0／8fc2415 建立）。`feat/upgrade-mc26`、`main`、`backups/` 不可動。

## 規則摘要
- 一律繁體中文；不 push、不 reset --hard、不執行部署腳本（`一鍵部署.bat`、`tools/deploy.ps1` 由使用者手動執行）。
- 一次只開一個施工討論串；完成建置測試 → 更新本檔 → 本機 commit 後停止。
- 建置指令：`./gradlew.bat clean check build --no-daemon --offline --console=plain`（成品 `build/libs/provinggrounds-0.44.0.jar`）。
- 平常不讀改 `CHANGELOG.md`、`docs/CHANGELOG_ARCHIVE.md`。

## 批 1（已完成）
- 從 v0.44.0 建立 `port/tacz-1.20.1`；`libs/` 內 `tacz-1.20.1-1.1.8-hotfix.jar`、`lrtactical-1.20.1-0.4.3.jar` 都在。
- 離線建置與測試通過（含 checkGunModIsolation、checkNoMeleeLoot）。
- `feat/upgrade-mc26` 的 CLAUDE.md／GEMINI.md 未提交修改（各多 1 行）已放進 git stash（訊息「feat/upgrade-mc26 的 CLAUDE.md/GEMINI.md 未提交修改」），另有補丁備份在 scratchpad。

## 待使用者測試
- 手動執行部署（`一鍵部署.bat`）後進 1.20.1 客戶端與伺服器，確認 TaCZ 槍械、大逃殺、大廳可正常載入。

## 後續批次（尚未做）
- 自製戰術玻璃、使用者調整過的新版身法。
- 醫療包、投擲物、閃光盾、近戰、自製槍械與配件不移植（沿用 TaCZ／LR Tactical）。
- 槍包製作方向：照 TaCZ Wiki 教學，用 Blockbench（基岩版實體模型）做模型、文字編輯器寫 JSON；順序＝先跑通範例槍 → 只改數值名稱 → 換貼圖模型 → 最後才做動畫。資料夾／zip 分 assets 與 data，名稱僅小寫英數底線。
