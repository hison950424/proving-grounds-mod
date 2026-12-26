package com.provinggrounds.ui;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.SmokeTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 檔案: ClientSmoke.java
 * 目的: 煙幕彈半徑加大的部分（只在客戶端）：冒煙中的煙幕彈外圍多補一圈同樣的煙霧粒子。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientSmoke {

    private ClientSmoke() {}

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null || mc.isPaused() || SmokeTweaks.extraRadius() <= 0) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!SmokeTweaks.isLrtSmoke(e) || e.tickCount < SmokeTweaks.RELEASE_TICK) continue;
            var type = ForgeRegistries.PARTICLE_TYPES.getValue(new ResourceLocation("lrtactical", "smoke_cloud"));
            if (!(type instanceof ParticleOptions options)) return;
            RandomSource random = mc.level.random;
            double spread = 5.5 + SmokeTweaks.extraRadius(), height = 4.5 + SmokeTweaks.extraRadius();
            for (int i = 0; i < 12; i++) {
                mc.level.addParticle(options, true, e.getX() + random.triangle(0, spread), e.getY() + random.triangle(0, height),
                    e.getZ() + random.triangle(0, spread), 0, 0, 0);
            }
        }
    }
}
