package com.provinggrounds.modes.br.ai;

import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.modes.br.Tombstones;
import net.minecraft.world.Container;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.compat.TaczBot;
import com.provinggrounds.data.MapRegistry;
import com.provinggrounds.item.BackpackItem;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.Circle;
import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.special.SpecialItem;
import com.provinggrounds.special.SpecialUse;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;

/**
 * 檔案: AiLoot.java
 * 目的: AI 搜刮物資箱與墓碑：走過去、打開（假箱照樣中招）、一件一件拿。墓碑要看得到才會去搜。
 *       拿法遵守玩家的欄位與背包規則（HotbarRules／Backpack），不會超額也不會憑空生出東西。
 */
final class AiLoot {

    private static final double SEARCH = 64;

    private final AiBrain brain;
    private final AiPlayer self;
    private final Set<BlockPos> visited = new HashSet<>();
    @Nullable private BlockPos target;
    @Nullable private Container open;
    private long nextTake;
    private long nextSearch;
    private long giveUpAt;

    AiLoot(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 有事要忙：蓋上箱子。 */
    void interrupt() {
        if (open != null) {
            open.stopOpen(self);
            open = null;
        }
    }

    boolean tick() {
        if ((brain.now + self.getId()) % 40 == 0) equipSpareArmor();
        if (target == null) {
            if (brain.now < nextSearch) return false;
            target = findCrate();
            if (target == null) {
                nextSearch = brain.now + 60;
                return false;
            }
            giveUpAt = brain.now + 600;
            brain.nav.stop();
        }
        BlockPos pos = target;
        BlockEntity be = self.serverLevel().getBlockEntity(pos);
        Container box = be instanceof CrateBlockEntity c ? c : be instanceof TombstoneBlockEntity t ? t.contents() : null;
        if (box == null || brain.now > giveUpAt) {
            finish();
            return false;
        }
        Vec3 center = Vec3.atCenterOf(pos);
        if (self.getEyePosition().distanceTo(center) > 3.0) {
            interrupt();
            Vec3 at = Vec3.atBottomCenterOf(pos);
            if (self.position().distanceTo(at) > 16) {
                brain.travel(at, 1.5);
            } else {
                int gun = brain.combat.bestGunSlot(20);
                if (gun >= 0) brain.select(gun, AiBrain.Prio.TRAVEL);
                // 用箱子真正的高度找路（不同樓層會先找樓梯）；走到了還是搆不到就放棄
                if (brain.walkTo(at, 1.0)) finish();
            }
            if (brain.nav.failed()) finish();
            return true;
        }
        brain.lookAt(center);
        if (open == null) {
            if (be instanceof CrateBlockEntity crate && crate.isFake()) { // 假箱：跟玩家一樣觸發陷阱
                SpecialUse.triggerFakeCrate(self.serverLevel(), pos, self, crate.fakeOwner());
                finish();
                return true;
            }
            box.startOpen(self);
            if (be instanceof CrateBlockEntity crate) crate.unpackLootTable(self);
            open = box;
            self.serverLevel().playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.5f, 1f);
            nextTake = brain.now + 15;
            return true;
        }
        if (brain.now >= nextTake) {
            nextTake = brain.now + switch (self.difficulty) { case WEAK -> 8; case MEDIUM -> 5; case STRONG -> 3; };
            if (!takeOne(box)) finish();
        }
        return true;
    }

    private void finish() {
        interrupt();
        if (target != null) visited.add(target);
        target = null;
        brain.nav.stop();
    }

