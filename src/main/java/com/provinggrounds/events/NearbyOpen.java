package com.provinggrounds.events;

import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.block.PackMenu;
import com.provinggrounds.block.TombstoneBlock;
import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 檔案: NearbyOpen.java
 * 目的: 按背包鍵時（0.68.0）：把 4.5 格內看得到的所有物資箱與地上掉落物合成一個 PUBG 風格的背包畫面（PackMenu）。
 *   準心指著墓碑或假箱時照舊走方塊本身的 use（假箱陷阱、墓碑畫面）；附近只有墓碑時開最近的那個。
 */
public final class NearbyOpen {

    private static final int MAX_GROUND = 40;

    private NearbyOpen() {}

    /** 回傳 true＝已處理（開畫面、觸發或提示）；false＝附近什麼都沒有，客戶端要開物品欄。 */
    public static boolean tryOpen(ServerPlayer p) {
        if (!(HotbarRules.active(p) || (p.isCreative() && !p.isSpectator())) || !(p.level() instanceof ServerLevel level)) return false; // 大逃殺、團隊模式與創造模式共用同一個背包畫面
        double reach = Math.min(4.5, p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()) + 0.5);
        Vec3 eye = p.getEyePosition();
        // 準心指著的是墓碑或假箱：照舊
        BlockHitResult aim = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (aim.getType() == HitResult.Type.BLOCK) {
            BlockPos ap = aim.getBlockPos();
            if (level.getBlockState(ap).getBlock() instanceof com.provinggrounds.block.AirdropPartBlock) { // 空投箱填充方塊：轉成中心箱
                BlockPos ac = com.provinggrounds.block.AirdropPartBlock.centerOf(level, ap);
                if (ac != null) ap = ac;
            }
            BlockState as = level.getBlockState(ap);
            if ((as.getBlock() instanceof TombstoneBlock && level.getBlockEntity(ap) instanceof TombstoneBlockEntity tb0 && tb0.fakeOwner() != null) || (as.getBlock() instanceof CrateBlock && level.getBlockEntity(ap) instanceof CrateBlockEntity c && c.isFake())) {
                use(level, p, ap);
                return true;
            }
        }
        List<BlockPos> crates = new ArrayList<>();
        List<BlockPos> tombs = new ArrayList<>();
        BlockPos fakeTomb = null;
        double fakeD = reach * reach;
        int r = (int) Math.ceil(reach);
        BlockPos c0 = BlockPos.containing(eye);
        for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
            BlockPos pos = c0.offset(dx, dy, dz);
            BlockState st = level.getBlockState(pos);
            boolean part = st.getBlock() instanceof com.provinggrounds.block.AirdropPartBlock; // 空投箱 3×3×3 的填充方塊：看得到任何一格就算看得到
            boolean crate = st.getBlock() instanceof CrateBlock || part, tb = st.getBlock() instanceof TombstoneBlock;
            if (!crate && !tb) continue;
            Vec3 mid = Vec3.atCenterOf(pos);
            double d = mid.distanceToSqr(eye);
            if (d > reach * reach || !visible(level, p, eye, mid, pos)) continue;
            if (part) pos = com.provinggrounds.block.AirdropPartBlock.centerOf(level, pos) == null ? pos : com.provinggrounds.block.AirdropPartBlock.centerOf(level, pos);
            if (crate) {
                if (level.getBlockEntity(pos) instanceof CrateBlockEntity ce && !ce.isFake() && !crates.contains(pos)) crates.add(pos.immutable());
            } else if (level.getBlockEntity(pos) instanceof TombstoneBlockEntity te) {
                if (te.fakeOwner() == null) tombs.add(pos.immutable());
                else if (d < fakeD) { fakeD = d; fakeTomb = pos.immutable(); } // 死屍偽裝：只有附近沒別的東西時才觸發
            }
        }
        crates.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(eye)));
        tombs.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(eye)));
        List<ItemEntity> ground = scanGround(level, p);

        if (crates.isEmpty() && ground.isEmpty() && tombs.isEmpty() && fakeTomb != null) {
            use(level, p, fakeTomb);
            return true;
        }
        // 附近什麼都沒有也開同一個畫面（0.70.0）：附近欄顯示空的，背包與裝備照常操作
        if (!crates.isEmpty() && BattleRoyaleMode.get().getPhase() == BattleRoyaleMode.Phase.PREPARING) {
            p.displayClientMessage(Component.literal("物資準備中，還不能開箱"), true);
            return true;
        }
        List<PackMenu.Group> g = PackMenu.dynGroups(); // 箱子、墓碑、地面物品都是即時綁定（開著背包時走近的新箱子也會加進來）
        NetworkHooks.openScreen(p, new SimpleMenuProvider((id, inv, pl) -> new PackMenu(id, inv, PackMenu.dynContainers(), g), Component.literal("背包")),
            buf -> PackMenu.write(buf, g));
        return true;
    }

    /** 一個附近的真箱子或真墓碑。 */
    public record Found(BlockPos pos, boolean tomb, Container container) {}

    /** 可互動距離內、看得到的真物資箱與真墓碑，由近到遠（準備階段不含物資箱）。 */
    public static List<Found> scanBlocks(ServerLevel level, ServerPlayer p) {
        if (com.provinggrounds.modes.br.BRDowned.isDowned(p)) return new ArrayList<>(); // 倒地不能搜箱子
        double reach = Math.min(4.5, p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()) + 0.5);
        Vec3 eye = p.getEyePosition();
        boolean preparing = BattleRoyaleMode.get().getPhase() == BattleRoyaleMode.Phase.PREPARING;
        List<Found> out = new ArrayList<>();
        int r = (int) Math.ceil(reach);
        BlockPos c0 = BlockPos.containing(eye);
        for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
            BlockPos pos = c0.offset(dx, dy, dz);
            BlockState st = level.getBlockState(pos);
            boolean part = st.getBlock() instanceof com.provinggrounds.block.AirdropPartBlock; // 空投箱填充方塊（見上）
            boolean crate = st.getBlock() instanceof CrateBlock || part, tb = st.getBlock() instanceof TombstoneBlock;
            if (!crate && !tb) continue;
            Vec3 mid = Vec3.atCenterOf(pos);
            if (mid.distanceToSqr(eye) > reach * reach || !visible(level, p, eye, mid, pos)) continue;
            if (part) {
                BlockPos cc = com.provinggrounds.block.AirdropPartBlock.centerOf(level, pos);
                if (cc == null) continue;
                pos = cc;
                final BlockPos cfinal = cc;
                if (out.stream().anyMatch(f -> f.pos().equals(cfinal))) continue;
            }
            if (crate && !preparing && level.getBlockEntity(pos) instanceof CrateBlockEntity ce && !ce.isFake()) out.add(new Found(pos.immutable(), false, ce));
            else if (tb && level.getBlockEntity(pos) instanceof TombstoneBlockEntity te && te.fakeOwner() == null) out.add(new Found(pos.immutable(), true, te.contents()));
        }
        out.sort(Comparator.comparingDouble(f -> Vec3.atCenterOf(f.pos()).distanceToSqr(eye)));
        return out;
    }

    /** 附近（可互動距離內、看得到）的地面物品，由近到遠，最多 CAP 個。開著背包時每 tick 重掃。 */
    public static List<ItemEntity> scanGround(ServerLevel level, ServerPlayer p) {
        if (com.provinggrounds.modes.br.BRDowned.isDowned(p)) return new ArrayList<>(); // 倒地不能撿
        double reach = Math.min(4.5, p.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get()) + 0.5);
        Vec3 eye = p.getEyePosition();
        List<ItemEntity> ground = new ArrayList<>();
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(eye, eye).inflate(reach), x -> x.isAlive() && !x.getItem().isEmpty() && !BattleRoyaleMode.isForeignCard(x.getItem(), p) && !ManualPickup.lockedToOther(x, p) && !(x.getItem().hasTag() && x.getItem().getTag().getBoolean("pg_healpack")))) {
            if (e.position().distanceToSqr(eye) > reach * reach || !visible(level, p, eye, e.position().add(0, 0.15, 0), null)) continue;
            ground.add(e);
        }
        ground.sort(Comparator.comparingDouble(e -> e.position().distanceToSqr(eye)));
        if (ground.size() > PackMenu.GroundContainer.CAP) ground = new ArrayList<>(ground.subList(0, PackMenu.GroundContainer.CAP));
        return ground;
    }

    private static void use(ServerLevel level, ServerPlayer p, BlockPos pos) {
        level.getBlockState(pos).use(level, p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), p.getDirection().getOpposite(), pos, false));
    }

    /** 視線沒被其他方塊擋住（目標方塊自己不算擋）。 */
    private static boolean visible(ServerLevel level, ServerPlayer p, Vec3 eye, Vec3 to, BlockPos self) {
        BlockHitResult seen = level.clip(new ClipContext(eye, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        return seen.getType() != HitResult.Type.BLOCK || (self != null && seen.getBlockPos().equals(self))
            || seen.getLocation().distanceToSqr(to) < 0.35 * 0.35;
    }
}
