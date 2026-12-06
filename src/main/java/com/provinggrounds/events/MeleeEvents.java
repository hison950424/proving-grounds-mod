package com.provinggrounds.events;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: MeleeEvents.java
 * 目的: 確保所有近戰武器（物品標籤 provinggrounds:melee）不會附帶原版額外移動速度屬性加成。
 *   拿近戰武器時的移動速度統一由 BRMovement（設定 melee_speed_multiplier，預設原版 100%）與 MeleeDrawSpeed 決定。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class MeleeEvents {

    private MeleeEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onItemAttributes(ItemAttributeModifierEvent event) {
        if (event.getItemStack().is(GunCompat.MELEE)) event.removeAttribute(Attributes.MOVEMENT_SPEED);
    }
}
