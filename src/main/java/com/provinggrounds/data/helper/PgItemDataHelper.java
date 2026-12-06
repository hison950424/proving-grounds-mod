package com.provinggrounds.data.helper;

import com.provinggrounds.registry.PgDataComponents;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Unit;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.TooltipDisplay;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * 檔案: PgItemDataHelper.java
 * 目的: 計畫書 v0.49.0 (49-03) — Minecraft 26.3 Data Components 單一資料存取封裝層：
 *   全面採用強型別 PgDataComponents 與原版 DataComponents 讀寫物品資料，
 *   徹底移除 CompoundTag / ItemStack#getTag() / getOrCreateTag() / CustomData。
 */
public final class PgItemDataHelper {

    private static final String KEY_ARENA_KIT = "PgArenaKit";
    private static final String KEY_PARACHUTE_OPEN = "Open";
    private static final String KEY_SKYDIVE = "pg_skydive";
    private static final String KEY_OFFHAND = "pg_system_offhand";
    private static final String KEY_USES = "pg_uses";
    private static final String KEY_DURA_BONUS = "pg_dura_bonus";
    private static final String KEY_BP_BONUS = "pg_bp_bonus";
    private static final String KEY_TOOL_ID = "pg_building_tool";
    private static final String KEY_REVIVE_CARD = "pg_revive_card";
    private static final String KEY_REVIVE_GAME = "pg_game";
    private static final String KEY_DOM_GEAR = "pg_dom_gear";
    private static final String KEY_DOM_CD = "pg_dom_cd";
    private static final String KEY_EVO_SHIELD = "pg_evo_shield";
    private static final String KEY_ATTACHMENT_ITEM_ID = "PgAttachmentId";
    private static final String KEY_UNBREAKABLE = "Unbreakable";
    private static final String KEY_HIDE_FLAGS = "HideFlags";

    private PgItemDataHelper() {}

    // ── 強型別 Data Component 公開介面 ────────────────────────────────────────

    @Nullable
    public static PgDataComponents.GunState getGunState(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        return stack.get(PgDataComponents.GUN_STATE.get());
    }

    public static void setGunState(ItemStack stack, @Nullable PgDataComponents.GunState state) {
        if (stack == null || stack.isEmpty()) return;
        if (state == null) {
            stack.remove(PgDataComponents.GUN_STATE.get());
        } else {
            stack.set(PgDataComponents.GUN_STATE.get(), state);
        }
    }

    @Nullable
    public static PgDataComponents.BatteryChargeData getBatteryCharge(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        return stack.get(PgDataComponents.BATTERY_CHARGE.get());
    }

    public static void setBatteryCharge(ItemStack stack, @Nullable PgDataComponents.BatteryChargeData data) {
        if (stack == null || stack.isEmpty()) return;
        if (data == null || data.charges().isEmpty()) {
            stack.remove(PgDataComponents.BATTERY_CHARGE.get());
        } else {
            stack.set(PgDataComponents.BATTERY_CHARGE.get(), data);
        }
    }

    @Nullable
    public static PgDataComponents.ArmorShieldData getArmorShield(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        return stack.get(PgDataComponents.ARMOR_SHIELD.get());
    }

    public static void setArmorShield(ItemStack stack, @Nullable PgDataComponents.ArmorShieldData data) {
        if (stack == null || stack.isEmpty()) return;
        if (data == null) {
            stack.remove(PgDataComponents.ARMOR_SHIELD.get());
        } else {
            stack.set(PgDataComponents.ARMOR_SHIELD.get(), data);
        }
    }

    public static void setUnbreakable(ItemStack stack, boolean unbreakable) {
        if (stack == null || stack.isEmpty()) return;
        if (unbreakable) {
            stack.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        } else {
            stack.remove(DataComponents.UNBREAKABLE);
        }
    }

    public static void hideTooltipDetails(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        TooltipDisplay display = TooltipDisplay.DEFAULT
            .withHidden(DataComponents.ENCHANTMENTS, true)
            .withHidden(DataComponents.UNBREAKABLE, true)
            .withHidden(DataComponents.ATTRIBUTE_MODIFIERS, true);
        stack.set(DataComponents.TOOLTIP_DISPLAY, display);
    }

    public static void setCustomName(ItemStack stack, Component name) {
        if (stack == null || stack.isEmpty()) return;
        stack.set(DataComponents.CUSTOM_NAME, name);
    }

    // ── 相容鍵值派送介面（內部 100% 轉為強型別 Data Components）───────────────

