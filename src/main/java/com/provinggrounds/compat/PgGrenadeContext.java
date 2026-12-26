package com.provinggrounds.compat;

import com.tacz.guns.client.animation.statemachine.ItemAnimationStateContext;

/**
 * 檔案: PgGrenadeContext.java（只在客戶端，計畫書 50）
 * 目的: 手榴彈 Lua 狀態機能讀到的資料（拔銷中、按住時間、剩餘數量）。公開方法名稱就是 Lua 裡的呼叫名。
 */
public class PgGrenadeContext extends ItemAnimationStateContext {
    private boolean using;
    private int usingTick;
    private int prepareTime;
    private int stackCount;

    public boolean isUsing() { return using; }
    public int getUsingTick() { return usingTick; }
    public int getPrepareTime() { return prepareTime; }
    public int getStackCount() { return stackCount; }

    void set(boolean using, int usingTick, int prepareTime, int stackCount) {
        this.using = using; this.usingTick = usingTick; this.prepareTime = prepareTime; this.stackCount = stackCount;
    }
}
