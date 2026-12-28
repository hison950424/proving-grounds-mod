package com.provinggrounds.network;

import com.provinggrounds.modes.br.HotbarRules;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 檔案: DropAmountPacket.java　目的: 背包畫面丟棄指定數量（0.71.0）：從自己物品欄某格拿出 amount 個丟在腳邊（一個掉落物）。 */
public record DropAmountPacket(int containerId, int slotId, int amount) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(slotId);
        buf.writeVarInt(amount);
    }

    public static DropAmountPacket decode(FriendlyByteBuf buf) {
        return new DropAmountPacket(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null || p.containerMenu.containerId != containerId || amount <= 0) return;
            if (slotId < 0 || slotId >= p.containerMenu.slots.size()) return;
            var slot = p.containerMenu.slots.get(slotId);
            if (slot.container != p.getInventory() || !slot.hasItem() || !slot.mayPickup(p)) return;
            ItemStack st = slot.getItem();
            // 團隊模式：照各模式的丟棄規則（槍、刀、投擲物、補品等不能丟；特殊道具丟出即銷毀）
            var arena = com.provinggrounds.modes.arena.ArenaManager.current();
            boolean inArena = arena != null && arena.isParticipant(p.getUUID());
            boolean isSpecial = HotbarRules.kind(st) == HotbarRules.Kind.SPECIAL;
            boolean destroySpecial = inArena && isSpecial && !arena.specialsDroppable();
            if (inArena && !destroySpecial && arena.handleToss(p, st)) {
                p.displayClientMessage(net.minecraft.network.chat.Component.literal("這個物品不能丟棄").withStyle(net.minecraft.ChatFormatting.RED), true);
                return;
            }
            ItemStack out = st.split(Math.min(amount, st.getCount()));
            if (st.isEmpty()) slot.set(ItemStack.EMPTY); else slot.setChanged();
            if (destroySpecial) {
                p.displayClientMessage(net.minecraft.network.chat.Component.literal("特殊道具已銷毀").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            } else {
                var dropped = HotbarRules.dropAtFeet(p, out);
                if (inArena) arena.onTossed(p, dropped); // 槍王之王：丟出的槍只有自己能撿
            }
            p.containerMenu.broadcastChanges();
        });
        ctx.get().setPacketHandled(true);
    }
}
