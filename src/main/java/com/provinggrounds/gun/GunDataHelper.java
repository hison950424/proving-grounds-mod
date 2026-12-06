package com.provinggrounds.gun;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: GunDataHelper.java
 * 目的: 計畫書 v0.47.0 跨版本抗老化封裝層：
 *   全專案所有槍枝 ID、彈匣余彈、射擊模式、換彈剩餘 Tick 與五大配件槽位狀態一律透過本類別讀寫，
 *   禁止在業務邏輯中散落 ItemStack.getOrCreateTag()，為未來升級 26.x.x Data Components 預留單一替換點。
 */
public final class GunDataHelper {

    private static final String KEY_ROOT = "PgGun";
    private static final String KEY_GUN_ID = "GunId";
    private static final String KEY_AMMO = "Ammo";
    private static final String KEY_FIRE_MODE = "FireMode";
    private static final String KEY_RELOAD_REMAINING = "ReloadRemaining";
    private static final String KEY_RELOAD_TOTAL = "ReloadTotal";
    private static final String KEY_RELOAD_EMPTY = "ReloadEmpty";
    private static final String KEY_ATTACHMENTS = "Attachments";
    private static final String KEY_ATTACHMENT_ITEM_ID = "PgAttachmentId";

    private GunDataHelper() {}

    // ── ItemStack 高階公開介面 ────────────────────────────────────────────────

    public static boolean isNativeGun(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof PgGunItem;
    }

    public static boolean isNativeAttachment(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof PgAttachmentItem;
    }

    public static boolean isNativeAmmo(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof PgAmmoItem;
    }

    @Nullable
    public static String getGunId(@Nullable ItemStack stack) {
        CompoundTag root = readRoot(stack);
        if (root == null || !root.contains(KEY_GUN_ID, Tag.TAG_STRING)) return null;
        String id = GunDefinitionRegistry.normalizeId(root.getString(KEY_GUN_ID));
        return id.isBlank() ? null : id;
    }

    public static void setGunId(ItemStack stack, String gunId) {
        if (stack == null || stack.isEmpty()) return;
        writeRoot(stack).putString(KEY_GUN_ID, GunDefinitionRegistry.normalizeId(gunId));
    }

    @Nullable
    public static WeaponDefinition resolveWeapon(@Nullable ItemStack stack) {
        if (!isNativeGun(stack)) return null;
        String id = getGunId(stack);
        return id == null ? null : GunDefinitionRegistry.getWeapon(id);
    }

    public static int getAmmoCount(@Nullable ItemStack stack) {
        return getAmmoCountFromTag(readRoot(stack));
    }

    public static void setAmmoCount(ItemStack stack, int count) {
        if (stack == null || stack.isEmpty()) return;
        setAmmoCountOnTag(writeRoot(stack), count);
    }

    @Nullable
    public static FireMode getFireMode(@Nullable ItemStack stack) {
        FireMode stored = getFireModeFromTag(readRoot(stack));
        if (stored != null) return stored;
        WeaponDefinition def = resolveWeapon(stack);
        return def != null ? def.defaultFireMode() : null;
    }

    public static void setFireMode(ItemStack stack, FireMode mode) {
        if (stack == null || stack.isEmpty() || mode == null) return;
        setFireModeOnTag(writeRoot(stack), mode);
    }

    @Nullable
    public static FireMode cycleFireMode(ItemStack stack) {
        WeaponDefinition def = resolveWeapon(stack);
        if (def == null) return null;
        return cycleFireModeOnTag(writeRoot(stack), def.fireModes());
    }

    public static int getReloadRemainingTicks(@Nullable ItemStack stack) {
        CompoundTag root = readRoot(stack);
        return root == null ? 0 : Math.max(0, root.getInt(KEY_RELOAD_REMAINING));
    }

    public static void setReloadRemainingTicks(ItemStack stack, int ticks) {
        if (stack == null || stack.isEmpty()) return;
        CompoundTag root = writeRoot(stack);
        if (ticks <= 0) {
            clearReloadOnTag(root);
        } else {
            root.putInt(KEY_RELOAD_REMAINING, ticks);
        }
    }

    public static int getReloadTotalTicks(@Nullable ItemStack stack) {
        CompoundTag root = readRoot(stack);
        return root == null ? 0 : Math.max(0, root.getInt(KEY_RELOAD_TOTAL));
    }