    public static boolean hasKey(@Nullable ItemStack stack, String key) {
        if (stack == null || stack.isEmpty() || key == null) return false;
        return switch (key) {
            case KEY_EVO_SHIELD -> stack.has(PgDataComponents.ARMOR_SHIELD.get());
            case KEY_DOM_GEAR -> {
                PgDataComponents.DomGearData d = stack.get(PgDataComponents.DOM_GEAR.get());
                yield d != null && d.active();
            }
            case KEY_DOM_CD -> stack.has(PgDataComponents.DOM_GEAR.get());
            case KEY_USES -> stack.has(PgDataComponents.SPECIAL_USES.get());
            case KEY_OFFHAND -> Boolean.TRUE.equals(stack.get(PgDataComponents.SYSTEM_OFFHAND.get()));
            case KEY_PARACHUTE_OPEN -> Boolean.TRUE.equals(stack.get(PgDataComponents.PARACHUTE_OPEN.get()));
            case KEY_SKYDIVE -> Boolean.TRUE.equals(stack.get(PgDataComponents.SKYDIVE_WINGS.get()));
            case KEY_ARENA_KIT -> Boolean.TRUE.equals(stack.get(PgDataComponents.ARENA_KIT.get()));
            case KEY_DURA_BONUS -> stack.has(PgDataComponents.ARMOR_DURA_BONUS.get());
            case KEY_BP_BONUS -> Boolean.TRUE.equals(stack.get(PgDataComponents.ARMOR_BULLETPROOF_BONUS.get()));
            case KEY_TOOL_ID -> stack.has(PgDataComponents.BUILDING_TOOL_ID.get());
            case KEY_REVIVE_CARD, KEY_REVIVE_GAME -> stack.has(PgDataComponents.REVIVE_CARD.get());
            case KEY_ATTACHMENT_ITEM_ID -> stack.has(PgDataComponents.ATTACHMENT_ITEM_ID.get());
            case KEY_UNBREAKABLE -> stack.has(DataComponents.UNBREAKABLE);
            default -> false;
        };
    }

    public static boolean getBoolean(@Nullable ItemStack stack, String key) {
        if (stack == null || stack.isEmpty() || key == null) return false;
        return switch (key) {
            case KEY_OFFHAND -> Boolean.TRUE.equals(stack.get(PgDataComponents.SYSTEM_OFFHAND.get()));
            case KEY_PARACHUTE_OPEN -> Boolean.TRUE.equals(stack.get(PgDataComponents.PARACHUTE_OPEN.get()));
            case KEY_SKYDIVE -> Boolean.TRUE.equals(stack.get(PgDataComponents.SKYDIVE_WINGS.get()));
            case KEY_ARENA_KIT -> Boolean.TRUE.equals(stack.get(PgDataComponents.ARENA_KIT.get()));
            case KEY_BP_BONUS -> Boolean.TRUE.equals(stack.get(PgDataComponents.ARMOR_BULLETPROOF_BONUS.get()));
            case KEY_UNBREAKABLE -> stack.has(DataComponents.UNBREAKABLE);
            default -> false;
        };
    }

    public static void setBoolean(ItemStack stack, String key, boolean value) {
        if (stack == null || stack.isEmpty() || key == null) return;
        switch (key) {
            case KEY_OFFHAND -> setBoolComp(stack, PgDataComponents.SYSTEM_OFFHAND.get(), value);
            case KEY_PARACHUTE_OPEN -> setBoolComp(stack, PgDataComponents.PARACHUTE_OPEN.get(), value);
            case KEY_SKYDIVE -> setBoolComp(stack, PgDataComponents.SKYDIVE_WINGS.get(), value);
            case KEY_ARENA_KIT -> setBoolComp(stack, PgDataComponents.ARENA_KIT.get(), value);
            case KEY_BP_BONUS -> setBoolComp(stack, PgDataComponents.ARMOR_BULLETPROOF_BONUS.get(), value);
            case KEY_UNBREAKABLE -> setUnbreakable(stack, value);
            default -> {}
        }
    }

    public static int getInt(@Nullable ItemStack stack, String key, int fallback) {
        if (stack == null || stack.isEmpty() || key == null) return fallback;
        return switch (key) {
            case KEY_USES -> stack.getOrDefault(PgDataComponents.SPECIAL_USES.get(), fallback);
            case KEY_DURA_BONUS -> stack.getOrDefault(PgDataComponents.ARMOR_DURA_BONUS.get(), fallback);
            case KEY_DOM_CD -> {
                PgDataComponents.DomGearData d = stack.get(PgDataComponents.DOM_GEAR.get());
                yield d != null ? d.cooldownRounds() : fallback;
            }
            case KEY_DOM_GEAR -> {
                PgDataComponents.DomGearData d = stack.get(PgDataComponents.DOM_GEAR.get());
                yield d != null && d.active() ? 1 : fallback;
            }
            default -> fallback;
        };
    }

