package com.provinggrounds.gun;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 檔案: AttachmentDefinition.java
 * 目的: 計畫書 47-02 配件 JSON 資料定義與雙端序列化封裝。
 */
public record AttachmentDefinition(
    String id,
    AttachmentSlot slot,
    double adsFovMultiplier,
    double adsSpeedBonus,
    double spreadMultiplier,
    double recoilMultiplier,
    int magazineBonus,
    double soundRangeMultiplier
) {
    public AttachmentDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Attachment id cannot be blank");
        if (slot == null) throw new IllegalArgumentException("Attachment slot cannot be null for " + id);
        adsFovMultiplier = Math.max(0.10, Math.min(1.50, adsFovMultiplier));
        adsSpeedBonus = Math.max(-0.50, Math.min(0.80, adsSpeedBonus));
        spreadMultiplier = Math.max(0.10, Math.min(2.00, spreadMultiplier));
        recoilMultiplier = Math.max(0.10, Math.min(2.00, recoilMultiplier));
        magazineBonus = Math.max(0, magazineBonus);
        soundRangeMultiplier = Math.max(0.10, Math.min(2.00, soundRangeMultiplier));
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
    }

    public static AttachmentDefinition fromBuffer(FriendlyByteBuf buf) {
        return new AttachmentDefinition(
            buf.readUtf(64),
            buf.readEnum(AttachmentSlot.class),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readDouble(),
            buf.readVarInt(),
            buf.readDouble()
        );
    }
}
