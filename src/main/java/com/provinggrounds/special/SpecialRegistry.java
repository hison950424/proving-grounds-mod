package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.special.entity.BoomMelonEntity;
import com.provinggrounds.special.entity.DecoyEntity;
import com.provinggrounds.special.entity.MineEntity;
import com.provinggrounds.special.entity.SpecialProjectile;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.Map;

/**
 * 檔案: SpecialRegistry.java
 * 目的: 特殊物品系統要註冊的東西：所有特殊物品（SpecialType）、擊退盾（拿在手上的那一面盾）、自訂效果、實體。
 *   特殊物品都在物品標籤 provinggrounds:special（data/provinggrounds/tags/items/special.json）。
 */
public final class SpecialRegistry {

    public static final TagKey<Item> SPECIAL = ItemTags.create(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "special"));

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(BuiltInRegistries.MOB_EFFECT, ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(ProvingGroundsMod.MOD_ID);

    public static final Map<SpecialType, DeferredItem<Item>> ITEM = new EnumMap<>(SpecialType.class);
    static {
        for (SpecialType t : SpecialType.values()) {
            ITEM.put(t, ITEMS.registerItem(t.id, props -> new SpecialItem(t, props.stacksTo(1).rarity(Rarity.UNCOMMON))));
        }
    }

    /** 擊退盾：穿戴後拿在主手的那一面盾（耐久 500，不是特殊物品，不能被拿走）。 */
    public static final DeferredItem<Item> SHIELD_HELD = ITEMS.registerItem("knockback_shield_held",
        props -> new KnockbackShieldItem(props.durability(500).rarity(Rarity.RARE)));

    // ── 效果（都沒有粒子；套用時一律 visible=false） ─────────────────────────
    public static final DeferredHolder<MobEffect, MobEffect> CONCUSSION    = effect("concussion", MobEffectCategory.HARMFUL, 0xC0C0C0);
    public static final DeferredHolder<MobEffect, MobEffect> CLOAK         = effect("cloak", MobEffectCategory.BENEFICIAL, 0x8080C0);
    public static final DeferredHolder<MobEffect, MobEffect> ADRENALINE    = effect("adrenaline", MobEffectCategory.BENEFICIAL, 0xE04040);
    public static final DeferredHolder<MobEffect, MobEffect> SILENT        = effect("silent", MobEffectCategory.BENEFICIAL, 0x404060);
    public static final DeferredHolder<MobEffect, MobEffect> SHIELD_BUBBLE = effect("shield_bubble", MobEffectCategory.BENEFICIAL, 0x60C0FF);
    public static final DeferredHolder<MobEffect, MobEffect> BUBBLE_SPEED  = effect("bubble_speed", MobEffectCategory.BENEFICIAL, 0x60C0FF);
    public static final DeferredHolder<MobEffect, MobEffect> ZONE_SHELTER  = effect("zone_shelter", MobEffectCategory.BENEFICIAL, 0xC0F0C0);
    public static final DeferredHolder<MobEffect, MobEffect> GASSED        = effect("gassed", MobEffectCategory.HARMFUL, 0x60C020);
    public static final DeferredHolder<MobEffect, MobEffect> TOTEM_HELD    = effect("totem_held", MobEffectCategory.BENEFICIAL, 0xF0D040);
    public static final DeferredHolder<MobEffect, MobEffect> BRAINWASH     = effect("brainwash", MobEffectCategory.HARMFUL, 0xC040C0);
    public static final DeferredHolder<MobEffect, MobEffect> STIM_FREE     = effect("stim_free", MobEffectCategory.BENEFICIAL, 0xE04040);
    public static final DeferredHolder<MobEffect, MobEffect> DOWNED_MARK   = effect("downed", MobEffectCategory.HARMFUL, 0xA02020);
    public static final DeferredHolder<MobEffect, MobEffect> ROOTED        = effect("rooted", MobEffectCategory.HARMFUL, 0x50E0B0);
    public static final DeferredHolder<MobEffect, MobEffect> FRIEND_OR_FOE = effect("friend_or_foe", MobEffectCategory.HARMFUL, 0xD05080);
    public static final DeferredHolder<MobEffect, MobEffect> PARANOIA      = effect("paranoia", MobEffectCategory.HARMFUL, 0xB02040);
    public static final DeferredHolder<MobEffect, MobEffect> MISFIRE       = effect("misfire", MobEffectCategory.HARMFUL, 0xF05020);
    public static final DeferredHolder<MobEffect, MobEffect> ICE_SKATES    = effect("ice_skates", MobEffectCategory.NEUTRAL, 0x80E0FF);
    public static final DeferredHolder<MobEffect, MobEffect> HUD_JAM       = effect("hud_jam", MobEffectCategory.HARMFUL, 0x505060);
    public static final DeferredHolder<MobEffect, MobEffect> OVERHEAT      = effect("overheat", MobEffectCategory.HARMFUL, 0xF08020);
    public static final DeferredHolder<MobEffect, MobEffect> ETHEREAL      = effect("ethereal", MobEffectCategory.BENEFICIAL, 0xB0E0FF);
    public static final DeferredHolder<MobEffect, MobEffect> MIMIC         = effect("mimic", MobEffectCategory.BENEFICIAL, 0xC09040);
    public static final DeferredHolder<MobEffect, MobEffect> HYPERSENSE    = effect("hypersense", MobEffectCategory.HARMFUL, 0xFF60A0);
    public static final DeferredHolder<MobEffect, MobEffect> FLOOR_LOCK    = effect("floor_lock", MobEffectCategory.HARMFUL, 0x907050);
    public static final DeferredHolder<MobEffect, MobEffect> GIANT         = effect("giant", MobEffectCategory.BENEFICIAL, 0xE08030);
    public static final DeferredHolder<MobEffect, MobEffect> SHRUNK        = effect("shrunk", MobEffectCategory.BENEFICIAL, 0x80E060);
    public static final DeferredHolder<MobEffect, MobEffect> BLIZZARD      = effect("blizzard", MobEffectCategory.HARMFUL, 0xE8F4FF);
    public static final DeferredHolder<MobEffect, MobEffect> AIMBOT        = effect("aimbot", MobEffectCategory.BENEFICIAL, 0xFF3030);
    public static final DeferredHolder<MobEffect, MobEffect> SERVER_LAG    = effect("server_lag", MobEffectCategory.HARMFUL, 0x707888);
    public static final DeferredHolder<MobEffect, MobEffect> BIG_HEAD      = effect("big_head", MobEffectCategory.NEUTRAL, 0xF0B080);
    public static final DeferredHolder<MobEffect, MobEffect> KEY_INVERT    = effect("key_invert", MobEffectCategory.HARMFUL, 0x60A0D0);
    public static final DeferredHolder<MobEffect, MobEffect> SLEEPY        = effect("sleepy", MobEffectCategory.HARMFUL, 0x302060);
    public static final DeferredHolder<MobEffect, MobEffect> NO_ADS        = effect("no_ads", MobEffectCategory.HARMFUL, 0x909090);
    public static final DeferredHolder<MobEffect, MobEffect> REFLECT_SHIELD= effect("reflect_shield", MobEffectCategory.BENEFICIAL, 0x60C0FF);
    public static final DeferredHolder<MobEffect, MobEffect> VIEW_SWAP     = effect("view_swap", MobEffectCategory.NEUTRAL, 0x80A0FF);
    public static final DeferredHolder<MobEffect, MobEffect> DRONE_CTRL    = effect("drone_ctrl", MobEffectCategory.NEUTRAL, 0x60A060);
    public static final DeferredHolder<MobEffect, MobEffect> HEAVY_GUN     = EFFECTS.register("heavy_gun",
        () -> new MobEffect(MobEffectCategory.HARMFUL, 0x707070) {}.addAttributeModifier(
            Attributes.MOVEMENT_SPEED,
            Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "heavy_gun"),
            -0.3,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));

    // ── 實體 ─────────────────────────────────────────────────────────────────
    public static final DeferredHolder<EntityType<?>, EntityType<MineEntity>> MINE = ENTITIES.registerEntityType(
        "mine", MineEntity::new, MobCategory.MISC, b -> b.sized(0.5f, 0.1f).clientTrackingRange(8).updateInterval(20));
    public static final DeferredHolder<EntityType<?>, EntityType<DecoyEntity>> DECOY = ENTITIES.registerEntityType(
        "decoy", DecoyEntity::new, MobCategory.MISC, b -> b.sized(0.6f, 1.8f).clientTrackingRange(10));
    public static final DeferredHolder<EntityType<?>, EntityType<BoomMelonEntity>> BOOM_MELON = ENTITIES.registerEntityType(
        "boom_melon", BoomMelonEntity::new, MobCategory.MISC, b -> b.sized(0.6f, 1.95f).clientTrackingRange(10));
    public static final DeferredHolder<EntityType<?>, EntityType<SpecialProjectile>> PROJECTILE = ENTITIES.registerEntityType(
        "special_projectile", SpecialProjectile::new, MobCategory.MISC, b -> b.sized(0.25f, 0.25f).clientTrackingRange(8).updateInterval(2));

    private SpecialRegistry() {}

    private static DeferredHolder<MobEffect, MobEffect> effect(String name, MobEffectCategory cat, int color) {
        return EFFECTS.register(name, () -> new MobEffect(cat, color) {});
    }

    /** 音效（assets/provinggrounds/sounds.json）。 */
    public static final DeferredRegister<SoundEvent> SOUNDS =
        DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, ProvingGroundsMod.MOD_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> GAS_COUGH = SOUNDS.register("gas_cough",
        () -> SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "gas_cough")));

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        SOUNDS.register(modBus);
        EFFECTS.register(modBus);
        ENTITIES.register(modBus);
        modBus.addListener(SpecialRegistry::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(DECOY.get(), DecoyEntity.createAttributes().build());
        event.put(BOOM_MELON.get(), BoomMelonEntity.createAttributes().build());
    }

    public static Item item(SpecialType t) { return ITEM.get(t).get(); }
}
