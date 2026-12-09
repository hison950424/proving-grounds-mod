package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.client.PgRenderStateKeys;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.special.client.SpecialPreviewClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ItemInHandLayerMixin.java
 * 目的:
 *   1. 第三人稱攀爬期間隱藏雙手所持物品（與第一人稱收起動作一致）；
 *   2. AX-03：第三人稱特殊道具預瞄期間，為主手換上實際拿著的特殊道具模型（只在客戶端）。
 */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerMixin<S extends ArmedEntityRenderState> {

    @Unique
    private static final ThreadLocal<ItemStackRenderState> provinggrounds$previewState =
        ThreadLocal.withInitial(ItemStackRenderState::new);

    @ModifyVariable(
        method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private ItemStackRenderState provinggrounds$swapSpecialPreviewItem(ItemStackRenderState itemState, S state,
                                                                       ItemStackRenderState origState, ItemStack stack,
                                                                       HumanoidArm arm) {
        if (PgRenderStateKeys.resolve(state) instanceof Player p && arm == p.getMainArm()) {
            ItemStack preview = SpecialPreviewClient.remotePreviewStack(p.getId());
            if (!preview.isEmpty()) {
                ItemStackRenderState replacement = provinggrounds$previewState.get();
                replacement.clear();
                ItemDisplayContext ctx = arm == HumanoidArm.RIGHT
                    ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                    : ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
                Minecraft.getInstance().getItemModelResolver().updateForLiving(replacement, preview, ctx, p);
                return replacement;
            }
        }
        return itemState;
    }

    @Inject(
        method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
        at = @At("HEAD"), cancellable = true)
    private void provinggrounds$hideWhileClimbing(S state, ItemStackRenderState item, ItemStack stack,
                                                  HumanoidArm arm, PoseStack poseStack, SubmitNodeCollector collector,
                                                  int light, CallbackInfo ci) {
        // 收槍過半才從手上消失
        if (PgRenderStateKeys.resolve(state) instanceof Player p
                && com.provinggrounds.core.Hitbox.handsStowedForManeuver(p, 0.0f) && WallClimb.maneuverBlend(p, 0.0f) >= 0.5f) {
            ci.cancel();
        }
    }
}
