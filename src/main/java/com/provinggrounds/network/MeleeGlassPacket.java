package com.provinggrounds.network;

import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.block.RopeLadderDamage;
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
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: MeleeGlassPacket.java
 * 目的: 拿近戰武器或徒手打破玻璃／玻璃片（計畫書 6 A6 擴充；鐵欄杆打不破）；近戰武器另可打斷戰術拋繩梯。
 *   - lrtactical 刀械：由伺服器端 MeleeGlassMixin 在每把刀各自的真實揮刀命中幀（IMeleeWeapon.attack）
 *     直接呼叫 tryBreakGlassAtAim，因此完全依照該刀的拔刀時間、左／右鍵與連段揮刀延遲與冷卻判定。
 *   - 其他非 lrtactical 的 #provinggrounds:melee 近戰武器與徒手（只限左鍵）：由 ClientMeleeGlass 在點擊時傳送此封包作為後備路徑。
 *   伺服器端驗證：手持近戰武器或空手、距離、未被動作鎖定、目標為玻璃／玻璃片、該位置允許破壞（BlockProtection），
 *   通過後打破（不掉落，並由 BlockLedger 記錄於賽後／開局還原）。
 */
public record MeleeGlassPacket(BlockPos pos, boolean heavy) {

    private static final java.util.Map<java.util.UUID, Long> LAST = new java.util.HashMap<>();
    private static final int COOLDOWN_LIGHT = 10;
    private static final int COOLDOWN_HEAVY = 14;

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeBoolean(heavy);
    }

    public static MeleeGlassPacket decode(FriendlyByteBuf buf) {
        return new MeleeGlassPacket(buf.readBlockPos(), buf.readBoolean());
    }

    /** 依玩家目前準星視線射線檢查並破壞範圍內的玻璃／玻璃片（供 lrtactical 真實命中幀呼叫）。 */
    public static void tryBreakGlassAtAim(ServerPlayer p, boolean heavy) {
        if (p == null || p.isSpectator() || ActionLock.blocksActions(p)) return;
        if (!p.getMainHandItem().is(GunCompat.MELEE)) return;
        double reach = meleeReach(); // 打方塊與打人同距離（MeleeReach）
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(reach));
        BlockHitResult hit = p.serverLevel().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        playHitSound(p.serverLevel(), hit.getBlockPos());
        com.provinggrounds.ProvingGroundsMod.LOGGER.debug("melee aim hit heavy={} block={}", heavy, p.serverLevel().getBlockState(hit.getBlockPos()).getBlock()); // 確認右鍵有走到這裡
        tryBreakGlass(p, hit.getBlockPos(), heavy);
    }

    /** 近戰打方塊的距離：與打人相同（melee_reach_v2）。設定未載入時 2.0。 */
    public static double meleeReach() {
        try { return com.provinggrounds.config.PGConfig.SERVER.meleeReach.get(); } catch (IllegalStateException e) { return 2.0; }
    }

    /** 近戰武器打到方塊：播該方塊的「挖掘」聲（原版挖方塊時的敲擊聲，音量 (v+1)/8、音高 ×0.5）。 */
    private static void playHitSound(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir()) return;
        var t = st.getSoundType();
        level.playSound(null, pos, t.getHitSound(), net.minecraft.sounds.SoundSource.BLOCKS, (t.getVolume() + 1.0f) / 4.0f, t.getPitch() * 0.5f);
    }

    private static boolean tryBreakGlass(ServerPlayer p, BlockPos targetPos, boolean heavy) {
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(targetPos)) return false;
        BlockState state = level.getBlockState(targetPos);
        if (RopeLadderBlock.is(state)) return tryHitLadder(p, level, targetPos, heavy);
        if (p.getMainHandItem().is(GunCompat.MELEE) && com.provinggrounds.special.DeployedStructures.isDeployed(level, targetPos)) {
            float shown;
            try {
                shown = (float) (double) (heavy ? com.provinggrounds.config.PGConfig.SERVER.meleeHeavyDamage.get()
                    : com.provinggrounds.config.PGConfig.SERVER.meleeLightDamage.get());
            } catch (IllegalStateException e) { shown = heavy ? 55f : 20f; }
            // 道具臨時掩體：與耐久表方塊同一個近戰倍率（預設 1/2）
            return com.provinggrounds.special.DeployedStructures.damage(level, targetPos, shown * com.provinggrounds.core.BlockBreakRules.meleeRatio());
        }
        if (p.getMainHandItem().is(GunCompat.MELEE) && com.provinggrounds.core.BlockDurability.hardnessOf(state) > 0
                && com.provinggrounds.core.BlockBreakRules.allows(level, targetPos, state)) {
            // 子彈能打壞的方塊（方塊破壞設定表）：近戰也扣同一份累積傷害，扣的量＝打人的顯示傷害 × 1/2（block_melee_damage_ratio_v2）
            float shown;
            try {
                shown = (float) (double) (heavy ? com.provinggrounds.config.PGConfig.SERVER.meleeHeavyDamage.get()
                    : com.provinggrounds.config.PGConfig.SERVER.meleeLightDamage.get());
            } catch (IllegalStateException e) { shown = heavy ? 55f : 20f; }
            com.provinggrounds.core.BlockDurability.hit(level, targetPos, state, shown * com.provinggrounds.core.BlockBreakRules.meleeRatio());
            return true;
        }
        if (!BlockLedger.isMeleeBreakable(state) || state.getDestroySpeed(level, targetPos) < 0) return false;
        if (!BlockProtection.allowsGlassDamage(level, targetPos)) return false;
        BlockLedger.get(level.getServer()).recordGlass(level, targetPos, state);
        com.provinggrounds.modes.arena.ArenaManager.onGlassBroken(level, targetPos, state);
        com.provinggrounds.modes.br.ai.AISoundEventBus.noise(p, targetPos.getCenter()); // AI 聽得到破窗聲
        com.provinggrounds.core.NoDropZones.mark(level, targetPos);
        return level.destroyBlock(targetPos, false, p);
    }

    /** 戰術拋繩梯：要拿近戰武器（徒手不算），打任何一節都扣頂端鉤爪血量（扣的量＝打人的顯示傷害）。 */
    private static boolean tryHitLadder(ServerPlayer p, ServerLevel level, BlockPos targetPos, boolean heavy) {
        if (!p.getMainHandItem().is(GunCompat.MELEE)) return false;
        BlockPos anchor = RopeLadderBlock.findAnchor(level, targetPos);
        if (anchor == null) return false;
        float shown;
        try { // 與 MeleeReach 打人時的傷害同一組設定：輕擊 melee_light_damage_v1、重擊 melee_heavy_damage_v1
            shown = (float) (double) (heavy ? com.provinggrounds.config.PGConfig.SERVER.meleeHeavyDamage.get()
                : com.provinggrounds.config.PGConfig.SERVER.meleeLightDamage.get());
        } catch (IllegalStateException e) {
            shown = heavy ? 55f : 20f;
        }
        RopeLadderBlock.damageAnchor(level, anchor, RopeLadderDamage.toHpDamage(shown), p);
        return true;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null || p.isSpectator() || ActionLock.blocksActions(p)) return;
            var held = p.getMainHandItem();
            boolean melee = held.is(GunCompat.MELEE) && !GunCompat.isLrtacticalMelee(held);
            if (!melee && (heavy || !held.isEmpty())) return; // 徒手只能用左鍵打
            ServerLevel level = p.serverLevel();
            Vec3 eye = p.getEyePosition();
            if (!level.isLoaded(pos) || !com.provinggrounds.core.PgGlassHelper.isWithinBlockReach(
                    eye.x, eye.y, eye.z, pos.getX(), pos.getY(), pos.getZ(), melee ? meleeReach() + 0.5 : (p.isCreative() ? 5.5 : 5.0))) return; // 準星距離＋0.5 格網路誤差；近戰武器與打人同距離
            long now = level.getGameTime();
            Long last = LAST.get(p.getUUID());
            int cd = heavy ? COOLDOWN_HEAVY : COOLDOWN_LIGHT;
            if (last != null && now - last < cd) return;
            if (!heavy && p.getAttackStrengthScale(0.5f) < 0.9f) return;
            if (melee) playHitSound(level, pos);
            if (tryBreakGlass(p, pos, heavy)) {
                LAST.put(p.getUUID(), now);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
