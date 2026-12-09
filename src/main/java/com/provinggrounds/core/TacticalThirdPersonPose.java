package com.provinggrounds.core;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.PgMedkitItem;
import com.provinggrounds.item.PgMeleeItem;
import com.provinggrounds.item.PgThrowableItem;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import javax.annotation.Nullable;

/**
 * 檔案: TacticalThirdPersonPose.java
 * 目的: 計畫書 v0.52.15 第三人稱動作與姿勢同步系統（純數值解算與狀態分類，無客戶端依賴）：
 *   1. 涵蓋 7 大戰術姿勢分類：IDLE_HOLD、SPRINT、ADS、THROW_HOLD、THROW_READY、MEDICAL_HOLD、USE_MEDICAL、MELEE。
 *   2. solvePose(...) 以純數學輸出 head / body / mainArm / offArm 之 (xRot, yRot, zRot)，供 HumanoidArmsMixin
 *      於第三人稱與伺服器回放同步時繪製，並可供無頭 JUnit 單元測試直接驗證。
 */
public final class TacticalThirdPersonPose {

    public enum PoseKind {
        NONE,
        IDLE_HOLD,
        SPRINT,
        ADS,
        THROW_HOLD,
        THROW_READY,
        MEDICAL_HOLD,
        USE_MEDICAL,
        MELEE;

        public static PoseKind fromOrdinal(int ordinal) {
            PoseKind[] vals = values();
            return (ordinal >= 0 && ordinal < vals.length) ? vals[ordinal] : NONE;
        }
    }

    public record PoseSnapshot(PoseKind kind, float aimProgress, float actionProgress, long updatedMs) {
        public static final PoseSnapshot EMPTY = new PoseSnapshot(PoseKind.NONE, 0.0f, 0.0f, 0L);
    }

    public record LimbAngles(
        float headXRot,
        float headYRot,
        float headZRot,
        float bodyYRot,
        float mainArmXRot,
        float mainArmYRot,
        float mainArmZRot,
        float offArmXRot,
        float offArmYRot,
        float offArmZRot
    ) {}

    public static final float MEDICAL_USE_HEAD_BOW_RAD = (float) Math.toRadians(18.0);
    /** 衝刺持槍：整組左右擺動半幅、兩端抬起量、端槍下沉量（弧度）。 */
    public static final float SPRINT_SWING_YAW_RAD = 0.22f;
    public static final float SPRINT_BOB_RAD = 0.09f;
    public static final float SPRINT_CARRY_PITCH_RAD = 0.12f;
    /** 肩膀樞軸離身體中線的距離（像素，HumanoidModel 固定值）。 */
    private static final float SHOULDER_X_PX = 5.0f;

    private TacticalThirdPersonPose() {}

    /** 依玩家手持與動作狀態分類第三人稱戰術姿勢（純狀態機判定）。 */
    public static PoseKind classifyPose(boolean holdsGun, boolean sprinting, float aimProgress,
                                        boolean holdsThrowable, boolean usingThrowable, boolean throwWhipActive,
                                        boolean holdsMedical, boolean usingMedical,
                                        boolean holdsMelee) {
        if (holdsGun) {
            if (aimProgress >= 0.35f) return PoseKind.ADS;
            if (sprinting) return PoseKind.SPRINT;
            return PoseKind.IDLE_HOLD;
        }
        if (usingThrowable || throwWhipActive) return PoseKind.THROW_READY;
        if (holdsThrowable) return PoseKind.THROW_HOLD;
        if (usingMedical) return PoseKind.USE_MEDICAL;
        if (holdsMedical) return PoseKind.MEDICAL_HOLD;
        if (holdsMelee) return PoseKind.MELEE;
        return PoseKind.NONE;
    }

