package com.provinggrounds.registry;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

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
        DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, ProvingGroundsMod.MOD_ID);

    private static final Map<String, DeferredHolder<SoundEvent, SoundEvent>> ALL = new LinkedHashMap<>();

    // 槍械射擊（8 把獨立武器音軌 ＋ 分類回退）、消音、換彈、雷射開關、配件與開鏡命中
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_M4A1_FIRE       = reg("weapon.m4a1_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_AKM_FIRE        = reg("weapon.akm_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_MP5_FIRE        = reg("weapon.mp5_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_VECTOR_FIRE     = reg("weapon.vector_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_MK14_FIRE       = reg("weapon.mk14_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_AWM_FIRE        = reg("weapon.awm_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_M870_FIRE       = reg("weapon.m870_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_GLOCK19_FIRE    = reg("weapon.glock19_fire");
    /** M416 三層物理聲學槍聲；裝 SOCOM556 消音器時改播 suppressed 版（scripts/m416_acoustics.py）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_M416_FIRE       = reg("weapon.m416_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_M416_FIRE_SUPPRESSED = reg("weapon.m416_fire_suppressed");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_RIFLE_FIRE      = reg("weapon.rifle_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_SMG_FIRE        = reg("weapon.smg_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_SNIPER_FIRE     = reg("weapon.sniper_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_DMR_FIRE        = reg("weapon.dmr_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_SHOTGUN_FIRE    = reg("weapon.shotgun_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_PISTOL_FIRE     = reg("weapon.pistol_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_SUPPRESSED_FIRE = reg("weapon.suppressed_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_DRY_FIRE        = reg("weapon.dry_fire");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_RELOAD_TACTICAL = reg("weapon.reload_tactical");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_RELOAD_EMPTY    = reg("weapon.reload_empty");
    /** M416 換彈四段（退匣、magwell_scrape、插匣鎖定、空倉 Bolt Catch Slap），時間軸對齊 M416 長槍動畫。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_M416_RELOAD_TACTICAL = reg("weapon.m416_reload_tactical");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_M416_RELOAD_EMPTY    = reg("weapon.m416_reload_empty");

    /** M416 換彈逐段音效（本人客戶端依動畫關鍵幀觸發，見 gun/M416ReloadCues）：weapon.m416_reload_{tactical,empty}_{段}。 */
    static {
        for (boolean empty : new boolean[] {false, true}) {
            for (String seg : com.provinggrounds.gun.M416ReloadCues.segments(empty)) {
                reg(com.provinggrounds.gun.M416ReloadCues.soundKey(empty, seg));
            }
        }
    }
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_RELOAD_COMPLETE = reg("weapon.reload_complete");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_EQUIP           = reg("weapon.equip");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_UNLOAD          = reg("weapon.unload");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_UNLOAD_MAG      = reg("weapon.unload_mag");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_ADS_IN          = reg("weapon.ads_in");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_ADS_OUT         = reg("weapon.ads_out");
    /** 開鏡瞬間金屬輕碰（瞄具座／背帶環「喀噠」）：固定範圍 2 格，只在本機播放給持槍者自己聽。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_ADS_TICK        = regFixed("weapon.ads_tick", 2.0f);
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_FIRE_MODE       = reg("weapon.fire_mode");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_LASER_TOGGLE    = reg("weapon.laser_toggle");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_ATTACH_EQUIP    = reg("weapon.attach_equip");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_ATTACH_DETACH   = reg("weapon.attach_detach");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_HIT_BODY        = reg("weapon.hit_body");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_HIT_HEADSHOT    = reg("weapon.hit_headshot");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_SHELL_CLINK     = reg("weapon.shell_clink");
    public static final DeferredHolder<SoundEvent, SoundEvent> WEAPON_PRESS_CHECK     = reg("weapon.press_check");

    // 介面點擊回饋
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_BUTTON_CLICK        = reg("ui.button_click");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_BUTTON_DENY         = reg("ui.button_deny");

    // 投擲物拔銷、丟出與引爆
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_PIN_PULL     = reg("throwable.pin_pull");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_THROW        = reg("throwable.throw");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_FRAG_EXPLODE = reg("throwable.frag_explode");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_MOLOTOV_BREAK= reg("throwable.molotov_break");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_FLASH_EXPLODE= reg("throwable.flash_explode");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_SMOKE_DEPLOY = reg("throwable.smoke_deploy");
    public static final DeferredHolder<SoundEvent, SoundEvent> THROWABLE_SMOKE_END    = reg("throwable.smoke_end");

    // 護甲電池充能與進化破甲
    public static final DeferredHolder<SoundEvent, SoundEvent> ARMOR_BATTERY_START    = reg("armor.battery_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> ARMOR_BATTERY_CHARGE   = reg("armor.battery_charge");
    public static final DeferredHolder<SoundEvent, SoundEvent> ARMOR_BATTERY_COMPLETE = reg("armor.battery_complete");
    public static final DeferredHolder<SoundEvent, SoundEvent> ARMOR_SHIELD_BREAK     = reg("armor.shield_break");
    public static final DeferredHolder<SoundEvent, SoundEvent> ARMOR_EVO_UPGRADE      = reg("armor.evo_upgrade");

    // 戰術身法與連接玻璃
    public static final DeferredHolder<SoundEvent, SoundEvent> MOVEMENT_WALL_SLIDE    = reg("movement.wall_slide");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOVEMENT_WALL_JUMP     = reg("movement.wall_jump");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOVEMENT_DIVE          = reg("movement.dive");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOVEMENT_LEDGE_CLIMB   = reg("movement.ledge_climb");
    public static final DeferredHolder<SoundEvent, SoundEvent> GLASS_SHATTER          = reg("glass.shatter");

    private PgSounds() {}

    private static DeferredHolder<SoundEvent, SoundEvent> reg(String key) {
        DeferredHolder<SoundEvent, SoundEvent> obj = SOUNDS.register(key,
            () -> SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, key)));
        ALL.put(key, obj);
        return obj;
    }

    /** 固定可聽範圍的音效事件（例如只給自己聽的極近距離機械聲）。 */
    private static DeferredHolder<SoundEvent, SoundEvent> regFixed(String key, float range) {
        DeferredHolder<SoundEvent, SoundEvent> obj = SOUNDS.register(key,
            () -> SoundEvent.createFixedRangeEvent(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, key), range));
        ALL.put(key, obj);
        return obj;
    }

    public static Map<String, DeferredHolder<SoundEvent, SoundEvent>> allKeys() {
        return Collections.unmodifiableMap(ALL);
    }

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }
}
