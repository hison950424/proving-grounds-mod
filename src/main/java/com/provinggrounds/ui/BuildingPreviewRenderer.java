package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.admin.AdminTools;
import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCanvas;
import com.provinggrounds.admin.build.BuildingCatalog;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.item.AdminToolItem;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/**
 * 檔案: BuildingPreviewRenderer.java
 * 目的: 管理員手持「建築生成工具」且已選定款式時，在世界中繪製 3D 佔地預覽框（只在客戶端）：
 *   - 青色線框顯示建築完整的寬 × 深 × 高範圍。
 *   - 金色前端亮線標示正門朝向位置，放置前即可精準對齊道路與空地。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class BuildingPreviewRenderer {

    private static final int CYAN_RGB = 0x4DD9FF;
    private static final int GOLD_RGB = 0xF2D140;

    private BuildingPreviewRenderer() {}

    @SubscribeEvent
    public static void onRender(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || mc.level == null || !AdminTools.allowed(p)) return;
        BuildingBlueprint bp = heldBlueprint(p);
        if (bp == null) return;

        BlockPos origin = BuildingCanvas.anchorFor(p);
        Direction facing = p.getDirection();
        Direction right = facing.getClockWise();

        int hw = bp.halfW();
        int leftExtent = hw;
        int rightExtent = bp.width() - 1 - hw;

        // 算出建築包圍盒在世界空間的四個角（含方塊邊緣 0..+1）
        BlockPos p00 = offset(origin, right, facing, -leftExtent, 0);
        BlockPos p10 = offset(origin, right, facing, rightExtent, 0);
        BlockPos p01 = offset(origin, right, facing, -leftExtent, bp.depth() - 1);
        BlockPos p11 = offset(origin, right, facing, rightExtent, bp.depth() - 1);

        double minX = Math.min(Math.min(p00.getX(), p10.getX()), Math.min(p01.getX(), p11.getX()));
        double maxX = Math.max(Math.max(p00.getX(), p10.getX()), Math.max(p01.getX(), p11.getX())) + 1.0;
        double minZ = Math.min(Math.min(p00.getZ(), p10.getZ()), Math.min(p01.getZ(), p11.getZ()));
        double maxZ = Math.max(Math.max(p00.getZ(), p10.getZ()), Math.max(p01.getZ(), p11.getZ())) + 1.0;
        double minY = origin.getY();
        double maxY = origin.getY() + bp.height() + 1.0;

        // 金色框標出正門側（lz = 0 這一排底座，寬 2 格指示門洞）
        BlockPos doorL = offset(origin, right, facing, -1, 0);
        BlockPos doorR = offset(origin, right, facing, 1, 0);
        double dMinX = Math.min(doorL.getX(), doorR.getX());
        double dMaxX = Math.max(doorL.getX(), doorR.getX()) + 1.0;
        double dMinZ = Math.min(doorL.getZ(), doorR.getZ());
        double dMaxZ = Math.max(doorL.getZ(), doorR.getZ()) + 1.0;

        Vec3 cam = event.getLevelRenderState().cameraRenderState.pos;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        event.getSubmitNodeCollector().submitCustomGeometry(pose, RenderTypes.lines(), (ps, vc) -> {
            PgClientCompat.addBoxLines(vc, ps, minX, minY, minZ, maxX, maxY, maxZ, CYAN_RGB, 0.85f, 2f);
            PgClientCompat.addBoxLines(vc, ps, dMinX, minY + 0.02, dMinZ, dMaxX, minY + 3.0, dMaxZ, GOLD_RGB, 1.0f, 2.5f);
        });
        pose.popPose();
    }

    private static BlockPos offset(BlockPos origin, Direction right, Direction facing, int lx, int lz) {
        return origin.offset(
            right.getStepX() * lx + facing.getStepX() * lz,
            0,
            right.getStepZ() * lx + facing.getStepZ() * lz
        );
    }

    private static BuildingBlueprint heldBlueprint(Player p) {
        Item tool = PGBlocks.ADMIN_TOOLS.get(AdminToolItem.Tool.BUILDING_PLACER).get();
        ItemStack stack = p.getMainHandItem().is(tool) ? p.getMainHandItem()
            : (p.getOffhandItem().is(tool) ? p.getOffhandItem() : ItemStack.EMPTY);
        String toolId = com.provinggrounds.data.helper.PgItemDataHelper.getString(stack, BuildingCatalog.TOOL_NBT);
        return toolId.isEmpty() ? null : BuildingCatalog.byId(toolId);
    }
}
