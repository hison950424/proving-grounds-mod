package com.provinggrounds.data;

import com.provinggrounds.config.PGConfig;
import com.provinggrounds.modes.br.MapHazards;

import java.util.ArrayList;
import java.util.List;

/**
 * 檔案: MapFeatures.java
 * 目的: 大地圖旁邊的「本地圖特色」說明（第 25 批）。由伺服器依地圖與目前設定組出文字，隨 {@link com.provinggrounds.network.MapLabelsPacket}
 *   送給客戶端；所有數字（傷害、間隔、秒數、機率、熱點）都從實際設定讀，不寫死。沒有環境機制的地圖也有出箱率與熱點等內容。
 *   純文字組裝的部分（{@link #describe(Facts)}）不碰設定與世界，可單元測試；{@link #of} 負責從設定與地圖收集 {@link Facts}。
 * 執行者：伺服器（客戶端只用 {@link Item}）。
 */
public final class MapFeatures {

    private MapFeatures() {}

    /** 一條說明：標題（一行）與內文（客戶端自動換行）。 */
    public record Item(String title, String text) {}

    /** 組文字需要的全部數字（與設定、地圖脫鉤，方便測試）。 */
    public record Facts(
        String mapName, double radius, int planeHeight,
        MapHazards.Kind kind, boolean hazardsOn,
        double toxicDamage,
        double acidDamage, int acidFirst, int acidIntervalMin, int acidIntervalMax, int acidDuration, int acidWarning,
        int quicksandSlowLevel,
        double blizzardDamage, int blizzardSlowLevel, int blizzardFirst, int blizzardIntervalMin, int blizzardIntervalMax,
        int blizzardDuration, int blizzardWarning,
        int bellCount, int bellGlowSeconds,
        int castleCloseSeconds, int castleCooldownSeconds, double castleClosedChance,
        int cargoFirst, int cargoInterval, int cargoSail, int cargoStay, int cargoContainers, boolean cargoPort,
        int balloonStations, int balloonRise, int balloonRange, int balloonExpose, double balloonHealth, int balloonCooldown,
        double spawnChance, boolean wasteland, double wastelandMultiplier,
        int weightLow, int weightMid, int weightHigh,
        int hotCount, double hotRadius, double hotSpawnMultiplier, double hotHighMultiplier, double hotPointRatio) {}

    /** 從設定與地圖收集數字再組文字。 */
    public static List<Item> of(MapRegistry.BRMap map) {
        PGConfig c = PGConfig.SERVER;
        List<HotZones.Zone> cands = map.hotCandidates(); // 熱點每場開局才抽，說明用「每場幾處」與候選圈的半徑
        List<Item> items = describe(new Facts(
            map.name, map.radius, map.planeHeight(),
            MapHazards.kindOf(map.name) == MapHazards.Kind.CASTLE && map.castleSeed == 0 ? MapHazards.Kind.NONE : MapHazards.kindOf(map.name), c.hazardsEnabled.get(),
            c.hazardToxicWaterDamage.get(),
            c.hazardAcidRainDamage.get(), c.hazardAcidFirstDelay.get(), c.hazardAcidIntervalMin.get(), c.hazardAcidIntervalMax.get(),
            c.hazardAcidDuration.get(), c.hazardAcidWarning.get(),
            c.hazardQuicksandSlowLevel.get(),
            c.hazardBlizzardDamage.get(), c.hazardBlizzardSlowLevel.get(), c.hazardBlizzardFirstDelay.get(),
            c.hazardBlizzardIntervalMin.get(), c.hazardBlizzardIntervalMax.get(), c.hazardBlizzardDuration.get(), c.hazardBlizzardWarning.get(),
            c.hazardBellCount.get(), c.hazardBellGlowSeconds.get(),
            c.castleCloseSeconds.get(), c.castleCooldownSeconds.get(), c.castleClosedChance.get(),
            c.cargoFirstDelay.get(), c.cargoIntervalSeconds.get(), c.cargoSailSeconds.get(), c.cargoStaySeconds.get(), c.cargoContainers.get(),
            com.provinggrounds.modes.br.CargoShip.available(map),
            c.balloonStations.get(), c.balloonRiseSeconds.get(), c.balloonRange.get(), c.balloonExposeSeconds.get(), c.balloonHealth.get(), c.balloonCooldownSeconds.get(),
            c.lootSpawnChance.get(), map.isWasteland(), c.wastelandSpawnMultiplier.get(),
            c.lootWeightLow.get(), c.lootWeightMid.get(), c.lootWeightHigh.get(),
            map.hotPlannedCount(), cands.isEmpty() ? 0 : cands.get(0).r(), map.hotSpawnMultiplier(), c.hotHighWeightMultiplier.get(), map.hotPointRatio()));
        // 地圖限定的建築與移動機制（霓虹滑索等）：放在環境機制之後、出箱率之前
        items.addAll(2, landmarks(map.name, c.elevatorSpeed.get(), c.elevatorStopSeconds.get()));
        return items;
    }

