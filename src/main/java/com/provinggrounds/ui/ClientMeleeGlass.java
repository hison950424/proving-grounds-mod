package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.data.BlockLedger;
import com.provinggrounds.network.MeleeGlassPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * 檔案: ClientMeleeGlass.java
 * 目的: 徒手或手持原生近戰武器點擊玻璃／玻璃片（近戰武器另含戰術拋繩梯）時傳送 MeleeGlassPacket 給伺服器處理。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientMeleeGlass {

    private static long lastSent;

    private ClientMeleeGlass() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onAttack(InputEvent.InteractionKeyMappingTriggered event) {
        boolean left = event.isAttack();
        boolean right = event.isUseItem() && event.getHand() == InteractionHand.MAIN_HAND;
        if (!left && !right) return;
        trySend(Minecraft.getInstance(), right);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != InputConstants.MOUSE_BUTTON_RIGHT || event.getAction() != InputConstants.PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) return;
        trySend(mc, true);
    }

    private static void trySend(Minecraft mc, boolean heavy) {
        if (mc.player == null || mc.level == null || com.provinggrounds.special.ActionLock.blocksActions(mc.player)) return;
        ItemStack held = mc.player.getMainHandItem();
        boolean validTool = heavy
            ? held.is(GunCompat.MELEE)
            : (held.isEmpty() || held.is(GunCompat.MELEE));
        if (!validTool) return;
        if (!(mc.hitResult instanceof BlockHitResult bh) || bh.getType() != HitResult.Type.BLOCK) return;
        var state = mc.level.getBlockState(bh.getBlockPos());
        boolean ladder = held.is(GunCompat.MELEE) && state.getBlock() instanceof com.provinggrounds.block.RopeLadderBlock;
        if (!ladder && !BlockLedger.isMeleeBreakable(state)) return;
        double reach = mc.player.isCreative() ? 5.0 : com.provinggrounds.core.MeleeReach.REACH;
        var eye = mc.player.getEyePosition();
        if (!com.provinggrounds.core.PgGlassHelper.isWithinBlockReach(
                eye.x, eye.y, eye.z, bh.getBlockPos().getX(), bh.getBlockPos().getY(), bh.getBlockPos().getZ(), reach)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSent < 150) return;
        lastSent = now;
        PGNetwork.sendToServer(new MeleeGlassPacket(bh.getBlockPos(), heavy));
    }
}