    /** 依玩家實體即時推算第三人稱戰術姿勢。 */
    public static PoseKind classifyPlayer(@Nullable Player p, float overrideAim, boolean throwWhipActive) {
        if (p == null) return PoseKind.NONE;
        ItemStack main = p.getMainHandItem();
        ItemStack off = p.getOffhandItem();
        boolean holdsGun = GunCompat.holdsGun(p);
        float aim = holdsGun ? Math.max(overrideAim, ownAimProgress(p)) : 0.0f;

        boolean using = p.isUsingItem();
        ItemStack useStack = using ? p.getUseItem() : ItemStack.EMPTY;
        boolean usingThrowable = using && useStack.getItem() instanceof PgThrowableItem;
        boolean holdsThrowable = main.getItem() instanceof PgThrowableItem || off.getItem() instanceof PgThrowableItem;
        boolean usingMedical = using && isMedicalOrArmorItem(useStack);
        boolean holdsMedical = isMedicalOrArmorItem(main) || isMedicalOrArmorItem(off);
        boolean holdsMelee = main.getItem() instanceof PgMeleeItem;

        return classifyPose(
            holdsGun, p.isSprinting(), aim,
            holdsThrowable, usingThrowable, throwWhipActive,
            holdsMedical, usingMedical,
            holdsMelee
        );
    }

    /**
     * 這位玩家自己的開鏡進度。客戶端的 {@code GunCompat.aimProgress} 對任何實體都回傳「本機玩家」的進度，
     * 所以別人的姿勢不能用它（否則自己開鏡時，別人看起來也在開鏡）；別人的進度只能靠同步封包。
     */
    public static float ownAimProgress(Player p) {
        if (p.level().isClientSide() && !p.isLocalPlayer()) return 0.0f;
        return GunCompat.aimProgress(p);
    }

    public static boolean isMedicalOrArmorItem(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.getItem() instanceof PgMedkitItem || stack.getItem() instanceof ArmorBatteryItem;
    }

    /** 持槍姿勢整組（雙手＋槍）跟隨視角俯仰的上限（弧度），避免抬頭時槍插進頭裡。 */
    public static final float GUN_RIG_MAX_PITCH_RAD = 1.2f;
    /** 單發後座峰值時整組上抬的角度（弧度）與肩膀後縮量（像素）。 */
    public static final float STAND_KICK_RAD = 0.16f;
    public static final float CROUCH_KICK_RAD = 0.12f;
    public static final float PRONE_KICK_RAD = 0.07f;
    public static final float KICK_PUSH_PX = 1.0f;
    /** 副手肩膀前探量（像素）：向槍的一側、向前。 */
    public static final float OFF_REACH_X_PX = 1.0f;
    public static final float OFF_REACH_Z_PX = 2.0f;
    public static final float PRONE_GUN_FORWARD_PX = 2.0f;

    // 看正前方時的手臂角度 {主手 x, y, z, 副手 x, y, z}（右手持槍；左手時 y、z 反號）
    private static final float[] STAND_READY  = { -1.26f, -0.34f, 0.05f, -1.35f, 0.79f, -0.10f };
    private static final float[] CROUCH_READY = { -1.40f, -0.32f, 0.04f, -1.49f, 0.77f, -0.08f };
    private static final float[] HIP_FIRE     = { -1.55f, -0.24f, 0.00f, -1.63f, 0.82f, -0.04f };
    private static final float[] AIM          = { -1.62f, -0.22f, -0.04f, -1.65f, 0.85f, 0.04f };
    // 長槍（步槍／衝鋒槍／狙擊）雙手持槍：主手握把貼近胸口（手臂抬得比手槍低、手肘往外），
    // 副手往槍口方向伸長托護木（橫越胸前）；開鏡時整組抬到肩線、頭往槍托側靠（臉頰貼槍托）
    private static final float[] RIFLE_STAND_READY  = { -1.06f, -0.16f, 0.10f, -1.40f, 0.60f, -0.06f };
    private static final float[] RIFLE_CROUCH_READY = { -1.18f, -0.15f, 0.08f, -1.52f, 0.58f, -0.05f };
    private static final float[] RIFLE_HIP_FIRE     = { -1.30f, -0.12f, 0.06f, -1.55f, 0.58f, -0.03f };
    private static final float[] RIFLE_AIM          = { -1.42f, -0.08f, 0.02f, -1.62f, 0.52f, 0.02f };
    /** 長槍副手肩膀前探量（像素）：護木比手槍輔助握位遠得多。 */
    public static final float RIFLE_OFF_REACH_X_PX = 1.6f;
    public static final float RIFLE_OFF_REACH_Z_PX = 3.4f;
    /** 長槍開鏡頭部往槍托側傾（弧度，臉頰貼槍托）。 */
    public static final float RIFLE_CHEEK_TILT_RAD = 0.20f;

