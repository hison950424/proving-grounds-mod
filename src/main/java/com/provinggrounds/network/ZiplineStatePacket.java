package com.provinggrounds.network;

import com.provinggrounds.ui.ClientZipline;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 伺服器 → 自己的客戶端（第 26 批）：開始騎乘（riding＝true，帶線兩端、起點、方向）或結束（riding＝false，帶放手時的速度）。
 */
public record ZiplineStatePacket(boolean riding, Vec3 a, Vec3 b, double t, int dir, Vec3 releaseVel) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(riding);
        buf.writeDouble(a.x); buf.writeDouble(a.y); buf.writeDouble(a.z);
        buf.writeDouble(b.x); buf.writeDouble(b.y); buf.writeDouble(b.z);
        buf.writeDouble(t);
        buf.writeByte(dir);
        buf.writeDouble(releaseVel.x); buf.writeDouble(releaseVel.y); buf.writeDouble(releaseVel.z);
    }

    public static ZiplineStatePacket decode(FriendlyByteBuf buf) {
        boolean r = buf.readBoolean();
        Vec3 a = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        Vec3 b = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        double t = buf.readDouble();
        int dir = buf.readByte();
        Vec3 v = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        return new ZiplineStatePacket(r, a, b, t, dir, v);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> ClientZipline.onState(this));
        ctx.get().setPacketHandled(true);
    }
}
