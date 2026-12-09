package com.provinggrounds.ui;

/**
 * 檔案: RedrawTrigger.java
 * 目的: 身法（貼牆滑行、窺探、攀爬翻越、蹬牆跳、戰術飛撲）結束、恢復持槍的那一刻回報一次，用來重播完整舉槍。
 */
public final class RedrawTrigger {

    private boolean wasActive;

    public boolean step(boolean maneuverActive, boolean holdsGun) {
        boolean ended = wasActive && !maneuverActive;
        wasActive = maneuverActive;
        return ended && holdsGun;
    }

    public void reset() {
        wasActive = false;
    }
}
