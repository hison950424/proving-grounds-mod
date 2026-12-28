package com.provinggrounds.client;

import com.provinggrounds.modes.arena.GunLoadout;
import com.provinggrounds.modes.arena.TdmArsenal;

/**
 * 檔案: ClientGunLoadout.java
 * 目的: 客戶端收到的團隊死鬥配槍（純資料，專用伺服器載入也不會崩潰）。選槍畫面打開時複製一份來改。
 */
public final class ClientGunLoadout {

    private static volatile GunLoadout saved = new GunLoadout();
    private static volatile boolean heavy;

    public static final TdmArsenal ARSENAL = new TdmArsenal(() -> heavy);

    private ClientGunLoadout() {}

    public static void set(GunLoadout l, boolean heavyAllowed) {
        saved = l;
        heavy = heavyAllowed;
    }

    /** 玩家改了配法：先記在本機（馬上重開畫面也看得到），再送給伺服器；伺服器會回傳檢查後的內容。 */
    public static void save(GunLoadout l) {
        saved = GunLoadout.fromTag(l.toTag());
        com.provinggrounds.network.PGNetwork.sendToServer(new com.provinggrounds.network.GunLoadoutPacket(l.toTag(), heavy));
    }

    /** 目前配法的副本（可以直接改）。 */
    public static GunLoadout copy() {
        return GunLoadout.fromTag(saved.toTag()).sanitize(ARSENAL);
    }
}
