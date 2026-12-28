package com.provinggrounds.compat;

import java.lang.reflect.Method;

/**
 * 檔案: TaczTime.java
 * 目的: TACZ 時間戳來源的相容層。TACZ 1.2.0 起槍械時間改用 com.tacz.guns.util.time.GunTime.nowMillis()
 *       （起點含固定位移 100000 ms，且不等於系統時間）；1.1.x 則用 System.currentTimeMillis()。
 *       凡是要和 TACZ 的 baseTimestamp／drawTimestamp 等欄位比對或寫入的時間，一律問這裡，不要直接用系統時間。
 *       只用反射（TACZ 只能在 compat/ 存取）；找不到 GunTime 就退回系統時間（舊版 TACZ）。
 */
public final class TaczTime {

    private static Method nowMillis;
    private static boolean tried;

    private TaczTime() {}

    /** TACZ 目前的槍械時間（毫秒）。 */
    public static long nowMillis() {
        Method m = method();
        if (m != null) {
            try {
                return (Long) m.invoke(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // 退回系統時間
            }
        }
        return System.currentTimeMillis();
    }

    /** 這個 TACZ 版本是否使用 GunTime。 */
    public static boolean usesGunTime() {
        return method() != null;
    }

    private static synchronized Method method() {
        if (!tried) {
            tried = true;
            try {
                nowMillis = Class.forName("com.tacz.guns.util.time.GunTime").getMethod("nowMillis");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                nowMillis = null;
            }
        }
        return nowMillis;
    }
}
