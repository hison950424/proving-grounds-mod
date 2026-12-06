package com.provinggrounds.special;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.fml.loading.FMLEnvironment;

import java.util.function.Consumer;

/**
 * 檔案: KnockbackShieldItem.java
 * 目的: 擊退盾穿戴後拿在主手的盾（計畫書 4 的 9 號）。耐久 500，擋下的傷害扣耐久。
 *   客戶端手臂姿勢與盾牌渲染委派給 special.client.KnockbackShieldClientExt，嚴格遵守雙端隔離。
 */
public class KnockbackShieldItem extends Item {

    public KnockbackShieldItem(Properties props) {
        super(props);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) { return false; }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            consumer.accept(com.provinggrounds.special.client.KnockbackShieldClientExt.create());
        }
    }
}
