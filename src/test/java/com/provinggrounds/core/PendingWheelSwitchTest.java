package com.provinggrounds.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.provinggrounds.item.BatteryCharges;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 驗證計畫書整合版（AT + AU）Phase C：
 *   1. [AU-01] [護甲電池] 單擊右鍵放行旗標與第一／三人稱手持模型 display 變換矩陣對齊醫療用品模組模板。
 *   2. [AU-02] 輪盤選擇在非使用中即時切換、使用中不中斷改寫入延遲佇列。
 *   3. [AU-03] 選回同一物品與全部異常／手動操作取消規則。
 */
class PendingWheelSwitchTest {

    @Test
    void wheelSelectionDecisionBranchesCorrectlyForImmediateQueueAndCancel() {
        assertEquals(PendingWheelSwitchManager.SwitchDecision.NO_OP,
            PendingWheelSwitchManager.decideSelection(false, false, false));
        assertEquals(PendingWheelSwitchManager.SwitchDecision.NO_OP,
            PendingWheelSwitchManager.decideSelection(false, true, false));
        assertEquals(PendingWheelSwitchManager.SwitchDecision.EXECUTE_IMMEDIATE,
            PendingWheelSwitchManager.decideSelection(true, false, false));
        assertEquals(PendingWheelSwitchManager.SwitchDecision.QUEUE_PENDING,
            PendingWheelSwitchManager.decideSelection(true, true, false));
        assertEquals(PendingWheelSwitchManager.SwitchDecision.CANCEL_SAME_ITEM,
            PendingWheelSwitchManager.decideSelection(true, true, true));
    }

    @Test
    void allAu03CancellationReasonsAreHandled() {
        for (PendingWheelSwitchManager.CancelReason reason : PendingWheelSwitchManager.CancelReason.values()) {
            assertTrue(PendingWheelSwitchManager.shouldCancelOn(reason),
                "每個取消條件必須觸發清除待切換狀態：" + reason);
        }
        assertEquals(10, PendingWheelSwitchManager.CancelReason.values().length);
    }

    @Test
    void armorBatteryToggleReleaseFlagIsOneShotAndSafe() {
        BatteryCharges.consumeAllowNextRelease();
        assertFalse(BatteryCharges.consumeAllowNextRelease());
        BatteryCharges.allowNextRelease();
        assertTrue(BatteryCharges.consumeAllowNextRelease());
        assertFalse(BatteryCharges.consumeAllowNextRelease());
    }

    @Test
    void armorBatteryModelDefinesMedicalAlignedDisplayTransforms() throws Exception {
        Path modelPath = Path.of("src/main/resources/assets/provinggrounds/models/item/armor_battery.json");
        assertTrue(Files.exists(modelPath), "armor_battery.json 模型檔必須存在");
        JsonObject root = JsonParser.parseString(Files.readString(modelPath)).getAsJsonObject();
        assertTrue(root.has("display"), "護甲電池模型需比照醫療用品模板設定 display 矩陣");
        JsonObject display = root.getAsJsonObject("display");
        assertTrue(display.has("thirdperson_righthand"));
        assertTrue(display.has("thirdperson_lefthand"));
        assertTrue(display.has("firstperson_righthand"));
        assertTrue(display.has("firstperson_lefthand"));
        assertTrue(display.has("ground"));
        assertTrue(display.has("fixed"));
    }
}