    public static void setReloadState(ItemStack stack, int remainingTicks, int totalTicks, boolean emptyReload) {
        if (stack == null || stack.isEmpty()) return;
        CompoundTag root = writeRoot(stack);
        if (remainingTicks <= 0) {
            clearReloadOnTag(root);
            return;
        }
        root.putInt(KEY_RELOAD_REMAINING, remainingTicks);
        root.putInt(KEY_RELOAD_TOTAL, Math.max(remainingTicks, totalTicks));
        root.putBoolean(KEY_RELOAD_EMPTY, emptyReload);
    }

    public static boolean isEmptyReload(@Nullable ItemStack stack) {
        CompoundTag root = readRoot(stack);
        return root != null && root.getBoolean(KEY_RELOAD_EMPTY);
    }

    public static boolean isReloading(@Nullable ItemStack stack) {
        return getReloadRemainingTicks(stack) > 0;
    }

    public static void clearReloadState(ItemStack stack) {
        CompoundTag root = readRoot(stack);
        if (root != null) clearReloadOnTag(root);
    }

    @Nullable
    public static String getAttachment(@Nullable ItemStack gunStack, AttachmentSlot slot) {
        return getAttachmentFromTag(readRoot(gunStack), slot);
    }

    public static void setAttachment(ItemStack gunStack, AttachmentSlot slot, @Nullable String attachmentId) {
        if (gunStack == null || gunStack.isEmpty() || slot == null) return;
        setAttachmentOnTag(writeRoot(gunStack), slot, attachmentId);
    }

    public static Map<AttachmentSlot, String> getInstalledAttachments(@Nullable ItemStack gunStack) {
        return getAllAttachmentsFromTag(readRoot(gunStack));
    }

    public static List<AttachmentDefinition> resolveInstalledAttachmentDefs(@Nullable ItemStack gunStack) {
        Map<AttachmentSlot, String> map = getInstalledAttachments(gunStack);
        if (map.isEmpty()) return List.of();
        List<AttachmentDefinition> defs = new ArrayList<>(map.size());
        for (String id : map.values()) {
            AttachmentDefinition def = GunDefinitionRegistry.getAttachment(id);
            if (def != null) defs.add(def);
        }
        return defs;
    }

    public static int getMaxMagazine(@Nullable ItemStack gunStack) {
        WeaponDefinition.EffectiveStats stats = getEffectiveStats(gunStack);
        return stats == null ? 0 : stats.magazineSize();
    }

    @Nullable
    public static WeaponDefinition.EffectiveStats getEffectiveStats(@Nullable ItemStack gunStack) {
        WeaponDefinition def = resolveWeapon(gunStack);
        if (def == null) return null;
        return def.computeEffectiveStats(resolveInstalledAttachmentDefs(gunStack));
    }

    @Nullable
    public static String getAttachmentItemId(@Nullable ItemStack attachmentStack) {
        if (attachmentStack == null || attachmentStack.isEmpty() || !attachmentStack.hasTag()) return null;
        CompoundTag tag = attachmentStack.getTag();
        if (tag == null || !tag.contains(KEY_ATTACHMENT_ITEM_ID, Tag.TAG_STRING)) return null;
        String id = GunDefinitionRegistry.normalizeId(tag.getString(KEY_ATTACHMENT_ITEM_ID));
        return id.isBlank() ? null : id;
    }

    public static void setAttachmentItemId(ItemStack attachmentStack, String attachmentId) {
        if (attachmentStack == null || attachmentStack.isEmpty()) return;
        attachmentStack.getOrCreateTag().putString(KEY_ATTACHMENT_ITEM_ID,
            GunDefinitionRegistry.normalizeId(attachmentId));
    }

    // ── 物件建構工廠 ─────────────────────────────────────────────────────────

    public static ItemStack createGunStack(String gunId, boolean loaded) {
        String normId = GunDefinitionRegistry.normalizeId(gunId);
        WeaponDefinition def = GunDefinitionRegistry.getWeapon(normId);
        ItemStack stack = new ItemStack(PGBlocks.PG_GUN.get());
        setGunId(stack, normId);
        if (def != null) {
            setFireMode(stack, def.defaultFireMode());
            setAmmoCount(stack, loaded ? def.magazineSize() : 0);
        } else {
            setAmmoCount(stack, 0);
        }
        return stack;
    }

    public static ItemStack createAttachmentStack(String attachmentId) {
        String normId = GunDefinitionRegistry.normalizeId(attachmentId);
        AttachmentDefinition def = GunDefinitionRegistry.getAttachment(normId);
        AttachmentSlot slot = def != null ? def.slot() : AttachmentSlot.SCOPE;
        ItemStack stack = new ItemStack(PGBlocks.attachmentItem(slot));
        setAttachmentItemId(stack, normId);
        return stack;
    }