    @Nullable
    private BlockPos findCrate() {
        BattleRoyaleMode br = BattleRoyaleMode.get();
        MapRegistry.BRMap map = br.getMap();
        if (map == null) return null;
        Circle circle = br.circle();
        BlockPos best = null;
        double bestDist = SEARCH * SEARCH;
        // 看得到的墓碑優先（裝備通常比箱子好）
        for (BlockPos p : Tombstones.positions(self.serverLevel())) {
            double d = p.distSqr(self.blockPosition()) * 0.5;
            if (d >= bestDist || p.distSqr(self.blockPosition()) > 48 * 48 || visited.contains(p) || claimed(p)
                || !self.serverLevel().isLoaded(p) || !sees(p)) continue;
            if (circle != null && circle.started() && circle.isOutside(p.getX(), p.getZ())) continue;
            bestDist = d;
            best = p;
        }
        for (BlockPos p : map.lootPoints) {
            double d = p.distSqr(self.blockPosition());
            if (d >= bestDist || visited.contains(p) || !self.serverLevel().isLoaded(p)) continue;
            if (circle != null && circle.started() && circle.isOutside(p.getX(), p.getZ())) continue;
            if (!(self.serverLevel().getBlockState(p).getBlock() instanceof CrateBlock)) continue;
            if (claimed(p)) continue;
            bestDist = d;
            best = p;
        }
        return best;
    }

    @Nullable
    BlockPos target() { return target; }

    /** 隊友正在搜這一個。 */
    private boolean claimed(BlockPos p) {
        for (AiPlayer mate : AiSquad.mates(self)) {
            if (mate != self && p.equals(mate.brainTarget())) return true;
        }
        return false;
    }

    private boolean sees(BlockPos p) {
        BlockHitResult hit = self.serverLevel().clip(new ClipContext(self.getEyePosition(), Vec3.atCenterOf(p),
            ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, self));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(p);
    }

    /** 依優先順序拿一件想要的東西。沒有想拿的了回傳 false。 */
    private boolean takeOne(Container crate) {
        for (int pass = 0; pass < 7; pass++) {
            for (int i = 0; i < crate.getContainerSize(); i++) {
                ItemStack s = crate.getItem(i);
                if (s.isEmpty()) continue;
                boolean took = switch (pass) {
                    case 0 -> takeBackpack(crate, i, s);
                    case 1 -> takeGun(crate, i, s);
                    case 2 -> takeArmor(crate, i, s);
                    case 3 -> takeAmmo(crate, i, s);
                    case 4 -> AiItems.isMedical(s) && AiItems.countMedical(self) < 8 && insert(crate, i, s.getCount());
                    case 5 -> takeOther(crate, i, s);
                    default -> takeAttachment(crate, i, s);
                };
                if (took) {
                    crate.setChanged();
                    return true;
                }
            }
        }
        return false;
    }

    /** 走玩家的放置規則放進身上；放不下的留在箱子。 */
    private boolean insert(Container crate, int slot, int count) {
        ItemStack s = crate.getItem(slot);
        ItemStack part = s.copyWithCount(Math.min(count, s.getCount()));
        int moved = HotbarRules.insert(self, part).moved();
        if (moved <= 0) return false;
        ItemStack rest = s.copy();
        rest.shrink(moved);
        crate.setItem(slot, rest);
        return true;
    }

    private boolean takeBackpack(Container crate, int slot, ItemStack s) {
        return s.getItem() instanceof BackpackItem && Backpack.level(s) > Backpack.level(self) && insert(crate, slot, 1);
    }