    /** 只有特定地圖才有的設施與移動機制（不屬於 {@link MapHazards.Kind} 的環境機制）；純文字，可單測。 */
    public static List<Item> landmarks(String mapName, double liftSpeed, double liftStopSeconds) {
        List<Item> out = new ArrayList<>();
        String n = mapName == null ? "" : mapName.trim();
        switch (n) {
            case "霓虹深城" -> {
                out.add(new Item("滑索（本地圖限定）", "屋頂與屋頂之間、屋頂與地面之間架有約 20 條電動滑索，兩端是門型固定架（左右各一根柱子，中間橫樑是馬達座）。"
                    + "站在固定架正下方按互動鍵（預設 F）就上索，方向固定往另一端，速度約 12 格／秒。"
                    + "騎乘中再按一次互動鍵（或跳、蹲）下索，會保留前進的衝量往前滑一小段；按 S 反向。到端點自動下索，正好站在固定架下，不會卡進方塊。"
                    + "騎乘時雙手舉過頭，視同空手：所有物品與武器都不能用，別人看得到你舉手。AI 也會搭滑索。"));
                out.add(new Item("天橋與大樓電梯", "較高的大樓之間有三層玻璃天橋（高度約 15／30／45 格）。"
                    + "每棟大樓有兩部封閉式電梯，每層都有滑門：在井旁按呼叫鈕，車廂內的大面板（最多 15 層）用互動鍵或空手右鍵按樓層與開關門。"
                    + "平台最高速約 " + num(liftSpeed) + " 格／秒，每站開門停 " + num(liftStopSeconds) + " 秒；平台下方有人時會停在頭上，持續擠壓傷人，可從井內開門逃出。"
                    + "大樓的樓梯只有 1 格寬。AI 不會搭電梯。"));
            }
            case "焦土廢城" -> out.add(new Item("高價值據點", "廢墟物資稀少，只有「地堡金庫」（只有一道正門、內部迴廊與庫房）與「輻射觀測站」（三層、雷達盤）物資集中，是主要的搶點。"));
            default -> { }
        }
        return out;
    }

    public static List<Item> describe(Facts f) {
        List<Item> out = new ArrayList<>();
        String name = f.mapName() == null || f.mapName().isBlank() ? "地圖" : f.mapName().trim();
        out.add(new Item("地圖", name + "：半徑約 " + num(f.radius()) + " 格，飛機飛行高度 Y=" + f.planeHeight() + "。"));
        out.add(hazard(f));
        out.add(loot(f));
        out.add(hot(f));
        return out;
    }

    // ── 環境機制 ────────────────────────────────────────────────────────────

