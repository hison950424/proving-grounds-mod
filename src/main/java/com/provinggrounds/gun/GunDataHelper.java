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
        if (!isNativeGun(stack)) return null;
        PgDataComponents.GunState state = readState(stack);
        if (state == null || state.gunId().isBlank()) return "glock_17";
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
        WeaponDefinition def = resolveWeapon(stack);
        return def == null ? stored : supportedFireMode(def, stored);
    }

    /** 舊存檔裡留著這把槍已不支援的模式（例如 Glock 的全自動）時，一律退回預設模式。 */
    public static FireMode supportedFireMode(WeaponDefinition def, @Nullable FireMode stored) {
        return def.supportsFireMode(stored) ? stored : def.defaultFireMode();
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

    /** 退彈中（長按換彈鍵）；退彈同樣視為 reloading，所以開火／開鏡一併鎖住。 */
    public static boolean isUnloading(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state != null && state.unloading() && state.reloadRemaining() > 0;
    }

    public static void setUnloadState(ItemStack stack, int totalTicks, boolean rack) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withUnload(totalTicks, totalTicks, rack));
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

    // ── 上膛、拉栓循環（防切槍取消）與槍管積熱 ────────────────────────────────

    public static boolean isChambered(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state != null && state.ammo() > 0 && state.chambered();
    }

    public static void setChambered(ItemStack stack, boolean chambered) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withChambered(chambered));
    }

    public static boolean needsBoltCycle(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state != null && state.ammo() > 0 && state.needsBoltCycle();
    }

    public static void setNeedsBoltCycle(ItemStack stack, boolean needsBoltCycle) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withNeedsBoltCycle(needsBoltCycle));
    }

    public static int getCycleRemainingTicks(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state == null ? 0 : state.cycleRemaining();
    }

    public static int getCycleTotalTicks(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state == null ? 0 : state.cycleTotal();
    }

    public static boolean isCycling(@Nullable ItemStack stack) {
        return getCycleRemainingTicks(stack) > 0;
    }

    public static void setCycleState(ItemStack stack, int remainingTicks, int totalTicks) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withCycle(remainingTicks, totalTicks));
    }

    public static void clearCycleState(ItemStack stack) {
        PgDataComponents.GunState cur = readState(stack);
        if (cur != null) {
            PgDataComponents.GunState cleared = cur.withoutCycle();
            if (cleared != cur) writeState(stack, cleared);
        }
    }

    public static void setAmmoPreserveChamber(ItemStack stack, int count) {
        if (stack == null || stack.isEmpty()) return;
        writeState(stack, readOrEmpty(stack).withAmmoPreserveChamber(count));
    }

    /** 驗證該槍枝是否完全就緒可開火（彈匣 > 0、不在換彈或拉栓、且已完成上膛）。 */
    public static boolean canFireState(@Nullable ItemStack stack) {
        PgDataComponents.GunState state = readState(stack);
        return state != null && state.isReadyToFire();
    }

    public static float getBarrelHeat(@Nullable ItemStack stack) {
        return getBarrelHeat(stack, System.currentTimeMillis());
    }

    public static float getBarrelHeat(@Nullable ItemStack stack, long nowMs) {
        PgDataComponents.GunState state = readState(stack);
        WeaponDefinition def = resolveWeapon(stack);
        if (state == null || state.barrelHeat() <= 0.0f) return 0.0f;
        WeaponDefinition.BallisticsHeatProfile profile = def != null
            ? def.ballisticsProfile()
            : WeaponDefinition.BallisticsHeatProfile.defaultsFor(WeaponCategory.PISTOL);
        return computeCooledHeat(state.barrelHeat(), Math.max(0L, nowMs - state.lastHeatMs()), profile);
    }

    public static float addBarrelHeat(ItemStack stack, boolean suppressed, long nowMs) {
        if (stack == null || stack.isEmpty()) return 0.0f;
        WeaponDefinition def = resolveWeapon(stack);
        WeaponDefinition.BallisticsHeatProfile profile = def != null
            ? def.ballisticsProfile()
            : WeaponDefinition.BallisticsHeatProfile.defaultsFor(WeaponCategory.PISTOL);
        PgDataComponents.GunState cur = readOrEmpty(stack);
        float cooled = computeCooledHeat(cur.barrelHeat(), Math.max(0L, nowMs - cur.lastHeatMs()), profile);
        float delta = profile.heatPerShot() * (suppressed ? profile.suppressedHeatFactor() : 1.0f);
        float nextHeat = Math.max(0.0f, Math.min(1.0f, cooled + delta));
        writeState(stack, cur.withHeat(nextHeat, nowMs));
        return nextHeat;
    }

    /** 純數學冷卻衰減曲線（可供 JUnit 與雙端共用）：指數散熱搭配微量線性餘熱收斂。 */
    public static float computeCooledHeat(float storedHeat, long elapsedMs, WeaponDefinition.BallisticsHeatProfile profile) {
        if (storedHeat <= 0.0f) return 0.0f;
        if (elapsedMs <= 0L) return Math.min(1.0f, storedHeat);
        double sec = elapsedMs / 1000.0;
        double cooled = storedHeat * Math.exp(-profile.heatCoolPerSec() * 1.45 * sec) - 0.02 * sec;
        if (cooled <= 0.004) return 0.0f;
        return (float) Math.max(0.0, Math.min(1.0, cooled));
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
        WeaponDefinition weapon = resolveWeapon(gunStack);
        for (String id : map.values()) {
            AttachmentDefinition def = GunDefinitionRegistry.getAttachment(id);
            // 舊存檔可能裝著現在白名單不允許的配件：保留在槍上（可拆下），但不生效
            if (def != null && (weapon == null || weapon.isAttachmentAllowed(def.slot(), def.id()))) defs.add(def);
        }
        return defs;
    }

    public static boolean hasLaserSight(@Nullable ItemStack gunStack) {
        return "laser_sight".equals(getAttachment(gunStack, AttachmentSlot.GRIP));
    }

    public static boolean isLaserEnabled(@Nullable ItemStack gunStack) {
        PgDataComponents.GunState state = readState(gunStack);
        return state == null || state.laserEnabled();
    }

    public static boolean isLaserActive(@Nullable ItemStack gunStack) {
        return hasLaserSight(gunStack) && isLaserEnabled(gunStack);
    }

    public static void setLaserEnabled(ItemStack gunStack, boolean enabled) {
        if (gunStack == null || gunStack.isEmpty()) return;
        writeState(gunStack, readOrEmpty(gunStack).withLaserEnabled(enabled));
    }

    public static boolean toggleLaser(ItemStack gunStack) {
        if (gunStack == null || gunStack.isEmpty()) return false;
        PgDataComponents.GunState next = readOrEmpty(gunStack).toggleLaser();
        writeState(gunStack, next);
        return next.laserEnabled();
    }

    public static List<AttachmentDefinition> resolveActiveAttachmentDefs(@Nullable ItemStack gunStack) {
        List<AttachmentDefinition> all = resolveInstalledAttachmentDefs(gunStack);
        if (all.isEmpty() || isLaserEnabled(gunStack)) return all;
        List<AttachmentDefinition> active = new ArrayList<>(all.size());
        for (AttachmentDefinition def : all) {
            if (!"laser_sight".equals(def.id())) active.add(def);
        }
        return active;
    }

    public static int getMaxMagazine(@Nullable ItemStack gunStack) {
        WeaponDefinition.EffectiveStats stats = getEffectiveStats(gunStack);
        return stats == null ? 0 : stats.magazineSize();
    }

    @Nullable
    public static WeaponDefinition.EffectiveStats getEffectiveStats(@Nullable ItemStack gunStack) {
        WeaponDefinition def = resolveWeapon(gunStack);
        if (def == null) return null;
        return def.computeEffectiveStats(resolveActiveAttachmentDefs(gunStack));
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
        if (normId.isBlank() || GunDefinitionRegistry.getWeapon(normId) == null) {
            normId = "glock_17";
        }
        WeaponDefinition def = GunDefinitionRegistry.getWeapon(normId);
        ItemStack stack = new ItemStack(PGBlocks.GLOCK_17.get());
        setGunId(stack, normId);
        if (def != null) {
            setFireMode(stack, def.defaultFireMode());
            setAmmoCount(stack, loaded ? def.magazineSize() : 0);
            setChambered(stack, loaded);
            setNeedsBoltCycle(stack, false);
        } else {
            setAmmoCount(stack, 0);
            setChambered(stack, false);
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
        if (stack == null || stack.isEmpty() || !PgDataComponents.GUN_STATE.isBound()) return null;
        return stack.get(PgDataComponents.GUN_STATE.get());
    }

    private static PgDataComponents.GunState readOrEmpty(ItemStack stack) {
        PgDataComponents.GunState s = readState(stack);
        return s != null ? s : PgDataComponents.GunState.EMPTY;
    }

    private static void writeState(ItemStack stack, PgDataComponents.GunState state) {
        if (!PgDataComponents.GUN_STATE.isBound()) return;
        stack.set(PgDataComponents.GUN_STATE.get(), state);
    }
}
