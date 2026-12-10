package com.provinggrounds.mixin;

import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 檔案: FirstPersonHandsAccessor.java
 * 目的: 收槍過渡切格的「首幀原子級重置」：切格同一瞬間把原版第一人稱的可見物品換成新物品，
 *   並把 mainHandHeight 與上一 tick 的 oMainHandHeight 一起鎖 0（equipProgress／prevEquipProgress 都在正下方起手點）。
 *   原版 itemUsed 只歸零 mainHandHeight，插值時第一幀會從舊高度閃一下。
 */
@Mixin(FirstPersonHandsAndItems.class)
public interface FirstPersonHandsAccessor {
    @Accessor("mainHandItem")
    void pg$setMainHandItem(ItemStack stack);

    @Accessor("mainHandHeight")
    void pg$setMainHandHeight(float height);

    @Accessor("oMainHandHeight")
    void pg$setOMainHandHeight(float height);
}