    /**
     * 站姿／蹲姿持槍、開鏡與開火後座。雙手與槍視為剛體整組繞肩線俯仰，任何視角下副手都貼在握把上。
     *
     * @param fireRaise 剛開過槍的舉槍比例（0..1，見 {@link ThirdPersonFire#raise}）
     * @param recoil    後座量（單發峰值 1，見 {@link ThirdPersonFire#recoil}）
     */
    public static LimbAngles solveGunHold(PoseKind kind, boolean rightHanded,
                                          float headXRot, float headYRot,
                                          float walkPos, float walkSpeed,
                                          float aimProgress, boolean crouching,
                                          float fireRaise, float recoil) {
        return solveGunHold(kind, rightHanded, headXRot, headYRot, walkPos, walkSpeed, aimProgress, crouching,
            fireRaise, recoil, false);
    }

    /** @param longGun 長槍（非手槍）：改用雙手持步槍的握姿表與臉頰貼槍托。 */
    public static LimbAngles solveGunHold(PoseKind kind, boolean rightHanded,
                                          float headXRot, float headYRot,
                                          float walkPos, float walkSpeed,
                                          float aimProgress, boolean crouching,
                                          float fireRaise, float recoil, boolean longGun) {
        float side = rightHanded ? 1.0f : -1.0f;
        float aim = Mth.clamp(aimProgress, 0.0f, 1.0f);
        if (kind == PoseKind.ADS) aim = Math.max(0.85f, aim);
        float raise = Mth.clamp(fireRaise, 0.0f, 1.0f);
        float[] ready = longGun ? (crouching ? RIFLE_CROUCH_READY : RIFLE_STAND_READY) : (crouching ? CROUCH_READY : STAND_READY);
        float[] hip = longGun ? RIFLE_HIP_FIRE : HIP_FIRE;
        float[] aimed = longGun ? RIFLE_AIM : AIM;
        float[] a = new float[6];
        for (int i = 0; i < 6; i++) a[i] = Mth.lerp(aim, Mth.lerp(raise, ready[i], hip[i]), aimed[i]);

        float rigPitch = gunRigPitch(headXRot, walkPos, walkSpeed, aim, crouching, raise, recoil);

        Vector3f main = rig(rigPitch, headYRot, a[0], side * a[1], side * a[2]);
        Vector3f off = rig(rigPitch, headYRot, a[3], side * a[4], side * a[5]);
        float tilt = longGun ? RIFLE_CHEEK_TILT_RAD : 0.14f;
        return new LimbAngles(headXRot, headYRot, side * (-tilt * aim), 0.0f,
            main.x, main.y, main.z, off.x, off.y, off.z);
    }

    /** 整組持槍姿勢的俯仰（弧度，負值朝上）：腰際只跟 65% 視角，開鏡／開火時完全對齊。 */
    public static float gunRigPitch(float headXRot, float walkPos, float walkSpeed,
                                    float aimProgress, boolean crouching, float fireRaise, float recoil) {
        float aim = Mth.clamp(aimProgress, 0.0f, 1.0f);
        float sway = Mth.cos(walkPos * 0.6662f) * (crouching ? 0.05f : 0.09f)
            * Mth.clamp(walkSpeed, 0.0f, 1.0f) * (1.0f - aim * 0.8f);
        float follow = Mth.lerp(Math.max(aim, Mth.clamp(fireRaise, 0.0f, 1.0f)), 0.65f, 1.0f);
        return Mth.clamp(headXRot * follow + sway, -GUN_RIG_MAX_PITCH_RAD, GUN_RIG_MAX_PITCH_RAD)
            - recoil * (crouching ? CROUCH_KICK_RAD : STAND_KICK_RAD);
    }

    /**
     * 持槍時副手肩膀往槍的方向前探的位移（像素）。方塊手臂只有一節，不前探的話搆不到握把、看起來懸空。
     * 位移跟著整組姿勢俯仰，任何視角下兩手相對位置都不變。
     */
    public static Vector3f offShoulderReach(boolean rightHanded, float rigPitch) {
        return offShoulderReach(rightHanded, rigPitch, false);
    }

