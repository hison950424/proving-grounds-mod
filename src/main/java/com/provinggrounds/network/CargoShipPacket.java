package com.provinggrounds.network;

import com.provinggrounds.client.ClientCargoShip;
import com.provinggrounds.data.HarborPort;
import com.provinggrounds.modes.br.CargoShip;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/** 伺服器 → 所有客戶端（第 29 批）：貨輪目前的階段與已過時間（階段變化與每秒各送一次），客戶端據此推算船與吊臂位置。site＝null 表示沒有貨輪。 */
public record CargoShipPacket(@Nullable HarborPort.Site site, CargoShip.Phase phase, int age, int sailTicks, int containers) {

    public static CargoShipPacket none() { return new CargoShipPacket(null, CargoShip.Phase.NONE, 0, 1, 0); }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(phase.ordinal());
        buf.writeBoolean(site != null);
        if (site == null) return;
        for (int i : new int[] { site.ox(), site.oz(), site.turn(), site.waterY(), site.walk(), site.rise(), site.side(), site.runU(), site.runV(), age, sailTicks, containers }) buf.writeInt(i);
    }

    public static CargoShipPacket decode(FriendlyByteBuf buf) {
        CargoShip.Phase[] all = CargoShip.Phase.values();
        CargoShip.Phase phase = all[Math.floorMod(buf.readByte(), all.length)];
        if (!buf.readBoolean()) return none();
        HarborPort.Site s = new HarborPort.Site(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt());
        return new CargoShipPacket(s, phase, buf.readInt(), Math.max(1, buf.readInt()), buf.readInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> ClientCargoShip.set(this));
        ctx.get().setPacketHandled(true);
    }
}
