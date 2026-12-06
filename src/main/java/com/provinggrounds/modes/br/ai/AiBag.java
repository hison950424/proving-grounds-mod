package com.provinggrounds.modes.br.ai;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.core.EvoShieldSystem;
import com.provinggrounds.core.PgServerCompat;
import com.provinggrounds.gun.PgGunOps;
import com.provinggrounds.item.BackpackItem;
import com.provinggrounds.modes.BattleRoyaleMode;
import com.provinggrounds.modes.br.Backpack;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.util.TriState;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 檔案: AiBag.java
 * 目的: AI 的背包整理（安全空檔每秒一次）：丟掉用不到口徑的子彈、淘汰下來的低階護甲／背包／配件、超過上限的
 *       醫療品（6）與投擲物（4）、沒有戰術用途的雜物；附近有缺的隊友就改成帶去給他。
 *       自己丟出去的東西 30 秒內不撿回來（隊友照常可以撿）。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID)
public final class AiBag {

    static final int MAX_MEDICAL = 6, MAX_BATTERIES = 2, MAX_THROWABLES = 4;
    private static final int IGNORE_TICKS = 600;

    /** 自己丟過的東西：實體編號、種類、位置（掉落物合併後編號會變）。 */
    private record Dropped(UUID entity, Item item, Vec3 pos, long until) {}

    private final AiBrain brain;
    private final AiPlayer self;
    private final List<Dropped> dropped = new ArrayList<>();
    private int discarded;

    AiBag(AiBrain brain) {
        this.brain = brain;
        this.self = brain.self;
    }

    /** 這個掉落物是不是自己剛丟的。 */
    boolean ignores(ItemEntity e) {
        long now = self.level().getServer().getTickCount();
        dropped.removeIf(d -> d.until() <= now);
        for (Dropped d : dropped) {
            if (d.entity().equals(e.getUUID()) || (e.getItem().is(d.item()) && e.position().distanceToSqr(d.pos()) < 9)) return true;
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof AiPlayer ai)) return;
        if (ai.ignoresDrop(event.getItemEntity())) {
            event.setCanPickup(TriState.FALSE);
            return;
        }
        // U-01：子彈只撿自己槍用得到、而且還沒滿 6 彈匣的（沒有槍時一律不撿，留給別人）
        ItemStack s = event.getItemEntity().getItem();
        if (s.is(GunCompat.AMMO) && !AiAmmoManager.accepts(ai, s)) event.setCanPickup(TriState.FALSE);
    }

    /** 記住自己丟出去的掉落物。 */
    void remember(ItemEntity e) {
        dropped.add(new Dropped(e.getUUID(), e.getItem().getItem(), e.position(), self.level().getServer().getTickCount() + IGNORE_TICKS));
        if (dropped.size() > 40) dropped.remove(0);
    }

    int discarded() { return discarded; }

    /** 每秒一次；不在交戰、打藥、投擲、讀祭壇時才整理。 */
    void tick() {
        if ((brain.now + self.getId()) % 20 != 0 || self.isUsingItem() || brain.support.isHealing() || brain.combat.throwing() || brain.closeThreat()
            || brain.board.altar != null || brain.senses.alert != null
            || brain.senses.contacts.values().stream().anyMatch(c -> brain.now - c.seenTick < 100)) return;
        if (AiAmmoManager.purgeUnusedAndExcessAmmo(brain)) return; // U-02：用不到的口徑與超額備彈（換槍、開完箱後下一秒就會處理）
        if (AiAmmoManager.tryRedistributeWithSquad(brain)) return; // U-03：脫戰 6 格內同口徑均分
        Inventory inv = self.getInventory();
        int medical = AiItems.countMedical(self), throwables = AiItems.countThrowables(self);
        // 超量醫療品：先丟回復量小的（AI-2），再丟 CAR，Surv12 最後
        for (float kind : new float[] { 20, 50, 100 }) {
            for (int i = 35; i >= 0 && medical > MAX_MEDICAL; i--) {
                ItemStack s = inv.getItem(i);
                if (!AiItems.usable(self, i) || !AiItems.isMedical(s) || AiItems.healAmount(s) != kind) continue;
                if (brain.loot.reserved(s)) return; // 已經在帶去給隊友
                int extra = Math.min(s.getCount(), medical - MAX_MEDICAL);
                medical -= extra;
                discard(s, extra);
                return; // 一次丟一種
            }
        }
        for (int i = 35; i >= 0 && AiItems.countBatteries(self) > MAX_BATTERIES; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !AiItems.isBattery(s) || brain.loot.reserved(s)) continue;
            discard(s, Math.min(s.getCount(), AiItems.countBatteries(self) - MAX_BATTERIES));
            return;
        }
        // 其他：只有戰鬥用得到的種類留著
        for (int i = 35; i >= 0 && throwables > MAX_THROWABLES; i--) {
            ItemStack s = inv.getItem(i);
            if (!AiItems.usable(self, i) || !s.is(HotbarRules.THROWABLE)) continue;
            if (brain.loot.reserved(s)) return;
            discard(s, Math.min(s.getCount(), throwables - MAX_THROWABLES));
            return;
        }
        for (int i = 5; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !AiItems.usable(self, i) || brain.loot.reserved(s) || !useless(s)) continue;
            discard(s, s.getCount());
            return;
        }
    }

    private boolean useless(ItemStack s) {
        if (s.getItem() instanceof BackpackItem) return Backpack.level(s) <= Backpack.level(self);
        EquipmentSlot armorSlot = EvoShieldSystem.armorSlot(s);
        if (armorSlot != null) {
            return AiItems.armorScore(s) <= AiItems.armorScore(self.getItemBySlot(armorSlot)) + 0.1;
        }
        if (s.is(GunCompat.AMMO)) { // 手上的槍都用不到的口徑；還沒有槍時先留著
            boolean anyGun = false;
            for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
                ItemStack gun = self.getInventory().getItem(g);
                if (!AiItems.isGun(gun)) continue;
                anyGun = true;
                if (PgGunOps.isAmmoFor(gun, s)) return false;
            }
            return anyGun;
        }
        if (GunCompat.isAttachment(s)) {
            for (int g = HotbarRules.LARGE_A; g <= HotbarRules.LARGE_B; g++) {
                if (AiItems.attachmentUpgrade(self.getInventory().getItem(g), s)) return false;
            }
            return true;
        }
        // 其他：只有戰鬥用得到的種類留著
        return HotbarRules.kind(s) == HotbarRules.Kind.OTHER && !AiItems.isGun(s);
    }

    /** 丟掉；附近有缺這樣東西的隊友就改成帶去給他。 */
    void discard(ItemStack s, int count) {
        for (AiPlayer mate : TeamBlackboard.mates(self)) {
            if (mate == self || mate.distanceTo(self) > 24 || BattleRoyaleMode.get().isDowned(mate.getUUID())
                || !AiLoot.wants(mate, s)) continue;
            if (brain.loot.queueParcel(mate, s, count)) return;
        }
        ItemStack part = s.split(count);
        ItemEntity thrown = self.drop(part, false, net.minecraft.util.Prediction.SERVER_ONLY);
        if (thrown != null) {
            remember(thrown);
            discarded += count;
        }
    }
}
