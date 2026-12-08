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
            if (e.getDeltaMovement().horizontalDistanceSqr() < 0.002) continue;
            RandomSource random = mc.level.getRandom();
            mc.level.addAlwaysVisibleParticle(ParticleTypes.SMOKE, true,
                e.getX() + random.triangle(0, 0.12),
                e.getY() + 0.12,
                e.getZ() + random.triangle(0, 0.12), 0, 0.0, 0);
        }
    }
}