    /** 兩把主武器：盡量一近一遠；手槍只在完全沒槍時拿。 */
    private boolean takeGun(Container crate, int slot, ItemStack s) {
        if (!AiItems.isGun(s)) return false;
        Inventory inv = self.getInventory();
        ItemStack a = inv.getItem(HotbarRules.LARGE_A), b = inv.getItem(HotbarRules.LARGE_B);
        String type = AiItems.gunType(s);
        int into = -1;
        if (type.equals("pistol")) {
            if (a.isEmpty() && b.isEmpty()) into = HotbarRules.LARGE_A;
        } else if (a.isEmpty()) {
            into = HotbarRules.LARGE_A;
        } else if (b.isEmpty()) {
            into = HotbarRules.LARGE_B;
        } else if (AiItems.gunType(a).equals("pistol")) {
            into = HotbarRules.LARGE_A;
        } else if (AiItems.gunType(b).equals("pistol")) {
            into = HotbarRules.LARGE_B;
        } else {
            boolean ca = AiItems.isCloseRange(AiItems.gunType(a)), cb = AiItems.isCloseRange(AiItems.gunType(b));
            // 兩把同一類射程、新槍剛好是缺的那類：換掉備彈少的那把
            if (ca == cb && AiItems.isCloseRange(type) != ca && !type.equals("rpg")) {
                into = AiItems.reserve(self, a) <= AiItems.reserve(self, b) ? HotbarRules.LARGE_A : HotbarRules.LARGE_B;
            }
        }
        if (into < 0) return false;
        ItemStack old = inv.getItem(into).copy();
        inv.setItem(into, s.copy());
        crate.setItem(slot, old);
        if (inv.selected == into) TaczBot.draw(self);
        return true;
    }

    private boolean takeArmor(Container crate, int slot, ItemStack s) {
        if (!(s.getItem() instanceof ArmorItem armor)) return false;
        EquipmentSlot es = armor.getEquipmentSlot();
        ItemStack worn = self.getItemBySlot(es);
        if (AiItems.armorScore(s) <= AiItems.armorScore(worn) + 0.1) return false;
        ItemStack old = worn.copy();
        self.setItemSlot(es, s.copy());
        crate.setItem(slot, old);
        return true;
    }

    private boolean takeAmmo(Container crate, int slot, ItemStack s) {
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = self.getInventory().getItem(g);
            if (!TaczBot.isAmmoFor(gun, s)) continue;
            String type = AiItems.gunType(gun);
            int cap = type.equals("shotgun") ? 36 : type.equals("sniper") ? 40 : type.equals("rpg") ? 6 : 180;
            int want = cap - AiItems.reserve(self, gun);
            return want > 0 && insert(crate, slot, want);
        }
        return false;
    }

    private boolean takeOther(Container crate, int slot, ItemStack s) {
        HotbarRules.Kind kind = HotbarRules.kind(s);
        if (kind == HotbarRules.Kind.THROWABLE) return AiItems.countThrowables(self) < 3 && insert(crate, slot, 1);
        if (kind == HotbarRules.Kind.SPECIAL) { // 只撿會用的；特殊道具欄滿了就放不進去
            return AiSupport.canUse(SpecialItem.typeOf(s)) && insert(crate, slot, s.getCount());
        }
        if (kind == HotbarRules.Kind.MELEE) {
            return self.getInventory().getItem(HotbarRules.PISTOL).isEmpty() && insert(crate, slot, 1);
        }
        return false;
    }

    private boolean takeAttachment(Container crate, int slot, ItemStack s) {
        if (!GunCompat.isAttachment(s)) return false;
        for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
            ItemStack gun = self.getInventory().getItem(g);
            if (!AiItems.isGun(gun) || !GunCompat.canAttach(gun, s)) continue;
            ItemStack old = GunCompat.installAttachment(self, gun, s.copyWithCount(1));
            if (old == null) continue;
            if (!old.isEmpty()) { // 原本就有配件：裝回去，不換
                GunCompat.installAttachment(self, gun, old);
                continue;
            }
            ItemStack rest = s.copy();
            rest.shrink(1);
            crate.setItem(slot, rest);
            return true;
        }
        return false;
    }

    /** 背包裡有比身上好的護甲（隊友給的、撿到的）就換上。 */
    private void equipSpareArmor() {
        Inventory inv = self.getInventory();
        for (int i = 5; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !(s.getItem() instanceof ArmorItem armor)) continue;
            EquipmentSlot es = armor.getEquipmentSlot();
            ItemStack worn = self.getItemBySlot(es);
            if (AiItems.armorScore(s) > AiItems.armorScore(worn) + 0.1) {
                ItemStack old = worn.copy();
                self.setItemSlot(es, s.copy());
                inv.setItem(i, old);
            }
        }
    }
}
