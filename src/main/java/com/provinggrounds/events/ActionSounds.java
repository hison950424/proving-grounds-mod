package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.config.PGConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ActionSounds.java
 * 目的: 讓旁邊的人聽得到「使用醫療用品」與「投擲物預備」。原模組的這些聲音綁在自己第一人稱的動畫上，別人聽不到，
 *   所以由伺服器在使用者位置播放（不播給使用者本人，他聽原本的就好）。距離可調（設定 [battle_royale.action_sounds]，0 = 關閉）。
 *   醫療品：開始時播一次，使用中每秒再播一次；投擲物：開始預備（拿出拉插銷）時播一次。執行者：伺服器。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class ActionSounds {

    private ActionSounds() {}

    private static boolean isMedical(ItemStack s) {
        return !s.isEmpty() && s.getItem().getClass().getName().equals("me.xjqsh.lrtactical.item.ConsumableItem");
    }

    private static boolean isThrowable(ItemStack s) {
        return !s.isEmpty() && s.getItem().getClass().getName().equals("me.xjqsh.lrtactical.item.ThrowableItem");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onStart(LivingEntityUseItemEvent.Start event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p)) return;
        if (isMedical(event.getItem())) {
            play(p, SoundEvents.ARMOR_EQUIP_LEATHER, PGConfig.SERVER.medicalSoundRange.get(), 1.0f);
        } else if (isThrowable(event.getItem())) {
            play(p, SoundEvents.TRIPWIRE_CLICK_ON, PGConfig.SERVER.throwableSoundRange.get(), 1.4f);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTick(LivingEntityUseItemEvent.Tick event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || !isMedical(event.getItem())) return;
        int used = p.getTicksUsingItem();
        if (used > 0 && used % 20 == 0) play(p, SoundEvents.WOOL_PLACE, PGConfig.SERVER.medicalSoundRange.get(), 0.9f);
    }

    /** 固定距離的聲音：range 格內聽得到，越遠越小聲。 */
    private static void play(ServerPlayer p, SoundEvent base, double range, float pitch) {
        if (range <= 0 || p.isSpectator()) return;
        ResourceLocation id = base.getLocation();
        p.level().playSound(p, p.getX(), p.getY(), p.getZ(), SoundEvent.createFixedRangeEvent(id, (float) range),
            SoundSource.PLAYERS, 1.0f, pitch);
    }
}
