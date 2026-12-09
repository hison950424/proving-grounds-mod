package com.provinggrounds.client;

import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;

/**
 * 檔案: PgRenderStateKeys.java
 * 目的: MC 26.3 RenderState 實體橋接鍵（只在客戶端）：
 *   由 PgClientCompat 註冊的 render state modifier 記錄實體 ID，供 ArmorHide / ItemInHandLayer / HumanoidArms / LivingRenderer Mixin 反查對應實體。
 */
public final class PgRenderStateKeys {
    public static final ContextKey<Integer> ENTITY_ID =
        new ContextKey<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "entity_id"));

    private PgRenderStateKeys() {}

    public static void attach(LivingEntity entity, LivingEntityRenderState state) {
        state.setRenderData(ENTITY_ID, entity.getId());
    }

    @Nullable
    public static LivingEntity resolve(LivingEntityRenderState state) {
        Integer id = state.getRenderData(ENTITY_ID);
        if (id == null) return null;
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        return level.getEntity(id) instanceof LivingEntity le ? le : null;
    }
}
