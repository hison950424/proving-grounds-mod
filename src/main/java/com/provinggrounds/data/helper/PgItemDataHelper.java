package com.provinggrounds.data.helper;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * 檔案: PgItemDataHelper.java
 * 目的: 計畫書 v0.48.0 全域規則 3 與 48-05 — 跨 Minecraft 26.x.x Data Components 升版之單一資料存取封裝層：
 *   全專案所有業務邏輯（護甲進化與盾值、護甲電池混合電量、槍械／配件 NBT 讀寫、特殊道具次數、
 *   降落傘開合、建築工具識別、副手系統標記等）一律透過此類別讀寫 ItemStack 自訂資料，
 *   徹底杜絕業務程式碼散落 ItemStack#getTag() / getOrCreateTag() / setTag()。
 */
public final class PgItemDataHelper {

    private PgItemDataHelper() {}

    @Nullable
    public static CompoundTag getRootOrNull(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return null;
        return stack.getTag();
    }

    public static CompoundTag getRootOrCreate(ItemStack stack) {
        return stack.getOrCreateTag();
    }

    public static boolean hasKey(@Nullable ItemStack stack, String key) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null && tag.contains(key);
    }

    public static boolean hasListKey(@Nullable ItemStack stack, String key) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null && tag.contains(key, Tag.TAG_LIST);
    }

    public static boolean getBoolean(@Nullable ItemStack stack, String key) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null && tag.getBoolean(key);
    }

    public static void setBoolean(ItemStack stack, String key, boolean value) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTag().putBoolean(key, value);
    }

    public static int getInt(@Nullable ItemStack stack, String key, int fallback) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null && tag.contains(key) ? tag.getInt(key) : fallback;
    }

    public static void setInt(ItemStack stack, String key, int value) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTag().putInt(key, value);
    }

    public static double getDouble(@Nullable ItemStack stack, String key, double fallback) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null && tag.contains(key) ? tag.getDouble(key) : fallback;
    }

    public static void setDouble(ItemStack stack, String key, double value) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTag().putDouble(key, value);
    }

    public static void setLong(ItemStack stack, String key, long value) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTag().putLong(key, value);
    }

    public static String getString(@Nullable ItemStack stack, String key) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null ? tag.getString(key) : "";
    }

    public static void setString(ItemStack stack, String key, String value) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTag().putString(key, value);
    }

    @Nullable
    public static UUID getUuidOrNull(@Nullable ItemStack stack, String key) {
        CompoundTag tag = getRootOrNull(stack);
        return tag != null && tag.hasUUID(key) ? tag.getUUID(key) : null;
    }

    public static void setUuid(ItemStack stack, String key, UUID uuid) {
        if (stack == null || stack.isEmpty() || uuid == null) return;
        stack.getOrCreateTag().putUUID(key, uuid);
    }

    @Nullable
    public static ListTag getNumericListOrNull(@Nullable ItemStack stack, String key) {
        CompoundTag tag = getRootOrNull(stack);
        if (tag == null || !tag.contains(key, Tag.TAG_LIST)) return null;
        return tag.getList(key, Tag.TAG_ANY_NUMERIC);
    }

    public static void setTagList(ItemStack stack, String key, ListTag list) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTag().put(key, list);
    }

    public static void removeKeyAndPruneEmpty(@Nullable ItemStack stack, String key) {
        if (stack == null || stack.isEmpty()) return;
        stack.removeTagKey(key);
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.isEmpty()) stack.setTag(null);
    }

    public static void copyAll(@Nullable ItemStack from, ItemStack to) {
        if (from == null || from.isEmpty() || to == null || to.isEmpty()) return;
        CompoundTag tag = from.getTag();
        if (tag != null) to.setTag(tag.copy());
    }

    public static void applyRaw(@Nullable CompoundTag tag, ItemStack to) {
        if (tag != null && to != null && !to.isEmpty()) {
            to.setTag(tag.copy());
        }
    }

    public static boolean matchesTemplate(ItemStack template, ItemStack actual) {
        return template.getTag() == null || NbtUtils.compareNbt(template.getTag(), actual.getTag(), true);
    }

    public static void setBlockEntityBaseColor(ItemStack stack, int color) {
        if (stack == null || stack.isEmpty()) return;
        stack.getOrCreateTagElement("BlockEntityTag").putInt("Base", color);
    }
}
