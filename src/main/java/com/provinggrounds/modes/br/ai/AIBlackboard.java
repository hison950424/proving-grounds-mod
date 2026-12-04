package com.provinggrounds.modes.br.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: AIBlackboard.java
 * 目的: 每位 AI 自己的黑板：狀態切換的鎖定時間（武器欄、鎖定目標、重算路徑、姿勢）、緊急中斷旗標、
 *       走不到的目標黑名單。小隊共享的資料在 {@link TeamBlackboard}。
 *   鎖定期間低優先級的邏輯不能改掉目前的狀態；只有緊急中斷（剛被打、血量跌破拉扯門檻、敵人貼臉）可以。
 */
final class AIBlackboard {

    enum Lock { SLOT, TARGET, PATH, CROUCH }

    /** 狀態切換後的最短鎖定時間。 */
    static final int LOCK_TICKS = 18;
    /** 目標連續失敗幾次進黑名單、關多久。 */
    private static final int FAILS = 2, BAN_TICKS = 400;

    private final Map<Lock, Long> locks = new EnumMap<>(Lock.class);
    /** 緊急中斷持續到的時間。 */
    private long emergencyUntil;
    /** 目前鎖定的敵人。 */
    @Nullable UUID target;
    /** INTERACTING_ALTAR：正在讀的祭壇（期間站定、視角與手持格鎖死）。 */
    @Nullable BlockPos altar;
    long altarStart;
    private final Map<BlockPos, Long> banned = new HashMap<>();
    @Nullable private BlockPos failing;
    private int failCount;

    void lock(Lock key, long now) { locks.put(key, now + LOCK_TICKS); }

    void unlock(Lock key) { locks.remove(key); }

    boolean locked(Lock key, long now) {
        return held(key, now) && !emergency(now);
    }

    /** 鎖定時間還沒到（不看緊急中斷；武器欄與目標用這個，緊急例外由呼叫者判斷，避免挨打時狂切）。 */
    boolean held(Lock key, long now) {
        Long until = locks.get(key);
        return until != null && now < until;
    }

    void raiseEmergency(long now) { emergencyUntil = now + 10; }

    boolean emergency(long now) { return now < emergencyUntil; }

    /** 看門狗重置時清掉所有鎖。 */
    void clearLocks() {
        locks.clear();
        target = null;
    }

    /** 這個導航目標失敗一次（尋路走不出去，或走到超時）。同一個目標連續失敗就列入黑名單。 */
    void fail(Vec3 goal, long now) {
        BlockPos p = BlockPos.containing(goal);
        if (failing != null && failing.distSqr(p) <= 4) {
            failCount++;
        } else {
            failing = p;
            failCount = 1;
        }
        if (failCount >= FAILS) {
            banned.put(p, now + BAN_TICKS);
            failing = null;
            failCount = 0;
        }
    }

    /** 往目標有明顯進展：失敗次數歸零。 */
    void progressed() {
        failing = null;
        failCount = 0;
    }

    void ban(BlockPos p, long now) { banned.put(p.immutable(), now + BAN_TICKS); }

    void ban(BlockPos p, long now, int ticks) { banned.put(p.immutable(), now + ticks); }

    private final Map<java.util.UUID, Long> bannedItems = new HashMap<>();

    void ban(java.util.UUID entity, long now) { bannedItems.put(entity, now + BAN_TICKS); }

    boolean banned(java.util.UUID entity, long now) {
        Long until = bannedItems.get(entity);
        return until != null && now < until;
    }

    boolean banned(BlockPos p, long now) {
        if (banned.isEmpty()) return false;
        banned.values().removeIf(t -> t < now);
        for (BlockPos b : banned.keySet()) { // 水平相鄰、高度差 2 格內算同一個目標
            int dx = b.getX() - p.getX(), dz = b.getZ() - p.getZ();
            if (dx * dx + dz * dz <= 2 && Math.abs(b.getY() - p.getY()) <= 2) return true;
        }
        return false;
    }

    int bannedCount() { return banned.size(); }
}
