package com.provinggrounds.client;

/**
 * 檔案: BorderlessWindowPolicy.java
 * 目的: 強制遊戲視窗為「無邊框全螢幕」的判斷規則（純邏輯，可單元測試，不碰 SDL／Minecraft）。
 *   26.3 的視窗後端是 SDL3（不是 GLFW）：無邊框＝SDL_SetWindowBordered(false)，
 *   位置與大小對齊主螢幕的桌面範圍（x, y 到螢幕寬高）。原版全螢幕選項一律維持關閉，避免切換獨占全螢幕時黑屏閃爍。
 *   開發測試若需要一般視窗，可用 JVM 參數 -Dprovinggrounds.windowed=true 關閉此功能。
 *   套用時機：只在「遊戲載入完成後」由 {@link StartupGate} 檢查，邊框、尺寸或位置與主螢幕不符才套用一次；
 *   已正確就完全不動。之後玩家最大化、縮放、移動視窗都不再重設，避免反覆重設造成閃爍或卡頓。
 *   目標尺寸＝主螢幕範圍「高度多 {@link #OVERSCAN_PX} 像素」：無邊框視窗若剛好等於螢幕大小，
 *   Windows／顯示卡驅動會把它當獨占全螢幕改走直接翻頁（independent flip），在載入畫面與主選單閃爍
 *   （透過遠端串流觀看尤其明顯）；多出的 1 像素落在螢幕外，玩家看起來仍鋪滿整個螢幕。
 */
public final class BorderlessWindowPolicy {

    /** 關閉本功能的 JVM 系統屬性。 */
    public static final String DISABLE_PROPERTY = "provinggrounds.windowed";

    private BorderlessWindowPolicy() {}

    /** 無邊框視窗比主螢幕多出的高度（像素），避免被系統當成獨占全螢幕而閃爍。 */
    public static final int OVERSCAN_PX = 1;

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

    /** 無邊框視窗要套用的目標範圍：主螢幕左上角對齊，寬度相同、高度多 {@link #OVERSCAN_PX} 像素。 */
    public static Rect target(Rect display) {
        if (display == null) return null;
        return new Rect(display.x(), display.y(), display.w(), display.h() + OVERSCAN_PX);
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
        boolean moveResize = leave || restore || !target(display).equals(s.window());
        return new Plan(leave, restore, removeBorder, moveResize);
    }

    /** 單次閘門每次檢查的結果。 */
    public enum Decision {
        /** 還不能判斷（遊戲尚未載入完成、最小化、讀不到螢幕範圍），下次再檢查。 */
        WAIT,
        /** 已經是無邊框且對齊主螢幕：不動，之後也不再檢查。 */
        ALREADY_CORRECT,
        /** 不符：照 {@link Step#plan()} 套用這一次，之後不再檢查。 */
        APPLY,
        /** 已處理過（套用或判定正確）：永遠不再重設視窗。 */
        DONE
    }

    public record Step(Decision decision, Plan plan) {
        static final Step WAIT = new Step(Decision.WAIT, Plan.NONE);
        static final Step DONE = new Step(Decision.DONE, Plan.NONE);
    }

    /**
     * 啟動後單次套用的閘門：遊戲載入完成後第一次能判斷時決定套用或不動，然後鎖住；
     * 之後無論視窗被最大化、縮放或移動都回傳 DONE，不會再重設視窗。
     */
    public static final class StartupGate {
        private boolean done;

        public boolean done() {
            return done;
        }

        public Step check(boolean gameLoadFinished, State state, Rect display) {
            if (done) return Step.DONE;
            if (!gameLoadFinished || state == null || state.minimized() || display == null || !display.valid()) {
                return Step.WAIT;
            }
            done = true;
            Plan p = plan(state, display);
            return p.any() ? new Step(Decision.APPLY, p) : new Step(Decision.ALREADY_CORRECT, Plan.NONE);
        }
    }
}
