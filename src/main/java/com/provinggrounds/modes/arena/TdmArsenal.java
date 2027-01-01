package com.provinggrounds.modes.arena;

import com.provinggrounds.compat.GunCompat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * 檔案: TdmArsenal.java
 * 目的: 團隊死鬥可以選的槍與配件（資料都從 TACZ 槍械包讀，新增槍包不用改這裡）。
 *   大槍＝步槍、射手步槍（dmr）、衝鋒槍、機槍、長管散彈、狙擊槍（sniper）；小槍＝手槍＋短管散彈（SHORT_SHOTGUNS）。
 *   重武器（榴彈、火箭）預設不開放，設定 [arena.tdm] allow_heavy_weapons 可以打開（歸在大槍）。
 */
public final class TdmArsenal implements GunLoadout.Arsenal {

    /** TACZ 沒有分長短管，短管散彈在這裡列。 */
    private static final Set<String> SHORT_SHOTGUNS = Set.of("tacz:db_short");
    private static final List<String> LARGE_TYPES = List.of("rifle", "dmr", "smg", "mg", "shotgun", "sniper");
    private static final List<String> SMALL_TYPES = List.of("pistol", "shotgun");

    private static final String LARGE_FIRST = "tacz:hk416d", SMALL_FIRST = "tacz:glock_17";

    // 預設配件：每個部位照順序找第一個裝得上的；都裝不上就空著
    private static final List<String> SNIPER_SCOPES = List.of("tacz:scope_standard_8x", "tacz:scope_mk5hd", "tacz:scope_vudu",
        "tacz:scope_98k", "tacz:scope_1873_6x", "tacz:scope_elcan_4x", "tacz:scope_acog_ta31");
    private static final List<String> SIGHTS = List.of("tacz:sight_t2", "tacz:sight_t1", "tacz:sight_exp3", "tacz:sight_uh1", "tacz:sight_552",
        "tacz:sight_okp7", "suffuse:sight_cobra_ekp_818", "tacz:sight_rmr_dot", "tacz:sight_sro_dot", "tacz:sight_fastfire_pistol", "suffuse:sight_rmr");
    private static final Map<String, List<String>> DEFAULTS = Map.of(
        "EXTENDED_MAG", List.of("tacz:extended_mag_3", "tacz:light_extended_mag_3", "tacz:sniper_extended_mag_3", "tacz:shotgun_extended_mag_3"),
        "GRIP", List.of("tacz:grip_vertical_military", "tacz:grip_vertical_ranger", "tacz:grip_magpul_afg_2", "tacz:grip_rk0", "tacz:grip_td", "suffuse:grip_td"),
        "MUZZLE", List.of("tacz:muzzle_compensator_trident", "tacz:muzzle_brake_cyclone_d2", "tacz:muzzle_brake_pioneer", "tacz:muzzle_brake_mastiff_sg"));

    private final BooleanSupplier heavy;
    private final Map<String, ItemStack> bareGuns = new ConcurrentHashMap<>();

    public TdmArsenal(BooleanSupplier heavy) { this.heavy = heavy; }

    /** 分類名稱 → 槍 ID 清單（畫面左邊的清單）。 */
    public Map<String, List<String>> guns(boolean largeSlot) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        List<String> types = new ArrayList<>(largeSlot ? LARGE_TYPES : SMALL_TYPES);
        if (largeSlot && heavy.getAsBoolean()) types.add("rpg");
        for (String type : types) {
            List<String> ids = new ArrayList<>();
            for (ResourceLocation id : GunCompat.gunsOfType(type)) {
                String s = id.toString();
                if (!type.equals("shotgun") || SHORT_SHOTGUNS.contains(s) != largeSlot) ids.add(s);
            }
            if (!ids.isEmpty()) out.put(typeName(type, largeSlot), ids);
        }
        return out;
    }

    private static String typeName(String type, boolean largeSlot) {
        return switch (type) {
            case "rifle" -> "步槍";
            case "dmr" -> "射手步槍";
            case "smg" -> "衝鋒槍";
            case "mg" -> "機槍";
            case "shotgun" -> largeSlot ? "散彈槍" : "短管散彈槍";
            case "sniper" -> "狙擊槍";
            case "rpg" -> "重武器";
            default -> "手槍";
        };
    }

    private boolean in(boolean largeSlot, String gun) {
        for (List<String> l : guns(largeSlot).values()) if (l.contains(gun)) return true;
        return false;
    }

    @Override public boolean large(String gun) { return in(true, gun); }
    @Override public boolean small(String gun) { return in(false, gun); }

    @Override
    public boolean fits(String gun, String type, String attachment) {
        return attachments(gun, type).contains(attachment);
    }

    /** 這把槍這個部位裝得上的配件。 */
    public List<String> attachments(String gun, String type) {
        ItemStack stack = bare(gun);
        if (stack.isEmpty() || !GunCompat.allowedAttachmentTypes(stack).contains(type)) return List.of();
        List<String> out = new ArrayList<>();
        for (String id : GunCompat.attachmentsOfType(type)) {
            if (com.provinggrounds.core.SpecialMags.isSpecial(id)) continue; // 特殊彈匣只有大逃殺拿得到
            if (GunCompat.canAttach(stack, GunCompat.createAttachment(id))) out.add(id);
        }
        return out;
    }

    private ItemStack bare(String gun) {
        ItemStack s = bareGuns.get(gun);
        if (s != null) return s;
        ResourceLocation id = ResourceLocation.tryParse(gun);
        s = id == null ? ItemStack.EMPTY : GunCompat.createGun(id);
        if (!s.isEmpty()) bareGuns.put(gun, s);
        return s;
    }

    /** 玩家第一次拿到的槍是裸槍（第 8 批）：配件自己配，配完由 GunLoadout 記住。 */
    @Override
    public Map<String, String> defaults(String gun) {
        return new LinkedHashMap<>();
    }

    /** AI 沒有選槍畫面，仍然用整套預設配件（瞄具、擴容彈匣、握把、槍口）。 */
    public Map<String, String> aiDefaults(String gun) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean sniper = "sniper".equals(GunCompat.gunType(bare(gun)));
        for (String type : GunLoadout.ATTACH_TYPES) {
            List<String> ok = attachments(gun, type);
            for (String want : type.equals("SCOPE") ? (sniper ? SNIPER_SCOPES : SIGHTS) : DEFAULTS.get(type)) {
                if (ok.contains(want)) { out.put(type, want); break; }
            }
        }
        return out;
    }

    @Override public String defaultLarge() { return first(true, LARGE_FIRST); }
    @Override public String defaultSmall() { return first(false, SMALL_FIRST); }

    private String first(boolean largeSlot, String want) {
        for (List<String> l : guns(largeSlot).values()) if (l.contains(want)) return want;
        for (List<String> l : guns(largeSlot).values()) return l.get(0);
        return "";
    }

    /** 做出裝好配件、彈匣全滿的槍。lock＝鎖住配件（對局中不能拆裝，配件不會跑進背包）。 */
    public ItemStack build(GunLoadout l, String gun, boolean lock) {
        ResourceLocation id = ResourceLocation.tryParse(gun);
        return id == null || gun.isEmpty() ? ItemStack.EMPTY : GunCompat.buildGun(id, l.attachments(gun, this).values(), lock);
    }
}
