package com.provinggrounds.core;

import com.provinggrounds.special.entity.DecoyEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 檔案: SlimBody.java
 * 目的: 全員身體縮細（玩家與 AI）的唯一規則來源，第三人稱模型與命中判定共用同一組數字。
 *   - 粗度：身體、手、腳的寬與厚 × WIDTH（高度、長度不變），與平常的頭部倍率（EntityScaleManager.HEAD_NORMAL）相同。
 *   - 肩膀與腿根往中線內收同樣比例，手腳才會繼續貼著變細的身體。
 *   - 移動碰撞箱（getBoundingBox，0.6 寬）完全不動；需要「打不打得到」時改問 hitBox／pickBox。
 *   - 巨大化／縮小化不用另外處理：碰撞箱與部位框本來就乘過體型倍率，這裡只再乘粗度比例。
 */
public final class SlimBody {

    /** 身體與四肢的粗度倍率（頭也是 0.65）。 */
    public static final float WIDTH = 0.65f;
    /** 原版腿根離中線的距離（像素）；原版 setupAnim 不會重設它，所以要用固定值算。 */
    public static final float LEG_X = 1.9f;

    /** TaCZ 第三人稱持槍時左手內收的角度（相對頭部朝向）。 */
    public static final float TACZ_LEFT_YAW = 0.8f;
    /** 肩膀內收後，左手要少轉一點才會停在槍上，不會穿過槍身。 */
    public static final float GUN_LEFT_YAW = 0.37f;

    private SlimBody() {}

    /** 看起來是人的實體：玩家、AI（也是玩家）、殘影分身與掉線分身。 */
    public static boolean applies(Entity e) {
        return e instanceof Player || e instanceof DecoyEntity;
    }

    /** 命中用方框：水平方向以中心縮窄，高度不變。 */
    public static AABB narrow(AABB b) {
        double x = b.getXsize() * (1 - WIDTH) / 2, z = b.getZsize() * (1 - WIDTH) / 2;
        return new AABB(b.minX + x, b.minY, b.minZ + z, b.maxX - x, b.maxY, b.maxZ - z);
    }

    /** 投擲物與近戰的命中方框；不是人就是原本的碰撞箱。 */
    public static AABB hitBox(Entity e) {
        return applies(e) ? narrow(e.getBoundingBox()) : e.getBoundingBox();
    }

    /** 準心指著誰（原版左右鍵共用）：倒地、趴下、坐著的人維持原本大小，扶隊友才不會變難對準。 */
    public static AABB pickBox(Entity e) {
        return e.getPose() == Pose.SWIMMING || e.isPassenger() ? e.getBoundingBox() : hitBox(e);
    }

    /**
     * 近戰射線（start → end）有沒有對準縮細後的人。攻擊距離由呼叫端用原本的碰撞箱決定，
     * 這裡把射線多延伸一個身寬，避免前後變薄讓攻擊距離跟著變短；趴下、坐著的人照 pickBox。
     */
    public static boolean rayHits(Entity e, Vec3 start, Vec3 end) {
        if (!applies(e)) return true;
        AABB box = pickBox(e);
        Vec3 dir = end.subtract(start);
        if (box.contains(start) || dir.lengthSqr() < 1.0e-8) return true;
        return box.clip(start, end.add(dir.normalize().scale(e.getBbWidth()))).isPresent();
    }

    /** 持槍左手的角度：只改 TaCZ 預設持槍姿勢，其他姿勢（迷你砲等）原樣回傳。 */
    public static float gunLeftYaw(float leftYaw, float headYaw) {
        return Math.abs(leftYaw - headYaw - TACZ_LEFT_YAW) < 0.01f ? headYaw + GUN_LEFT_YAW : leftYaw;
    }

    /** 肩膀與腿根內收（命中判定用；模型那邊由 PlayerModelMixin 做同樣的事）。 */
    static void tuck(Hitbox.LimbPose p) {
        p.rightArm.x *= WIDTH;
        p.rightArm.z *= WIDTH;
        p.leftArm.x *= WIDTH;
        p.leftArm.z *= WIDTH;
        p.rightLeg.x *= WIDTH;
        p.leftLeg.x *= WIDTH;
    }
}
