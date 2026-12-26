package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.SmokeCloudEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientSmokeFog.java（只在客戶端）
 * 目的: 鏡頭進到自製煙團裡面時，視野變成濃霧（霧距離縮到約 2.5 格、顏色偏灰），越深入越濃；煙團淡入淡出時同步。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSmokeFog {
    private ClientSmokeFog() {}

    /** 鏡頭在煙團裡的深度 0..1（0 = 不在煙裡）。 */
    private static float depth(float pt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return 0f;
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        float best = 0f;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof SmokeCloudEntity c) || c.visualOnly()) continue; // 特殊道具煙幕彈的外觀不起霧（維持原本沒有霧的行為）
            double d = Math.sqrt(c.distanceToSqr(cam.x, cam.y - 2.0, cam.z)); // 煙團中心在實體上方約 2 格
            // 只有鏡頭確實在煙團內部才起霧：半徑 60% 以外完全沒有，往中心 30% 才到全濃（煙邊不起霧）
            float inside = (float) Mth.clamp((c.radius() * 0.6 - d) / (c.radius() * 0.3), 0.0, 1.0);
            best = Math.max(best, inside * SmokeCloudRenderer.fade(c, pt));
        }
        return best;
    }

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        float d = depth((float) event.getPartialTick());
        if (d <= 0.01f) return;
        float far = Mth.lerp(d * d, event.getFarPlaneDistance(), 5.0f); // 最濃也看得到 5 格，1 格內完全清楚
        event.setNearPlaneDistance(Mth.lerp(d, 0f, 1.0f));
        event.setFarPlaneDistance(far);
        event.setFogShape(com.mojang.blaze3d.shaders.FogShape.SPHERE);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float d = depth((float) event.getPartialTick());
        if (d <= 0.01f) return;
        float t = Math.min(1f, d * 1.5f);
        event.setRed(Mth.lerp(t, event.getRed(), 0.66f));
        event.setGreen(Mth.lerp(t, event.getGreen(), 0.67f));
        event.setBlue(Mth.lerp(t, event.getBlue(), 0.69f));
    }
}