    public static void setInt(ItemStack stack, String key, int value) {
        if (stack == null || stack.isEmpty() || key == null) return;
        switch (key) {
            case KEY_USES -> stack.set(PgDataComponents.SPECIAL_USES.get(), value);
            case KEY_DURA_BONUS -> stack.set(PgDataComponents.ARMOR_DURA_BONUS.get(), value);
            case KEY_DOM_GEAR -> {
                PgDataComponents.DomGearData cur = stack.get(PgDataComponents.DOM_GEAR.get());
                stack.set(PgDataComponents.DOM_GEAR.get(), new PgDataComponents.DomGearData(value != 0, cur != null ? cur.cooldownRounds() : 0));
            }
            case KEY_DOM_CD -> {
                PgDataComponents.DomGearData cur = stack.get(PgDataComponents.DOM_GEAR.get());
                stack.set(PgDataComponents.DOM_GEAR.get(), new PgDataComponents.DomGearData(cur == null || cur.active(), value));
            }
            case KEY_HIDE_FLAGS -> hideTooltipDetails(stack);
            default -> {}
        }
    }

    public static double getDouble(@Nullable ItemStack stack, String key, double fallback) {
        if (stack == null || stack.isEmpty() || key == null) return fallback;
        if (KEY_EVO_SHIELD.equals(key)) {
            PgDataComponents.ArmorShieldData data = stack.get(PgDataComponents.ARMOR_SHIELD.get());
            return data != null ? data.shield() : fallback;
        }
        return fallback;
    }

    public static void setDouble(ItemStack stack, String key, double value) {
        if (stack == null || stack.isEmpty() || key == null) return;
        if (KEY_EVO_SHIELD.equals(key)) {
            PgDataComponents.ArmorShieldData cur = stack.get(PgDataComponents.ARMOR_SHIELD.get());
            int tier = cur != null ? cur.tier() : 1;
            double evoDamage = cur != null ? cur.evoDamage() : 0.0;
            stack.set(PgDataComponents.ARMOR_SHIELD.get(), new PgDataComponents.ArmorShieldData(tier, value, evoDamage));
        }
    }

    public static void setLong(ItemStack stack, String key, long value) {
        if (stack == null || stack.isEmpty() || key == null) return;
        if (KEY_REVIVE_GAME.equals(key)) {
            PgDataComponents.ReviveCardData cur = stack.get(PgDataComponents.REVIVE_CARD.get());
            UUID victim = cur != null ? cur.victimId() : new UUID(0L, 0L);
            stack.set(PgDataComponents.REVIVE_CARD.get(), new PgDataComponents.ReviveCardData(victim, value));
        }
    }

    public static String getString(@Nullable ItemStack stack, String key) {
        if (stack == null || stack.isEmpty() || key == null) return "";
        return switch (key) {
            case KEY_TOOL_ID -> stack.getOrDefault(PgDataComponents.BUILDING_TOOL_ID.get(), "");
            case KEY_ATTACHMENT_ITEM_ID -> stack.getOrDefault(PgDataComponents.ATTACHMENT_ITEM_ID.get(), "");
            default -> "";
        };
    }

    public static void setString(ItemStack stack, String key, String value) {
        if (stack == null || stack.isEmpty() || key == null) return;
        String safe = value == null ? "" : value;
        switch (key) {
            case KEY_TOOL_ID -> stack.set(PgDataComponents.BUILDING_TOOL_ID.get(), safe);
            case KEY_ATTACHMENT_ITEM_ID -> stack.set(PgDataComponents.ATTACHMENT_ITEM_ID.get(), safe);
            default -> {}
        }
    }

    @Nullable
    public static UUID getUuidOrNull(@Nullable ItemStack stack, String key) {
        if (stack == null || stack.isEmpty() || !KEY_REVIVE_CARD.equals(key)) return null;
        PgDataComponents.ReviveCardData data = stack.get(PgDataComponents.REVIVE_CARD.get());
        return data != null ? data.victimId() : null;
    }

    public static void setUuid(ItemStack stack, String key, UUID uuid) {
        if (stack == null || stack.isEmpty() || uuid == null || !KEY_REVIVE_CARD.equals(key)) return;
        PgDataComponents.ReviveCardData cur = stack.get(PgDataComponents.REVIVE_CARD.get());
        long gameId = cur != null ? cur.gameId() : 0L;
        stack.set(PgDataComponents.REVIVE_CARD.get(), new PgDataComponents.ReviveCardData(uuid, gameId));
    }

