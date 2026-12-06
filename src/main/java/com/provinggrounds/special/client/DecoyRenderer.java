package com.provinggrounds.special.client;

import com.provinggrounds.special.entity.DecoyEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.UUID;

/**
 * 檔案: DecoyRenderer.java
 * 目的: 殘影分身的外觀（只在客戶端）：用玩家模型，皮膚取自使用者（伺服器同步的 OWNER），
 *   並畫出複製來的護甲與手持物，名條顯示使用者的名字（跟真的玩家一樣）。
 */
public class DecoyRenderer extends LivingEntityRenderer<DecoyEntity, AvatarRenderState, PlayerModel> {

    private final ItemModelResolver itemModelResolver;

    public DecoyRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
        this.itemModelResolver = ctx.getItemModelResolver();
        addLayer(new HumanoidArmorLayer<>(this,
            ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, ctx.getModelSet(), part -> new PlayerModel(part, false)),
            ctx.getEquipmentRenderer()));
        addLayer(new ItemInHandLayer<>(this));
    }

    @Override
    public AvatarRenderState createRenderState() {
        return new AvatarRenderState();
    }

    @Override
    public void extractRenderState(DecoyEntity e, AvatarRenderState state, float partialTicks) {
        super.extractRenderState(e, state, partialTicks);
        HumanoidMobRenderer.extractHumanoidRenderState(e, state, partialTicks, this.itemModelResolver);
        UUID id = e.owner();
        PlayerSkin skin = null;
        if (id != null) {
            ClientPacketListener conn = Minecraft.getInstance().getConnection();
            PlayerInfo info = conn == null ? null : conn.getPlayerInfo(id);
            skin = info != null ? info.getSkin() : DefaultPlayerSkin.get(id);
        }
        state.skin = skin != null ? skin : DefaultPlayerSkin.getDefaultSkin();
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState state) {
        return state.skin.body().texturePath();
    }

    @Override
    protected boolean shouldShowName(DecoyEntity e, double distanceToCameraSq) {
        return false; // 分身一律不顯示頭頂 ID
    }
}
