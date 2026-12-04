package com.provinggrounds.modes.br.ai;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: DownedAlertInfo.java
 * 目的: 隊員倒地瞬間寫進 TeamBlackboard 的報點：倒在哪、還能撐多久、子彈從哪個方向來、兇手是誰在哪裡。
 */
final class DownedAlertInfo {

    final UUID victim;
    /** 倒地位置（爬行時更新）。 */
    Vec3 pos;
    /** 流血流光的時間（伺服器 tick）。 */
    final long bleedUntil;
    /** 倒地者 → 攻擊來源的水平單位向量與方位角。 */
    final Vec3 dir;
    final float yaw;
    @Nullable final UUID attacker;
    /** 兇手最後目擊座標。 */
    Vec3 attackerPos;
    /** 倒地時間。 */
    final long tick;
    /** 倒地處附近最後一次中彈或被爆炸波及的時間。 */
    long lastDanger;
    /** 目前指派去扶的人。 */
    @Nullable UUID rescuer;
    /** 倒地者最後一次回報「已完全隱蔽」的時間。 */
    long shelteredAt = -1000;
    /** Z-04：倒地瞬間攻擊者到倒地者的距離，與攻擊者手上的槍種（pistol／rifle／smg／shotgun／sniper…，不明為空字串）。 */
    final double range;
    final String weapon;
    /** Z-04：隊友分流後的下一步決策。null＝還沒人做決定（這段時間兇手位置即時追蹤）。 */
    @Nullable Plan plan;
    long decidedAt = -1000;
    /** MID 且隊友 ≥2 人時被指派火力壓制的人。 */
    @Nullable UUID suppressor;

    /** 依距離／武器分流：遠距封煙防狙擊、近距架槍反打、中距分工壓制。 */
    enum Plan { FAR, MID, NEAR }

    DownedAlertInfo(UUID victim, Vec3 pos, long bleedUntil, Vec3 dir, @Nullable UUID attacker, Vec3 attackerPos, long tick,
                    double range, String weapon) {
        this.range = range;
        this.weapon = weapon;
        this.victim = victim;
        this.pos = pos;
        this.bleedUntil = bleedUntil;
        this.dir = dir;
        this.yaw = (float) Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90f;
        this.attacker = attacker;
        this.attackerPos = attackerPos;
        this.tick = tick;
        this.lastDanger = tick;
    }

    /** 方位文字（北＝-Z）。 */
    String compass() {
        String[] names = { "南", "西南", "西", "西北", "北", "東北", "東", "東南" };
        return names[Math.floorMod(Math.round(yaw / 45f), 8)];
    }
}
