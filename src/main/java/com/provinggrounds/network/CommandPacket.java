package com.provinggrounds.network;

import com.provinggrounds.modes.arena.CommandControl;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 檔案: CommandPacket.java
 * 目的: 客戶端 → 伺服器：團隊模式（團隊死鬥、佔點）對自己指揮的 AI 下指令。
 *   type＝{@link CommandControl.Type} 的編號；hasPoint＝準心有沒有指到位置（x,y,z 是準心位置）。
 *   能不能下令、對哪些 AI 下令，一律由伺服器 {@link CommandControl#issue} 判斷，客戶端送什麼都不信。
 */
public record CommandPacket(byte type, boolean hasPoint, double x, double y, double z) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(type);
        buf.writeBoolean(hasPoint);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static CommandPacket decode(FriendlyByteBuf buf) {
        return new CommandPacket(buf.readByte(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer p = ctx.get().getSender();
            if (p == null) return;
            CommandControl.Type t = CommandControl.Type.byId(type);
            if (t == null) return;
            Vec3 at = null;
            if (hasPoint && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && p.position().distanceToSqr(x, y, z) <= PingPacket.MAX_RANGE * PingPacket.MAX_RANGE) at = new Vec3(x, y, z);
            CommandControl.issue(p, t, at);
        });
        ctx.get().setPacketHandled(true);
    }
}
