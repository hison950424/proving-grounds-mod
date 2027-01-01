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

    // ── 走路晃動用（Lua 的 move_state 會呼叫；TACZ 只在槍的 context 提供這些，這裡要自己補）──
    private boolean onGround, inUp, inDown, inLeft, inRight;
    private float walkDist, walkAnchor;

    public boolean isOnGround() { return onGround; }
    public boolean isInputUp() { return inUp; }
    public boolean isInputDown() { return inDown; }
    public boolean isInputLeft() { return inLeft; }
    public boolean isInputRight() { return inRight; }
    /** 從錨點起算的走路距離（與 TACZ 槍的 getWalkDist 同義）。 */
    public float getWalkDist() { return walkDist - walkAnchor; }
    /** 把目前走路距離記為 0 點（換成 walk／run 動畫時呼叫，動畫從頭開始）。 */
    public void anchorWalkDist() { walkAnchor = walkDist; }

    /** 每幀由渲染器填入玩家實際的移動狀態。 */
    void setMotion(net.minecraft.world.entity.player.Player player, float pt) {
        onGround = player.onGround();
        walkDist = net.minecraft.util.Mth.lerp(pt, player.walkDistO, player.walkDist);
        if (player instanceof net.minecraft.client.player.LocalPlayer lp && lp.input != null) {
            inUp = lp.input.up; inDown = lp.input.down; inLeft = lp.input.left; inRight = lp.input.right;
        } else {
            inUp = inDown = inLeft = inRight = false;
        }
    }

    void set(boolean using, int usingTick, int prepareTime, int stackCount, boolean low) {
        this.low = low; this.using = using; this.usingTick = usingTick; this.prepareTime = prepareTime; this.stackCount = stackCount;
    }
}
