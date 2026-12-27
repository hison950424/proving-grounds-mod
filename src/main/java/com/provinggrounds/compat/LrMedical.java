package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * 檔案: LrMedical.java
 * 目的: 大逃殺醫療用品重製：用反射調整 lrtactical 的三種醫療品資料（伺服器與客戶端都套用）。
 *   全部改成單次消耗（沒有多段耐久）、使用後沒有冷卻、按一下開始使用（使用中再按右鍵或左鍵取消）。
 *     AI-2（小型）：5 秒、回 30、堆疊 4｜CAR（中型）：6.5 秒、回 65、堆疊 2｜Surv12（大型）：8 秒、補滿、堆疊 2
 *   資料在每次重新載入／客戶端同步時會被換新，所以每 10 tick 檢查一次，數值不一樣才寫入。
 *   沒裝 lrtactical 或版本改了欄位時只記一次警告，不影響遊戲。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class LrMedical {

    private record Spec(int useTicks, float heal, int stack) {}

    private static final Map<String, Spec> SPECS = Map.of(
        "lrtactical:ai2", new Spec(100, 30f, 4),
        "lrtactical:carfak", new Spec(130, 65f, 2),
        "lrtactical:surv12", new Spec(160, 1000f, 2)); // 大型補血 8 秒，補滿（回復量遠大於血量上限）

    private static Method getIndexes, getIndex, getId, getData, getUseDuration;
    private static Field fUse, fCooldown, fStack, fMaxDur, fDurDmg, fHeal, fMode;
    private static Object toggleMode;
    private static boolean ready, failed;
    private static int serverTicks, clientTicks;

    private LrMedical() {}

    private static boolean init() {
        if (ready) return true;
        if (failed || !ModList.get().isLoaded("lrtactical")) { failed = true; return false; }
        try {
            Class<?> api = Class.forName("me.xjqsh.lrtactical.api.LrTacticalAPI");
            getIndexes = api.getMethod("getConsumableIndexes");
            getIndex = api.getMethod("getConsumableIndex", ItemStack.class);
            Class<?> index = Class.forName("me.xjqsh.lrtactical.item.index.ConsumableIndex");
            getId = index.getMethod("getId");
            getData = index.getMethod("getData");
            Class<?> data = Class.forName("me.xjqsh.lrtactical.item.consumable.ConsumableData");
            getUseDuration = data.getMethod("getUseDuration");
            fUse = field(data, "useDuration");
            fCooldown = field(data, "cooldown");
            fStack = field(data, "stackSize");
            fMaxDur = field(data, "maxDurability");
            fDurDmg = field(data, "durabilityDamage");
            fHeal = field(data, "heal");
            fMode = field(data, "useMode");
            for (Object mode : fMode.getType().getEnumConstants()) if (((Enum<?>) mode).name().equals("TOGGLE")) toggleMode = mode;
            if (toggleMode == null) throw new NoSuchFieldException("UseMode.TOGGLE");
            ready = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            ProvingGroundsMod.LOGGER.warn("lrtactical medical tweak disabled: {}", e.toString());
        }
        return ready;
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** 把三種醫療品改成新的數值。 */
    public static void apply() {
        if (!init()) return;
        try {
            for (Object index : (Collection<?>) getIndexes.invoke(null)) {
                Spec s = SPECS.get(String.valueOf(getId.invoke(index)));
                if (s == null) continue;
                Object d = getData.invoke(index);
                if (fUse.getInt(d) == s.useTicks && fHeal.getFloat(d) == s.heal && fStack.getInt(d) == s.stack
                        && fCooldown.getInt(d) == 0 && fMaxDur.getInt(d) == 0 && fMode.get(d) == toggleMode) continue;
                fUse.setInt(d, s.useTicks);
                fHeal.setFloat(d, s.heal);
                fStack.setInt(d, s.stack);
                fCooldown.setInt(d, 0);
                fMaxDur.setInt(d, 0);
                fDurDmg.setInt(d, 0);
                fMode.set(d, toggleMode);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            ready = false;
            ProvingGroundsMod.LOGGER.warn("lrtactical medical tweak failed: {}", e.toString());
        }
    }

    /** 這個 lrtactical 消耗品的讀條 tick 數；不是的話回傳 0。 */
    public static int useTicks(ItemStack stack) {
        if (stack.getItem() instanceof com.provinggrounds.item.MedicalItem m) return m.useTicks(); // 自製醫療用品
        if (!init()) return 0;
        try {
            Optional<?> index = (Optional<?>) getIndex.invoke(null, stack);
            return index.isPresent() ? (Integer) getUseDuration.invoke(getData.invoke(index.get())) : 0;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && serverTicks++ % 10 == 0) apply();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && clientTicks++ % 10 == 0) apply();
    }
}
