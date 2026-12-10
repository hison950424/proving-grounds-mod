package com.provinggrounds.client;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * 檔案: CompetitiveFov.java
 * 目的: 競技統一視野：所有玩家的基礎垂直 FOV 一律 {@link #VERTICAL_FOV_DEG}（70.5°，16:9 等效水平約 103°），
 *   原版 FOV 滑桿不再影響世界畫面（解析度與比例由玩家螢幕原生決定，垂直 FOV 固定＝同距離目標在畫面上的高度占比人人一樣）。
 *   - 世界 FOV（Camera.calculateFov）：原版＝滑桿值 × 速度／衝刺 FOV 效果 × 死亡／水下修正；這裡在最高優先序把「滑桿值」換成 70.5，
 *     其餘修正與之後的開鏡倍率（ClientGunHudAndAds）、附身瞄準照乘，所以開鏡縮放倍率對每個人也一樣。
 *   - 第一人稱手持物 FOV（calculateHudFov，原版固定 70）不動：槍模、倍鏡薄框大小維持原樣。
 *   - 滑桿顯示值：沒有開任何畫面時改回 70（原版最接近 70.5 的整數），關掉影像設定後滑桿自動歸位。
 *   只在客戶端，不碰任何封包，伺服器協定不變。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class CompetitiveFov {

    /** 統一的基礎垂直視野（度）。 */
    public static final float VERTICAL_FOV_DEG = 70.5f;
    /** 原版 FOV 選項（整數）被拉回的值。 */
    public static final int OPTION_FOV = 70;

    private CompetitiveFov() {}

    /** 垂直 FOV 換算成某個寬高比的水平 FOV（度）。 */
    public static double horizontalFovDeg(double verticalDeg, double aspect) {
        return Math.toDegrees(2.0 * Math.atan(Math.tan(Math.toRadians(verticalDeg) * 0.5) * aspect));
    }

    /**
     * 把原版算好的世界 FOV 裡「滑桿值」那一項換成 {@link #VERTICAL_FOV_DEG}，保留其他倍率（速度效果、水下等）。
     * @param eventFov 原版算好的 FOV（＝滑桿值 × 其他倍率）
     * @param optionFov 玩家目前的 FOV 滑桿值
     */
    public static float lockBase(float eventFov, float optionFov) {
        if (!(optionFov > 1.0f) || !Float.isFinite(eventFov)) return VERTICAL_FOV_DEG;
        return eventFov * (VERTICAL_FOV_DEG / optionFov);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (com.provinggrounds.ui.ClientGunHudAndAds.isComputingHudFov()) return;   // 手持物 FOV 原版就固定 70，不動
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return;
        float option = mc.options.fov().get().floatValue();
        event.setFOV(lockBase((float) event.getFOV(), option));
    }

    /** 沒開任何畫面時把滑桿拉回 70（拖動中不跟玩家搶；只在值不同時存檔一次）。 */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.gui == null || mc.gui.screen() != null) return;
        try {
            if (mc.options.fov().get() == OPTION_FOV) return;
            mc.options.fov().set(OPTION_FOV);
            mc.options.save();
        } catch (RuntimeException e) {
            ProvingGroundsMod.LOGGER.debug("CompetitiveFov: failed to reset fov option", e);
        }
    }
}