    private static Item hazard(Facts f) {
        MapHazards.Kind k = f.kind();
        if (k == null || k == MapHazards.Kind.NONE) {
            return new Item("環境機制", "沒有特殊的地圖環境機制，只有毒圈、空投與重生祭壇這些基本規則。");
        }
        String title = switch (k) {
            case TOXIC_WATER -> "輻射毒水";
            case ACID_RAIN -> "酸雨";
            case QUICKSAND -> "流沙";
            case BLIZZARD -> "暴風雪";
            case BELL -> "鐘樓";
            case CASTLE -> "機關城";
            case CARGO -> "貨輪靠港";
            case BALLOON -> "偵查氣球";
            default -> "環境機制";
        };
        if (!f.hazardsOn()) return new Item(title, "這張地圖原本有「" + title + "」機制，但目前伺服器已關閉地圖機制。");
        return switch (k) {
            case TOXIC_WATER -> new Item(title, "第 1 階段起持續生效：身體泡在任何水裡（含各處輻射水窪）每秒受到 " + num(f.toxicDamage())
                + " 點傷害，真實傷害，護盾擋不住。離開水面就停止。");
            case ACID_RAIN -> new Item(title, "第 1 階段開始後約 " + f.acidFirst() + "～" + (f.acidFirst() + 60) + " 秒下第一場，之後每場停止後隔 "
                + f.acidIntervalMin() + "～" + f.acidIntervalMax() + " 秒再下，每場約 " + f.acidDuration() + " 秒（±20%），降雨前 "
                + f.acidWarning() + " 秒先預警。下雨時頭上沒有遮蔽的人每秒受到 " + num(f.acidDamage())
                + " 點傷害，真實傷害，護盾擋不住；躲進屋頂下就免傷。");
            case QUICKSAND -> new Item(title, "第 1 階段起持續生效：沙漠野地散布棕色粉末狀的流沙斑塊，站在上面移動速度"
                + (f.quicksandSlowLevel() > 0 ? "降低約 " + (f.quicksandSlowLevel() * 15) + "%（緩速 " + f.quicksandSlowLevel() + " 級），離開後恢復。"
                    : "不受影響（目前設定為不減速）。"));
            case BLIZZARD -> {
                String dmg = f.blizzardDamage() > 0 ? "每秒受到 " + num(f.blizzardDamage()) + " 點凍傷，真實傷害，護盾擋不住" : "不會受傷";
                String slow = f.blizzardSlowLevel() > 0 ? "，並且移動速度降低約 " + (f.blizzardSlowLevel() * 15) + "%" : "";
                yield new Item(title, "第 1 階段開始後約 " + f.blizzardFirst() + "～" + (f.blizzardFirst() + 60) + " 秒來第一場，之後每場停止後隔 "
                    + f.blizzardIntervalMin() + "～" + f.blizzardIntervalMax() + " 秒再來，每場約 " + f.blizzardDuration() + " 秒（±20%），來襲前 "
                    + f.blizzardWarning() + " 秒先預警。暴風雪時頭上沒有遮蔽的人" + dmg + slow + "；躲進屋頂下就免傷。");
            }
            case BELL -> f.bellCount() <= 0
                ? new Item(title, "這張地圖原本有鐘樓機制，但目前設定的鐘樓數量為 0，所以沒有鐘樓。")
                : new Item(title, "開局時地圖上會蓋 " + f.bellCount() + " 座鐘樓，位置每局不同，全體玩家在大地圖上都看得到。右鍵敲鐘（拿槍時先收槍）："
                    + "鐘敲一次就損壞，這局不能再敲；全圖所有存活的敵人會對你的整隊發光 " + f.bellGlowSeconds()
                    + " 秒（外框穿牆看得到，不顯示在地圖），被暴露的人會收到提示，大地圖上會改標「已敲響」。鐘聲很遠也聽得到。");
            case CASTLE -> new Item(title, "西橋、中橋、高橋、山道關門、大城門、小城門共 6 座機關，每局開場各有約 " + pct(f.castleClosedChance())
                + " 的機率是關著的，大地圖上會標出開或關。每座機關兩側都有機關台（按互動鍵）：開著的拉一下就關閉，"
                + f.castleCloseSeconds() + " 秒後自動打開，再冷卻 " + f.castleCooldownSeconds()
                + " 秒才能再關；開場就關著的拉一下就打開。縮圈開始時全部打開，縮圈期間不能關。"
                + "岩壁與城牆爬不上去；西邊的淺灘永遠能過河，只是比較遠。");
            case CARGO -> !f.cargoPort()
                ? new Item(title, "這張地圖原本有貨輪靠港機制，但目前的地形找不到能蓋碼頭的海岸，所以沒有貨輪（管理員重新生成這張地圖就會有）。")
                : new Item(title, "海岸邊有一座碼頭，大地圖上看得到。第 1 階段開始約 " + f.cargoFirst() + " 秒後貨輪第一次進港，會向全場廣播，航行 " + f.cargoSail()
                    + " 秒後靠妥，吊臂逐個卸下 " + f.cargoContainers() + " 個高階物資貨櫃（每個約 8 秒），卸完再停 " + f.cargoStay()
                    + " 秒離港，離港後隔 " + f.cargoInterval() + " 秒再來。停靠時可以上船；離港時船上的人會落水。碼頭在圈外或進入決賽圈後就不再來。");
            case BALLOON -> f.balloonStations() <= 0
                ? new Item(title, "這張地圖原本有偵查氣球機制，但目前設定的氣球站數量為 0，所以沒有氣球站。")
                : new Item(title, "地圖上有 " + f.balloonStations() + " 座偵查氣球站，位置每局不同，大地圖上看得到能不能用。按互動鍵啟動後氣球上升 " + f.balloonRise()
                    + " 秒，接著 " + f.balloonExpose() + " 秒內，半徑 " + f.balloonRange() + " 格裡的敵人會對你的整隊發光（外框穿牆看得到，不顯示在地圖），被發現的人會收到提示。"
                    + "氣球所有人都看得到，敵人打掉 " + num(f.balloonHealth()) + " 點耐久就會墜毀並立刻停止偵查；之後該站冷卻 " + f.balloonCooldown() + " 秒。");
            default -> new Item(title, "");
        };
    }

