package com.provinggrounds.client;

import com.provinggrounds.network.DomShopStatePacket;

/**
 * 檔案: ClientDomShop.java
 * 目的: 客戶端保存的佔點商店狀態（純資料，專用伺服器載入也不會崩潰）。商店畫面每 tick 比對 version 決定要不要重畫。
 */
public final class ClientDomShop {

    private static volatile DomShopStatePacket state = DomShopStatePacket.NONE;
    private static volatile int version;

    private ClientDomShop() {}

    public static void set(DomShopStatePacket p) {
        state = p;
        version++;
    }

    public static DomShopStatePacket get() { return state; }

    public static int version() { return version; }

    /** 正在進行佔點。 */
    public static boolean active() { return state.phase() >= 0; }

    public static void clear() { set(DomShopStatePacket.NONE); }
}
