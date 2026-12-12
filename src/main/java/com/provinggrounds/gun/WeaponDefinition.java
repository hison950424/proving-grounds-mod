package com.provinggrounds.gun;

import net.minecraft.network.FriendlyByteBuf;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: WeaponDefinition.java
 * 目的: 計畫書 47-02 武器 JSON 資料定義、雙端序列化與配件加算後的實戰數值計算。
 */
public record WeaponDefinition(
    String id,
    WeaponCategory category,
    AmmoType ammoType,
    float baseDamage,
    float headshotMultiplier,
    int pelletCount,
    int rpm,
    List<FireMode> fireModes,
    int magazineSize,
    int tacticalReloadTicks,
    int emptyReloadTicks,
    int adsTicks,
    double muzzleVelocity,
    double gravity,
    double hipSpread,
    double adsSpread,
    double recoilPitch,
    double recoilYaw,
    Map<AttachmentSlot, List<String>> allowedAttachments,
    WeaponSockets sockets,
    AnimationProfile animationProfile,
    BallisticsHeatProfile ballisticsProfile
) {
    public record Vec3f(float x, float y, float z) {
        public static Vec3f read(FriendlyByteBuf buf) {
            return new Vec3f(buf.readFloat(), buf.readFloat(), buf.readFloat());
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeFloat(x);
            buf.writeFloat(y);
            buf.writeFloat(z);
        }
    }

    /** 標準化雙手握姿預設（依武器類型／前握把配件自動切換手掌目標與手腕旋轉角）。 */
    public enum HandGripPreset {
        CUSTOM(new Vec3f(0.0f, -0.152f, 0.195f), new Vec3f(0.0f, 0.0f, 0.0f)),
        PISTOL_GRIP(new Vec3f(0.004f, -0.1699f, 0.1969f), new Vec3f(0.0f, 0.0f, 6.0f)),
        PISTOL_SUPPORT(new Vec3f(-0.0112f, -0.1688f, 0.0970f), new Vec3f(0.0f, 0.0f, -14.0f)),
        RIFLE_HANDGUARD(new Vec3f(-0.032f, -0.115f, -0.22f), new Vec3f(8.0f, 16.0f, 20.0f)),
        VERTICAL_GRIP(new Vec3f(0.0f, -0.225f, -0.05f), new Vec3f(-10.0f, 10.0f, 82.0f)),
        ANGLED_GRIP(new Vec3f(-0.015f, -0.195f, -0.04f), new Vec3f(16.0f, 14.0f, 45.0f));

        public final Vec3f defaultPos;
        public final Vec3f defaultRotDeg;

        HandGripPreset(Vec3f defaultPos, Vec3f defaultRotDeg) {
            this.defaultPos = defaultPos;
            this.defaultRotDeg = defaultRotDeg;
        }

        public static HandGripPreset fromString(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return CUSTOM;
            try {
                return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return CUSTOM;
            }
        }
    }

    /** 手掌中心握持基準點（包含拳心三維座標 pos 與手腕三軸旋轉角 rotDeg）。 */
    public record HandGripAnchor(Vec3f pos, Vec3f rotDeg, HandGripPreset preset) {
        public HandGripAnchor {
            preset = preset != null ? preset : HandGripPreset.CUSTOM;
            pos = pos != null ? pos : preset.defaultPos;
            rotDeg = rotDeg != null ? rotDeg : preset.defaultRotDeg;
        }

        public static HandGripAnchor ofPreset(HandGripPreset preset) {
            return new HandGripAnchor(preset.defaultPos, preset.defaultRotDeg, preset);
        }

        public static HandGripAnchor read(FriendlyByteBuf buf) {
            return new HandGripAnchor(Vec3f.read(buf), Vec3f.read(buf), buf.readEnum(HandGripPreset.class));
        }

        public void write(FriendlyByteBuf buf) {
            pos.write(buf);
            rotDeg.write(buf);
            buf.writeEnum(preset);
        }
    }

    /** 單一模板武器掛載點（完全資料驅動，涵蓋機械接觸點：彈匣井／滑套鋸齒／釋放鈕）。 */
    public record WeaponSockets(
        Vec3f muzzlePos,
        Vec3f ejectionPos,
        Vec3f ejectionVel,
        HandGripAnchor mainHandGrip,
        HandGripAnchor offHandHold,
        Vec3f adsEyeOffset,
        float cantedAngleDeg,
        String magItemId,
        String emptyMagItemId,
        String ammoItemId,
        String shellItemId,
        Vec3f magWellPos,
        Vec3f slideGripPos,
        Vec3f slideReleasePos,
        /** 動態副手握把錨點：前握把配件 id → 副手吸附點（未裝前握把時副手維持 offHandHold 托護木）。 */
        Map<String, HandGripAnchor> gripHandAnchors,
        /** 各瞄具開鏡眼點：瞄具配件 id → ads_eye_offset（準心中心對到螢幕正中央；沒列的瞄具用 adsEyeOffset）。 */
        Map<String, Vec3f> opticEyeOffsets,
        /** 各瞄具開鏡到位時第一人稱槍身的 FOV 倍率（相對 70°）：讓瞄具視窗在畫面上夠大；沒列的瞄具沿用世界 FOV 倍率。 */
        Map<String, Float> opticViewmodelFov
    ) {
        public WeaponSockets {
            gripHandAnchors = gripHandAnchors == null || gripHandAnchors.isEmpty()
                ? Map.of() : Collections.unmodifiableMap(new java.util.LinkedHashMap<>(gripHandAnchors));
            opticEyeOffsets = opticEyeOffsets == null || opticEyeOffsets.isEmpty()
                ? Map.of() : Collections.unmodifiableMap(new java.util.LinkedHashMap<>(opticEyeOffsets));
            opticViewmodelFov = opticViewmodelFov == null || opticViewmodelFov.isEmpty()
                ? Map.of() : Collections.unmodifiableMap(new java.util.LinkedHashMap<>(opticViewmodelFov));
        }

        public WeaponSockets(
            Vec3f muzzlePos,
            Vec3f ejectionPos,
            Vec3f ejectionVel,
            HandGripAnchor mainHandGrip,
            HandGripAnchor offHandHold,
            Vec3f adsEyeOffset,
            float cantedAngleDeg,
            String magItemId,
            String emptyMagItemId,
            String ammoItemId,
            String shellItemId,
            Vec3f magWellPos,
            Vec3f slideGripPos,
            Vec3f slideReleasePos,
            Map<String, HandGripAnchor> gripHandAnchors,
            Map<String, Vec3f> opticEyeOffsets
        ) {
            this(muzzlePos, ejectionPos, ejectionVel, mainHandGrip, offHandHold, adsEyeOffset, cantedAngleDeg,
                magItemId, emptyMagItemId, ammoItemId, shellItemId, magWellPos, slideGripPos, slideReleasePos,
                gripHandAnchors, opticEyeOffsets, Map.of());
        }

        /** 開鏡到位時第一人稱槍身 FOV 倍率；沒有專屬值回傳 NaN（呼叫端沿用世界 FOV 倍率）。 */
        public float viewmodelFovFor(@Nullable String scopeId) {
            if (scopeId == null || scopeId.isBlank()) return Float.NaN;
            Float v = opticViewmodelFov.get(scopeId);
            return v != null ? v : Float.NaN;
        }

        public WeaponSockets(
            Vec3f muzzlePos,
            Vec3f ejectionPos,
            Vec3f ejectionVel,
            HandGripAnchor mainHandGrip,
            HandGripAnchor offHandHold,
            Vec3f adsEyeOffset,
            float cantedAngleDeg,
            String magItemId,
            String emptyMagItemId,
            String ammoItemId,
            String shellItemId,
            Vec3f magWellPos,
            Vec3f slideGripPos,
            Vec3f slideReleasePos,
            Map<String, HandGripAnchor> gripHandAnchors
        ) {
            this(muzzlePos, ejectionPos, ejectionVel, mainHandGrip, offHandHold, adsEyeOffset, cantedAngleDeg,
                magItemId, emptyMagItemId, ammoItemId, shellItemId, magWellPos, slideGripPos, slideReleasePos,
                gripHandAnchors, Map.of());
        }

        /** 開鏡眼點：裝了有專屬眼點的瞄具就用它，否則用機瞄的 adsEyeOffset。 */
        public Vec3f adsEyeOffsetFor(@Nullable String scopeId) {
            if (scopeId == null || scopeId.isBlank()) return adsEyeOffset;
            Vec3f v = opticEyeOffsets.get(scopeId);
            return v != null ? v : adsEyeOffset;
        }

        public WeaponSockets(
            Vec3f muzzlePos,
            Vec3f ejectionPos,
            Vec3f ejectionVel,
            HandGripAnchor mainHandGrip,
            HandGripAnchor offHandHold,
            Vec3f adsEyeOffset,
            float cantedAngleDeg,
            String magItemId,
            String emptyMagItemId,
            String ammoItemId,
            String shellItemId,
            Vec3f magWellPos,
            Vec3f slideGripPos,
            Vec3f slideReleasePos
        ) {
            this(muzzlePos, ejectionPos, ejectionVel, mainHandGrip, offHandHold, adsEyeOffset, cantedAngleDeg,
                magItemId, emptyMagItemId, ammoItemId, shellItemId, magWellPos, slideGripPos, slideReleasePos, Map.of());
        }

        public WeaponSockets(
            Vec3f muzzlePos,
            Vec3f ejectionPos,
            Vec3f ejectionVel,
            HandGripAnchor mainHandGrip,
            HandGripAnchor offHandHold,
            Vec3f adsEyeOffset,
            float cantedAngleDeg,
            String magItemId,
            String emptyMagItemId,
            String ammoItemId,
            String shellItemId
        ) {
            this(muzzlePos, ejectionPos, ejectionVel, mainHandGrip, offHandHold, adsEyeOffset, cantedAngleDeg,
                magItemId, emptyMagItemId, ammoItemId, shellItemId,
                new Vec3f(0.0f, -0.242f, 0.215f),
                new Vec3f(0.0f, 0.068f, 0.145f),
                new Vec3f(-0.048f, 0.014f, 0.075f));
        }

        public static WeaponSockets defaultsFor(WeaponCategory category, String weaponId) {
            boolean pistol = category == WeaponCategory.PISTOL;
            Vec3f muzzle = pistol ? new Vec3f(0.0f, 0.0614f, -0.3122f) : new Vec3f(0.0f, 0.085f, -0.62f);
            Vec3f ejectPos = pistol ? new Vec3f(0.0539f, 0.0666f, -0.0234f) : new Vec3f(0.048f, 0.085f, -0.10f);
            Vec3f ejectVel = pistol ? new Vec3f(0.22f, 0.15f, -0.06f) : new Vec3f(0.24f, 0.16f, -0.06f);
            HandGripAnchor mainGrip = pistol
                ? HandGripAnchor.ofPreset(HandGripPreset.PISTOL_GRIP)
                : new HandGripAnchor(new Vec3f(0.004f, -0.152f, 0.19f), new Vec3f(-10.0f, 0.0f, 4.0f), HandGripPreset.PISTOL_GRIP);
            HandGripAnchor offHold = HandGripAnchor.ofPreset(pistol ? HandGripPreset.PISTOL_SUPPORT : HandGripPreset.RIFLE_HANDGUARD);
            Vec3f adsEye = pistol ? new Vec3f(0.0f, 0.092f, 0.0f) : new Vec3f(0.0f, 0.175f, 0.0f);
            Vec3f magWell = pistol ? new Vec3f(0.0f, -0.2414f, 0.2175f) : new Vec3f(0.0f, -0.16f, -0.02f);
            Vec3f slideGrip = pistol ? new Vec3f(0.0f, 0.068f, 0.1453f) : new Vec3f(-0.04f, 0.08f, -0.08f);
            Vec3f slideRelease = pistol ? new Vec3f(-0.0497f, 0.0136f, 0.075f) : new Vec3f(-0.048f, 0.02f, 0.04f);
            return new WeaponSockets(
                muzzle, ejectPos, ejectVel, mainGrip, offHold, adsEye, 28.0f,
                weaponId + "_mag", weaponId + "_mag_empty", "", "shell_9mm",
                magWell, slideGrip, slideRelease
            );
        }

        public static WeaponSockets read(FriendlyByteBuf buf) {
            return new WeaponSockets(
                Vec3f.read(buf), Vec3f.read(buf), Vec3f.read(buf),
                HandGripAnchor.read(buf), HandGripAnchor.read(buf), Vec3f.read(buf),
                buf.readFloat(),
                buf.readUtf(64), buf.readUtf(64), buf.readUtf(64), buf.readUtf(64),
                Vec3f.read(buf), Vec3f.read(buf), Vec3f.read(buf),
                readGripAnchors(buf),
                readOpticEyes(buf),
                readViewmodelFovs(buf)
            );
        }

        private static Map<String, Float> readViewmodelFovs(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            java.util.LinkedHashMap<String, Float> m = new java.util.LinkedHashMap<>();
            for (int i = 0; i < n; i++) m.put(buf.readUtf(64), buf.readFloat());
            return m;
        }

        private static Map<String, Vec3f> readOpticEyes(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            java.util.LinkedHashMap<String, Vec3f> m = new java.util.LinkedHashMap<>();
            for (int i = 0; i < n; i++) m.put(buf.readUtf(64), Vec3f.read(buf));
            return m;
        }

        private static Map<String, HandGripAnchor> readGripAnchors(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            java.util.LinkedHashMap<String, HandGripAnchor> m = new java.util.LinkedHashMap<>();
            for (int i = 0; i < n; i++) m.put(buf.readUtf(64), HandGripAnchor.read(buf));
            return m;
        }

        public void write(FriendlyByteBuf buf) {
            muzzlePos.write(buf);
            ejectionPos.write(buf);
            ejectionVel.write(buf);
            mainHandGrip.write(buf);
            offHandHold.write(buf);
            adsEyeOffset.write(buf);
            buf.writeFloat(cantedAngleDeg);
            buf.writeUtf(magItemId, 64);
            buf.writeUtf(emptyMagItemId, 64);
            buf.writeUtf(ammoItemId, 64);
            buf.writeUtf(shellItemId, 64);
            magWellPos.write(buf);
            slideGripPos.write(buf);
            slideReleasePos.write(buf);
            buf.writeVarInt(gripHandAnchors.size());
            for (Map.Entry<String, HandGripAnchor> e : gripHandAnchors.entrySet()) {
                buf.writeUtf(e.getKey(), 64);
                e.getValue().write(buf);
            }
            buf.writeVarInt(opticEyeOffsets.size());
            for (Map.Entry<String, Vec3f> e : opticEyeOffsets.entrySet()) {
                buf.writeUtf(e.getKey(), 64);
                e.getValue().write(buf);
            }
            buf.writeVarInt(opticViewmodelFov.size());
            for (Map.Entry<String, Float> e : opticViewmodelFov.entrySet()) {
                buf.writeUtf(e.getKey(), 64);
                buf.writeFloat(e.getValue());
            }
        }
    }

    /** 物理阻尼、出槍與上膛／拉栓動畫曲線配置。 */
    public record AnimationProfile(
        int drawTicks,
        int chamberCycleTicks,
        int boltCycleTicks,
        float recoilStiffness,
        float recoilDamping,
        float slideBackZ,
        boolean usesSlideLock,
        boolean requiresBoltCycle,
        float weightFactor,
        RecoilClass recoilClass,
        /** 全武器通用彈簧後座：每發槍口單向上跳峰值（度，依口徑分級；開鏡依 recoilClass 壓制）。 */
        float hipKickPitchDeg,
        /** 每發沿槍軸往後抵肩的峰值（px）。 */
        float kickBackPx
    ) {
        /** 高後座標籤（JSON high_recoil_viewmodel_pitch）：開鏡保留 100% 槍身上揚。 */
        public boolean highRecoilViewmodelPitch() {
            return recoilClass == RecoilClass.HEAVY;
        }

        /** 依類別（口徑）的預設槍口上跳（度；2026-12 張力升級約 ×1.4）。 */
        public static float defaultKickPitch(WeaponCategory c) {
            return switch (c) {
                case PISTOL -> 1.25f;
                case AR -> 1.0f;
                case SMG -> 0.7f;
                case DMR -> 1.95f;
                case SR -> 3.4f;
                case SG -> 2.7f;
            };
        }

        /** 依類別的預設抵肩後衝（px；2026-12 張力升級約 ×1.4）。 */
        public static float defaultKickBack(WeaponCategory c) {
            return switch (c) {
                case PISTOL -> 0.62f;
                case AR -> 0.78f;
                case SMG -> 0.56f;
                case DMR -> 0.98f;
                case SR -> 1.30f;
                case SG -> 1.25f;
            };
        }

        public static AnimationProfile defaultsFor(WeaponCategory category) {
            boolean pistol = category == WeaponCategory.PISTOL;
            boolean bolt = category == WeaponCategory.SR || category == WeaponCategory.SG;
            return new AnimationProfile(
                pistol ? 8 : 9,
                pistol ? 12 : 15,
                bolt ? 16 : 12,
                pistol ? 26.0f : 22.0f,
                pistol ? 19.0f : 16.0f,
                pistol ? 0.14f : 0.09f,
                pistol || category == WeaponCategory.AR,
                bolt,
                WeaponHandling.defaultWeight(category),
                RecoilClass.defaultFor(category),
                defaultKickPitch(category),
                defaultKickBack(category)
            );
        }

        public static AnimationProfile read(FriendlyByteBuf buf) {
            return new AnimationProfile(
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readBoolean(), buf.readBoolean(), buf.readFloat(),
                buf.readEnum(RecoilClass.class), buf.readFloat(), buf.readFloat()
            );
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(drawTicks);
            buf.writeVarInt(chamberCycleTicks);
            buf.writeVarInt(boltCycleTicks);
            buf.writeFloat(recoilStiffness);
            buf.writeFloat(recoilDamping);
            buf.writeFloat(slideBackZ);
            buf.writeBoolean(usesSlideLock);
            buf.writeBoolean(requiresBoltCycle);
            buf.writeFloat(weightFactor);
            buf.writeEnum(recoilClass);
            buf.writeFloat(hipKickPitchDeg);
            buf.writeFloat(kickBackPx);
        }
    }

    /** 空氣阻力、側傾散布、曳光視覺與槍管積熱參數。 */
    public record BallisticsHeatProfile(
        double airDrag,
        double cantedSpreadMultiplier,
        int tracerColorRgb,
        float tracerLength,
        float tracerWidth,
        float heatPerShot,
        float suppressedHeatFactor,
        float heatCoolPerSec,
        RecoilTracks recoil,
        SprayPattern.Profile spray
    ) {
        public static BallisticsHeatProfile defaultsFor(WeaponCategory category) {
            int color = switch (category) {
                case SR, DMR -> 0xFFFFD875;
                case SG -> 0xFFFFB060;
                default -> 0xFFFFE484;
            };
            float heatShot = switch (category) {
                case SMG, PISTOL -> 0.065f;
                case AR -> 0.075f;
                case SG, DMR -> 0.14f;
                case SR -> 0.22f;
            };
            return new BallisticsHeatProfile(0.992, 0.75, color, 2.8f, 0.028f, heatShot, 1.45f, 0.22f,
                RecoilTracks.defaultsFor(category), SprayPattern.Profile.defaultsFor(category));
        }

        public static BallisticsHeatProfile read(FriendlyByteBuf buf) {
            return new BallisticsHeatProfile(
                buf.readDouble(), buf.readDouble(), buf.readInt(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), RecoilTracks.read(buf),
                new SprayPattern.Profile(buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readVarInt(), buf.readVarInt())
            );
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeDouble(airDrag);
            buf.writeDouble(cantedSpreadMultiplier);
            buf.writeInt(tracerColorRgb);
            buf.writeFloat(tracerLength);
            buf.writeFloat(tracerWidth);
            buf.writeFloat(heatPerShot);
            buf.writeFloat(suppressedHeatFactor);
            buf.writeFloat(heatCoolPerSec);
            recoil.write(buf);
            buf.writeFloat(spray.maxVerticalPitch());
            buf.writeFloat(spray.pitchPerShot());
            buf.writeFloat(spray.maxHorizontalYaw());
            buf.writeVarInt(spray.swayMinMs());
            buf.writeVarInt(spray.swayMaxMs());
            buf.writeFloat(spray.horizontalDriftSpeed());
            buf.writeVarInt(spray.recoveryMs());
            buf.writeVarInt(spray.buildupShots());
        }
    }

    /**
     * 雙軌後座參數（ballistics_profile 內）。
     * 腰射：散射＝hip_spread × 倍率，倍率隨後座累積值由 hipColdScale 升到 hipMaxScale（狙擊槍固定最大）。
     * 累積：每發 +perShot；距上一發超過 cooldownMs 後每秒 -decayPerSec。
     * 開鏡：視角累積上抬上限（每發上抬量沿用 recoil_pitch）。
     */
    public record RecoilTracks(
        float hipColdScale,
        float hipMaxScale,
        float perShot,
        int cooldownMs,
        float decayPerSec,
        float adsClimbCapDeg
    ) {
        public static RecoilTracks defaultsFor(WeaponCategory category) {
            return switch (category) {
                case PISTOL -> new RecoilTracks(0.35f, 2.5f, 0.18f, 350, 2.0f, 6.0f);
                case SMG -> new RecoilTracks(0.40f, 2.4f, 0.09f, 250, 2.2f, 7.0f);
                case AR -> new RecoilTracks(0.40f, 2.6f, 0.12f, 300, 2.0f, 9.0f);
                case DMR -> new RecoilTracks(0.45f, 2.6f, 0.28f, 450, 1.6f, 8.0f);
                case SR -> new RecoilTracks(2.5f, 2.5f, 0.0f, 0, 1.0f, 8.0f);
                case SG -> new RecoilTracks(1.0f, 1.6f, 0.30f, 600, 1.5f, 9.0f);
            };
        }

        public static RecoilTracks read(FriendlyByteBuf buf) {
            return new RecoilTracks(buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readVarInt(), buf.readFloat(), buf.readFloat());
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeFloat(hipColdScale);
            buf.writeFloat(hipMaxScale);
            buf.writeFloat(perShot);
            buf.writeVarInt(cooldownMs);
            buf.writeFloat(decayPerSec);
            buf.writeFloat(adsClimbCapDeg);
        }
    }

    /** 套用已裝配配件後的即時武器數值（Stage 2/3/4 與 Tooltip 共用單一真相來源）。 */
    public record EffectiveStats(
        int magazineSize,
        int adsTicks,
        double adsFovMultiplier,
        double spreadMultiplier,
        double recoilMultiplier,
        double soundRangeMultiplier,
        double hipSpread,
        double adsSpread,
        double recoilPitch,
        double recoilYaw
    ) {}

    public WeaponDefinition(
        String id,
        WeaponCategory category,
        AmmoType ammoType,
        float baseDamage,
        float headshotMultiplier,
        int pelletCount,
        int rpm,
        List<FireMode> fireModes,
        int magazineSize,
        int tacticalReloadTicks,
        int emptyReloadTicks,
        int adsTicks,
        double muzzleVelocity,
        double gravity,
        double hipSpread,
        double adsSpread,
        double recoilPitch,
        double recoilYaw,
        Map<AttachmentSlot, List<String>> allowedAttachments
    ) {
        this(id, category, ammoType, baseDamage, headshotMultiplier, pelletCount, rpm, fireModes,
            magazineSize, tacticalReloadTicks, emptyReloadTicks, adsTicks, muzzleVelocity, gravity,
            hipSpread, adsSpread, recoilPitch, recoilYaw, allowedAttachments,
            WeaponSockets.defaultsFor(category, id),
            AnimationProfile.defaultsFor(category),
            BallisticsHeatProfile.defaultsFor(category));
    }

    public WeaponDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Weapon id cannot be blank");
        if (category == null) throw new IllegalArgumentException("Weapon category cannot be null for " + id);
        if (ammoType == null) throw new IllegalArgumentException("Weapon ammo_type cannot be null for " + id);
        baseDamage = Math.max(0.5f, baseDamage);
        headshotMultiplier = Math.max(1.0f, headshotMultiplier);
        pelletCount = Math.max(1, pelletCount);
        rpm = Math.max(1, rpm);
        fireModes = (fireModes == null || fireModes.isEmpty()) ? List.of(FireMode.SEMI) : List.copyOf(fireModes);
        magazineSize = Math.max(1, magazineSize);
        tacticalReloadTicks = Math.max(1, tacticalReloadTicks);
        emptyReloadTicks = Math.max(1, emptyReloadTicks);
        adsTicks = Math.max(1, adsTicks);
        muzzleVelocity = Math.max(0.5, muzzleVelocity);
        gravity = Math.max(0.0, gravity);
        hipSpread = Math.max(0.0, hipSpread);
        adsSpread = Math.max(0.0, adsSpread);
        recoilPitch = Math.max(0.0, recoilPitch);
        recoilYaw = Math.max(0.0, recoilYaw);

        EnumMap<AttachmentSlot, List<String>> normalized = new EnumMap<>(AttachmentSlot.class);
        for (AttachmentSlot s : AttachmentSlot.values()) {
            List<String> list = allowedAttachments != null ? allowedAttachments.get(s) : null;
            normalized.put(s, list == null ? List.of() : List.copyOf(list));
        }
        allowedAttachments = Collections.unmodifiableMap(normalized);
        sockets = sockets != null ? sockets : WeaponSockets.defaultsFor(category, id);
        animationProfile = animationProfile != null ? animationProfile : AnimationProfile.defaultsFor(category);
        ballisticsProfile = ballisticsProfile != null ? ballisticsProfile : BallisticsHeatProfile.defaultsFor(category);
    }

    public FireMode defaultFireMode() {
        return fireModes.get(0);
    }

    public boolean supportsFireMode(@Nullable FireMode mode) {
        return mode != null && fireModes.contains(mode);
    }

    public boolean isAttachmentAllowed(AttachmentSlot slot, @Nullable String attachmentId) {
        if (slot == null || attachmentId == null || attachmentId.isBlank()) return false;
        List<String> list = allowedAttachments.get(slot);
        if (list == null || !list.contains(attachmentId)) return false;
        // 寫實白名單：配件本身也要允許此武器類別（手槍件不上長槍、步槍握把與 2x 以上倍鏡不上手槍）
        AttachmentDefinition a = GunDefinitionRegistry.getAttachment(attachmentId);
        return a == null || a.fitsCategory(category);
    }

    /**
     * 依已裝配配件解析副手握姿（動態副手握把錨點）：
     * 武器 sockets.grip_hand_anchor 有該前握把 → 吸附到握把；否則用配件的 off_hand_override；都沒有 → 托護木。
     */
    public HandGripAnchor resolveOffHandAnchor(@Nullable Collection<AttachmentDefinition> attachments) {
        if (attachments != null) {
            for (AttachmentDefinition a : attachments) {
                if (a == null || a.slot() != AttachmentSlot.GRIP) continue;
                HandGripAnchor onGrip = sockets.gripHandAnchors().get(a.id());
                if (onGrip != null) return onGrip;
                if (a.offHandOverride() != null) return a.offHandOverride();
            }
        }
        return sockets.offHandHold();
    }

    /** 依每分鐘射速換算兩發子彈之間的最小間隔（毫秒）。 */
    public double fireIntervalMs() {
        return 60_000.0 / rpm;
    }

    public EffectiveStats computeEffectiveStats(@Nullable Collection<AttachmentDefinition> attachments) {
        int mag = magazineSize;
        double speedBonus = 0.0;
        double spreadMult = 1.0;
        double recoilMult = 1.0;
        double fovMult = 0.90;
        double soundMult = 1.0;
        boolean hasScope = false;

        if (attachments != null) {
            for (AttachmentDefinition a : attachments) {
                if (a == null) continue;
                mag += a.magazineBonus();
                speedBonus += a.adsSpeedBonus();
                spreadMult *= a.spreadMultiplier();
                recoilMult *= a.recoilMultiplier();
                soundMult *= a.soundRangeMultiplier();
                if (a.slot() == AttachmentSlot.SCOPE) {
                    fovMult = a.adsFovMultiplier();
                    hasScope = true;
                }
            }
        }
        if (!hasScope) {
            // 無瞄具機瞄倍率：手槍採用 0.88f 微幅 FOV 拉近，狙擊 0.80f
            fovMult = switch (category) {
                case SR -> 0.80;
                case PISTOL -> 0.88;
                default -> 0.847;
            };
        }
        spreadMult = Math.max(WeaponHandling.MIN_SPREAD_SCALE, spreadMult);
        recoilMult = Math.max(WeaponHandling.MIN_RECOIL_SCALE, recoilMult);
        double clampedSpeed = Math.max(-0.50, Math.min(0.65, speedBonus));
        int effAdsTicks = Math.max(1, (int) Math.round(adsTicks * (1.0 - clampedSpeed)));
        return new EffectiveStats(
            Math.max(1, mag),
            effAdsTicks,
            fovMult,
            spreadMult,
            recoilMult,
            soundMult,
            hipSpread * spreadMult,
            adsSpread * spreadMult,
            recoilPitch * recoilMult,
            recoilYaw * recoilMult
        );
    }

    public void toBuffer(FriendlyByteBuf buf) {
        buf.writeUtf(id, 64);
        buf.writeEnum(category);
        buf.writeEnum(ammoType);
        buf.writeFloat(baseDamage);
        buf.writeFloat(headshotMultiplier);
        buf.writeVarInt(pelletCount);
        buf.writeVarInt(rpm);
        buf.writeVarInt(fireModes.size());
        for (FireMode m : fireModes) buf.writeEnum(m);
        buf.writeVarInt(magazineSize);
        buf.writeVarInt(tacticalReloadTicks);
        buf.writeVarInt(emptyReloadTicks);
        buf.writeVarInt(adsTicks);
        buf.writeDouble(muzzleVelocity);
        buf.writeDouble(gravity);
        buf.writeDouble(hipSpread);
        buf.writeDouble(adsSpread);
        buf.writeDouble(recoilPitch);
        buf.writeDouble(recoilYaw);
        for (AttachmentSlot s : AttachmentSlot.values()) {
            List<String> allowed = allowedAttachments.getOrDefault(s, List.of());
            buf.writeVarInt(allowed.size());
            for (String a : allowed) buf.writeUtf(a, 64);
        }
        sockets.write(buf);
        animationProfile.write(buf);
        ballisticsProfile.write(buf);
    }

    public static WeaponDefinition fromBuffer(FriendlyByteBuf buf) {
        String id = buf.readUtf(64);
        WeaponCategory cat = buf.readEnum(WeaponCategory.class);
        AmmoType ammo = buf.readEnum(AmmoType.class);
        float dmg = buf.readFloat();
        float hs = buf.readFloat();
        int pellets = buf.readVarInt();
        int rpm = buf.readVarInt();
        int modeCount = buf.readVarInt();
        List<FireMode> modes = new ArrayList<>(modeCount);
        for (int i = 0; i < modeCount; i++) modes.add(buf.readEnum(FireMode.class));
        int mag = buf.readVarInt();
        int tacTicks = buf.readVarInt();
        int empTicks = buf.readVarInt();
        int ads = buf.readVarInt();
        double vel = buf.readDouble();
        double grav = buf.readDouble();
        double hip = buf.readDouble();
        double adsSp = buf.readDouble();
        double rPitch = buf.readDouble();
        double rYaw = buf.readDouble();
        EnumMap<AttachmentSlot, List<String>> allowed = new EnumMap<>(AttachmentSlot.class);
        for (AttachmentSlot s : AttachmentSlot.values()) {
            int n = buf.readVarInt();
            List<String> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(buf.readUtf(64));
            allowed.put(s, list);
        }
        WeaponSockets sockets = WeaponSockets.read(buf);
        AnimationProfile anim = AnimationProfile.read(buf);
        BallisticsHeatProfile ballistics = BallisticsHeatProfile.read(buf);
        return new WeaponDefinition(id, cat, ammo, dmg, hs, pellets, rpm, modes, mag,
            tacTicks, empTicks, ads, vel, grav, hip, adsSp, rPitch, rYaw, allowed,
            sockets, anim, ballistics);
    }
}
