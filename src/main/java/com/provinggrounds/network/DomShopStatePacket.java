package com.provinggrounds.network;

import com.provinggrounds.client.ClientDomShop;
import com.provinggrounds.modes.arena.DomShop;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: DomShopStatePacket.java
 * 目的: 伺服器 → 客戶端。佔點商店的狀態（每 10 tick 隨 HUD 一起送）：能不能下單、準備狀態、護甲與耐久、
 *   各商品本回合購買數／可退數／持有數。phase：0 結算、1 準備、2 戰鬥；-1 = 不是佔點（客戶端清掉）。
 */
public record DomShopStatePacket(byte phase, boolean canBuy, boolean pending, boolean ready, int readyCount, int readyTotal,
                                 boolean readyAllowed, int armorLevel, boolean armorRefundable, float capLoss, int repairCost,
                                 int[] bought, int[] refundable, int[] held) {

    private static final int N = DomShop.Product.values().length;

    public static final DomShopStatePacket NONE = new DomShopStatePacket((byte) -1, false, false, false, 0, 0, false, 0, false, 0f, 0,
        new int[N], new int[N], new int[N]);

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(phase);
        if (phase < 0) return;
        buf.writeByte((canBuy ? 1 : 0) | (pending ? 2 : 0) | (ready ? 4 : 0) | (readyAllowed ? 8 : 0) | (armorRefundable ? 16 : 0));
        buf.writeVarInt(readyCount);
        buf.writeVarInt(readyTotal);
        buf.writeVarInt(armorLevel);
        buf.writeFloat(capLoss);
        buf.writeVarInt(repairCost);
        for (int i = 0; i < N; i++) {
            buf.writeVarInt(bought[i]);
            buf.writeVarInt(refundable[i]);
            buf.writeVarInt(held[i]);
        }
    }

    public static DomShopStatePacket decode(FriendlyByteBuf buf) {
        byte phase = buf.readByte();
        if (phase < 0) return NONE;
        int f = buf.readByte();
        int rc = buf.readVarInt(), rt = buf.readVarInt(), armor = buf.readVarInt();
        float loss = buf.readFloat();
        int repair = buf.readVarInt();
        int[] bought = new int[N], refundable = new int[N], held = new int[N];
        for (int i = 0; i < N; i++) {
            bought[i] = buf.readVarInt();
            refundable[i] = buf.readVarInt();
            held[i] = buf.readVarInt();
        }
        return new DomShopStatePacket(phase, (f & 1) != 0, (f & 2) != 0, (f & 4) != 0, rc, rt, (f & 8) != 0, armor, (f & 16) != 0,
            loss, repair, bought, refundable, held);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> ClientDomShop.set(this));
        ctx.get().setPacketHandled(true);
    }
}
