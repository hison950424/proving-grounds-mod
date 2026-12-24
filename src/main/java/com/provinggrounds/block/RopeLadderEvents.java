package com.provinggrounds.block;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 檔案: RopeLadderEvents.java
 * 目的: 戰術拋繩梯攀爬加速（比原版梯子快 1.4 倍）。
 *   真人的位置由自己的客戶端決定，所以只在本機玩家身上加；AI 沒有客戶端，在伺服器加。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class RopeLadderEvents {

    private static final double EXTRA_CLIMB_FRACTION = 0.40; // 1.0 + 0.40 = 1.4x

    private RopeLadderEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player p = event.player;
        if (p.level().isClientSide() ? !p.isLocalPlayer() : !(p instanceof AiPlayer)) return;
        if (p.isSpectator() || p.getAbilities().flying || p.isShiftKeyDown() || !p.onClimbable()) return;
        BlockPos pos = p.blockPosition();
        if (!RopeLadderBlock.is(p.level().getBlockState(pos)) && !RopeLadderBlock.is(p.level().getBlockState(pos.above()))) return;
        Vec3 v = p.getDeltaMovement();
        if (v.y > 0.015) p.move(MoverType.SELF, new Vec3(0.0, Math.min(0.085, v.y * EXTRA_CLIMB_FRACTION), 0.0));
    }
}
