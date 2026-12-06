package com.provinggrounds.gun;

import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.registry.PgDataComponents;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 檔案: GunDataHelper.java
 * 目的: 計畫書 v0.49.0 (49-03) 槍械與配件強型別資料存取層：
 *   全面使用 PgDataComponents.GUN_STATE 與 PgDataComponents.ATTACHMENT_ITEM_ID 讀寫，
 *   徹底取代 1.20.1 CompoundTag。
 */
public final class GunDataHelper {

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
        PgDataComponents.GunState state = readState(stack);
        if (state == null || state.gunId().isBlank()) return null;
        return state.gunId();
    }

    public static void setGunId(ItemStack stack, String gunId) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withGunId(gunId));
    }

    @Nullable
    public static WeaponDefinition resolveWeapon(@Nullable ItemStack stack) {
        if (!isNativeGun(stack)) return null;
        String id = getGunId(stack);
        return id == null ? null : GunDefinitionRegistry.getWeapon(id);
    }

    public static int getAmmoCount(@Nullable ItemStack stack) {
        return getAmmoCountFromState(readState(stack));
    }

    public static void setAmmoCount(ItemStack stack, int count) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withAmmo(count));
    }

    @Nullable
    public static FireMode getFireMode(@Nullable ItemStack stack) {
        FireMode stored = getFireModeFromState(readState(stack));
        if (stored != null) return stored;
        WeaponDefinition def = resolveWeapon(stack);
        return def != null ? def.defaultFireMode() : null;
    }

    public static void setFireMode(ItemStack stack, FireMode mode) {
        if (stack == null || stack.isEmpty() || mode == null) return;
        writeState(stack, readOrEmpty(stack).withFireMode(mode.code));
    }

    @Nullable
    public static FireMode cycleFireMode(ItemStack stack) {
        WeaponDefinition def = resolveWeapon(stack);
        if (def == null) return null;
        PgDataComponents.GunState cur = readOrEmpty(stack);
        PgDataComponents.GunState nextState = cycleFireModeOnState(cur, def.fireModes());
        writeState(stack, nextState);
        return getFireModeFromState(nextState);
    }

    public static int getReloadRemainingTicks(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state == null ? 0 : state.reloadRemaining();
    }

    public static void setReloadRemainingTicks(ItemStack stack, int ticks) {
        if (stack == null || stack.isEmpty()) return;
        PgDataComponents.GunState cur = readOrEmpty(stack);
        writeState(stack, ticks <= 0
            ? cur.withoutReload()
            : cur.withReload(ticks, Math.max(ticks, cur.reloadTotal()), cur.emptyReload()));
    }

    public static int getReloadTotalTicks(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state == null ? 0 : state.reloadTotal();
    }

    public static void setReloadState(ItemStack stack, int remainingTicks, int totalTicks, boolean emptyReload) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withReload(remainingTicks, totalTicks, emptyReload));
    }

    public static boolean isEmptyReload(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state != null && state.emptyReload();
    }

    public static boolean isReloading(@Nullable ItemStack stack) {
        return getReloadRemainingTicks(stack) > 0;
    }

    public static void clearReloadState(ItemStack stack) {
        PgDataComponents.GunState cur = readState(stack);
        if (cur != null) {
            PgDataComponents.GunState cleared = cur.withoutReload();
            if (cleared != cur) writeState(stack, cleared);
        }
    }

    @Nullable
    public static String getAttachment(@Nullable ItemStack gunStack, AttachmentSlot slot) {
        return getAttachmentFromState(readState(gunStack), slot);
    }

    public static void setAttachment(ItemStack gunStack, AttachmentSlot slot, @Nullable String attachmentId) {
        if (gunStack == null || gunStack.isEmpty() || slot == null) return;
        writeState(gunStack, readOrEmpty(gunStack).withAttachment(slot, attachmentId));
    }

    public static Map<AttachmentSlot, String> getInstalledAttachments(@Nullable ItemStack gunStack) {
        return getAllAttachmentsFromState(readState(gunStack));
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
        if (attachmentStack == null || attachmentStack.isEmpty()) return null;
        String raw = attachmentStack.get(PgDataComponents.ATTACHMENT_ITEM_ID.get());
        if (raw == null) return null;
        String id = GunDefinitionRegistry.normalizeId(raw);
        return id.isBlank() ? null : id;
    }

    public static void setAttachmentItemId(ItemStack attachmentStack, String attachmentId) {
        if (attachmentStack == null || attachmentStack.isEmpty()) return;
        attachmentStack.set(PgDataComponents.ATTACHMENT_ITEM_ID.get(), GunDefinitionRegistry.normalizeId(attachmentId));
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

    // ── 純 GunState 核心邏輯（無需完整註冊表即可單元測試）──────────────────────

    public static int getAmmoCountFromState(@Nullable PgDataComponents.GunState state) {
        return state == null ? 0 : Math.max(0, state.ammo());
    }

    @Nullable
    public static FireMode getFireModeFromState(@Nullable PgDataComponents.GunState state) {
        if (state == null || state.fireMode().isBlank()) return null;
        try {
            return FireMode.fromString(state.fireMode());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static PgDataComponents.GunState cycleFireModeOnState(PgDataComponents.GunState state, List<FireMode> supported) {
        if (supported == null || supported.isEmpty()) return state;
        FireMode current = getFireModeFromState(state);
        int idx = current == null ? -1 : supported.indexOf(current);
        FireMode next = supported.get((idx + 1) % supported.size());
        return state.withFireMode(next.code);
    }

    @Nullable
    public static String getAttachmentFromState(@Nullable PgDataComponents.GunState state, @Nullable AttachmentSlot slot) {
        if (state == null || slot == null) return null;
        String raw = state.attachments().get(slot.key);
        if (raw == null || raw.isBlank()) return null;
        String id = GunDefinitionRegistry.normalizeId(raw);
        return id.isBlank() ? null : id;
    }

    public static Map<AttachmentSlot, String> getAllAttachmentsFromState(@Nullable PgDataComponents.GunState state) {
        EnumMap<AttachmentSlot, String> result = new EnumMap<>(AttachmentSlot.class);
        if (state == null || state.attachments().isEmpty()) return result;
        for (AttachmentSlot s : AttachmentSlot.values()) {
            String val = state.attachments().get(s.key);
            if (val != null) {
                String norm = GunDefinitionRegistry.normalizeId(val);
                if (!norm.isBlank()) result.put(s, norm);
            }
        }
        return result;
    }

    @Nullable
    private static PgDataComponents.GunState readState(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        return stack.get(PgDataComponents.GUN_STATE.get());
    }

    private static PgDataComponents.GunState readOrEmpty(ItemStack stack) {
        PgDataComponents.GunState s = readState(stack);
        return s != null ? s : PgDataComponents.GunState.EMPTY;
    }

    private static void writeState(ItemStack stack, PgDataComponents.GunState state) {
        stack.set(PgDataComponents.GUN_STATE.get(), state);
    }
}
