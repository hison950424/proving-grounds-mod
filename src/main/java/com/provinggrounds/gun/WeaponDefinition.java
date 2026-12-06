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
    Map<AttachmentSlot, List<String>> allowedAttachments
) {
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
        return list != null && list.contains(attachmentId);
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
            // 無瞄具時給溫和的機瞄倍率
            fovMult = category == WeaponCategory.SR ? 0.80 : 0.90;
        }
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
        return new WeaponDefinition(id, cat, ammo, dmg, hs, pellets, rpm, modes, mag,
            tacTicks, empTicks, ads, vel, grav, hip, adsSp, rPitch, rYaw, allowed);
    }
}
