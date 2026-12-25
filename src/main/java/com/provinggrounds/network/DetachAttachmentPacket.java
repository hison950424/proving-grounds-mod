package com.provinggrounds.network;

import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: DetachAttachmentPacket.java
 * 目的: 背包畫面（PackScreen）點槍上的配件欄：拆下那個部位的配件放進背包（放不下掉腳邊）。只能拆自己物品欄裡的槍。
 */
public record DetachAttachmentPacket(int containerId, int slotId, String type) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(slotId);
        buf.writeUtf(type, 32);
    }

    public static DetachAttachmentPacket decode(FriendlyByteBuf buf) {
        return new DetachAttachmentPacket(buf.readVarInt(), buf.readVarInt(), buf.readUtf(32));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null || p.containerMenu.containerId != containerId) return;
            if (slotId < 0 || slotId >= p.containerMenu.slots.size()) return;
            var slot = p.containerMenu.slots.get(slotId);
            if (slot.container != p.getInventory() && !p.isCreative()) return;
            ItemStack gun = slot.getItem();
            if (gun.isEmpty() || GunCompat.classify(gun) == com.provinggrounds.compat.GunClass.NONE) return;
            ItemStack att = GunCompat.removeAttachment(p, gun, type);
            if (att.isEmpty()) {
                p.displayClientMessage(Component.literal("這個配件拆不下來").withStyle(net.minecraft.ChatFormatting.RED), true);
                return;
            }
            if (HotbarRules.active(p)) HotbarRules.insert(p, att);
            else p.getInventory().add(att);
            if (!att.isEmpty()) HotbarRules.dropAtFeet(p, att);
            slot.setChanged();
            p.containerMenu.broadcastChanges();
            p.containerMenu.sendAllDataToRemote();
        });
        ctx.get().setPacketHandled(true);
    }
}
