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

    DownedAlertInfo(UUID victim, Vec3 pos, long bleedUntil, Vec3 dir, @Nullable UUID attacker, Vec3 attackerPos, long tick) {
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