    public static Vector3f offShoulderReach(boolean rightHanded, float rigPitch, boolean longGun) {
        float x = longGun ? RIFLE_OFF_REACH_X_PX : OFF_REACH_X_PX;
        float z = longGun ? RIFLE_OFF_REACH_Z_PX : OFF_REACH_Z_PX;
        return new Matrix3f().rotationX(rigPitch).transform(new Vector3f(rightHanded ? -x : x, 0.0f, -z));
    }

    /** 槍身局部座標（公尺，第一人稱縮放）→ 第三人稱模型像素：16 px/格 × 長槍第三／第一人稱縮放比 0.55／0.80。 */
    public static final float THIRD_PERSON_PX_PER_GUN_M = 16.0f * 0.55f / 0.80f;
    /** 副手吸附位移上限（像素），避免資料錯誤時手臂飛走。 */
    public static final float SUPPORT_GRIP_MAX_SHIFT_PX = 4.0f;

    /**
     * 動態副手握把錨點（第三人稱）：副手從預設托護木點 {@code baseHold} 移到前握把錨點 {@code target} 時，
     * 副手肩膀樞軸要加的位移（像素）。槍身 +y 朝上、-z 朝槍口；模型 +y 朝下、-z 朝前，位移跟著整組俯仰。
     */
    public static Vector3f supportGripShiftPx(float baseX, float baseY, float baseZ,
                                              float targetX, float targetY, float targetZ,
                                              boolean rightHanded, float rigPitch) {
        float side = rightHanded ? 1.0f : -1.0f;
        Vector3f d = new Vector3f(
            (targetX - baseX) * side * THIRD_PERSON_PX_PER_GUN_M,
            -(targetY - baseY) * THIRD_PERSON_PX_PER_GUN_M,
            (targetZ - baseZ) * THIRD_PERSON_PX_PER_GUN_M);
        if (d.length() > SUPPORT_GRIP_MAX_SHIFT_PX) d.normalize(SUPPORT_GRIP_MAX_SHIFT_PX);
        return new Matrix3f().rotationX(rigPitch).transform(d);
    }

    /** 衝刺持槍的手臂角度，以及兩邊肩膀樞軸要加上的位移（像素）。 */
    public record SprintHold(LimbAngles angles, Vector3f mainShoulder, Vector3f offShoulder) {}

    /**
     * 衝刺：握姿與站姿持槍相同，雙手＋槍當成一個剛體繞脊椎左右擺、繞肩線微幅起伏。
     * 兩肩跟著同一個旋轉移動，所以任何步伐相位下副手與握把的相對位置都不變。
     * 相位與第一人稱一致：cos(walkPos×0.6662)=+1 時雙手與槍擺到持槍手那一側。
     */
    public static SprintHold solveSprintHold(boolean rightHanded, float headXRot, float headYRot,
                                             float walkPos, float walkSpeed) {
        return solveSprintHold(rightHanded, headXRot, headYRot, walkPos, walkSpeed, false);
    }

    public static SprintHold solveSprintHold(boolean rightHanded, float headXRot, float headYRot,
                                             float walkPos, float walkSpeed, boolean longGun) {
        float side = rightHanded ? 1.0f : -1.0f;
        float w = Mth.cos(walkPos * 0.6662f);
        float amp = Mth.clamp(walkSpeed, 0.45f, 1.0f);
        float yaw = headYRot * 0.35f + side * SPRINT_SWING_YAW_RAD * amp * w;
        float pitch = Mth.clamp(headXRot * 0.22f, -0.2f, 0.2f)
            + SPRINT_CARRY_PITCH_RAD - SPRINT_BOB_RAD * amp * w * w; // 兩端高、中線低
        float[] a = longGun ? RIFLE_STAND_READY : STAND_READY;
        Vector3f main = rig(pitch, yaw, a[0], side * a[1], side * a[2]);
        Vector3f off = rig(pitch, yaw, a[3], side * a[4], side * a[5]);

        Matrix3f turn = new Matrix3f().rotationY(yaw);
        Vector3f mainPivot = new Vector3f(-side * SHOULDER_X_PX, 0.0f, 0.0f);
        Vector3f offPivot = new Vector3f(side * SHOULDER_X_PX, 0.0f, 0.0f);
        Vector3f mainShift = turn.transform(new Vector3f(mainPivot)).sub(mainPivot);
        Vector3f offShift = turn.transform(new Vector3f(offPivot)).sub(offPivot)
            .add(turn.transform(offShoulderReach(rightHanded, pitch, longGun)));
        return new SprintHold(new LimbAngles(headXRot, headYRot, 0.0f, 0.0f,
            main.x, main.y, main.z, off.x, off.y, off.z), mainShift, offShift);
    }

