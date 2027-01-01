package com.provinggrounds.compat;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.core.EquipLock;
import com.provinggrounds.item.GrenadeItem;
import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.api.client.animation.Animations;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.animation.statemachine.LuaStateMachineFactory;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.animation.bedrock.BedrockAnimationFile;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.BedrockVersion;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.luaj.vm2.LuaTable;

/**
 * 檔案: PgGrenadeRenderer.java（只在客戶端，計畫書 50）
 * 目的: 自製手榴彈的第一人稱渲染，直接用 TaCZ 的動畫引擎（和槍同一套流程）：
 *   TaCZ 的 FirstPersonRenderEvent 看到物品的自訂渲染器是 AnimateGeoItemRenderer 就接手，
 *   從槍切到手榴彈時由 TaCZ 先播完槍的收起動畫，再初始化這個渲染器播取出（getPutAwayTime 決定收起多久）。
 *   資產放 assets/provinggrounds（含 gunpack_info.json，TaCZ 會從模組 jar 載入）。TaCZ 升版出問題時要重新相容。
 */
public class PgGrenadeRenderer extends AnimateGeoItemRenderer<BedrockAnimatedModel, PgGrenadeContext> {
    final ResourceLocation MODEL;
    final ResourceLocation ANIMATION;
    final ResourceLocation SCRIPT;
    final ResourceLocation TEXTURE;
    private final java.util.function.Function<ItemStack, ResourceLocation> textureFn;
    private final long putAwayMs;

    PgGrenadeRenderer(String asset) {
        this(new ResourceLocation(ProvingGroundsMod.MOD_ID, "throwable/" + asset + "_geo"),
            new ResourceLocation(ProvingGroundsMod.MOD_ID, "textures/item/" + asset + ".png"),
            new ResourceLocation(ProvingGroundsMod.MOD_ID, "throwable/frag_grenade"),
            new ResourceLocation(ProvingGroundsMod.MOD_ID, "frag_grenade_state_machine"), null, EquipLock.GRENADE_PUT * 50L);
    }

    /** 通用版（0.84.0）：電池等非手榴彈物品共用同一個渲染器類別，只換模型、動畫、腳本與貼圖。 */
    PgGrenadeRenderer(ResourceLocation model, ResourceLocation texture, ResourceLocation animation, ResourceLocation script,
                      java.util.function.Function<ItemStack, ResourceLocation> textureFn, long putAwayMs) {
        MODEL = model; TEXTURE = texture; ANIMATION = animation; SCRIPT = script; this.textureFn = textureFn; this.putAwayMs = putAwayMs;
    }

    private BedrockModelPOJO builtFrom;
    private BedrockAnimatedModel builtModel;
    private LuaAnimationStateMachine<PgGrenadeContext> builtMachine;

    /** 資產載入好且能組出模型與狀態機才回 true（否則不要接手，維持原本的手榴彈畫面）。 */
    boolean ensureBuilt() {
        try {
            BedrockModelPOJO pojo = ClientAssetsManager.INSTANCE.getBedrockModelPOJO(MODEL);
            BedrockAnimationFile anim = ClientAssetsManager.INSTANCE.getBedrockAnimations(ANIMATION);
            LuaTable script = ClientAssetsManager.INSTANCE.getScript(SCRIPT);
            if (pojo == null || anim == null || script == null) return false;
            if (pojo == builtFrom && builtModel != null) return true;
            BedrockVersion ver = BedrockVersion.isLegacyVersion(pojo) ? BedrockVersion.LEGACY : BedrockVersion.NEW;
            BedrockAnimatedModel model = new HandModel(pojo, ver);
            AnimationController controller = Animations.createControllerFromBedrock(anim, model);
            LuaAnimationStateMachine<PgGrenadeContext> machine = new LuaStateMachineFactory<PgGrenadeContext>()
                .setController(controller).setLuaScripts(script).build();
            builtFrom = pojo; builtModel = model; builtMachine = machine;
            this.model = model; this.stateMachine = machine;
            return true;
        } catch (Throwable t) {
            ProvingGroundsMod.LOGGER.warn("手榴彈 TaCZ 動畫初始化失敗，改用內建畫面：{}", t.toString());
            return false;
        }
    }

    /** 讓 lefthand_pos／righthand_pos 兩個節點畫出玩家的手臂（TaCZ 的標準做法）。 */
    private static final class HandModel extends BedrockAnimatedModel {
        HandModel(BedrockModelPOJO pojo, BedrockVersion ver) {
            super(pojo, ver);
            setFunctionalRenderer("lefthand_pos", part -> new com.tacz.guns.client.model.functional.LeftHandRender(this));
            setFunctionalRenderer("righthand_pos", part -> new com.tacz.guns.client.model.functional.RightHandRender(this));
        }
    }

    @Override public PgGrenadeContext initContext(ItemStack stack, Player player, float pt) {
        PgGrenadeContext ctx = new PgGrenadeContext();
        updateContext(ctx, stack, player, pt);
        return ctx;
    }

    @Override public void updateContext(PgGrenadeContext ctx, ItemStack stack, Player player, float pt) {
        boolean using = player.isUsingItem() && player.getUseItem().getItem() == stack.getItem();
        boolean rope = stack.getItem() instanceof com.provinggrounds.item.RopeLadderItem; // 戰術拋繩梯：沒有插銷，預備時間 0
        int prepare = stack.getItem() instanceof GrenadeItem g ? g.prepareTicks() : rope ? 0 : 16;
        ctx.set(using, using ? player.getTicksUsingItem() : 0, prepare, stack.getCount(), com.provinggrounds.ui.ClientGrenadeMode.low());
        if (using && !rope && !(stack.getItem() instanceof GrenadeItem)) {
            int total = Math.max(1, stack.getUseDuration());
            ctx.setProgress(Math.min(1f, (player.getTicksUsingItem() + pt) / total));
        } else ctx.setProgress(0f);
        ctx.setSprinting(player.isSprinting());
        ctx.setMotion(player, pt);
        ctx.setPartialTicks(pt);
    }

    @Override public BedrockAnimatedModel getModel(ItemStack stack) { return builtModel; }
    @Override public LuaAnimationStateMachine<PgGrenadeContext> getStateMachine(ItemStack stack) { return builtMachine; }
    @Override public ResourceLocation getTextureLocation(ItemStack stack) { return textureFn != null ? textureFn.apply(stack) : TEXTURE; }
    /** 收起時間（毫秒）：和伺服器的 EquipLock 同一個數字。 */
    @Override public long getPutAwayTime(ItemStack stack) { return putAwayMs; }
}
