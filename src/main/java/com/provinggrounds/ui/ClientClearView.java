package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import net.minecraft.world.level.material.FogType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * 檔案: ClientClearView.java
 * 目的: 移除原版距離霧與環境霧（主世界／地獄／終界、雨霧、渲染距離邊緣、水下）。
 *   保留：失明與黑暗效果、岩漿與細雪內的霧（遮蔽本身是玩法）；天空與雲的漸層不動。
 *   用最高優先權先清霧，模組自己的毒氣霧、暴雪霧之後再疊上去。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientClearView {

    /** 霧推到這麼遠（格）就看不見了：渲染距離上限 32 區塊 = 512 格。 */
    public static final float CLEAR_START = 4096.0f;
    public static final float CLEAR_END = 8192.0f;

    /** 毒氣霧、暴雪霧漸變的起點（原版主世界的環境霧），避免從超遠距離內插導致效果遲遲不明顯。 */
    private static final float EFFECT_BASE_NEAR = 0.0f;
    private static final float EFFECT_BASE_FAR = 1024.0f;

    private ClientClearView() {}

    public static float effectBaseNear(float current) {
        return Math.min(current, EFFECT_BASE_NEAR);
    }

    public static float effectBaseFar(float current) {
        return Math.min(current, EFFECT_BASE_FAR);
    }

    static boolean shouldClear(FogType type, boolean mobEffectFog) {
        return !mobEffectFog && type != FogType.LAVA && type != FogType.POWDER_SNOW;
    }

    static void clear(FogData fog) {
        fog.environmentalStart = CLEAR_START;
        fog.environmentalEnd = CLEAR_END;
        fog.renderDistanceStart = CLEAR_START;
        fog.renderDistanceEnd = CLEAR_END;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFog(ViewportEvent.RenderFog event) {
        if (shouldClear(event.getType(), event.getEnvironment() instanceof MobEffectFogEnvironment)) {
            clear(event.getFogData());
        }
    }
}
