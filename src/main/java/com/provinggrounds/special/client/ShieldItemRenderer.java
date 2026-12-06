package com.provinggrounds.special.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.object.equipment.ShieldModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.resources.Identifier;
import org.joml.Vector3fc;

import java.util.function.Consumer;

/**
 * 檔案: ShieldItemRenderer.java
 * 目的: 擊退盾的外觀（只在客戶端）：以 MC 26.3 SpecialModelRenderer 直接繪製原版無旗幟盾牌模型，
 *   搭配 assets/provinggrounds/items/knockback_shield_held.json 繼承原版持盾視角變換。
 */
public final class ShieldItemRenderer implements NoDataSpecialModelRenderer {

    public static final Identifier ID = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "knockback_shield");
    private final ShieldSpecialRenderer delegate;

    public ShieldItemRenderer(SpriteGetter sprites, ShieldModel model) {
        this.delegate = new ShieldSpecialRenderer(sprites, model);
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector submitNodeCollector,
                       int lightCoords, int overlayCoords, boolean hasFoil, int outlineColor) {
        this.delegate.submit(DataComponentMap.EMPTY, poseStack, submitNodeCollector, lightCoords, overlayCoords, hasFoil, outlineColor);
    }

    @Override
    public void getExtents(Consumer<Vector3fc> output) {
        this.delegate.getExtents(output);
    }

    public record Unbaked() implements NoDataSpecialModelRenderer.Unbaked {
        public static final ShieldItemRenderer.Unbaked INSTANCE = new ShieldItemRenderer.Unbaked();
        public static final MapCodec<ShieldItemRenderer.Unbaked> MAP_CODEC = MapCodec.unit(INSTANCE);

        @Override
        public MapCodec<ShieldItemRenderer.Unbaked> type() {
            return MAP_CODEC;
        }

        @Override
        public ShieldItemRenderer bake(SpecialModelRenderer.BakingContext context) {
            return new ShieldItemRenderer(context.sprites(), new ShieldModel(context.entityModelSet().bakeLayer(ModelLayers.SHIELD)));
        }
    }
}