    /** 把整組姿勢的偏航／俯仰套到單一手臂上，回傳 ModelPart 用的 (xRot, yRot, zRot)。 */
    private static Vector3f rig(float pitch, float yaw, float x, float y, float z) {
        return new Matrix3f().rotationY(yaw).rotateX(pitch).rotateZ(z).rotateY(y).rotateX(x)
            .getEulerAnglesZYX(new Vector3f());
    }

    /** 兩組姿勢逐軸插值（衝刺中開槍：衝刺收槍 → 舉槍射擊）。 */
    public static LimbAngles blend(LimbAngles from, LimbAngles to, float t) {
        float w = Mth.clamp(t, 0.0f, 1.0f);
        return new LimbAngles(
            Mth.lerp(w, from.headXRot(), to.headXRot()),
            Mth.lerp(w, from.headYRot(), to.headYRot()),
            Mth.lerp(w, from.headZRot(), to.headZRot()),
            Mth.lerp(w, from.bodyYRot(), to.bodyYRot()),
            Mth.lerp(w, from.mainArmXRot(), to.mainArmXRot()),
            Mth.lerp(w, from.mainArmYRot(), to.mainArmYRot()),
            Mth.lerp(w, from.mainArmZRot(), to.mainArmZRot()),
            Mth.lerp(w, from.offArmXRot(), to.offArmXRot()),
            Mth.lerp(w, from.offArmYRot(), to.offArmYRot()),
            Mth.lerp(w, from.offArmZRot(), to.offArmZRot()));
    }

    /** 換彈：主手把槍側傾、副手下沉抓彈匣再上托。起手與收尾和原持槍姿勢混合，不瞬跳。 */
    public static LimbAngles applyReload(LimbAngles hold, boolean rightHanded, float progress) {
        return applyReload(hold, rightHanded, progress, false);
    }

    /**
     * 長槍換彈：主手把槍往右翻、槍口微抬，副手離開護木往下到腹前彈匣井抽換彈匣再推回；
     * 前 0.10 退匣、0.50 新匣碰到彈匣井、0.64 推到底（與第一人稱 ReloadTimeline 同一時間比例）。
     */
    public static LimbAngles applyReload(LimbAngles hold, boolean rightHanded, float progress, boolean longGun) {
        if (!longGun) return applyPistolReload(hold, rightHanded, progress);
        float side = rightHanded ? 1.0f : -1.0f;
        float rp = Mth.clamp(progress, 0.0f, 1.0f);
        float env = Mth.sin(rp * (float) Math.PI);
        // 副手：0.10~0.36 往下抽匣到腰間、0.36~0.50 帶新匣上來、0.64 推到底後回護木
        float down = rp < 0.10f ? 0.0f : rp < 0.36f ? (rp - 0.10f) / 0.26f : rp < 0.50f ? 1.0f - (rp - 0.36f) / 0.14f * 0.7f
            : rp < 0.64f ? 0.3f * (1.0f - (rp - 0.50f) / 0.14f) : 0.0f;
        float atWell = rp < 0.06f ? rp / 0.06f : rp < 0.70f ? 1.0f : Math.max(0.0f, 1.0f - (rp - 0.70f) / 0.15f);
        LimbAngles reload = new LimbAngles(
            hold.headXRot() + 0.18f * env, hold.headYRot(), hold.headZRot(), hold.bodyYRot(),
            hold.mainArmXRot() + 0.10f * env, hold.mainArmYRot() + side * 0.12f * env, side * -0.30f * env,
            Mth.lerp(atWell, hold.offArmXRot(), -0.95f + 0.55f * down + hold.headXRot() * 0.35f),
            Mth.lerp(atWell, hold.offArmYRot(), side * (0.42f - 0.12f * down) + hold.headYRot()),
            hold.offArmZRot());
        float in = Mth.clamp(rp / 0.12f, 0.0f, 1.0f);
        float out = Mth.clamp((1.0f - rp) / 0.15f, 0.0f, 1.0f);
        return blend(hold, reload, Math.min(in * in * (3.0f - 2.0f * in), out * out * (3.0f - 2.0f * out)));
    }

