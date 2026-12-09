package com.provinggrounds.client;

import com.provinggrounds.client.BorderlessWindowPolicy.Decision;
import com.provinggrounds.client.BorderlessWindowPolicy.Rect;
import com.provinggrounds.client.BorderlessWindowPolicy.State;
import com.provinggrounds.client.BorderlessWindowPolicy.StartupGate;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V079BorderlessOverscanTest.java
 * 目的: 無邊框視窗目標＝主螢幕高度多 1 像素（避免被 Windows 當獨占全螢幕而在載入畫面／主選單閃爍）；
 *   仍強制無邊框、仍只套用一次；剛好等於螢幕大小的舊視窗要被修正一次。
 */
class V079BorderlessOverscanTest {

    private static final Rect SCREEN = new Rect(0, 0, 1920, 1080);

    @Test
    void targetIsOnePixelTallerThanDisplay() {
        assertEquals(1, BorderlessWindowPolicy.OVERSCAN_PX);
        assertEquals(new Rect(0, 0, 1920, 1081), BorderlessWindowPolicy.target(SCREEN));
        assertEquals(new Rect(-1920, 0, 1920, 1081), BorderlessWindowPolicy.target(new Rect(-1920, 0, 1920, 1080)),
            "主螢幕不在 0,0 時仍對齊它的桌面座標");
        assertNull(BorderlessWindowPolicy.target(null));
    }

    @Test
    void exactScreenSizedWindowIsCorrectedOnce() {
        StartupGate gate = new StartupGate();
        var step = gate.check(true, new State(false, false, false, false, SCREEN), SCREEN);
        assertEquals(Decision.APPLY, step.decision(), "剛好等於螢幕大小會被當全螢幕：要改成多 1 像素");
        assertTrue(step.plan().moveResize());
        assertFalse(step.plan().removeBorder(), "已無邊框就不重拿邊框");
        assertEquals(Decision.DONE, gate.check(true, new State(false, false, false, false, SCREEN), SCREEN).decision(),
            "之後不再重設");
    }

    @Test
    void overscannedBorderlessWindowIsAlreadyCorrect() {
        StartupGate gate = new StartupGate();
        assertEquals(Decision.ALREADY_CORRECT,
            gate.check(true, new State(false, false, false, false, new Rect(0, 0, 1920, 1081)), SCREEN).decision());
    }

    @Test
    void borderlessStillForcedForEveryone() {
        assertFalse(BorderlessWindowPolicy.filterFullscreenRequest(true, true), "獨占全螢幕要求一律擋下");
        assertTrue(BorderlessWindowPolicy.plan(new State(false, true, false, false, new Rect(100, 100, 854, 480)), SCREEN).removeBorder(),
            "有邊框的一般視窗一律拿掉邊框");
    }

    @Test
    void enforcerResizesToTargetNotRawDisplay() throws IOException {
        String src = Files.readString(Path.of("src/main/java/com/provinggrounds/client/BorderlessWindowEnforcer.java"), StandardCharsets.UTF_8);
        assertTrue(src.contains("BorderlessWindowPolicy.target(display)"), "套用尺寸要用含 1 像素的目標範圍");
        assertTrue(src.contains("SDL_SetWindowSize(handle, target.w(), target.h())"));
        assertFalse(src.contains("SDL_SetWindowSize(handle, display.w(), display.h())"), "不可再設成剛好等於螢幕大小");
    }
}
