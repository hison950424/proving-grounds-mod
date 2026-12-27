package com.provinggrounds.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.compat.GunClass;
import com.provinggrounds.compat.GunCompat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 檔案: ItemEntityScaleMixin.java（只在客戶端）
 * 目的: 地上掉落物大小統一（0.70.10）：槍、配件、近戰的模型比一般物品大很多，掉在地上時縮小到跟其他物品差不多。
 *   在 ItemEntityRenderer.render 前後各推入與取出縮放（m_7392_）。
 */
@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityScaleMixin {

    private static final String SIG = "(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Inject(method = { "render" + SIG, "m_7392_" + SIG }, at = @At("HEAD"), remap = false)
    private void provinggrounds$scaleIn(ItemEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light, CallbackInfo ci) {
        pose.pushPose();
        float s = com.provinggrounds.ui.ClientGroundItems.foreignCard(e.getItem()) ? 0.0001f : scaleOf(e.getItem()); // 敵隊復活牌不顯示
        if (s != 1f) pose.scale(s, s, s);
    }

    @Inject(method = { "render" + SIG, "m_7392_" + SIG }, at = @At("RETURN"), remap = false)
    private void provinggrounds$scaleOut(ItemEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light, CallbackInfo ci) {
        pose.popPose();
    }

    private static float scaleOf(ItemStack st) {
        if (GunCompat.classify(st) != GunClass.NONE) return 0.5f;
        if (GunCompat.isAttachment(st)) return 0.6f;
        if (st.is(GunCompat.MELEE)) return 0.6f;
        // 0.71.6：背包、護甲、降落傘、擊退盾等偏大的模型縮到目前大小的 35%
        var item = st.getItem();
        if (item instanceof com.provinggrounds.item.BackpackItem || item instanceof net.minecraft.world.item.ArmorItem
            || com.provinggrounds.item.ParachuteItem.is(st) || st.is(com.provinggrounds.special.SpecialRegistry.SHIELD_HELD.get())) return 0.35f;
        return 1f;
    }
}
