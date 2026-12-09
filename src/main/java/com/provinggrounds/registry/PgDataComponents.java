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
        Map<String, String> attachments,
        boolean laserEnabled,
        boolean chambered,
        boolean needsBoltCycle,
        int cycleRemaining,
        int cycleTotal,
        float barrelHeat,
        long lastHeatMs,
        boolean unloading
    ) {
        public static final GunState EMPTY = new GunState("", 0, "", 0, 0, false, Map.of(), true, false, false, 0, 0, 0.0f, 0L, false);

        public GunState(String gunId, int ammo, String fireMode, int reloadRemaining, int reloadTotal,
                        boolean emptyReload, Map<String, String> attachments) {
            this(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, true,
                ammo > 0, false, 0, 0, 0.0f, 0L, false);
        }

        public GunState(String gunId, int ammo, String fireMode, int reloadRemaining, int reloadTotal,
                        boolean emptyReload, Map<String, String> attachments, boolean laserEnabled) {
            this(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                ammo > 0, false, 0, 0, 0.0f, 0L, false);
        }

        public GunState {
            gunId = gunId == null ? "" : GunDefinitionRegistry.normalizeId(gunId);
            ammo = Math.max(0, ammo);
            fireMode = fireMode == null ? "" : fireMode;
            reloadRemaining = Math.max(0, reloadRemaining);
            reloadTotal = Math.max(0, reloadTotal);
            attachments = attachments == null ? Map.of() : Map.copyOf(attachments);
            if (ammo <= 0) {
                chambered = false;
                needsBoltCycle = false;
            }
            cycleRemaining = Math.max(0, cycleRemaining);
            cycleTotal = Math.max(0, cycleTotal);
            barrelHeat = Math.max(0.0f, Math.min(1.0f, Float.isFinite(barrelHeat) ? barrelHeat : 0.0f));
            lastHeatMs = Math.max(0L, lastHeatMs);
        }

        public static final Codec<GunState> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.STRING.optionalFieldOf("gun_id", "").forGetter(GunState::gunId),
            Codec.INT.optionalFieldOf("ammo", 0).forGetter(GunState::ammo),
            Codec.STRING.optionalFieldOf("fire_mode", "").forGetter(GunState::fireMode),
            Codec.INT.optionalFieldOf("reload_remaining", 0).forGetter(GunState::reloadRemaining),
            Codec.INT.optionalFieldOf("reload_total", 0).forGetter(GunState::reloadTotal),
            Codec.BOOL.optionalFieldOf("empty_reload", false).forGetter(GunState::emptyReload),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("attachments", Map.of()).forGetter(GunState::attachments),
            Codec.BOOL.optionalFieldOf("laser_enabled", true).forGetter(GunState::laserEnabled),
            Codec.BOOL.optionalFieldOf("chambered", true).forGetter(GunState::chambered),
            Codec.BOOL.optionalFieldOf("needs_bolt_cycle", false).forGetter(GunState::needsBoltCycle),
            Codec.INT.optionalFieldOf("cycle_remaining", 0).forGetter(GunState::cycleRemaining),
            Codec.INT.optionalFieldOf("cycle_total", 0).forGetter(GunState::cycleTotal),
            Codec.FLOAT.optionalFieldOf("barrel_heat", 0.0f).forGetter(GunState::barrelHeat),
            Codec.LONG.optionalFieldOf("last_heat_ms", 0L).forGetter(GunState::lastHeatMs),
            Codec.BOOL.optionalFieldOf("unloading", false).forGetter(GunState::unloading)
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
                boolean laserEnabled = ByteBufCodecs.BOOL.decode(buf);
                boolean chambered = ByteBufCodecs.BOOL.decode(buf);
                boolean needsBoltCycle = ByteBufCodecs.BOOL.decode(buf);
                int cycleRemaining = ByteBufCodecs.VAR_INT.decode(buf);
                int cycleTotal = ByteBufCodecs.VAR_INT.decode(buf);
                float barrelHeat = ByteBufCodecs.FLOAT.decode(buf);
                long lastHeatMs = ByteBufCodecs.VAR_LONG.decode(buf);
                boolean unloading = ByteBufCodecs.BOOL.decode(buf);
                return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                    chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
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
                ByteBufCodecs.BOOL.encode(buf, val.laserEnabled());
                ByteBufCodecs.BOOL.encode(buf, val.chambered());
                ByteBufCodecs.BOOL.encode(buf, val.needsBoltCycle());
                ByteBufCodecs.VAR_INT.encode(buf, val.cycleRemaining());
                ByteBufCodecs.VAR_INT.encode(buf, val.cycleTotal());
                ByteBufCodecs.FLOAT.encode(buf, val.barrelHeat());
                ByteBufCodecs.VAR_LONG.encode(buf, val.lastHeatMs());
                ByteBufCodecs.BOOL.encode(buf, val.unloading());
            }
        };

        public GunState withGunId(String id) {
            return new GunState(id, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withAmmo(int count) {
            return new GunState(gunId, count, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered && count > 0, needsBoltCycle && count > 0, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withAmmoPreserveChamber(int count) {
            return new GunState(gunId, count, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withFireMode(String mode) {
            return new GunState(gunId, ammo, mode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withReload(int remaining, int total, boolean empty) {
            if (remaining <= 0) return withoutReload();
            return new GunState(gunId, ammo, fireMode, remaining, Math.max(remaining, total), empty, attachments, laserEnabled,
                chambered, needsBoltCycle, 0, 0, barrelHeat, lastHeatMs, unloading);
        }

        /** 開始退彈：沿用換彈倒數；rack＝膛內有彈、需要拉滑套退出（存在 emptyReload 欄位）。 */
        public GunState withUnload(int remaining, int total, boolean rack) {
            return new GunState(gunId, ammo, fireMode, remaining, Math.max(remaining, total), rack, attachments, laserEnabled,
                chambered, needsBoltCycle, 0, 0, barrelHeat, lastHeatMs, true);
        }

        public GunState withoutReload() {
            if (reloadRemaining == 0 && reloadTotal == 0 && !emptyReload && !unloading) return this;
            return new GunState(gunId, ammo, fireMode, 0, 0, false, attachments, laserEnabled,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, false);
        }

        public GunState withAttachment(AttachmentSlot slot, @Nullable String attachmentId) {
            Map<String, String> next = new HashMap<>(attachments);
            boolean nextLaser = laserEnabled;
            if (attachmentId == null || attachmentId.isBlank()) {
                next.remove(slot.key);
            } else {
                String norm = GunDefinitionRegistry.normalizeId(attachmentId);
                next.put(slot.key, norm);
                if (slot == AttachmentSlot.GRIP && "laser_sight".equals(norm)) {
                    nextLaser = true;
                }
            }
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, next, nextLaser,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withLaserEnabled(boolean enabled) {
            if (laserEnabled == enabled) return this;
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, enabled,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState toggleLaser() {
            return withLaserEnabled(!laserEnabled);
        }

        public GunState withChambered(boolean ch) {
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                ch && ammo > 0, needsBoltCycle, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withNeedsBoltCycle(boolean bolt) {
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, bolt && ammo > 0, cycleRemaining, cycleTotal, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withCycle(int remaining, int total) {
            if (remaining <= 0) return withoutCycle();
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, needsBoltCycle, remaining, Math.max(remaining, total), barrelHeat, lastHeatMs, unloading);
        }

        public GunState withoutCycle() {
            if (cycleRemaining == 0 && cycleTotal == 0) return this;
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, needsBoltCycle, 0, 0, barrelHeat, lastHeatMs, unloading);
        }

        public GunState withHeat(float heat, long nowMs) {
            return new GunState(gunId, ammo, fireMode, reloadRemaining, reloadTotal, emptyReload, attachments, laserEnabled,
                chambered, needsBoltCycle, cycleRemaining, cycleTotal, heat, nowMs, unloading);
        }

        public boolean isReadyToFire() {
            return ammo > 0 && reloadRemaining <= 0 && cycleRemaining <= 0 && chambered && !needsBoltCycle;
        }
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GunState>> GUN_STATE =
        COMPONENTS.registerComponentType("gun_state", b -> b.persistent(GunState.CODEC).networkSynchronized(GunState.STREAM_CODEC));

    /** 後座力累積（0～1）與最後一發的遊戲刻；每把槍獨立，見 gun/RecoilAccumulation。 */
    public record RecoilHeat(float value, long lastShotTick) {
        public static final Codec<RecoilHeat> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.FLOAT.fieldOf("value").forGetter(RecoilHeat::value),
            Codec.LONG.fieldOf("last_shot_tick").forGetter(RecoilHeat::lastShotTick)
        ).apply(inst, RecoilHeat::new));

        public static final StreamCodec<ByteBuf, RecoilHeat> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, RecoilHeat::value,
            ByteBufCodecs.VAR_LONG, RecoilHeat::lastShotTick,
            RecoilHeat::new
        );
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RecoilHeat>> RECOIL_HEAT =
        COMPONENTS.registerComponentType("recoil_heat", b -> b.persistent(RecoilHeat.CODEC).networkSynchronized(RecoilHeat.STREAM_CODEC));

    /** 腰射彈道飄移狀態（垂直封頂＋左右定點飄移），見 gun/SprayPattern；伺服器權威寫入，客戶端預測。 */
    public static final Codec<com.provinggrounds.gun.SprayPattern.State> SPRAY_STATE_CODEC = RecordCodecBuilder.create(inst -> inst.group(
        Codec.FLOAT.fieldOf("pitch").forGetter(com.provinggrounds.gun.SprayPattern.State::pitch),
        Codec.FLOAT.fieldOf("yaw").forGetter(com.provinggrounds.gun.SprayPattern.State::yaw),
        Codec.INT.fieldOf("target").forGetter(com.provinggrounds.gun.SprayPattern.State::target),
        Codec.INT.fieldOf("hold_ms").forGetter(com.provinggrounds.gun.SprayPattern.State::holdMs),
        Codec.LONG.fieldOf("last_shot_tick").forGetter(com.provinggrounds.gun.SprayPattern.State::lastShotTick),
        Codec.INT.fieldOf("seed").forGetter(com.provinggrounds.gun.SprayPattern.State::seed),
        Codec.INT.fieldOf("switches").forGetter(com.provinggrounds.gun.SprayPattern.State::switches),
        Codec.FLOAT.optionalFieldOf("buildup", 0f).forGetter(com.provinggrounds.gun.SprayPattern.State::buildup),
        Codec.BOOL.optionalFieldOf("charged", false).forGetter(com.provinggrounds.gun.SprayPattern.State::charged)
    ).apply(inst, com.provinggrounds.gun.SprayPattern.State::new));

    public static final StreamCodec<ByteBuf, com.provinggrounds.gun.SprayPattern.State> SPRAY_STATE_STREAM_CODEC = StreamCodec.of(
        (buf, s) -> {
            buf.writeFloat(s.pitch());
            buf.writeFloat(s.yaw());
            buf.writeByte(s.target());
            buf.writeInt(s.holdMs());
            buf.writeLong(s.lastShotTick());
            buf.writeInt(s.seed());
            buf.writeInt(s.switches());
            buf.writeFloat(s.buildup());
            buf.writeBoolean(s.charged());
        },
        buf -> new com.provinggrounds.gun.SprayPattern.State(buf.readFloat(), buf.readFloat(), buf.readByte(),
            buf.readInt(), buf.readLong(), buf.readInt(), buf.readInt(), buf.readFloat(), buf.readBoolean())
    );

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<com.provinggrounds.gun.SprayPattern.State>> SPRAY_STATE =
        COMPONENTS.registerComponentType("spray_state", b -> b.persistent(SPRAY_STATE_CODEC).networkSynchronized(SPRAY_STATE_STREAM_CODEC));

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
