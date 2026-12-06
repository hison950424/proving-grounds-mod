package com.provinggrounds.client;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/**
 * 檔案: ClientNetworkSender.java
 * 目的: 客戶端專用封包發送橋接（僅在 FMLEnvironment.getDist() == Dist.CLIENT 時由 PGNetwork 呼叫），
 *   避免共用端 PGNetwork 直接匯入 ClientPacketDistributor。
 */
public final class ClientNetworkSender {

    private ClientNetworkSender() {}

    public static void sendToServer(CustomPacketPayload payload) {
        ClientPacketDistributor.sendToServer(payload);
    }
}
