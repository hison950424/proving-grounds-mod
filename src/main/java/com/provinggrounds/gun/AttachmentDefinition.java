package com.provinggrounds.gun;

import net.minecraft.network.FriendlyByteBuf;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.Set;

/**
 * 檔案: AttachmentDefinition.java
 * 目的: 計畫書 47-02 / v0.52.2 配件 JSON 資料定義、支援手動態換姿覆寫與雙端序列化封裝。
 */
public record AttachmentDefinition(
    String id,
    AttachmentSlot slot,
    double adsFovMultiplier,
    double adsSpeedBonus,
    double spreadMultiplier,
    double recoilMultiplier,
    int magazineBonus,
    double soundRangeMultiplier,
    @Nullable WeaponDefinition.HandGripAnchor offHandOverride,
    /** 寫實相容性：可安裝的武器類別（空集合＝不限）。手槍專用件只列 PISTOL，長槍件列步槍類。 */
    Set<WeaponCategory> weaponClasses
) {
    public AttachmentDefinition(
        String id,
        AttachmentSlot slot,
        double adsFovMultiplier,
        double adsSpeedBonus,
        double spreadMultiplier,
        double recoilMultiplier,
        int magazineBonus,
        double soundRangeMultiplier,
        @Nullable WeaponDefinition.HandGripAnchor offHandOverride
    ) {
        this(id, slot, adsFovMultiplier, adsSpeedBonus, spreadMultiplier, recoilMultiplier,
            magazineBonus, soundRangeMultiplier, offHandOverride, Set.of());
    }

    public AttachmentDefinition(
        String id,
        AttachmentSlot slot,
        double adsFovMultiplier,
        double adsSpeedBonus,
        double spreadMultiplier,
        double recoilMultiplier,
        int magazineBonus,
        double soundRangeMultiplier
    ) {
        this(id, slot, adsFovMultiplier, adsSpeedBonus, spreadMultiplier, recoilMultiplier,
            magazineBonus, soundRangeMultiplier, null);
    }

    public AttachmentDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Attachment id cannot be blank");
        if (slot == null) throw new IllegalArgumentException("Attachment slot cannot be null for " + id);
        adsFovMultiplier = Math.max(0.10, Math.min(1.50, adsFovMultiplier));
        adsSpeedBonus = Math.max(-0.50, Math.min(0.80, adsSpeedBonus));
        spreadMultiplier = Math.max(0.10, Math.min(2.00, spreadMultiplier));
        recoilMultiplier = Math.max(0.10, Math.min(2.00, recoilMultiplier));
        magazineBonus = Math.max(0, magazineBonus);
        soundRangeMultiplier = Math.max(0.10, Math.min(2.00, soundRangeMultiplier));
        weaponClasses = weaponClasses == null || weaponClasses.isEmpty()
            ? Set.of() : Set.copyOf(EnumSet.copyOf(weaponClasses));
    }

    /** 此配件能否裝在該類別武器上（寫實白名單）。 */
    public boolean fitsCategory(@Nullable WeaponCategory category) {
        return weaponClasses.isEmpty() || (category != null && weaponClasses.contains(category));
    }

    public void toBuffer(FriendlyByteBuf buf) {
        buf.writeUtf(id, 64);
        buf.writeEnum(slot);
        buf.writeDouble(adsFovMultiplier);
        buf.writeDouble(adsSpeedBonus);
        buf.writeDouble(spreadMultiplier);
        buf.writeDouble(recoilMultiplier);
        buf.writeVarInt(magazineBonus);
        buf.writeDouble(soundRangeMultiplier);
        buf.writeBoolean(offHandOverride != null);
        if (offHandOverride != null) {
            offHandOverride.write(buf);
        }
        int mask = 0;
        for (WeaponCategory c : weaponClasses) mask |= 1 << c.ordinal();
        buf.writeVarInt(mask);
    }

    public static AttachmentDefinition fromBuffer(FriendlyByteBuf buf) {
        String id = buf.readUtf(64);
        AttachmentSlot slot = buf.readEnum(AttachmentSlot.class);
        double fov = buf.readDouble();
        double adsSpd = buf.readDouble();
        double spread = buf.readDouble();
        double recoil = buf.readDouble();
        int mag = buf.readVarInt();
        double snd = buf.readDouble();
        WeaponDefinition.HandGripAnchor override = buf.readBoolean()
            ? WeaponDefinition.HandGripAnchor.read(buf)
            : null;
        int mask = buf.readVarInt();
        EnumSet<WeaponCategory> classes = EnumSet.noneOf(WeaponCategory.class);
        for (WeaponCategory c : WeaponCategory.values()) if ((mask & (1 << c.ordinal())) != 0) classes.add(c);
        return new AttachmentDefinition(id, slot, fov, adsSpd, spread, recoil, mag, snd, override, classes);
    }
}
