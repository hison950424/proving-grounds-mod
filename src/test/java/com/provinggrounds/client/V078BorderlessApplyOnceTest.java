package com.provinggrounds.client;

import com.provinggrounds.client.BorderlessWindowPolicy.Decision;
import com.provinggrounds.client.BorderlessWindowPolicy.Rect;
import com.provinggrounds.client.BorderlessWindowPolicy.State;
import com.provinggrounds.client.BorderlessWindowPolicy.StartupGate;
import com.provinggrounds.client.BorderlessWindowPolicy.Step;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V078BorderlessApplyOnceTest.java
 * 目的: 無邊框全螢幕只在「遊戲載入完成後」且「邊框／尺寸／位置與主螢幕不符」時套用一次；
 *   尺寸已正確就不動；套用或判定過後，最大化、縮放、移動都不再重設視窗。
 */
class V078BorderlessApplyOnceTest {

    private static final Rect SCREEN = new Rect(0, 0, 2560, 1440);
    private static final State SMALL_BORDERED = new State(false, true, false, false, new Rect(853, 480, 854, 480));
    private static final State CORRECT = new State(false, false, false, false, BorderlessWindowPolicy.target(SCREEN));

    @Test
    void waitsUntilGameLoadFinished() {
        StartupGate gate = new StartupGate();
        assertEquals(Decision.WAIT, gate.check(false, SMALL_BORDERED, SCREEN).decision(), "載入畫面期間不碰視窗");
        assertFalse(gate.done());
        Step s = gate.check(true, SMALL_BORDERED, SCREEN);
        assertEquals(Decision.APPLY, s.decision());
        assertTrue(s.plan().removeBorder());
        assertTrue(s.plan().moveResize());
        assertTrue(gate.done());
    }

    @Test
    void appliesOnlyOnceThenIgnoresMaximizeResizeMove() {
        StartupGate gate = new StartupGate();
        assertEquals(Decision.APPLY, gate.check(true, SMALL_BORDERED, SCREEN).decision());
        State maximized = new State(false, true, true, false, new Rect(0, 0, 2560, 1400));
        State resized = new State(false, false, false, false, new Rect(0, 0, 1280, 720));
        State moved = new State(false, false, false, false, new Rect(300, 200, 2560, 1440));
        for (State later : new State[]{maximized, resized, moved, SMALL_BORDERED}) {
            Step s = gate.check(true, later, SCREEN);
            assertEquals(Decision.DONE, s.decision(), "套用過後不再重設：" + later);
            assertFalse(s.plan().any());
        }
    }

    @Test
    void alreadyCorrectSizeNeverTriggersReset() {
        StartupGate gate = new StartupGate();
        assertEquals(Decision.ALREADY_CORRECT, gate.check(true, CORRECT, SCREEN).decision(), "尺寸位置已正確：不套用");
        assertTrue(gate.done(), "判定正確也算處理完");
        assertEquals(Decision.DONE, gate.check(true, new State(false, false, true, false, new Rect(0, 0, 2560, 1400)), SCREEN).decision(),
            "之後最大化也不重設");
    }

    @Test
    void minimizedOrUnknownDisplayKeepsWaitingWithoutConsumingTheShot() {
        StartupGate gate = new StartupGate();
        assertEquals(Decision.WAIT, gate.check(true, new State(false, true, false, true, new Rect(0, 0, 160, 28)), SCREEN).decision());
        assertEquals(Decision.WAIT, gate.check(true, SMALL_BORDERED, null).decision());
        assertEquals(Decision.WAIT, gate.check(true, SMALL_BORDERED, new Rect(0, 0, 0, 0)).decision());
        assertEquals(Decision.WAIT, gate.check(true, null, SCREEN).decision());
        assertFalse(gate.done(), "還沒判斷就不鎖住");
        assertEquals(Decision.APPLY, gate.check(true, SMALL_BORDERED, SCREEN).decision(), "能判斷時才用掉這一次");
    }

    @Test
    void positionMismatchAloneTriggersTheSingleApply() {
        StartupGate gate = new StartupGate();
        Step s = gate.check(true, new State(false, false, false, false, new Rect(0, 0, 2560, 1440)), new Rect(-1920, 0, 2560, 1440));
        assertEquals(Decision.APPLY, s.decision(), "大小對但位置不在主螢幕");
        assertFalse(s.plan().removeBorder());
        assertTrue(s.plan().moveResize());
    }

    @Test
    void enforcerUsesGateAndNoLongerReappliesContinuously() throws IOException {
        String src = Files.readString(Path.of("src/main/java/com/provinggrounds/client/BorderlessWindowEnforcer.java"), StandardCharsets.UTF_8);
        assertTrue(src.contains("GATE.check("), "視窗重設一律經單次閘門");
        assertTrue(src.contains("GATE.done()"), "處理過後渲染事件直接略過");
        assertTrue(src.contains("isGameLoadFinished()"), "等遊戲載入完成");
        assertFalse(src.contains("BorderlessWindowPolicy.plan("), "不可繞過閘門直接每次重算重設");
    }
}
