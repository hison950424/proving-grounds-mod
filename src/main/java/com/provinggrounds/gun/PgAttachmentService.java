package com.provinggrounds.gun;

import com.provinggrounds.modes.br.HotbarRules;
import com.provinggrounds.registry.PgSounds;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * 檔案: PgAttachmentService.java
 * 目的: 計畫書 47-06 伺服器端五大槽位配件裝卸與擴容彈匣卸下時溢出子彈退回背包邏輯。
 */
public final class PgAttachmentService {

    public static final int ACTION_INSTALL = 0;
    public static final int ACTION_DETACH = 1;

    public record MagAdjustResult(int clampedAmmo, int refundedBullets) {}

    private PgAttachmentService() {}

    /** 當更換或卸除彈匣配件導致最大彈量縮小，將超過新上限的彈匣內子彈無損退回。 */
    public static MagAdjustResult computeMagAdjust(int currentAmmo, int newMaxMagazine) {
        int max = Math.max(1, newMaxMagazine);
        int cur = Math.max(0, currentAmmo);
        if (cur <= max) return new MagAdjustResult(cur, 0);
        return new MagAdjustResult(max, cur - max);
    }

    public static void handleAction(@Nullable ServerPlayer player, int action, int slotOrdinal, int invIndex) {
        if (player == null || !player.isAlive() || player.isSpectator()) return;
        if (slotOrdinal < 0 || slotOrdinal >= AttachmentSlot.values().length) return;
        ItemStack gun = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(gun)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(gun);
        if (def == null) return;

        PgReloadManager.cancelReload(player, gun);
        AttachmentSlot slot = AttachmentSlot.values()[slotOrdinal];

        if (action == ACTION_INSTALL) {
            installFromInventory(player, gun, def, slot, invIndex);
        } else if (action == ACTION_DETACH) {
            detachSlot(player, gun, def, slot);
        }
    }

    private static void installFromInventory(ServerPlayer player, ItemStack gun, WeaponDefinition def,
                                             AttachmentSlot targetSlot, int invIndex) {
        Inventory inv = player.getInventory();
        if (invIndex < 0 || invIndex >= 36) return;
        ItemStack attStack = inv.getItem(invIndex);
        if (!(attStack.getItem() instanceof PgAttachmentItem pgAtt) || pgAtt.slot() != targetSlot) return;

        String attachId = GunDataHelper.getAttachmentItemId(attStack);
        if (attachId == null || !def.isAttachmentAllowed(targetSlot, attachId)) return;

        String oldId = GunDataHelper.getAttachment(gun, targetSlot);
        GunDataHelper.setAttachment(gun, targetSlot, attachId);
        attStack.shrink(1);

        if (oldId != null && !oldId.isBlank()) {
            ItemStack returned = GunDataHelper.createAttachmentStack(oldId);
            giveOrDrop(player, returned);
        }

        refundOverflowAmmoIfNeeded(player, gun, def);
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        player.inventoryMenu.broadcastChanges();
        player.inventoryMenu.sendAllDataToRemote();
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            PgSounds.WEAPON_ATTACH_EQUIP.get(), SoundSource.PLAYERS, 0.70f, 1.0f);
    }

    private static void detachSlot(ServerPlayer player, ItemStack gun, WeaponDefinition def, AttachmentSlot slot) {
        String existing = GunDataHelper.getAttachment(gun, slot);
        if (existing == null || existing.isBlank()) return;

        GunDataHelper.setAttachment(gun, slot, null);
        ItemStack returned = GunDataHelper.createAttachmentStack(existing);
        giveOrDrop(player, returned);
        refundOverflowAmmoIfNeeded(player, gun, def);

        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        player.inventoryMenu.broadcastChanges();
        player.inventoryMenu.sendAllDataToRemote();
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
            PgSounds.WEAPON_ATTACH_DETACH.get(), SoundSource.PLAYERS, 0.65f, 1.0f);
    }

    /** 切換手持槍械已安裝戰術紅外線（laser_sight）的開關並同步 Data Component。 */
    public static void toggleLaser(@Nullable ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return;
        ItemStack gun = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(gun) || !GunDataHelper.hasLaserSight(gun)) return;
        boolean enabled = GunDataHelper.toggleLaser(gun);
        player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
            PgSounds.WEAPON_LASER_TOGGLE.get(), SoundSource.PLAYERS, 0.55f, enabled ? 1.08f : 0.92f);
        player.sendOverlayMessage(
            Component.literal("戰術紅外線：" + (enabled ? "開啟" : "關閉"))
                .withStyle(enabled ? ChatFormatting.RED : ChatFormatting.GRAY)
        );
    }

    private static void refundOverflowAmmoIfNeeded(ServerPlayer player, ItemStack gun, WeaponDefinition def) {
        int newMax = GunDataHelper.getMaxMagazine(gun);
        int curAmmo = GunDataHelper.getAmmoCount(gun);
        MagAdjustResult res = computeMagAdjust(curAmmo, newMax);
        if (res.refundedBullets() > 0) {
            GunDataHelper.setAmmoCount(gun, res.clampedAmmo());
            int left = res.refundedBullets();
            while (left > 0) {
                int batch = Math.min(64, left);
                giveOrDrop(player, GunDataHelper.createAmmoStack(def.ammoType(), batch));
                left -= batch;
            }
        }
    }

    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!player.getInventory().add(stack)) {
            com.provinggrounds.core.PgServerCompat.dropItem(player, stack, false);
        }
    }
}