    private static LimbAngles applyPistolReload(LimbAngles hold, boolean rightHanded, float progress) {
        float side = rightHanded ? 1.0f : -1.0f;
        float rp = Mth.clamp(progress, 0.0f, 1.0f);
        float env = Mth.sin(rp * (float) Math.PI);
        float dip = Mth.sin(Math.min(1.0f, rp * 1.35f) * (float) Math.PI);
        LimbAngles reload = new LimbAngles(
            hold.headXRot(), hold.headYRot(), hold.headZRot(), hold.bodyYRot(),
            hold.mainArmXRot(), side * 0.28f * env + hold.headYRot(), side * -0.36f * env,
            -0.85f + 0.55f * dip + hold.headXRot() * 0.4f,
            side * (0.55f - 0.25f * dip) + hold.headYRot(), hold.offArmZRot());
        float in = Mth.clamp(rp / 0.15f, 0.0f, 1.0f);
        float out = Mth.clamp((1.0f - rp) / 0.15f, 0.0f, 1.0f);
        return blend(hold, reload, Math.min(in * in * (3.0f - 2.0f * in), out * out * (3.0f - 2.0f * out)));
    }

    /**
     * 趴下持槍的畫面修正與後座：只疊加在 Hitbox 算出的趴姿上，不改命中判定。
     * 雙肩往前探 {@link #PRONE_GUN_FORWARD_PX}（趴姿的身體座標 -Y＝前方），避免槍後端插進臉；
     * 手臂在趴姿約指向身體前方（xRot≈-π），再往負向轉＝槍口上抬。
     */
    public static void applyProneGunOverlay(Hitbox.LimbPose pose, float swimAmount, float recoil) {
        float forward = PRONE_GUN_FORWARD_PX * Hitbox.proneEase(swimAmount);
        pose.rightArm.y -= forward;
        pose.leftArm.y -= forward;
        pose.rightArm.xRot -= recoil * PRONE_KICK_RAD;
        pose.leftArm.xRot -= recoil * PRONE_KICK_RAD;
    }

