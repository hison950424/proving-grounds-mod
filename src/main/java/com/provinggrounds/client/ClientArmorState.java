package com.provinggrounds.client;

import com.provinggrounds.core.EvoShieldSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 檔案: ClientArmorState.java
 * 目的: 客戶端快取所有可見實體的碎甲位元遮罩、電池充能狀態，以及本機玩家四部位護盾即時數據與受擊閃白。
 */
public final class ClientArmorState {

    private static final Map<Integer, Integer> BROKEN_MASK = new ConcurrentHashMap<>();
    private static final Map<Integer, Boolean> BATTERY_CHARGING = new ConcurrentHashMap<>();

    private static final int[] SELF_TIERS = new int[4];
    private static final float[] SELF_CUR = new float[4];
    private static final float[] SELF_MAX = new float[4];
    private static final long[] HIT_FLASH_UNTIL_MS = new long[4];
    private static float evoDamage = 0f;
    private static float evoNextThreshold = 0f;
    private static boolean selfChargingBattery = false;
    private static boolean hasServerData = false;

    // ── 畫面邊框（受傷、升級、電池完成）──
    private static long borderStartMs = 0L, borderDurMs = 1L;
    private static int borderRgb = 0;
    private static float borderPeak = 0f;
    private static boolean borderSoft = false;
    private static long lastShieldHitMs = -100000L;
    private static int lastShieldHitRgb = 0xE02020;
    public static final int RED = 0xE02020;

    private ClientArmorState() {}

    /** 階級顏色：1 白、2 藍、3 紫、4 紅（紅甲用深紅，和沒護甲的亮紅分開）；0 回傳亮紅。 */
    public static int tierRgb(int level) {
        return switch (level) {
            case 1 -> 0xF2F5F8;
            case 2 -> 0x3A74F0;
            case 3 -> 0x9B4DE8;
            case 4 -> 0xB01E1E;
            default -> RED;
        };
    }

    /** 觸發邊框；重複觸發只重置時間不疊加。soft＝淡入淡出，否則直接亮起再淡出。 */
    public static void trigger(int rgb, long durMs, float peak, boolean soft) {
        borderStartMs = System.currentTimeMillis();
        borderDurMs = Math.max(1L, durMs);
        borderRgb = rgb;
        borderPeak = peak;
        borderSoft = soft;
    }

    /** 目前邊框的 ARGB 強度（0～peak）；沒有回傳 0。 */
    public static float borderAlpha(long now) {
        long age = now - borderStartMs;
        if (age < 0 || age >= borderDurMs || borderPeak <= 0f) return 0f;
        float t = age / (float) borderDurMs;
        float f = borderSoft ? (t < 0.25f ? t / 0.25f : (1f - t) / 0.75f) : 1f - t;
        return borderPeak * f;
    }

    public static int borderRgb() { return borderRgb; }

    /** 這一刻（毫秒）附近有沒有護盾吃到傷害；有就回傳護甲顏色，沒有回傳 0。 */
    public static int shieldColorNear(long ms) {
        return Math.abs(ms - lastShieldHitMs) <= 400L ? lastShieldHitRgb : 0;
    }

    public static boolean shieldHitSince(long ms) { return lastShieldHitMs >= ms; }


