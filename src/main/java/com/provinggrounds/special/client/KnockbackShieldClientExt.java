package com.provinggrounds.special.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/**
 * 檔案: KnockbackShieldClientExt.java
 * 目的: 擊退盾客戶端專屬渲染擴展（自 KnockbackShieldItem 分離，避免專用伺服器載入客戶端渲染類別）。
 *   持盾外觀透過 assets/provinggrounds/items/knockback_shield_held.json + ShieldItemRenderer (SpecialModelRenderer) 渲染。
 */
public final class KnockbackShieldClientExt {

    private KnockbackShieldClientExt() {}

    public static IClientItemExtensions create() {
        return new IClientItemExtensions() {
            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                return HumanoidModel.ArmPose.BLOCK;
            }
        };
    }
}
