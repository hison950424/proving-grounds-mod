package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.provinggrounds.block.ElevatorButtonBlock;
import com.provinggrounds.block.ElevatorButtonBlockEntity;
import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.LiftMath;
import com.provinggrounds.lift.Lifts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** 呼叫按鈕上的燈號與電梯目前樓層（第 28 批）：這一層有人叫車就亮黃燈，電梯停在這一層亮綠燈。 */
public final class ElevatorButtonRenderer implements BlockEntityRenderer<ElevatorButtonBlockEntity> {

    public ElevatorButtonRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public int getViewDistance() { return 24; }

    @Override
    public void render(ElevatorButtonBlockEntity be, float partial, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        if (be.getLevel() == null) return;
        Lift l = be.lift() == null ? null : Lifts.byMaster(be.getLevel(), be.lift());
        int stop = LiftMath.stopOfButton(be.getBlockPos().getY());
        int lamp = l == null ? 0xFF802020 : l.lit(stop) ? 0xFFFFC020 : !l.moving() && l.surface() == stop ? 0xFF50FF70 : 0xFF405058;
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(-be.getBlockState().getValue(ElevatorButtonBlock.FACING).toYRot()));
        ps.translate(0, 0.735, -0.371); // 按鈕面朝 +z，板子在 z=-0.5～-0.375
        LiftRenderer.text(Minecraft.getInstance().font, ps, buf, l == null ? "--" : ClientLift.floorText(l), 0.016f, 0xFF7CF0FF);
        ps.translate(0, -0.29, 0.032);
        LiftRenderer.text(Minecraft.getInstance().font, ps, buf, "●", 0.026f, lamp);
        ps.popPose();
    }
}
