package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.SmokeTweaks;
import com.provinggrounds.item.PgThrowableEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 檔案: ClientSmoke.java
 * 目的: 飛行中原生煙幕彈的濃煙提示粒子（只在客戶端）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSmoke {

    private ClientSmoke() {}

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused() || SmokeTweaks.extraRadius() <= 0) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!PgThrowableEntity.isSmokeProjectile(e)) continue;
            RandomSource random = mc.level.getRandom();
            double spread = 1.2 + SmokeTweaks.extraRadius() * 0.25;
            for (int i = 0; i < 4; i++) {
                mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true,
                    e.getX() + random.triangle(0, spread),
                    e.getY() + 0.25 + random.nextDouble() * 1.2,
                    e.getZ() + random.triangle(0, spread), 0, 0.01, 0);
            }
        }
    }
}
