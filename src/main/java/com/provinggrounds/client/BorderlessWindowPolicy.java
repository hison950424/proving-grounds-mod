package com.provinggrounds.client;

/**
 * 檔案: BorderlessWindowPolicy.java
 * 目的: 強制遊戲視窗為「無邊框全螢幕」的判斷規則（純邏輯，可單元測試，不碰 SDL／Minecraft）。
 *   26.3 的視窗後端是 SDL3（不是 GLFW）：無邊框＝SDL_SetWindowBordered(false)，
 *   位置與大小對齊主螢幕的桌面範圍（x, y 到螢幕寬高）。原版全螢幕選項一律維持關閉，避免切換獨占全螢幕時黑屏閃爍。
 *   開發測試若需要一般視窗，可用 JVM 參數 -Dprovinggrounds.windowed=true 關閉此功能。
 */
public final class BorderlessWindowPolicy {

    /** 關閉本功能的 JVM 系統屬性。 */
    public static final String DISABLE_PROPERTY = "provinggrounds.windowed";

    private BorderlessWindowPolicy() {}

    public static boolean enabled() {
        return !Boolean.getBoolean(DISABLE_PROPERTY);
    }

    /** 原版要求進入（獨占）全螢幕時，改成維持視窗模式，由本模組自己做無邊框全螢幕。 */
    public static boolean filterFullscreenRequest(boolean requested, boolean enabled) {
        return enabled ? false : requested;
    }

    /** 桌面座標中的矩形（螢幕範圍或視窗範圍）。 */
    public record Rect(int x, int y, int w, int h) {
        public boolean valid() {
            return w > 0 && h > 0;
        }
    }

    /** 目前的視窗狀態（由 SDL 視窗旗標與位置大小取得）。 */
    public record State(boolean sdlFullscreen, boolean bordered, boolean maximized, boolean minimized, Rect window) {}

    /** 要做的修正；依欄位順序執行：離開 SDL 全螢幕 → 還原最大化 → 拿掉邊框 → 移動並縮放到螢幕範圍。 */
    public record Plan(boolean leaveSdlFullscreen, boolean restore, boolean removeBorder, boolean moveResize) {
        public static final Plan NONE = new Plan(false, false, false, false);

        public boolean any() {
            return leaveSdlFullscreen || restore || removeBorder || moveResize;
        }
    }

    /**
     * 算出要把視窗拉回無邊框全螢幕需要哪些動作。
     * 最小化（玩家 Alt+Tab 或按最小化）時不處理，避免一直把視窗彈回來；螢幕範圍無效時也不處理。
     */
    public static Plan plan(State s, Rect display) {
        if (s == null || display == null || !display.valid() || s.minimized()) return Plan.NONE;
        boolean leave = s.sdlFullscreen();
        boolean restore = s.maximized();
        boolean removeBorder = s.bordered();
        boolean moveResize = leave || restore || !display.equals(s.window());
        return new Plan(leave, restore, removeBorder, moveResize);
    }
}
