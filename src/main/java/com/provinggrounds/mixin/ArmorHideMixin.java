package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.client.ClientArmorState;
import com.provinggrounds.client.PgRenderStateKeys;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ArmorHideMixin.java
 * 目的: 敵我不分（計畫書 9，只在客戶端）：變成史蒂夫時不畫身上的防具；
 *   四部位護盾歸零時隱藏該破碎部位模型，回復大於 0 即重新顯現。
 */
@Mixin(HumanoidArmorLayer.class)
public abstract class ArmorHideMixin<S extends HumanoidRenderState> {

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
            at = @At("HEAD"), cancellable = true)
    private void provinggrounds$hideDisguisedArmor(PoseStack pose, SubmitNodeCollector collector, int light,
                                                   S state, float yRot, float xRot, CallbackInfo ci) {
        LivingEntity entity = PgRenderStateKeys.resolve(state);
        if (entity != null && SpecialHooks.showAsSteve(Minecraft.getInstance().player, entity)) ci.cancel();
    }

    @Inject(method = "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void provinggrounds$hideBrokenArmorPiece(PoseStack pose, SubmitNodeCollector collector, ItemStack stack,
                                                     EquipmentSlot slot, int light, S state, CallbackInfo ci) {
        LivingEntity entity = PgRenderStateKeys.resolve(state);
        if (entity != null && ClientArmorState.isSlotBroken(entity, slot)) ci.cancel();
    }
}
