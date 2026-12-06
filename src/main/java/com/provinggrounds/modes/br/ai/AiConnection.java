package com.provinggrounds.modes.br.ai;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

import javax.annotation.Nullable;

/**
 * 檔案: AiConnection.java
 * 目的: AI 敵人用的假網路連線：沒有對面的電腦，所有送給它的封包直接丟掉。
 *       掛在記憶體通道（EmbeddedChannel）上，讓遊戲與其他模組照一般玩家處理而不會出錯。
 */
public final class AiConnection extends Connection {

    public AiConnection() {
        super(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(this); // 建立通道時會回頭把 channel 設定好
    }

    @Override
    public void send(Packet<?> packet) {}

    @Override
    public void send(Packet<?> packet, @Nullable ChannelFutureListener listener) {}
}