    public static void applySync(int entityId, int brokenMask, boolean charging, boolean full,
                                 int[] tiers, float[] cur, float[] max, int hitMask,
                                 float evoDmg, float evoNext, int pulse) {
        BROKEN_MASK.put(entityId, brokenMask);
        if (charging) BATTERY_CHARGING.put(entityId, true);
        else BATTERY_CHARGING.remove(entityId);

        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && entityId == mc.player.getId()) {
            selfChargingBattery = charging;
            if (full) {
                hasServerData = true;
                long now = System.currentTimeMillis();
                for (int i = 0; i < 4; i++) {
                    if ((hitMask & (1 << i)) != 0 || cur[i] < SELF_CUR[i] - 0.05f) {
                        HIT_FLASH_UNTIL_MS[i] = now + 220L; // ~4 ticks 閃白
                    }
                    SELF_TIERS[i] = tiers[i];
                    SELF_CUR[i] = cur[i];
                    SELF_MAX[i] = max[i];
                }
                evoDamage = evoDmg;
                evoNextThreshold = evoNext;
                if (pulse != 0) {
                    int maxTier = 0;
                    for (int i = 0; i < 4; i++) maxTier = Math.max(maxTier, tiers[i]);
                    int rgb = tierRgb(maxTier);
                    if ((pulse & 4) != 0) { lastShieldHitMs = now; lastShieldHitRgb = rgb; }
                    if ((pulse & 8) != 0) trigger(rgb, 1000L, 0.6f, false);          // 爆甲：整圈邊框護甲顏色
                    else if ((pulse & 2) != 0) trigger(rgb, 1200L, 0.42f, true);
                    else if ((pulse & 1) != 0) trigger(rgb, 800L, 0.34f, true);
                    else if ((pulse & 4) != 0) trigger(RED, 400L, 0.35f, false);     // 有護甲時受傷一樣是紅色（0.72.17）
                }
            }
        }
    }

    public static boolean isSlotBroken(LivingEntity entity, EquipmentSlot slot) {
        if (entity == null || slot == null) return false;
        int idx = EvoShieldSystem.slotIndex(slot);
        if (idx < 0) return false;
        // 先看手頭裝備本身是否有 synced NBT，同時合併伺服器公開的 brokenMask（遠端觀察他人都看得到）
        ItemStack stack = entity.getItemBySlot(EquipmentSlot.CHEST); // 全身制：護盾在胸甲上，歸零整套一起隱藏
        if (stack.hasTag() && stack.getTag().contains(EvoShieldSystem.TAG_SHIELD)
                && EvoShieldSystem.getShield(stack) <= 1e-6) {
            return true;
        }
        Integer mask = BROKEN_MASK.get(entity.getId());
        return mask != null && (mask & (1 << idx)) != 0;
    }

    public static boolean isEntityChargingBattery(int entityId) {
        return Boolean.TRUE.equals(BATTERY_CHARGING.get(entityId));
    }

    public static boolean isSelfChargingBattery() {
        return selfChargingBattery;
    }

    public static void refreshLocalFallback() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        for (int i = 0; i < 4; i++) {
            ItemStack st = mc.player.getItemBySlot(EvoShieldSystem.SLOTS[i]);
            int localTier = EvoShieldSystem.tierOf(st).level;
            float localCur = (float) EvoShieldSystem.getShield(st);
            float localMax = (float) EvoShieldSystem.maxShield(st);
            if (!hasServerData || localTier != SELF_TIERS[i] || localMax != SELF_MAX[i]
                    || (st.hasTag() && st.getTag().contains(EvoShieldSystem.TAG_SHIELD))) {
                if (localCur < SELF_CUR[i] - 0.05f) {
                    HIT_FLASH_UNTIL_MS[i] = System.currentTimeMillis() + 220L;
                }
                SELF_TIERS[i] = localTier;
                SELF_CUR[i] = localCur;
                SELF_MAX[i] = localMax;
            }
        }
    }

    public static int tier(int idx) { return SELF_TIERS[idx]; }
    public static float cur(int idx) { return SELF_CUR[idx]; }
    public static float max(int idx) { return SELF_MAX[idx]; }
    public static boolean isFlashing(int idx) { return System.currentTimeMillis() < HIT_FLASH_UNTIL_MS[idx]; }
    public static float evoDamage() { return evoDamage; }
    public static float evoNextThreshold() { return evoNextThreshold; }

    public static boolean hasAnyArmor() {
        for (int i = 0; i < 4; i++) if (SELF_MAX[i] > 0) return true;
        return false;
    }

    public static void clear() {
        BROKEN_MASK.clear();
        BATTERY_CHARGING.clear();
        for (int i = 0; i < 4; i++) {
            SELF_TIERS[i] = 0;
            SELF_CUR[i] = 0f;
            SELF_MAX[i] = 0f;
            HIT_FLASH_UNTIL_MS[i] = 0L;
        }
        evoDamage = 0f;
        evoNextThreshold = 0f;
        selfChargingBattery = false;
        hasServerData = false;
        borderPeak = 0f;
    }
}