    // ── 出箱率與熱點 ────────────────────────────────────────────────────────

    /** 每個物資點的實際出箱機率（含焦土廢城倍率）。 */
    static double coldChance(Facts f) {
        double c = f.spawnChance();
        if (f.wasteland()) c *= f.wastelandMultiplier();
        return Math.min(1.0, Math.max(0.0, c));
    }

    static double hotChance(Facts f) {
        return Math.min(1.0, Math.max(0.0, coldChance(f) * f.hotSpawnMultiplier()));
    }

    /** 高階箱占出箱的比例（hot＝熱點內，權重乘倍率）。 */
    static double highShare(Facts f, boolean hot) {
        double high = hot ? Math.round(f.weightHigh() * f.hotHighMultiplier()) : f.weightHigh();
        double total = f.weightLow() + f.weightMid() + high;
        return total <= 0 ? 0 : high / total;
    }

    private static Item loot(Facts f) {
        double cold = coldChance(f), base = Math.min(1.0, f.spawnChance());
        String level = cold < base - 0.001 ? "偏低" : cold > base + 0.001 ? "偏高" : "標準";
        double tot = f.weightLow() + f.weightMid() + f.weightHigh();
        String tiers = tot <= 0 ? "" : "；出箱時低／中／高階約 " + pct(f.weightLow() / tot) + "／" + pct(f.weightMid() / tot) + "／" + pct(f.weightHigh() / tot);
        String note = f.wasteland() && Math.abs(f.wastelandMultiplier() - 1.0) > 0.001
            ? "（這張圖物資稀少，出箱率已乘 ×" + num(f.wastelandMultiplier()) + "）" : "";
        return new Item("物資出箱率：" + level, "每個物資點約 " + pct(cold) + " 會出箱" + note + tiers + "。空投不受影響。");
    }

    private static Item hot(Facts f) {
        if (f.hotCount() <= 0) {
            return new Item("物資熱點", "這張地圖沒有物資熱點（手工匯入的地圖預設不設，或熱點功能已關閉、物資點太少）。各處出箱率一致。");
        }
        String same = Math.abs(hotChance(f) - coldChance(f)) < 0.001 ? "（與其他區域相同）" : "";
        String dense = f.hotPointRatio() > 1.05 ? "圈內物資點加密到約 " + num(Math.round(f.hotPointRatio() * 10) / 10.0) + " 倍，每個點約 " : "圈內每個物資點約 ";
        return new Item("物資熱點", "每場開局從地圖的大區域（大城區）中隨機抽出，共 " + f.hotCount() + " 處，每場位置不同；開局後大地圖上以橘色圈標示（半徑約 " + num(f.hotRadius()) + " 格）。" + dense
            + pct(hotChance(f)) + " 會出箱" + same + "，高階箱占比由 " + pct(highShare(f, false)) + " 提高到約 " + pct(highShare(f, true))
            + "（不是必出）。想搶好東西就去熱點，但也會有更多人。");
    }

    // ── 格式 ────────────────────────────────────────────────────────────────

    /** 整數不帶小數，否則最多一位小數。 */
    static String num(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return Long.toString(Math.round(v));
        return String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    /** 機率轉百分比文字（0.653 → 65%；很小的值保留一位小數）。 */
    static String pct(double p) {
        double v = p * 100;
        if (v >= 10 || Math.abs(v - Math.rint(v)) < 0.05) return Math.round(v) + "%";
        return String.format(java.util.Locale.ROOT, "%.1f%%", v);
    }
}
