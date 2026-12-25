package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: GrenadeSoundFix.java
 * 目的: Suffuse 槍包的「24型 柄式手榴彈」「24型 集束手榴彈」爆炸沒有聲音（槍包把爆炸聲寫成不存在的 testpack:…）。
 *   伺服器在爆炸開始時，直接在爆炸位置播放跟 M67 一樣的爆炸聲。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class GrenadeSoundFix {

    private static final SoundEvent M67_EXPLODE =
        SoundEvent.createVariableRangeEvent(new ResourceLocation("lrtactical", "entity.grenade.m67.explode"));

    private GrenadeSoundFix() {}

    @SubscribeEvent
    public static void onExplosionStart(ExplosionEvent.Start event) {
        if (event.getLevel().isClientSide) return;
        Entity src = event.getExplosion().getDirectSourceEntity();
        if (src == null || !src.getClass().getName().startsWith("me.xjqsh.lrtactical.")) return;
        String id;
        try {
            if (!(src.getClass().getMethod("getItem").invoke(src) instanceof ItemStack stack) || !stack.hasTag()) return;
            id = stack.getTag().getString("ThrowableId");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return;
        }
        if (!id.equals("suffuse:m24") && !id.equals("suffuse:m24_cluster")) return;
        Vec3 c = event.getExplosion().getPosition();
        event.getLevel().playSound(null, c.x, c.y, c.z, M67_EXPLODE, SoundSource.PLAYERS, 4f, 1f);
    }
}
