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
    private boolean low;
    private boolean sprinting;

    private float usingProgress;

    /** 使用進度 0～1（含 partial tick；電池與進化核心的壓入動畫用）。 */
    public float getUsingProgress() { return usingProgress; }

    public boolean isUsing() { return using; }
    public int getUsingTick() { return usingTick; }
    public int getPrepareTime() { return prepareTime; }
    public int getStackCount() { return stackCount; }
    /** 目前是不是低拋姿勢（左鍵切換）。 */
    public boolean isLow() { return low; }
    /** 是否正在衝刺（走路晃動用 run 動畫）。 */
    public boolean isSprinting() { return sprinting; }
    void setSprinting(boolean s) { this.sprinting = s; }

    void setProgress(float p) { this.usingProgress = p; }

    void set(boolean using, int usingTick, int prepareTime, int stackCount, boolean low) {
        this.low = low; this.using = using; this.usingTick = usingTick; this.prepareTime = prepareTime; this.stackCount = stackCount;
    }
}
