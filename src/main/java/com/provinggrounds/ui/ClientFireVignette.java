package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.item.FireFieldEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientFireVignette.java（只在客戶端）
 * 目的: 站在燃燒彈火場裡（水平在半徑內、腳不高於落點太多、也不低於 3 格）時，畫面邊緣泛紅橘並隨燒傷脈動，讓玩家知道正在受傷。
 *   範圍判斷與伺服器的 IncendiaryZones 一致（只往低處燒）；離開後 0.5 秒淡出。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientFireVignette {
    private static float level, target;

    private ClientFireVignette() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        LocalPlayer p = Minecraft.getInstance().player;
        target = 0;
        if (p != null && p.isAlive()) {
            for (FireFieldEntity f : p.level().getEntitiesOfClass(FireFieldEntity.class, new AABB(p.blockPosition()).inflate(FireFieldEntity.RADIUS + 2, 6, FireFieldEntity.RADIUS + 2))) {
                if (Math.hypot(p.getX() - f.getX(), p.getZ() - f.getZ()) <= FireFieldEntity.RADIUS
                    && p.getY() <= f.getY() + FireFieldEntity.MAX_RISE && p.getY() >= f.getY() - 3.0 && f.age() < FireFieldEntity.LIFE) { target = 1; break; }
            }
        }
        level += (target - level) * (target > level ? 0.5f : 0.25f);
        if (level < 0.01f) level = 0;
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        if (level <= 0.02f) return;
        GuiGraphics g = e.getGuiGraphics();
        int w = e.getWindow().getGuiScaledWidth(), h = e.getWindow().getGuiScaledHeight(), s = Math.max(24, h / 5);
        float pulse = 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 140.0);
        int layers = 12, step = Math.max(2, s / layers);
        for (int i = 0; i < layers; i++) {
            int a = (int) (150 * level * pulse * (1f - i / (float) layers) * (1f - i / (float) layers));
            int col = (a << 24) | 0xFF5A14, in = i * step, out = in + step;
            g.fill(in, in, w - in, out, col);
            g.fill(in, h - out, w - in, h - in, col);
            g.fill(in, out, out, h - out, col);
            g.fill(w - out, out, w - in, h - out, col);
        }
    }
}
