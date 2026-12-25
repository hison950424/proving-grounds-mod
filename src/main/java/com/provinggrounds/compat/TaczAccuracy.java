package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * 檔案: TaczAccuracy.java
 * 目的: 降低 CZ75（初始手槍）的準確度作為平衡：腰射（站、走、蹲、趴）與開鏡的散布乘上設定倍率。
 *   用反射改 TACZ 的槍械資料（不改槍包檔案）；資料重新載入或客戶端同步後會換成新物件，所以每 10 tick 檢查一次，
 *   伺服器與客戶端都套用。以原始數值為基準計算，不會越乘越大。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class TaczAccuracy {

    private static final ResourceLocation CZ75 = new ResourceLocation("tacz", "cz75");

    /** 改過的槍械資料物件 → 原始散布與目前套用的倍率。 */
    private record Applied(Map<Object, Float> original, String factors) {}

    private static final Map<Object, Applied> DONE = new WeakHashMap<>();
    private static Method getCommonGunIndex, getGunData, getInaccuracy, setInaccuracy;
    private static boolean failed;
    private static int serverTicks, clientTicks;

    private TaczAccuracy() {}

    @SuppressWarnings("unchecked")
    private static synchronized void apply() {
        if (failed || !ModList.get().isLoaded("tacz")) return;
        double hip, aim;
        try {
            hip = PGConfig.SERVER.cz75HipSpread.get();
            aim = PGConfig.SERVER.cz75AimSpread.get();
        } catch (IllegalStateException e) {
            return; // 伺服器設定還沒載入
        }
        try {
            if (getCommonGunIndex == null) {
                getCommonGunIndex = Class.forName("com.tacz.guns.api.TimelessAPI").getMethod("getCommonGunIndex", ResourceLocation.class);
                getGunData = Class.forName("com.tacz.guns.resource.index.CommonGunIndex").getMethod("getGunData");
                Class<?> data = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData");
                getInaccuracy = data.getMethod("getInaccuracy");
                setInaccuracy = data.getMethod("setInaccuracy", Map.class);
            }
            Optional<?> index = (Optional<?>) getCommonGunIndex.invoke(null, CZ75);
            if (index.isEmpty()) return;
            Object data = getGunData.invoke(index.get());
            String factors = hip + "/" + aim;
            Applied done = DONE.get(data);
            if (done != null && done.factors().equals(factors)) return;
            Map<Object, Float> original = done != null ? done.original() : (Map<Object, Float>) getInaccuracy.invoke(data);
            if (original == null) return;
            Map<Object, Float> changed = new HashMap<>();
            original.forEach((type, v) -> changed.put(type, (float) (v * ("AIM".equals(((Enum<?>) type).name()) ? aim : hip))));
            setInaccuracy.invoke(data, changed);
            DONE.put(data, new Applied(original, factors));
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            ProvingGroundsMod.LOGGER.warn("CZ75 accuracy tweak disabled: {}", e.toString());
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