    /**
     * 計算指定戰術姿勢的雙臂、頭部與軀幹角度（弧度制，相容 HumanoidModel 座標系）。
     *
     * @param kind           姿勢類型
     * @param rightHanded    主手是否為右手
     * @param headXRot       原版頭部俯仰角（弧度）
     * @param headYRot       原版頭部偏航角（弧度）
     * @param walkPos        走路週期相位
     * @param walkSpeed      走路速度（0..1）
     * @param aimProgress    開鏡過渡進度（0..1）
     * @param actionProgress 瞬時動作進度：投擲揮臂（0=蓄力高舉、0..1=前揮投出）或近戰揮砍進度（0=預備、0..1=斜劈）
     * @param ageInTicks     實體累積 tick（用於治療微幅晃動）
     */
    public static LimbAngles solvePose(PoseKind kind, boolean rightHanded,
                                       float headXRot, float headYRot,
                                       float walkPos, float walkSpeed,
                                       float aimProgress, float actionProgress,
                                       float ageInTicks) {
        float side = rightHanded ? 1.0f : -1.0f;
        float spd = Mth.clamp(walkSpeed, 0.0f, 1.0f);
        float act = Mth.clamp(actionProgress, 0.0f, 1.0f);

        return switch (kind) {
            case IDLE_HOLD, ADS -> solveGunHold(kind, rightHanded, headXRot, headYRot,
                walkPos, walkSpeed, aimProgress, false, 0.0f, 0.0f);
            case SPRINT -> solveSprintHold(rightHanded, headXRot, headYRot, walkPos, walkSpeed).angles();
            case THROW_HOLD -> {
                // 持有投擲物未投擲：雙手向中心靠攏，在胸腹部前方端持
                yield new LimbAngles(
                    headXRot, headYRot, 0.0f,
                    0.0f,
                    -0.92f + headXRot * 0.35f,
                    side * -0.52f + headYRot * 0.50f,
                    side * -0.18f,
                    -0.94f + headXRot * 0.35f,
                    side * 0.52f + headYRot * 0.50f,
                    side * 0.18f
                );
            }
            case THROW_READY -> {
                // 長按右鍵預備：主手單臂高舉向後蓄力、副手前伸維持平衡；投出瞬間往前快速鞭擊揮臂
                float whip = act > 0.001f ? Mth.sin(Math.min(1.0f, act * 1.15f) * Mth.HALF_PI) : 0.0f;
                float mainX = Mth.lerp(whip, -2.56f, -0.45f) + headXRot * 0.45f;
                float mainY = Mth.lerp(whip, side * 0.22f, side * -0.20f) + headYRot;
                float mainZ = Mth.lerp(whip, side * 0.28f, side * -0.10f);
                float offX = Mth.lerp(whip, -1.42f, -0.68f) + headXRot * 0.65f;
                float bodyY = Mth.lerp(whip, side * 0.16f, side * -0.14f);
                yield new LimbAngles(
                    headXRot, headYRot, 0.0f,
                    bodyY,
                    mainX, mainY, mainZ,
                    offX, side * 0.22f + headYRot, side * -0.10f
                );
            }
            case MEDICAL_HOLD -> {
                // 持有醫療／護甲道具：雙手並攏收於胸腹部前方
                yield new LimbAngles(
                    headXRot, headYRot, 0.0f,
                    0.0f,
                    -0.88f + headXRot * 0.30f,
                    side * -0.56f + headYRot * 0.40f,
                    side * -0.16f,
                    -0.88f + headXRot * 0.30f,
                    side * 0.56f + headYRot * 0.40f,
                    side * 0.16f
                );
            }
            case USE_MEDICAL -> {
                // 使用中（包紮／補甲）：雙手維持胸前並攏握持 ＋ 頭部明顯向下低頭約 18° 注視胸前道具
                float wrap = Mth.sin(ageInTicks * 0.38f) * 0.08f;
                float bowedHeadX = Mth.clamp(headXRot * 0.30f + MEDICAL_USE_HEAD_BOW_RAD, 0.26f, 0.85f);
                yield new LimbAngles(
                    bowedHeadX, headYRot, 0.0f,
                    0.0f,
                    -1.04f + wrap,
                    side * -0.58f + headYRot * 0.30f,
                    side * -0.18f,
                    -1.04f - wrap,
                    side * 0.58f + headYRot * 0.30f,
                    side * 0.18f
                );
            }
            case MELEE -> {
                if (act <= 0.001f) {
                    float sway = Mth.cos(walkPos * 0.6662f) * 0.14f * spd;
                    yield new LimbAngles(
                        headXRot, headYRot, 0.0f,
                        0.0f,
                        -0.82f + headXRot * 0.40f + sway,
                        side * -0.18f + headYRot * 0.50f,
                        side * 0.24f,
                        -0.26f - sway,
                        side * 0.10f,
                        side * -0.14f
                    );
                }
                // 近戰攻擊揮砍：短促蓄勢後由右上向左下斜劈，再收回預備姿
                float slash;
                if (act < 0.18f) {
                    slash = -0.25f * (act / 0.18f);
                } else if (act < 0.65f) {
                    float t = (act - 0.18f) / 0.47f;
                    slash = Mth.lerp(1.0f - (1.0f - t) * (1.0f - t), -0.25f, 1.0f);
                } else {
                    float t = (act - 0.65f) / 0.35f;
                    slash = Mth.lerp(t * t * (3.0f - 2.0f * t), 1.0f, 0.0f);
                }
                yield new LimbAngles(
                    headXRot, headYRot, 0.0f,
                    side * Mth.lerp(Math.max(0.0f, slash), 0.12f, -0.22f),
                    Mth.lerp((slash + 0.25f) / 1.25f, -2.05f, -0.35f) + headXRot * 0.45f,
                    side * Mth.lerp((slash + 0.25f) / 1.25f, 0.42f, -0.85f) + headYRot * 0.50f,
                    side * Mth.lerp((slash + 0.25f) / 1.25f, 0.52f, -0.34f),
                    -0.55f,
                    side * 0.24f,
                    side * -0.16f
                );
            }
            case NONE -> new LimbAngles(
                headXRot, headYRot, 0.0f,
                0.0f,
                0.0f, 0.0f, 0.0f,
                0.0f, 0.0f, 0.0f
            );
        };
    }
}