    public static ItemStack createAmmoStack(AmmoType ammoType, int count) {
        int clamped = Math.max(1, Math.min(64, count));
        return new ItemStack(PGBlocks.ammoItem(ammoType), clamped);
    }

    // ── 純 CompoundTag 核心邏輯（無 ItemStack Registry 相依，方便單元測試） ───

    public static int getAmmoCountFromTag(@Nullable CompoundTag root) {
        return root == null ? 0 : Math.max(0, root.getInt(KEY_AMMO));
    }

    public static void setAmmoCountOnTag(CompoundTag root, int count) {
        root.putInt(KEY_AMMO, Math.max(0, count));
    }

    @Nullable
    public static FireMode getFireModeFromTag(@Nullable CompoundTag root) {
        if (root == null || !root.contains(KEY_FIRE_MODE, Tag.TAG_STRING)) return null;
        try {
            return FireMode.fromString(root.getString(KEY_FIRE_MODE));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static void setFireModeOnTag(CompoundTag root, FireMode mode) {
        root.putString(KEY_FIRE_MODE, mode.code);
    }

    @Nullable
    public static FireMode cycleFireModeOnTag(CompoundTag root, List<FireMode> supported) {
        if (supported == null || supported.isEmpty()) return null;
        FireMode current = getFireModeFromTag(root);
        int idx = current == null ? -1 : supported.indexOf(current);
        FireMode next = supported.get((idx + 1) % supported.size());
        setFireModeOnTag(root, next);
        return next;
    }

    public static void clearReloadOnTag(CompoundTag root) {
        root.remove(KEY_RELOAD_REMAINING);
        root.remove(KEY_RELOAD_TOTAL);
        root.remove(KEY_RELOAD_EMPTY);
    }

    @Nullable
    public static String getAttachmentFromTag(@Nullable CompoundTag root, @Nullable AttachmentSlot slot) {
        if (root == null || slot == null || !root.contains(KEY_ATTACHMENTS, Tag.TAG_COMPOUND)) return null;
        CompoundTag att = root.getCompound(KEY_ATTACHMENTS);
        if (!att.contains(slot.key, Tag.TAG_STRING)) return null;
        String id = GunDefinitionRegistry.normalizeId(att.getString(slot.key));
        return id.isBlank() ? null : id;
    }

    public static void setAttachmentOnTag(CompoundTag root, AttachmentSlot slot, @Nullable String attachmentId) {
        CompoundTag att = root.contains(KEY_ATTACHMENTS, Tag.TAG_COMPOUND)
            ? root.getCompound(KEY_ATTACHMENTS)
            : new CompoundTag();
        if (attachmentId == null || attachmentId.isBlank()) {
            att.remove(slot.key);
        } else {
            att.putString(slot.key, GunDefinitionRegistry.normalizeId(attachmentId));
        }
        if (att.isEmpty()) {
            root.remove(KEY_ATTACHMENTS);
        } else {
            root.put(KEY_ATTACHMENTS, att);
        }
    }

    public static Map<AttachmentSlot, String> getAllAttachmentsFromTag(@Nullable CompoundTag root) {
        EnumMap<AttachmentSlot, String> result = new EnumMap<>(AttachmentSlot.class);
        if (root == null || !root.contains(KEY_ATTACHMENTS, Tag.TAG_COMPOUND)) return result;
        CompoundTag att = root.getCompound(KEY_ATTACHMENTS);
        for (AttachmentSlot s : AttachmentSlot.values()) {
            if (att.contains(s.key, Tag.TAG_STRING)) {
                String val = GunDefinitionRegistry.normalizeId(att.getString(s.key));
                if (!val.isBlank()) result.put(s, val);
            }
        }
        return result;
    }

    @Nullable
    private static CompoundTag readRoot(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return null;
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(KEY_ROOT, Tag.TAG_COMPOUND) ? tag.getCompound(KEY_ROOT) : null;
    }

    private static CompoundTag writeRoot(ItemStack stack) {
        CompoundTag tag = stack.getOrCreateTag();
        if (!tag.contains(KEY_ROOT, Tag.TAG_COMPOUND)) {
            tag.put(KEY_ROOT, new CompoundTag());
        }
        return tag.getCompound(KEY_ROOT);
    }
}
