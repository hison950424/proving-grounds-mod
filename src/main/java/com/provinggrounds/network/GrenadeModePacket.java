package com.provinggrounds.network;

import com.provinggrounds.item.GrenadeItem;
import com.provinggrounds.item.GrenadeMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 客戶端 → 伺服器：拿著手榴彈按左鍵切換高拋／低拋（伺服器按玩家記，計畫書 47）。 */
public record GrenadeModePacket(boolean low) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(low);
    }

    public static GrenadeModePacket decode(FriendlyByteBuf buf) {
        return new GrenadeModePacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) return;
            boolean heldSpecial = com.provinggrounds.special.SpecialPreviewManager.isPreviewing(p); // 特殊道具丟出類也用同一個高低拋狀態
            if (!heldSpecial && !(p.getMainHandItem().getItem() instanceof GrenadeItem) && !(p.getMainHandItem().getItem() instanceof com.provinggrounds.item.RopeLadderItem)) return;
            GrenadeMode.set(p, low);
        });
        ctx.get().setPacketHandled(true);
    }
}
