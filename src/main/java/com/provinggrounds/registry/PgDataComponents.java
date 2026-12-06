package com.provinggrounds.registry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.gun.AttachmentSlot;
import com.provinggrounds.gun.GunDefinitionRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 檔案: PgDataComponents.java
 * 目的: 計畫書 v0.49.0 Stage 2 (49-03) 強型別 Data Components 集中註冊表。
 *   全面取代 1.20.1 ItemStack CompoundTag，為所有槍械／配件／護甲電池／APEX 進化護甲／
 *   特殊道具／降落傘／復活牌／建築工具提供明確的 Codec 與 StreamCodec 雙端同步定義。
 */
public final class PgDataComponents {

    public static final DeferredRegister.DataComponents COMPONENTS =
        DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ProvingGroundsMod.MOD_ID);

    // ── 1. 槍械與配件強型別資料元件 ──────────────────────────────────────────

    public record GunState(
        String gunId,
        int ammo,
        String fireMode,
        int reloadRemaining,
        int reloadTotal,
        boolean emptyReload,
        Map<String, String> attachments
    ) {
        public static final GunState EMPTY = new GunState("", 0, "", 0, 0, false, Map.of());

        public GunState {
            gunId = gunId == null ? "" : GunDefinitionRegistry.normalizeId(gunId);
            ammo = Math.max(0, ammo);
            fireMode = fireMode == null ? "" : fireMode;
            reloadRemaining = Math.max(0, reloadRemaining);
            reloadTotal = Math.max(0, reloadTotal);
            attachments = attachments == null ? Map.of() : Map.copyOf(attachments);
        }

        public static final Codec<GunState> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.STRING.optionalFieldOf("gun_id", "").forGetter(GunState::gunId),
            Codec.INT.optionalFieldOf("ammo", 0).forGetter(GunState::ammo),
            Codec.STRING.optionalFieldOf("fire_mode", "").forGetter(GunState::fireMode),
            Codec.INT.optionalFieldOf("reload_remaining", 0).forGetter(GunState::reloadRemaining),
            Codec.INT.optionalFieldOf("reload_total", 0).forGetter(GunState::reloadTotal),
            Codec.BOOL.optionalFieldOf("empty_reload", false).forGetter(GunState::emptyReload),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("attachments", Map.of()).forGetter(GunState::attachments)
        ).apply(inst, GunState::new));

        public static final StreamCodec<ByteBuf, GunState> STREAM_CODEC = new StreamCodec<>() {
            private final StreamCodec<ByteBuf, Map<String, String>> mapCodec =
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.STRING_UTF8);

            @Override
            public GunState decode(ByteBuf buf) {
                String gunId = ByteBufCodecs.STRING_UTF8.decode(buf);
                int ammo = ByteBufCodecs.VAR_INT.decode(buf);
                String fireMode = ByteBufCodecs.STRING_UTF8.decode(buf);
                int reloadRemaining = ByteBufCodecs.VAR_INT.decode(buf);
                int reloadTotal = ByteBufCodecs.VAR_INT.decode(buf);
                boolean emptyReload = ByteBufCodecs.BOOL.decode(buf);
                Map<String, String> attachments = mapCodec.decode(buf);
                return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments);
            }

            @Override
            public void encode(ByteBuf buf, GunState val) {
                ByteBufCodecs.STRING_UTF8.encode(buf, val.gunId());
                ByteBufCodecs.VAR_INT.encode(buf, val.ammo());
                ByteBufCodecs.STRING_UTF8.encode(buf, val.fireMode());
                ByteBufCodecs.VAR_INT.encode(buf, val.reloadRemaining());
                ByteBufCodecs.VAR_INT.encode(buf, val.reloadTotal());
                ByteBufCodecs.BOOL.encode(buf, val.emptyReload());
                mapCodec.encode(buf, new HashMap<>(val.attachments()));
            }
        };

        public GunState withGunId(String id) {
            return new GunState(id, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments);
        }

        public GunState withAmmo(int count) {
            return new GunState(gunId, count, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments);
        }

        public GunState withFireMode(String mode) {
            return new GunState(gunId, ammo, mode, reloadRemaining, reloadTotal, emptyReload, attachments);
        }

        public GunState withReload(int remaining, int total, boolean empty) {
            if (remaining <= 0) return withoutReload();
            return new GunState(gunId, ammo, fireMode, remaining, Math.max(remaining, total), empty, attachments);
        }

        public GunState withoutReload() {
            if (reloadRemaining == 0 && reloadTotal == 0 && !emptyReload) return this;
            return new GunState(gunId, ammo, fireMode, 0, 0, false, attachments);
        }

        public GunState withAttachment(AttachmentSlot slot, @Nullable String attachmentId) {
            Map<String, String> next = new HashMap<>(attachments);
            if (attachmentId == null || attachmentId.isBlank()) {
                next.remove(slot.key);
            } else {
                next.put(slot.key, GunDefinitionRegistry.normalizeId(attachmentId));
            }
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, next);
        }
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GunState>> GUN_STATE =
        COMPONENTS.registerComponentType("gun_state", b -> b.persistent(GunState.CODEC).networkSynchronized(GunState.STREAM_CODEC));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> ATTACHMENT_ITEM_ID =
        COMPONENTS.registerComponentType("attachment_item_id", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    // ── 2. 護甲電池混合電量 ──────────────────────────────────────────────────

    public record BatteryChargeData(List<Double> charges) {
        public static final Codec<BatteryChargeData> CODEC = Codec.DOUBLE.listOf()
            .xmap(BatteryChargeData::new, BatteryChargeData::charges);

        public static final StreamCodec<ByteBuf, BatteryChargeData> STREAM_CODEC = ByteBufCodecs.DOUBLE
            .apply(ByteBufCodecs.list())
            .map(BatteryChargeData::new, BatteryChargeData::charges);

        public BatteryChargeData {
            List<Double> clean = new ArrayList<>();
            if (charges != null) {
                for (double v : charges) {
                    if (v > 1e-4) clean.add(Math.min(75.0, Math.round(v * 100.0) / 100.0));
                }
            }
            Collections.sort(clean);
            charges = List.copyOf(clean);
        }
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BatteryChargeData>> BATTERY_CHARGE =
        COMPONENTS.registerComponentType("battery_charge", b -> b.persistent(BatteryChargeData.CODEC).networkSynchronized(BatteryChargeData.STREAM_CODEC));

    // ── 3. APEX 四部位進化護甲資料 ───────────────────────────────────────────

    public record ArmorShieldData(int tier, double shield, double evoDamage) {
        public static final Codec<ArmorShieldData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("tier", 1).forGetter(ArmorShieldData::tier),
            Codec.DOUBLE.fieldOf("shield").forGetter(ArmorShieldData::shield),
            Codec.DOUBLE.optionalFieldOf("evo_damage", 0.0).forGetter(ArmorShieldData::evoDamage)
        ).apply(inst, ArmorShieldData::new));

        public static final StreamCodec<ByteBuf, ArmorShieldData> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ArmorShieldData::tier,
            ByteBufCodecs.DOUBLE, ArmorShieldData::shield,
            ByteBufCodecs.DOUBLE, ArmorShieldData::evoDamage,
            ArmorShieldData::new
        );
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ArmorShieldData>> ARMOR_SHIELD =
        COMPONENTS.registerComponentType("armor_shield", b -> b.persistent(ArmorShieldData.CODEC).networkSynchronized(ArmorShieldData.STREAM_CODEC));

    // ── 4. 特殊道具、副手、降落傘、復活牌、佔點與工具強型別元件 ─────────────────

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> SPECIAL_USES =
        COMPONENTS.registerComponentType("special_uses", b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> SYSTEM_OFFHAND =
        COMPONENTS.registerComponentType("system_offhand", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> PARACHUTE_OPEN =
        COMPONENTS.registerComponentType("parachute_open", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> SKYDIVE_WINGS =
        COMPONENTS.registerComponentType("skydive_wings", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> ARENA_KIT =
        COMPONENTS.registerComponentType("arena_kit", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> ARMOR_DURA_BONUS =
        COMPONENTS.registerComponentType("armor_dura_bonus", b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> ARMOR_BULLETPROOF_BONUS =
        COMPONENTS.registerComponentType("armor_bulletproof_bonus", b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> BUILDING_TOOL_ID =
        COMPONENTS.registerComponentType("building_tool_id", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    public record DomGearData(boolean active, int cooldownRounds) {
        public static final Codec<DomGearData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.BOOL.optionalFieldOf("active", true).forGetter(DomGearData::active),
            Codec.INT.optionalFieldOf("cooldown_rounds", 0).forGetter(DomGearData::cooldownRounds)
        ).apply(inst, DomGearData::new));

        public static final StreamCodec<ByteBuf, DomGearData> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, DomGearData::active,
            ByteBufCodecs.VAR_INT, DomGearData::cooldownRounds,
            DomGearData::new
        );
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<DomGearData>> DOM_GEAR =
        COMPONENTS.registerComponentType("dom_gear", b -> b.persistent(DomGearData.CODEC).networkSynchronized(DomGearData.STREAM_CODEC));

    public record ReviveCardData(UUID victimId, long gameId) {
        public static final Codec<ReviveCardData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            UUIDUtil.CODEC.fieldOf("victim_id").forGetter(ReviveCardData::victimId),
            Codec.LONG.fieldOf("game_id").forGetter(ReviveCardData::gameId)
        ).apply(inst, ReviveCardData::new));

        public static final StreamCodec<ByteBuf, ReviveCardData> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, ReviveCardData::victimId,
            ByteBufCodecs.VAR_LONG, ReviveCardData::gameId,
            ReviveCardData::new
        );
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ReviveCardData>> REVIVE_CARD =
        COMPONENTS.registerComponentType("revive_card", b -> b.persistent(ReviveCardData.CODEC).networkSynchronized(ReviveCardData.STREAM_CODEC));

    private PgDataComponents() {}

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
    }
}
