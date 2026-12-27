package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientParticleOrder.java（只在客戶端，0.88.35）
 * 目的: 粒子（含 TACZ 彈孔）在原版畫面裡排在半透明方塊層之後畫，而半透明層（戰術玻璃、染色玻璃、水）會寫入深度，
 *   所以隔著半透明玻璃看對面的粒子會被深度擋掉（彈孔、火花看不到）。這裡在方塊實體之後、半透明方塊之前先畫粒子，
 *   `mixin/ParticleOrderMixin` 把原本較晚的那次粒子繪製略過（只略過一次）。
 *   只在一般畫質（非「極佳」透明處理）啟用；任何一步沒執行到就照原本順序畫，不會漏畫。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientParticleOrder {
    private static boolean done;

    private ClientParticleOrder() {}

    /** 原本較晚的那次粒子繪製是否該略過（取用一次後歸零）。 */
    public static boolean consume() {
        boolean d = done;
        done = false;
        return d;
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        done = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || Minecraft.useShaderTransparency()) return;
        try {
            mc.particleEngine.render(event.getPoseStack(), mc.renderBuffers().bufferSource(), mc.gameRenderer.lightTexture(),
                event.getCamera(), event.getPartialTick(), event.getFrustum());
            done = true;
        } catch (RuntimeException e) {
            ProvingGroundsMod.LOGGER.warn("粒子提前繪製失敗，改用原本順序：{}", e.toString());
        }
    }
}
