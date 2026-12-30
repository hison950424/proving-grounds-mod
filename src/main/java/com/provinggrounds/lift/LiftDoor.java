package com.provinggrounds.lift;

import net.minecraft.util.StringRepresentable;

/**
 * 檔案: LiftDoor.java（第 32 批，純規則，有單測）
 * 目的: 電梯一個樓層的門：關著→往兩側滑開→開著（倒數）→關上。
 *   門滑到一半才能通過；關門途中有人擋著就重新打開，全關好之前不會變回會擋人的狀態，所以不會夾人。
 */
public final class LiftDoor {

    /** 方塊狀態也用這四種：SHUT、OPENING 會擋人與子彈，OPEN、CLOSING 不擋。 */
    public enum Phase implements StringRepresentable {
        SHUT("shut"), OPENING("opening"), OPEN("open"), CLOSING("closing");

        private final String id;

        Phase(String id) { this.id = id; }

        @Override
        public String getSerializedName() { return id; }

        public boolean solid() { return this == SHUT || this == OPENING; }
        /** 門板正往兩側走（或已經開著）。 */
        public boolean wide() { return this == OPENING || this == OPEN; }
    }

    /** 開門、關門各要幾 tick；開門後第幾 tick 起可以通過；被擋住後再等幾 tick 才重新關。 */
    public static final int OPEN_TICKS = 10, CLOSE_TICKS = 12, PASS_TICK = 5, REOPEN_HOLD = 30;

    private Phase phase = Phase.SHUT;
    private int t, hold;
    private boolean passable;

    /** 從方塊狀態接回（讀檔後）：開著的門會自己關上。 */
    public void resume(Phase cells) {
        phase = cells.wide() ? Phase.OPEN : cells == Phase.CLOSING ? Phase.CLOSING : Phase.SHUT;
        passable = phase != Phase.SHUT;
        t = 0;
        hold = 0;
    }

    /** 要求開門，全開之後至少再開 ticks。關著就開、正在關就重新打開、開著就延長。 */
    public void open(int ticks) {
        hold = Math.max(hold, ticks);
        if (phase == Phase.SHUT) {
            phase = Phase.OPENING;
            t = 0;
            passable = false;
        } else if (phase == Phase.CLOSING) reopen();
    }

    /** 車內「關門」鈕：不再等倒數，開（或開到一半）的門馬上排進關門；有人擋著仍會被防夾重新打開。 */
    public void closeNow() {
        hold = 0;
    }

    private void reopen() {
        phase = Phase.OPENING;
        t = Math.max(0, OPEN_TICKS - t * OPEN_TICKS / CLOSE_TICKS);
        passable = true; // 本來就沒有擋人，不可以中途變成會擋
    }

    /** 推進一 tick。blocked＝有人擋在門口。回傳 true＝因為有人擋著而重新打開。 */
    public boolean tick(boolean blocked) {
        switch (phase) {
            case OPENING -> {
                t++;
                if (t >= PASS_TICK) passable = true;
                if (t >= OPEN_TICKS) {
                    phase = Phase.OPEN;
                    t = 0;
                }
            }
            case OPEN -> {
                if (hold > 0) hold--;
                else if (!blocked) {
                    phase = Phase.CLOSING;
                    t = 0;
                }
            }
            case CLOSING -> {
                if (blocked) {
                    hold = Math.max(hold, REOPEN_HOLD);
                    reopen();
                    return true;
                }
                if (++t >= CLOSE_TICKS) {
                    phase = Phase.SHUT;
                    passable = false;
                    t = 0;
                    hold = 0;
                }
            }
            default -> { }
        }
        return false;
    }

    public Phase phase() { return phase; }
    public boolean shut() { return phase == Phase.SHUT; }

    /** 門方塊現在應該是哪一種狀態。 */
    public Phase cells() { return phase == Phase.OPENING && passable ? Phase.OPEN : phase; }
}
