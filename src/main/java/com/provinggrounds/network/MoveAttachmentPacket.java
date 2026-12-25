package com.provinggrounds.network;

import com.provinggrounds.compat.GunClass;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: MoveAttachmentPacket.java
 * 目的: 背包畫面把一把槍上已裝的配件拖到另一把槍：移過去；目標部位已有配件就兩邊交換（雙方都裝得上才換）。
 *   兩把槍都必須是自己物品欄裡的槍。裝不上、拆不下就提示並還原，不改變任何東西。
 */
public record MoveAttachmentPacket(int containerId, int srcSlot, int dstSlot, String type) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(srcSlot);
        buf.writeVarInt(dstSlot);
        buf.writeUtf(type, 32);
    }

    public static MoveAttachmentPacket decode(FriendlyByteBuf buf) {
        return new MoveAttachmentPacket(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(32));
    }

    private static void fail(ServerPlayer p, String msg) {
        p.displayClientMessage(Component.literal(msg).withStyle(net.minecraft.ChatFormatting.RED), true);
        p.containerMenu.sendAllDataToRemote();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null || p.containerMenu.containerId != containerId || srcSlot == dstSlot) return;
            var slots = p.containerMenu.slots;
            if (srcSlot < 0 || srcSlot >= slots.size() || dstSlot < 0 || dstSlot >= slots.size()) return;
            var a = slots.get(srcSlot);
            var b = slots.get(dstSlot);
            if (a.container != p.getInventory() || b.container != p.getInventory()) return;
            ItemStack srcGun = a.getItem(), dstGun = b.getItem();
            if (GunCompat.classify(srcGun) == GunClass.NONE || GunCompat.classify(dstGun) == GunClass.NONE) return;
            ItemStack inst = GunCompat.installedAttachmentStack(srcGun, type);
            if (inst.isEmpty()) return;
            if (!GunCompat.allowedAttachmentTypes(dstGun).contains(type) || !GunCompat.canAttach(dstGun, inst)) {
                fail(p, "那把槍不能裝這個配件");
                return;
            }
            ItemStack there = GunCompat.installedAttachmentStack(dstGun, type);
            if (!there.isEmpty() && !GunCompat.canAttach(srcGun, there)) {
                fail(p, "兩把槍的配件無法互換");
                return;
            }
            ItemStack att = GunCompat.removeAttachment(p, srcGun, type);
            if (att.isEmpty()) { fail(p, "這個配件拆不下來"); return; }
            ItemStack old = GunCompat.installAttachment(p, dstGun, att);
            if (old == null) { // 裝不上：原樣裝回去
                GunCompat.installAttachment(p, srcGun, att);
                fail(p, "這把槍現在不能改裝");
                return;
            }
            if (!old.isEmpty()) {
                ItemStack back = GunCompat.installAttachment(p, srcGun, old);
                if (back == null) { // 理論上不會發生（前面檢查過）：舊配件放進背包，不讓它消失
                    if (HotbarRules.active(p)) HotbarRules.insert(p, old); else p.getInventory().add(old);
                    if (!old.isEmpty()) HotbarRules.dropAtFeet(p, old);
                }
            }
            a.setChanged();
            b.setChanged();
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_IRON,
                net.minecraft.sounds.SoundSource.PLAYERS, 0.6f, 1.4f);
            p.containerMenu.broadcastChanges();
            p.containerMenu.sendAllDataToRemote();
        });
        ctx.get().setPacketHandled(true);
    }
}
