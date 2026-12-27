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
        float[] fit = fitOf(e.getItem(), s);
        float g;
        try { g = com.provinggrounds.config.PGClientConfig.CLIENT.groundItemScale.get().floatValue(); } catch (RuntimeException ex) { g = 0.5f; }
        if (fit != null) { s *= fit[0]; if (fit[1] > 0f) pose.translate(0.0, fit[1] * g, 0.0); } // 墊高也跟著整體倍率縮，貼地不穿模
        s *= g; // 先墊高再縮放：以腳下地面為中心縮，整個物品都在地面之上
        if (s != 1f) pose.scale(s, s, s);
    }

    @Inject(method = { "render" + SIG, "m_7392_" + SIG }, at = @At("RETURN"), remap = false)
    private void provinggrounds$scaleOut(ItemEntity e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light, CallbackInfo ci) {
        pose.popPose();
    }

    private static final java.util.Map<net.minecraft.world.item.Item, float[]> FIT = new java.util.HashMap<>();
    private static final float[] NONE = new float[] { 1f, 0f };
    /** 0.89.4：掉落物依模型實際包圍盒決定縮放與墊高：水平最大邊長超過 0.35 格就縮到 0.35、底面不可低於地面（原本沒有 display 的方塊模型會 1 倍大並有一半陷進地下）。 */
    private static float[] fitOf(ItemStack st, float baseScale) {
        if (baseScale != 1f) return null; // 槍、配件、護甲等已有專用縮放
        net.minecraft.world.item.Item it = st.getItem();
        float[] r = FIT.get(it);
        if (r == null) {
            r = NONE;
            try {
                var mc = net.minecraft.client.Minecraft.getInstance();
                var model = mc.getItemRenderer().getModel(st, mc.level, null, 0);
                if (model != null && !model.isCustomRenderer()) {
                    var rnd = net.minecraft.util.RandomSource.create(42L);
                    float minX = 9, minY = 9, minZ = 9, maxX = -9, maxY = -9, maxZ = -9; boolean any = false;
                    java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> qs = new java.util.ArrayList<>(model.getQuads(null, null, rnd));
                    for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) qs.addAll(model.getQuads(null, d, rnd));
                    for (var q : qs) {
                        int[] v = q.getVertices();
                        for (int i = 0; i + 2 < v.length; i += 8) {
                            float x = Float.intBitsToFloat(v[i]), y = Float.intBitsToFloat(v[i + 1]), z = Float.intBitsToFloat(v[i + 2]);
                            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
                            minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z); any = true;
                        }
                    }
                    if (any) {
                        var g = model.getTransforms().ground;
                        float sx = g.scale.x(), sy = g.scale.y(), sz = g.scale.z();
                        float ext = Math.max((maxX - minX) * sx, (maxZ - minZ) * sz);
                        float k = ext > 0.35f ? 0.35f / ext : 1f;
                        // 世界座標底面（相對掉落物腳下）：渲染器先抬 0.25*sy，ground 平移，再以 (p-0.5)*scale 展開
                        float minWorld = 0.25f * sy + g.translation.y() + (minY - 0.5f) * sy;
                        float lift = minWorld < 0f ? -minWorld * k + 0.01f : 0f;
                        r = new float[] { k, lift };
                    }
                }
            } catch (RuntimeException ex) { r = NONE; }
            FIT.put(it, r);
        }
        return r == NONE ? null : r;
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