    public static void removeKeyAndPruneEmpty(@Nullable ItemStack stack, String key) {
        if (stack == null || stack.isEmpty() || key == null) return;
        switch (key) {
            case KEY_USES -> stack.remove(PgDataComponents.SPECIAL_USES.get());
            case KEY_OFFHAND -> stack.remove(PgDataComponents.SYSTEM_OFFHAND.get());
            case KEY_PARACHUTE_OPEN -> stack.remove(PgDataComponents.PARACHUTE_OPEN.get());
            case KEY_SKYDIVE -> stack.remove(PgDataComponents.SKYDIVE_WINGS.get());
            case KEY_ARENA_KIT -> stack.remove(PgDataComponents.ARENA_KIT.get());
            case KEY_DURA_BONUS -> stack.remove(PgDataComponents.ARMOR_DURA_BONUS.get());
            case KEY_BP_BONUS -> stack.remove(PgDataComponents.ARMOR_BULLETPROOF_BONUS.get());
            case KEY_TOOL_ID -> stack.remove(PgDataComponents.BUILDING_TOOL_ID.get());
            case KEY_REVIVE_CARD, KEY_REVIVE_GAME -> stack.remove(PgDataComponents.REVIVE_CARD.get());
            case KEY_DOM_GEAR, KEY_DOM_CD -> stack.remove(PgDataComponents.DOM_GEAR.get());
            case KEY_EVO_SHIELD -> stack.remove(PgDataComponents.ARMOR_SHIELD.get());
            case KEY_ATTACHMENT_ITEM_ID -> stack.remove(PgDataComponents.ATTACHMENT_ITEM_ID.get());
            case KEY_UNBREAKABLE -> stack.remove(DataComponents.UNBREAKABLE);
            default -> {}
        }
    }

    public static void copyAll(@Nullable ItemStack from, ItemStack to) {
        if (from == null || from.isEmpty() || to == null || to.isEmpty()) return;
        copyComponent(from, to, PgDataComponents.GUN_STATE.get());
        copyComponent(from, to, PgDataComponents.ATTACHMENT_ITEM_ID.get());
        copyComponent(from, to, PgDataComponents.BATTERY_CHARGE.get());
        copyComponent(from, to, PgDataComponents.ARMOR_SHIELD.get());
        copyComponent(from, to, PgDataComponents.SPECIAL_USES.get());
        copyComponent(from, to, PgDataComponents.SYSTEM_OFFHAND.get());
        copyComponent(from, to, PgDataComponents.PARACHUTE_OPEN.get());
        copyComponent(from, to, PgDataComponents.SKYDIVE_WINGS.get());
        copyComponent(from, to, PgDataComponents.ARENA_KIT.get());
        copyComponent(from, to, PgDataComponents.ARMOR_DURA_BONUS.get());
        copyComponent(from, to, PgDataComponents.ARMOR_BULLETPROOF_BONUS.get());
        copyComponent(from, to, PgDataComponents.BUILDING_TOOL_ID.get());
        copyComponent(from, to, PgDataComponents.DOM_GEAR.get());
        copyComponent(from, to, PgDataComponents.REVIVE_CARD.get());
        copyComponent(from, to, DataComponents.UNBREAKABLE);
        copyComponent(from, to, DataComponents.BASE_COLOR);
        copyComponent(from, to, DataComponents.CUSTOM_NAME);
    }

    public static void applyComponentPatch(@Nullable DataComponentPatch patch, ItemStack to) {
        if (patch != null && to != null && !to.isEmpty()) {
            to.applyComponents(patch);
        }
    }

    public static boolean matchesTemplate(ItemStack template, ItemStack actual) {
        if (template.isEmpty()) return actual.isEmpty();
        if (!ItemStack.isSameItem(template, actual)) return false;
        DataComponentPatch tplPatch = template.getComponentsPatch();
        if (tplPatch.isEmpty()) return true;
        return Objects.equals(template.get(PgDataComponents.GUN_STATE.get()), actual.get(PgDataComponents.GUN_STATE.get()))
            && Objects.equals(template.get(PgDataComponents.ATTACHMENT_ITEM_ID.get()), actual.get(PgDataComponents.ATTACHMENT_ITEM_ID.get()))
            && Objects.equals(template.get(PgDataComponents.SPECIAL_USES.get()), actual.get(PgDataComponents.SPECIAL_USES.get()))
            && Objects.equals(template.get(PgDataComponents.ARMOR_SHIELD.get()), actual.get(PgDataComponents.ARMOR_SHIELD.get()));
    }

    public static void setBlockEntityBaseColor(ItemStack stack, int color) {
        if (stack == null || stack.isEmpty()) return;
        stack.set(DataComponents.BASE_COLOR, DyeColor.byId(color));
    }

    private static void setBoolComp(ItemStack stack, DataComponentType<Boolean> type, boolean value) {
        if (value) stack.set(type, Boolean.TRUE);
        else stack.remove(type);
    }

    private static <T> void copyComponent(ItemStack from, ItemStack to, DataComponentType<T> type) {
        T val = from.get(type);
        if (val != null) to.set(type, val);
    }
}
