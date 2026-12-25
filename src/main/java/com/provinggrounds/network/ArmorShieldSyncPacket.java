package com.provinggrounds.network;

import com.provinggrounds.client.ClientArmorState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: ArmorShieldSyncPacket.java
 * 目的: 同步實體的已碎防具遮罩、電池充能狀態（全體可見，隱藏碎甲模型與電池讀條粒子），
 *       以及本人左側戰術人形 HUD 的四部位即時護盾／進化進度。
 */
public final class ArmorShieldSyncPacket {

    private final int entityId;
    private final int brokenMask;
    private final boolean batteryCharging;
    private final boolean hasOwnerDetails;
    private final int[] tiers;
    private final float[] cur;
    private final float[] max;
    private final int hitMask;
    private final float evoDamage;
    private final float evoNextThreshold;
    private final int pulse;

    private ArmorShieldSyncPacket(int entityId, int brokenMask, boolean batteryCharging, boolean hasOwnerDetails,
                                  int[] tiers, float[] cur, float[] max, int hitMask,
                                  float evoDamage, float evoNextThreshold, int pulse) {
        this.entityId = entityId;
        this.brokenMask = brokenMask;
        this.batteryCharging = batteryCharging;
        this.hasOwnerDetails = hasOwnerDetails;
        this.tiers = tiers;
        this.cur = cur;
        this.max = max;
        this.hitMask = hitMask;
        this.evoDamage = evoDamage;
        this.evoNextThreshold = evoNextThreshold;
        this.pulse = pulse;
    }

    public static ArmorShieldSyncPacket publicMask(int entityId, int brokenMask, boolean batteryCharging) {
        return new ArmorShieldSyncPacket(entityId, brokenMask, batteryCharging, false,
            new int[4], new float[4], new float[4], 0, 0f, 0f, 0);
    }

    public static ArmorShieldSyncPacket ownerFull(int entityId, int brokenMask, boolean batteryCharging,
                                                  int[] tiers, float[] cur, float[] max, int hitMask,
                                                  float evoDamage, float evoNextThreshold, int pulse) {
        return new ArmorShieldSyncPacket(entityId, brokenMask, batteryCharging, true,
            tiers, cur, max, hitMask, evoDamage, evoNextThreshold, pulse);
    }

    public static void encode(ArmorShieldSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entityId);
        buf.writeByte(msg.brokenMask & 0xF);
        buf.writeBoolean(msg.batteryCharging);
        buf.writeBoolean(msg.hasOwnerDetails);
        if (msg.hasOwnerDetails) {
            for (int i = 0; i < 4; i++) {
                buf.writeByte(msg.tiers[i]);
                buf.writeFloat(msg.cur[i]);
                buf.writeFloat(msg.max[i]);
            }
            buf.writeByte(msg.hitMask & 0xF);
            buf.writeFloat(msg.evoDamage);
            buf.writeFloat(msg.evoNextThreshold);
            buf.writeByte(msg.pulse & 0x7);
        }
    }

    public static ArmorShieldSyncPacket decode(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int brokenMask = buf.readByte() & 0xF;
        boolean charging = buf.readBoolean();
        boolean full = buf.readBoolean();
        int[] tiers = new int[4];
        float[] cur = new float[4];
        float[] max = new float[4];
        int hitMask = 0;
        float evoDmg = 0f, evoNext = 0f;
        int pulse = 0;
        if (full) {
            for (int i = 0; i < 4; i++) {
                tiers[i] = buf.readByte();
                cur[i] = buf.readFloat();
                max[i] = buf.readFloat();
            }
            hitMask = buf.readByte() & 0xF;
            evoDmg = buf.readFloat();
            evoNext = buf.readFloat();
            pulse = buf.readByte() & 0x7;
        }
        return new ArmorShieldSyncPacket(entityId, brokenMask, charging, full, tiers, cur, max, hitMask, evoDmg, evoNext, pulse);
    }

    public static void handle(ArmorShieldSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
            ClientArmorState.applySync(msg.entityId, msg.brokenMask, msg.batteryCharging, msg.hasOwnerDetails,
                msg.tiers, msg.cur, msg.max, msg.hitMask, msg.evoDamage, msg.evoNextThreshold, msg.pulse)));
        ctx.get().setPacketHandled(true);
    }
}
