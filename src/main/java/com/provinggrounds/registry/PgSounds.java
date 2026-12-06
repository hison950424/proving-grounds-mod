package com.provinggrounds.registry;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 檔案: PgSounds.java
 * 目的: 集中註冊《Proving Grounds》所有戰術音效事件（對應 assets/provinggrounds/sounds.json），
 *   涵蓋槍械射擊／消音／換彈／開鏡／命中、投擲物拔銷與引爆、護甲電池與破甲進化、身法與戰術玻璃擊碎音效。
 */
public final class PgSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
        DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ProvingGroundsMod.MOD_ID);

    private static final Map<String, RegistryObject<SoundEvent>> ALL = new LinkedHashMap<>();

    // 槍械射擊、消音、換彈與開鏡命中
    public static final RegistryObject<SoundEvent> WEAPON_RIFLE_FIRE      = reg("weapon.rifle_fire");
    public static final RegistryObject<SoundEvent> WEAPON_SMG_FIRE        = reg("weapon.smg_fire");
    public static final RegistryObject<SoundEvent> WEAPON_SNIPER_FIRE     = reg("weapon.sniper_fire");
    public static final RegistryObject<SoundEvent> WEAPON_DMR_FIRE        = reg("weapon.dmr_fire");
    public static final RegistryObject<SoundEvent> WEAPON_SHOTGUN_FIRE    = reg("weapon.shotgun_fire");
    public static final RegistryObject<SoundEvent> WEAPON_PISTOL_FIRE     = reg("weapon.pistol_fire");
    public static final RegistryObject<SoundEvent> WEAPON_SUPPRESSED_FIRE = reg("weapon.suppressed_fire");
    public static final RegistryObject<SoundEvent> WEAPON_RELOAD_TACTICAL = reg("weapon.reload_tactical");
    public static final RegistryObject<SoundEvent> WEAPON_RELOAD_EMPTY    = reg("weapon.reload_empty");
    public static final RegistryObject<SoundEvent> WEAPON_RELOAD_COMPLETE = reg("weapon.reload_complete");
    public static final RegistryObject<SoundEvent> WEAPON_ADS_IN          = reg("weapon.ads_in");
    public static final RegistryObject<SoundEvent> WEAPON_ADS_OUT         = reg("weapon.ads_out");
    public static final RegistryObject<SoundEvent> WEAPON_FIRE_MODE       = reg("weapon.fire_mode");
    public static final RegistryObject<SoundEvent> WEAPON_HIT_BODY        = reg("weapon.hit_body");
    public static final RegistryObject<SoundEvent> WEAPON_HIT_HEADSHOT    = reg("weapon.hit_headshot");

    // 投擲物拔銷、丟出與引爆
    public static final RegistryObject<SoundEvent> THROWABLE_PIN_PULL     = reg("throwable.pin_pull");
    public static final RegistryObject<SoundEvent> THROWABLE_THROW        = reg("throwable.throw");
    public static final RegistryObject<SoundEvent> THROWABLE_FRAG_EXPLODE = reg("throwable.frag_explode");
    public static final RegistryObject<SoundEvent> THROWABLE_MOLOTOV_BREAK= reg("throwable.molotov_break");
    public static final RegistryObject<SoundEvent> THROWABLE_FLASH_EXPLODE= reg("throwable.flash_explode");
    public static final RegistryObject<SoundEvent> THROWABLE_SMOKE_DEPLOY = reg("throwable.smoke_deploy");
    public static final RegistryObject<SoundEvent> THROWABLE_SMOKE_END    = reg("throwable.smoke_end");

    // 護甲電池充能與進化破甲
    public static final RegistryObject<SoundEvent> ARMOR_BATTERY_START    = reg("armor.battery_start");
    public static final RegistryObject<SoundEvent> ARMOR_BATTERY_CHARGE   = reg("armor.battery_charge");
    public static final RegistryObject<SoundEvent> ARMOR_BATTERY_COMPLETE = reg("armor.battery_complete");
    public static final RegistryObject<SoundEvent> ARMOR_SHIELD_BREAK     = reg("armor.shield_break");
    public static final RegistryObject<SoundEvent> ARMOR_EVO_UPGRADE      = reg("armor.evo_upgrade");

    // 戰術身法與連接玻璃
    public static final RegistryObject<SoundEvent> MOVEMENT_WALL_SLIDE    = reg("movement.wall_slide");
    public static final RegistryObject<SoundEvent> MOVEMENT_WALL_JUMP     = reg("movement.wall_jump");
    public static final RegistryObject<SoundEvent> MOVEMENT_DIVE          = reg("movement.dive");
    public static final RegistryObject<SoundEvent> MOVEMENT_LEDGE_CLIMB   = reg("movement.ledge_climb");
    public static final RegistryObject<SoundEvent> GLASS_SHATTER          = reg("glass.shatter");

    private PgSounds() {}

    private static RegistryObject<SoundEvent> reg(String key) {
        RegistryObject<SoundEvent> obj = SOUNDS.register(key,
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ProvingGroundsMod.MOD_ID, key)));
        ALL.put(key, obj);
        return obj;
    }

    public static Map<String, RegistryObject<SoundEvent>> allKeys() {
        return Collections.unmodifiableMap(ALL);
    }

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }
}
