package com.provinggrounds.special;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.events.BulletHitEvents;
import com.provinggrounds.modes.br.ai.AiPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 檔案: PlanGSpecials.java
 * 目的: 後續版本特殊道具的伺服器端邏輯（批 9 先搬升空風場、彈簧跳板、穿牆術；同系列其他道具之後加在這裡）。
 *   區域外觀由客戶端畫（ZoneFx → ClientZones）；回合清理時 SpecialWorld.cleanup 會全部清掉並復原通道。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class PlanGSpecials {

    private static final int UPDRAFT_TICKS = 240, PAD_TICKS = 300, TUNNEL_TICKS = 160;
    /** 靜悄悄改方塊：通知客戶端，但不更新鄰近方塊的形狀。 */
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private PlanGSpecials() {}

    private static void msg(ServerPlayer p, String text, ChatFormatting color) {
        p.displayClientMessage(Component.literal(text).withStyle(color), true);
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume, pitch);
    }

    /** 入口（SpecialUse 呼叫；球類直接丟，落地走 landed）。回傳 false = 沒有用掉。 */
    public static boolean use(ServerPlayer p, SpecialType type) {
        return type == SpecialType.PHASE_TUNNEL && tunnel(p);
    }

    // ── 落地後形成的區域（升空風場、彈簧跳板） ─────────────────────────────────

    private record Zone(ServerLevel level, SpecialType kind, Vec3 c, long end) {}
    private static final List<Zone> ZONES = new ArrayList<>();
    private static final Map<UUID, Long> PAD_COOL = new HashMap<>();

    /** 可反彈球落地（SpecialProjectile 呼叫）。 */
    public static void landed(ServerLevel level, SpecialType k, Vec3 at) {
        long now = level.getServer().getTickCount();
        switch (k) {
            case UPDRAFT -> {
                ZONES.add(new Zone(level, k, at, now + UPDRAFT_TICKS));
                ZoneFx.zone(level, at, ZoneFx.CYLINDER, 1.5, 17, ZoneFx.CYAN, UPDRAFT_TICKS); // 青白色光柱：半徑 1.5、高 17 格（ClientZones.updraftLift 靠這組數值認出風場）
                level.playSound(null, at.x, at.y, at.z, SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 1.5f, 0.6f);
            }
            case SPRING_PAD -> {
                ZONES.add(new Zone(level, k, at, now + PAD_TICKS));
                ZoneFx.zone(level, at, ZoneFx.DISC, 0.9, 0, ZoneFx.GREEN, PAD_TICKS);
                level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1.2f, 1.4f);
            }
            default -> {}
        }
    }

    private static void stopWind(Zone z) {
        if (z.kind() != SpecialType.UPDRAFT) return;
        var stop = new ClientboundStopSoundPacket(SoundEvents.ELYTRA_FLYING.getLocation(), SoundSource.PLAYERS);
        for (ServerPlayer sp : z.level().players()) if (sp.distanceToSqr(z.c()) < 64 * 64) sp.connection.send(stop);
    }

    private static void tickZones(long now) {
        if (ZONES.isEmpty()) return;
        ZONES.removeIf(z -> {
            if (z.end() > now) return false;
            stopWind(z); // 風場結束：風聲立刻消失
            return true;
        });
        for (Zone z : ZONES) {
            for (LivingEntity t : Targets.all(z.level())) {
                if (t instanceof ServerPlayer sp && WallClimb.isClimbing(sp)) continue; // 攀牆中的位置由身法決定
                if (z.kind() == SpecialType.UPDRAFT) lift(z.c(), t);
                else bounce(z, t, now);
            }
        }
    }

    private static void lift(Vec3 c, LivingEntity t) {
        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
        if (dx * dx + dz * dz > 1.8 * 1.8 || t.getY() < c.y - 0.5 || t.getY() > c.y + 17) return;
        t.fallDistance = 0;
        if (t instanceof ServerPlayer p && !(p instanceof AiPlayer)) return; // 真人的升力由客戶端算（ClientZones.updraftLift），伺服器硬推會把水平速度洗掉
        Vec3 v = t.getDeltaMovement();
        BulletHitEvents.allow(t);
        t.setDeltaMovement(v.x, Math.min(0.45, v.y + 0.155), v.z); // 抵掉每 tick 0.08 的重力後往上 0.075；水平自由、離柱就掉下去
        t.hurtMarked = true;
    }

    private static void bounce(Zone z, LivingEntity t, long now) {
        Vec3 c = z.c();
        double dx = t.getX() - c.x, dz = t.getZ() - c.z;
        if (dx * dx + dz * dz > 0.9 * 0.9 || t.getY() < c.y - 0.3 || t.getY() > c.y + 1.0) return;
        Long cool = PAD_COOL.get(t.getUUID());
        if (cool != null && now < cool) return;
        PAD_COOL.put(t.getUUID(), now + 12);
        BulletHitEvents.allow(t);
        Vec3 v = t.getDeltaMovement();
        t.setDeltaMovement(v.x, 2.05, v.z);
        t.hurtMarked = true;
        t.fallDistance = 0;
        if (t instanceof ServerPlayer sp) SpecialWorld.noFallFor(sp, 200);
        z.level().playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 1.2f, 0.8f);
    }

    // ── 穿牆術 ───────────────────────────────────────────────────────────────

    private record Opened(ServerLevel level, BlockPos pos, BlockState original, long end, Vec3 exit) {}
    private static final List<Opened> TUNNELS = new ArrayList<>();

    /** 沿準心 3D 視線（含水平斜角與上下斜角）穿厚度 12 格以下的牆：通道截面寬 2、高 2。回傳 false = 沒有牆或太厚。 */
    /** 沿視線找牆的起點與終點距離；-1 = 找不到（起點：3.5 格內沒有牆；終點：太厚）。客戶端預覽也用。 */
    public static double[] tunnelSpan(net.minecraft.world.level.Level level, Vec3 eye, Vec3 dir) {
        double tStart = -1, tEnd = -1;
        for (double t = 0.3; t <= 17.0; t += 0.25) {
            BlockPos b = BlockPos.containing(eye.add(dir.scale(t)));
            boolean wall = solid(level, b) || solid(level, b.below());
            if (tStart < 0) {
                if (wall) { tStart = t; }
                else if (t > 3.5) break; // 牆要在 3.5 格內開始
            } else if (!wall) { tEnd = t; break; }
        }
        return new double[] { tStart, tEnd };
    }

    private static boolean tunnel(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition();
        Vec3 dir = p.getLookAngle().normalize();
        boolean alongX = Math.abs(dir.x) >= Math.abs(dir.z);
        int px = alongX ? 0 : 1, pz = alongX ? 1 : 0; // 截面水平方向（垂直於視線的主軸）
        double[] span = tunnelSpan(level, eye, dir);
        double tStart = span[0], tEnd = span[1];
        if (tStart < 0) { msg(p, "準心前方 3 格內沒有牆", ChatFormatting.RED); return false; }
        if (tEnd < 0 || tEnd - tStart > 12.0) { msg(p, "牆太厚了（要 12 格以下）", ChatFormatting.RED); return false; }
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (double t = tStart; t < tEnd + 0.25; t += 0.25) {
            BlockPos b = BlockPos.containing(eye.add(dir.scale(t)));
            for (BlockPos c : new BlockPos[] { b, b.below(), b.offset(px, 0, pz), b.offset(px, -1, pz) }) {
                if (solid(level, c) && !isAttachment(level.getBlockState(c))) cells.add(c);
            }
        }
        for (BlockPos c : cells) {
            var st = level.getBlockState(c);
            if (st.hasBlockEntity() || st.is(Blocks.BEDROCK) || st.is(Blocks.BARRIER)) {
                msg(p, "這面牆打不穿", ChatFormatting.RED);
                return false;
            }
        }
        long end = p.server.getTickCount() + (long) TUNNEL_TICKS;
        BlockPos exitBase = BlockPos.containing(eye.add(dir.scale(tEnd + 0.3))).below();
        Vec3 exitAt = Vec3.atBottomCenterOf(exitBase);
        for (BlockPos c : cells) {
            var st = level.getBlockState(c);
            if (st.isAir()) continue;
            TUNNELS.add(new Opened(level, c, st, end, exitAt));
            level.setBlock(c, Blocks.AIR.defaultBlockState(), QUIET); // 只通知客戶端，鄰近方塊不更新：附著物不掉、玻璃片與柵欄的連接不變
        }
        ZoneFx.burst(level, eye.add(dir.scale(tStart)), 1.5, 0x84F, 12); // 穿牆術的入口與出口閃光
        ZoneFx.burst(level, exitAt.add(0, 1, 0), 1.5, 0x84F, 12);
        sound(p, SoundEvents.ENDERMAN_TELEPORT, 1f, 0.5f);
        return true;
    }

    /** 附著在方塊上的機能方塊（地毯、按鈕、壓力板、火把、紅石線、軌道、拉桿、繩梯）：開通道時跳過、保留。 */
    private static boolean isAttachment(BlockState st) {
        var b = st.getBlock();
        return b instanceof net.minecraft.world.level.block.CarpetBlock || b instanceof net.minecraft.world.level.block.ButtonBlock
            || b instanceof net.minecraft.world.level.block.BasePressurePlateBlock || b instanceof net.minecraft.world.level.block.TorchBlock
            || b instanceof net.minecraft.world.level.block.RedStoneWireBlock || b instanceof net.minecraft.world.level.block.BaseRailBlock
            || b instanceof net.minecraft.world.level.block.LeverBlock || b instanceof RopeLadderBlock;
    }

    private static boolean solid(net.minecraft.world.level.Level level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** 牆要復原了還在通道裡：送到出口；出口站不下就找附近的空位。 */
    private static void evacuate(LivingEntity t, Opened o) {
        if (t instanceof ServerPlayer sp) WallClimb.cancelServer(sp);
        Vec3 to = o.exit();
        if (!EntityScaleManager.standsAt(o.level(), to)) {
            Vec3 spot = EntityScaleManager.findSafeSpot(o.level(), to);
            if (spot != null) to = spot;
        }
        Targets.teleport(t, to, t.getYRot(), t.getXRot());
        EntityScaleManager.grantInWallImmunity(t);
    }

    private static void tickTunnels(long now, boolean all) {
        if (TUNNELS.isEmpty()) return;
        for (Iterator<Opened> it = TUNNELS.iterator(); it.hasNext(); ) {
            Opened o = it.next();
            if (!all && o.end() > now) continue;
            it.remove();
            for (LivingEntity t : Targets.all(o.level())) { // 還在通道裡的人先送到出口，免得被牆卡住
                if (SpecialHooks.isGiant(t)) continue; // 巨人不會被方塊擋住
                if (t.getBoundingBox().intersects(new AABB(o.pos()))) evacuate(t, o);
            }
            BlockState nowState = o.level().getBlockState(o.pos());
            if (nowState.isAir() || nowState.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) o.level().setBlock(o.pos(), o.original(), QUIET); // 精準復原
        }
    }

    // ── 每 tick、清理 ─────────────────────────────────────────────────────────

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        tickTunnels(now, false);
        tickZones(now);
    }

    static void cleanup(MinecraftServer server) {
        tickTunnels(0, true); // 通道一定要在清理時復原
        ZONES.forEach(PlanGSpecials::stopWind);
        ZONES.clear();
        PAD_COOL.clear();
    }

    /** 關服前（存檔之前）把還開著的通道補回去，否則世界會留下破洞。 */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        cleanup(event.getServer());
    }
}
