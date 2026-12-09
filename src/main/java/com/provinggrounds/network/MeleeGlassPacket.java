package com.provinggrounds.network;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.block.RopeLadderDamage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.BlockProtection;
import com.provinggrounds.data.BlockLedger;
import com.provinggrounds.special.ActionLock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.function.Supplier;

/**
 * 檔案: MeleeGlassPacket.java
 * 目的: 拿原生近戰武器或徒手打破玻璃／玻璃片（計畫書 6 A6 擴充；鐵欄杆打不破）；近戰武器另可打斷戰術拋繩梯。
 *   由 PgMeleeItem 左／右鍵或 ClientMeleeGlass 在點擊時觸發破壞，伺服器驗證距離、動作鎖與保護後執行，並由 BlockLedger 記錄復原。
 */
public record MeleeGlassPacket(BlockPos pos, boolean heavy) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MeleeGlassPacket> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, "melee_glass"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MeleeGlassPacket> STREAM_CODEC =
        CustomPacketPayload.codec((pkt, buf) -> pkt.encode(buf), MeleeGlassPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }


    private static final java.util.Map<java.util.UUID, Long> LAST = new java.util.HashMap<>();
    private static final int COOLDOWN_LIGHT = 10;
    private static final int COOLDOWN_HEAVY = 14;

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeBoolean(heavy);
    }

    public static MeleeGlassPacket decode(RegistryFriendlyByteBuf buf) {
        return new MeleeGlassPacket(buf.readBlockPos(), buf.readBoolean());
    }

    /** 依玩家目前準星視線射線檢查並破壞範圍內的玻璃／玻璃片。 */
    public static void breakLookedGlass(ServerPlayer p, boolean heavy) {
        if (p == null || p.isSpectator() || ActionLock.blocksActions(p)) return;
        var held = p.getMainHandItem();
        if (heavy ? !held.is(GunCompat.MELEE) : (!held.isEmpty() && !held.is(GunCompat.MELEE))) return;
        long now = p.level().getGameTime();
        Long last = LAST.get(p.getUUID());
        int cd = heavy ? COOLDOWN_HEAVY : COOLDOWN_LIGHT;
        if (last != null && now - last < cd) return;
        double reach = p.isCreative() ? 5.0 : com.provinggrounds.core.MeleeReach.REACH;
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(reach));
        BlockHitResult hit = p.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        if (tryBreakGlass(p, hit.getBlockPos())) {
            LAST.put(p.getUUID(), now);
        }
    }

    public static void tryBreakGlassAtAim(ServerPlayer p) {
        breakLookedGlass(p, false);
    }

    private static boolean tryBreakGlass(ServerPlayer p, BlockPos targetPos) {
        ServerLevel level = p.level();
        if (!level.isLoaded(targetPos)) return false;
        BlockState state = level.getBlockState(targetPos);
        if (state.getBlock() instanceof RopeLadderBlock) return tryHitLadder(p, level, targetPos);
        if (!BlockLedger.isMeleeBreakable(state) || state.getDestroySpeed(level, targetPos) < 0) return false;
        if (!BlockProtection.allowsGlassDamage(level, targetPos)) return false;
        BlockLedger.get(level.getServer()).recordGlass(level, targetPos, state);
        com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(level, targetPos, state);
        com.provinggrounds.modes.br.ai.AISoundEventBus.noise(p, net.minecraft.world.phys.Vec3.atCenterOf(targetPos)); // AI 聽得到破窗聲
        return level.destroyBlock(targetPos, false, p);
    }

    /** 戰術拋繩梯：要拿近戰武器（徒手不算），打任何一節都扣頂端鉤爪耐久。 */
    private static boolean tryHitLadder(ServerPlayer p, ServerLevel level, BlockPos targetPos) {
        if (!p.getMainHandItem().is(GunCompat.MELEE)) return false;
        BlockPos anchor = RopeLadderBlock.findAnchor(level, targetPos);
        if (anchor == null) return false;
        RopeLadderBlock.damageAnchor(level, anchor, RopeLadderDamage.MELEE_DAMAGE, p);
        return true;
    }

    private void handleInst(IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer p = (ctx.player() instanceof net.minecraft.server.level.ServerPlayer _sp ? _sp : null);
            if (p == null || p.isSpectator() || ActionLock.blocksActions(p)) return;
            var held = p.getMainHandItem();
            boolean validTool = heavy
                ? held.is(GunCompat.MELEE)
                : (held.isEmpty() || held.is(GunCompat.MELEE));
            if (!validTool) return;
            ServerLevel level = p.level();
            double maxReach = p.isCreative()
                ? 5.5
                : com.provinggrounds.core.MeleeReach.REACH + com.provinggrounds.core.MeleeReach.NET_SLACK;
            var eye = p.getEyePosition();
            if (!level.isLoaded(pos) || !com.provinggrounds.core.PgGlassHelper.isWithinBlockReach(
                    eye.x, eye.y, eye.z, pos.getX(), pos.getY(), pos.getZ(), maxReach)) return;
            long now = level.getGameTime();
            Long last = LAST.get(p.getUUID());
            int cd = heavy ? COOLDOWN_HEAVY : COOLDOWN_LIGHT;
            if (last != null && now - last < cd) return;
            if (!heavy && p.getAttackStrengthScale(0.5f) < 0.9f) return;
            if (tryBreakGlass(p, pos)) {
                LAST.put(p.getUUID(), now);
            }
        });
}

    public static void handle(MeleeGlassPacket pkt, IPayloadContext ctx) { pkt.handleInst(ctx); }
}
