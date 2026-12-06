package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 檔案: ParachuteRenderer.java
 * 目的: 畫出打開的降落傘（只在客戶端）。誰在伺服器送來的「開傘中」清單裡（ChuteSyncPacket；計畫書 6 D4 起不再用降落傘物品），
 *   就在他頭上畫傘衣模型（models/item/parachute_canopy.json，放大 3 倍，跟著身體方向轉、輕微擺動）。
 *   別人：在畫人物之後畫（RenderPlayerEvent）。
 *   自己第一人稱：原版不畫自己的身體，所以另外在世界裡畫，抬頭就看得到傘衣。
 *     第一人稱用沒有傘繩的模型（items/parachute_canopy_fp.json）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ParachuteRenderer {

    private static final float SCALE = 3.0f;
    /** 第一人稱用的傘衣模型定義 ID（沒有傘繩）。 */
    public static final Identifier FP_MODEL = Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "parachute_canopy_fp");
    private static ItemStack canopyFp = ItemStack.EMPTY;

    private ParachuteRenderer() {}

    private static ItemStack canopyFp() {
        if (canopyFp.isEmpty()) {
            canopyFp = new ItemStack(PGBlocks.PARACHUTE_CANOPY.get());
            canopyFp.set(DataComponents.ITEM_MODEL, FP_MODEL);
        }
        return canopyFp;
    }

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Post<?> event) {
        var st = event.getRenderState();
        ItemStackRenderState itemState = st.getRenderData(PgClientCompat.PARACHUTE_CANOPY_KEY);
        if (itemState == null) return;
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        applyCanopyTransform(ps, st.bodyRot, st.ageInTicks);
        itemState.submit(ps, event.getSubmitNodeCollector(), st.lightCoords, OverlayTexture.NO_OVERLAY, st.outlineColor);
        ps.popPose();
    }

    /** 自己第一人稱時也畫（抬頭可以看到）。 */
    @SubscribeEvent
    public static void onRenderLevel(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || !mc.options.getCameraType().isFirstPerson()
                || !com.provinggrounds.network.ChuteSyncPacket.isOpen(p.getId())
                || p.isInvisible()
                || ClientSkydive.isLocallyLanded(p)) return;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 cam = event.getLevelRenderState().cameraRenderState.pos;
        double x = Mth.lerp(pt, p.xo, p.getX()), y = Mth.lerp(pt, p.yo, p.getY()), z = Mth.lerp(pt, p.zo, p.getZ());
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(x - cam.x, y - cam.y, z - cam.z);
        applyCanopyTransform(ps, Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot), p.tickCount + pt);
        PgClientCompat.submitLivingItem(canopyFp(), ItemDisplayContext.FIXED, p, ps, event.getSubmitNodeCollector(), LightCoordsUtil.FULL_BRIGHT);
        ps.popPose();
    }

    /** 從玩家腳底的座標系開始：移到肩膀上方、轉成身體方向、擺動、放大，畫傘衣。 */
    private static void applyCanopyTransform(PoseStack ps, float bodyYaw, float age) {
        ps.translate(0, 1.45, 0); // 肩膀
        ps.rotate(Axis.YP.rotationDegrees(-bodyYaw));
        ps.rotate(Axis.ZP.rotationDegrees(Mth.sin(age * 0.08f) * 3f)); // 左右輕微擺動
        ps.rotate(Axis.XP.rotationDegrees(6f)); // 稍微往前傾（往前飄）
        ps.scale(SCALE, SCALE, SCALE);
        ps.translate(0, 0.5, 0); // 模型的底部（傘繩收攏處）對齊肩膀
    }
}
