package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.client.ClientArmorState;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: ArmorShieldSyncPacket.java
 * 目的: 同步實體的已碎防具遮罩、電池充能狀態（全體可見，隱藏碎甲模型與電池讀條粒子），
 *       以及本人左側戰術人形 HUD 的四部位即時護盾／進化進度。
 */
public final class ArmorShieldSyncPacket implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ArmorShieldSyncPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "armor_shield_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ArmorShieldSyncPacket> STREAM_CODEC =
        CustomPacketPayload.codec(ArmorShieldSyncPacket::encode, ArmorShieldSyncPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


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

    private ArmorShieldSyncPacket(int entityId, int brokenMask, boolean batteryCharging, boolean hasOwnerDetails,
                                  int[] tiers, float[] cur, float[] max, int hitMask,
                                  float evoDamage, float evoNextThreshold) {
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
    }

    public static ArmorShieldSyncPacket publicMask(int entityId, int brokenMask, boolean batteryCharging) {
        return new ArmorShieldSyncPacket(entityId, brokenMask, batteryCharging, false,
            new int[4], new float[4], new float[4], 0, 0f, 0f);
    }

    public static ArmorShieldSyncPacket ownerFull(int entityId, int brokenMask, boolean batteryCharging,
                                                  int[] tiers, float[] cur, float[] max, int hitMask,
                                                  float evoDamage, float evoNextThreshold) {
        return new ArmorShieldSyncPacket(entityId, brokenMask, batteryCharging, true,
            tiers, cur, max, hitMask, evoDamage, evoNextThreshold);
    }

    public static void encode(ArmorShieldSyncPacket msg, RegistryFriendlyByteBuf buf) {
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
        }
    }

    public static ArmorShieldSyncPacket decode(RegistryFriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        int brokenMask = buf.readByte() & 0xF;
        boolean charging = buf.readBoolean();
        boolean full = buf.readBoolean();
        int[] tiers = new int[4];
        float[] cur = new float[4];
        float[] max = new float[4];
        int hitMask = 0;
        float evoDmg = 0f, evoNext = 0f;
        if (full) {
            for (int i = 0; i < 4; i++) {
                tiers[i] = buf.readByte();
                cur[i] = buf.readFloat();
                max[i] = buf.readFloat();
            }
            hitMask = buf.readByte() & 0xF;
            evoDmg = buf.readFloat();
            evoNext = buf.readFloat();
        }
        return new ArmorShieldSyncPacket(entityId, brokenMask, charging, full, tiers, cur, max, hitMask, evoDmg, evoNext);
    }

    public static void handle(ArmorShieldSyncPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PgDist.runClient( () -> () ->
            ClientArmorState.applySync(msg.entityId, msg.brokenMask, msg.batteryCharging, msg.hasOwnerDetails,
                msg.tiers, msg.cur, msg.max, msg.hitMask, msg.evoDamage, msg.evoNextThreshold)));
}
}
