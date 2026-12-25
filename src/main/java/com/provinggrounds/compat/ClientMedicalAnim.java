package com.provinggrounds.compat;

import com.provinggrounds.client.ClientArenaState;
import com.provinggrounds.modes.arena.ArenaClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.lang.reflect.Method;

/**
 * 檔案: ClientMedicalAnim.java
 * 目的: 醫療品使用動畫跟讀條同速（只在客戶端）。讀條時間改過、醫護兵又快 25%，但原模組的「use」動畫長度固定，
 *   所以在播放時把時間流速乘上「動畫長度 ÷ 實際讀條秒數」。由 ObjectAnimationRunnerMixin 呼叫；只用反射。
 */
public final class ClientMedicalAnim {

    private static Method getAnimation, getMaxEndTimeS;
    private static java.lang.reflect.Field name;
    private static boolean failed;

    private ClientMedicalAnim() {}

    /** @return 這一次動畫要前進的時間（奈秒）。不是正在使用醫療品的 use 動畫就原樣回傳。 */
    public static long scale(Object runner, long deltaNs) {
        if (failed) return deltaNs;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !p.isUsingItem()) return deltaNs;
        int ticks = LrMedical.useTicks(p.getUseItem());
        if (ticks <= 0) return deltaNs;
        try {
            if (getAnimation == null) getAnimation = runner.getClass().getMethod("getAnimation");
            Object animation = getAnimation.invoke(runner);
            if (name == null) {
                name = animation.getClass().getField("name");
                getMaxEndTimeS = animation.getClass().getMethod("getMaxEndTimeS");
            }
            if (!"use".equals(name.get(animation))) return deltaNs;
            float length = (Float) getMaxEndTimeS.invoke(animation);
            double seconds = ticks / 20.0;
            if (ClientArenaState.active() && ClientArenaState.get().classOrdinal() == ArenaClass.MEDIC.ordinal()) seconds *= 0.75;
            if (length <= 0 || seconds <= 0) return deltaNs;
            return (long) (deltaNs * (length / seconds));
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return deltaNs;
        }
    }
}
