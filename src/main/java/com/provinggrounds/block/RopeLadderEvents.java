package com.provinggrounds.block;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 檔案: RopeLadderEvents.java
 * 目的: v0.52.14 戰術拋繩梯攀爬加速（比原版梯子快 1.4 倍）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class RopeLadderEvents {

    private static final double EXTRA_CLIMB_FRACTION = 0.40; // 1.0 + 0.40 = 1.4x

    private RopeLadderEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.isSpectator() || player.getAbilities().flying || !player.onClimbable()) return;
        Level level = player.level();
        BlockPos pos = player.blockPosition();
        if (!level.getBlockState(pos).is(PGBlocks.ROPE_LADDER_BLOCK.get())
            && !level.getBlockState(pos.above()).is(PGBlocks.ROPE_LADDER_BLOCK.get())) {
            return;
        }
        player.fallDistance = 0.0f;
        if (player.isShiftKeyDown()) return;
        Vec3 v = player.getDeltaMovement();
        if (v.y > 0.015) {
            double extraY = Math.min(0.085, v.y * EXTRA_CLIMB_FRACTION);
            player.move(MoverType.SELF, new Vec3(0.0, extraY, 0.0));
        }
    }
}
