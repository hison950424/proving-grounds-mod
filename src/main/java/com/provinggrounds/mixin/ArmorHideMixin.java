package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.client.ClientArmorState;
import com.provinggrounds.special.SpecialHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ArmorHideMixin.java
 * 目的: 敵我不分（計畫書 9，只在客戶端）：變成史蒂夫時不畫身上的防具；
 *   四部位護盾歸零時隱藏該破碎部位模型，回復大於 0 即重新顯現（renderArmorPiece = m_117118_）。
 */
@Mixin(HumanoidArmorLayer.class)
public abstract class ArmorHideMixin {

    @Inject(method = { "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
                       "m_6494_" }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$hideDisguisedArmor(PoseStack pose, MultiBufferSource buf, int light, LivingEntity entity,
                                                   float a, float b, float c, float d, float e, float f, CallbackInfo ci) {
        if (SpecialHooks.showAsSteve(Minecraft.getInstance().player, entity)) ci.cancel();
    }

    @Inject(method = {
        "renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;)V",
        "m_117118_(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;)V"
    }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$hideBrokenArmorPiece(PoseStack pose, MultiBufferSource buf, LivingEntity entity,
                                                     EquipmentSlot slot, int light, HumanoidModel<?> model, CallbackInfo ci) {
        if (ClientArmorState.isSlotBroken(entity, slot)) ci.cancel();
    }
}
