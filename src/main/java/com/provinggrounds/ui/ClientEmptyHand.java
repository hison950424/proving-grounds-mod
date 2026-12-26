package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: ClientEmptyHand.java（只在客戶端，計畫書 48）
 * 目的: 主手是空的時候，第一人稱手臂改用固定肩點畫法（{@link ShoulderArm}）：待機、走路、跑步前後擺、揮拳都是繞肩旋轉。
 *   優先權低：身法收手、手榴彈、道具預覽等別的處理已經取消事件時不會跑到這裡；手上有東西（含 TACZ 槍、lrtactical 物品）完全不動。
 *   只畫主手；副手有東西時由原版照常畫。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientEmptyHand {
    private ClientEmptyHand() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || event.getHand() != InteractionHand.MAIN_HAND || mc.options.getCameraType() != CameraType.FIRST_PERSON) return;
        if (!p.getMainHandItem().isEmpty() || p.isInvisible() || p.isSpectator() || p.isUsingItem() || p.isScoping()) return;
        if (com.provinggrounds.core.WallClimb.isClientClimbing(p.getId())) return;
        event.setCanceled(true);
        float pt = event.getPartialTick();
        boolean right = p.getMainArm() == HumanoidArm.RIGHT;
        float f = right ? 1f : -1f;
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        boolean bob = mc.options.bobView().get() && !com.provinggrounds.special.ActionLock.lagged(p);
        if (bob) ShoulderArm.cancelBob(ps, p, pt); // 原版整體晃動只在手上抵銷，改用繞肩擺動
        // 走路／跑步：手臂繞肩前後擺（跑步幅度與頻率加大）
        float amp = Mth.clamp(Mth.lerp(pt, p.oBob, p.bob) / 0.1f, 0f, 1f) * (p.isSprinting() ? 1.7f : 1f);
        float w = p.walkDist - p.walkDistO;
        float phase = -(p.walkDist + w * pt) * (float) Math.PI * (p.isSprinting() ? 1.3f : 1f);
        float swingPitch = amp * 6f * Mth.sin(phase);          // 前後擺
        float swingRoll = amp * 2.5f * Mth.cos(phase * 0.5f);   // 微微內外
        // 揮拳：繞肩往前甩再收回
        float atk = p.swingingArm == InteractionHand.MAIN_HAND ? p.getAttackAnim(pt) : 0f;
        float punchPitch = -70f * Mth.sin(atk * (float) Math.PI), punchRoll = f * -18f * Mth.sin(Mth.sqrt(atk) * (float) Math.PI);
        // 待機位置＝原版位置（placement 0.64, -0.6, -0.72），以肩為支點加上述旋轉
        ShoulderArm.draw(ps, event.getMultiBufferSource(), event.getPackedLight(), p, right,
            f * 0.64f, -0.6f, -0.72f, swingPitch + punchPitch, f * swingRoll + punchRoll);
        ps.popPose();
    }
}
