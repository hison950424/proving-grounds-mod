package com.provinggrounds.core;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.PgMedkitItem;
import com.provinggrounds.item.PgMeleeItem;
import com.provinggrounds.item.PgThrowableItem;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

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
    public static final float SPRINT_MUZZLE_RAISE_PITCH_RAD = -1.98f;
    public static final float SPRINT_INWARD_YAW_RAD = 0.80f;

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
        float aim = holdsGun ? Math.max(overrideAim, GunCompat.aimProgress(p)) : 0.0f;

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

    public static boolean isMedicalOrArmorItem(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.getItem() instanceof PgMedkitItem || stack.getItem() instanceof ArmorBatteryItem;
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
        float aim = Mth.clamp(aimProgress, 0.0f, 1.0f);
        float act = Mth.clamp(actionProgress, 0.0f, 1.0f);

        return switch (kind) {
            case IDLE_HOLD, ADS -> {
                float blendAim = kind == PoseKind.ADS ? Math.max(0.85f, aim) : aim;
                float sway = Mth.cos(walkPos * 0.6662f) * 0.09f * spd * (1.0f - blendAim * 0.8f);
                float readyMainX = -1.26f + headXRot * 0.65f + sway;
                float readyMainY = side * -0.34f + headYRot;
                float readyMainZ = side * 0.05f;
                float readyOffX = -1.24f + headXRot * 0.65f - sway;
                float readyOffY = side * 0.78f + headYRot;
                float readyOffZ = side * -0.10f;

                float adsMainX = -1.62f + headXRot;
                float adsMainY = side * -0.22f + headYRot;
                float adsMainZ = side * -0.04f;
                float adsOffX = -1.60f + headXRot;
                float adsOffY = side * 0.68f + headYRot;
                float adsOffZ = side * 0.04f;

                yield new LimbAngles(
                    headXRot, headYRot, side * (-0.14f * blendAim),
                    0.0f,
                    Mth.lerp(blendAim, readyMainX, adsMainX),
                    Mth.lerp(blendAim, readyMainY, adsMainY),
                    Mth.lerp(blendAim, readyMainZ, adsMainZ),
                    Mth.lerp(blendAim, readyOffX, adsOffX),
                    Mth.lerp(blendAim, readyOffY, adsOffY),
                    Mth.lerp(blendAim, readyOffZ, adsOffZ)
                );
            }
            case SPRINT -> {
                // 疾跑：武器橫收胸前、槍口朝左上方抬高約 40°，並伴隨明顯手臂擺動
                float pump = Mth.sin(walkPos * 0.6662f) * 0.28f * Math.max(0.45f, spd);
                yield new LimbAngles(
                    headXRot, headYRot, 0.0f,
                    0.0f,
                    SPRINT_MUZZLE_RAISE_PITCH_RAD + headXRot * 0.22f + pump,
                    side * -SPRINT_INWARD_YAW_RAD + headYRot * 0.35f - pump * 0.35f,
                    side * -0.34f,
                    -1.86f + headXRot * 0.22f - pump * 0.85f,
                    side * 0.54f + headYRot * 0.35f,
                    side * 0.16f
                );
            }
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
