package com.provinggrounds.client;

import com.provinggrounds.client.BorderlessWindowPolicy.Plan;
import com.provinggrounds.client.BorderlessWindowPolicy.Rect;
import com.provinggrounds.client.BorderlessWindowPolicy.State;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 檔案: V076BorderlessWindowTest.java
 * 目的: 強制無邊框全螢幕：全螢幕要求一律改成視窗模式、視窗被加邊框／最大化／縮放／移動時拉回主螢幕範圍、最小化不處理。
 */
class V076BorderlessWindowTest {

    private static final Rect SCREEN = new Rect(0, 0, 2560, 1440);

    @Test
    void fullscreenRequestsAreAlwaysRejectedWhenEnabled() {
        assertFalse(BorderlessWindowPolicy.filterFullscreenRequest(true, true), "F11／影像設定的全螢幕 → 維持非獨占");
        assertFalse(BorderlessWindowPolicy.filterFullscreenRequest(false, true));
        assertTrue(BorderlessWindowPolicy.filterFullscreenRequest(true, false), "關閉功能時照原版");
    }

    @Test
    void enabledByDefault() {
        String old = System.getProperty(BorderlessWindowPolicy.DISABLE_PROPERTY);
        try {
            System.clearProperty(BorderlessWindowPolicy.DISABLE_PROPERTY);
            assertTrue(BorderlessWindowPolicy.enabled());
            System.setProperty(BorderlessWindowPolicy.DISABLE_PROPERTY, "true");
            assertFalse(BorderlessWindowPolicy.enabled());
        } finally {
            if (old == null) System.clearProperty(BorderlessWindowPolicy.DISABLE_PROPERTY);
            else System.setProperty(BorderlessWindowPolicy.DISABLE_PROPERTY, old);
        }
    }

    @Test
    void freshBorderedWindowIsMadeBorderlessAndFillsScreen() {
        Plan p = BorderlessWindowPolicy.plan(new State(false, true, false, false, new Rect(853, 480, 854, 480)), SCREEN);
        assertFalse(p.leaveSdlFullscreen());
        assertFalse(p.restore());
        assertTrue(p.removeBorder(), "拿掉標題列與邊框");
        assertTrue(p.moveResize(), "對齊主螢幕 0,0 與原生解析度");
    }

    @Test
    void alreadyBorderlessFullScreenNeedsNothing() {
        Plan p = BorderlessWindowPolicy.plan(new State(false, false, false, false, BorderlessWindowPolicy.target(SCREEN)), SCREEN);
        assertFalse(p.any(), "已經是無邊框全螢幕就不動，不會每幀重設造成閃爍");
    }

    @Test
    void resizedOrMovedWindowIsPulledBack() {
        assertTrue(BorderlessWindowPolicy.plan(new State(false, false, false, false, new Rect(0, 0, 1920, 1080)), SCREEN).moveResize());
        assertTrue(BorderlessWindowPolicy.plan(new State(false, false, false, false, new Rect(10, 0, 2560, 1440)), SCREEN).moveResize());
        assertFalse(BorderlessWindowPolicy.plan(new State(false, false, false, false, new Rect(10, 0, 2560, 1440)), SCREEN).removeBorder());
    }

    @Test
    void maximizedOrExclusiveIsRestoredFirst() {
        Plan max = BorderlessWindowPolicy.plan(new State(false, true, true, false, new Rect(0, 0, 2560, 1400)), SCREEN);
        assertTrue(max.restore());
        assertTrue(max.removeBorder());
        assertTrue(max.moveResize());
        Plan excl = BorderlessWindowPolicy.plan(new State(true, false, false, false, SCREEN), SCREEN);
        assertTrue(excl.leaveSdlFullscreen(), "SDL 全螢幕（獨占）要先離開");
        assertTrue(excl.moveResize(), "離開全螢幕後重新鋪滿");
    }

    @Test
    void minimizedOrInvalidDisplayIsLeftAlone() {
        assertFalse(BorderlessWindowPolicy.plan(new State(false, true, false, true, new Rect(0, 0, 160, 28)), SCREEN).any(), "最小化不彈回");
        assertFalse(BorderlessWindowPolicy.plan(new State(false, true, false, false, new Rect(0, 0, 854, 480)), null).any());
        assertFalse(BorderlessWindowPolicy.plan(new State(false, true, false, false, new Rect(0, 0, 854, 480)), new Rect(0, 0, 0, 0)).any());
    }

    @Test
    void secondaryOriginDisplayUsesDesktopCoordinates() {
        Rect primary = new Rect(-1920, 0, 1920, 1080);
        Plan p = BorderlessWindowPolicy.plan(new State(false, false, false, false, new Rect(0, 0, 1920, 1080)), primary);
        assertTrue(p.moveResize(), "主螢幕不在 0,0 時對齊它的桌面座標");
    }

    @Test
    void mixinRegisteredOnClientSide() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("provinggrounds.mixins.json")) {
            assertNotNull(in);
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            int client = json.indexOf("\"client\"");
            int mixin = json.indexOf("\"WindowFullscreenMixin\"");
            assertTrue(client >= 0 && mixin > client, "WindowFullscreenMixin 要放在 client 清單");
        }
    }
}
