package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.special.client.SpecialPreviewClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ItemInHandLayerMixin.java
 * 目的: 第三人稱攀爬、窺探、滑牆與持槍飛撲期間隱藏雙手所持物品（含槍械、近戰刀械與補品），
 *   與第一人稱「先收起物品騰出雙手再爬上」的演出一致（只在客戶端）。
 *   拿起特殊道具的人，主手改畫那件道具。
 */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerMixin {

    /** 手上拿著特殊道具的人：主手改畫特殊道具。 */
    @ModifyVariable(method = {
        "renderArmWithItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        "m_117184_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"
    }, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private ItemStack provinggrounds$showHeldSpecial(ItemStack stack, LivingEntity entity, ItemStack original,
                                                     ItemDisplayContext ctx, HumanoidArm arm) {
        if (!(entity instanceof Player p) || arm != p.getMainArm()) return stack;
        ItemStack special = SpecialPreviewClient.heldStack(p);
        return special.isEmpty() ? stack : special;
    }

    @Inject(method = {
        "renderArmWithItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        "m_117184_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"
    }, at = @At("HEAD"), cancellable = true, remap = false)
    private void provinggrounds$hideWhileClimbing(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx,
                                                  HumanoidArm arm, PoseStack poseStack, MultiBufferSource buf,
                                                  int light, CallbackInfo ci) {
        if (entity instanceof Player p && com.provinggrounds.core.Hitbox.handsStowedForManeuver(p, 0.0f)
                && WallClimb.maneuverBlend(p, 0.0f) >= 0.5f) { // 手臂過渡到一半才藏起槍
            ci.cancel();
        }
    }
}
