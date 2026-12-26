package com.provinggrounds.ui;

import com.provinggrounds.core.EquipLock;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * 檔案: ClientGrenadeBusy.java（只在客戶端呼叫）
 * 目的: 客戶端預測「手榴彈還不能用」（取出動畫中、剛丟完等下一顆），和伺服器 EquipLock.grenadeLocked 同一套時間，
 *   避免畫面先拔銷、伺服器卻拒絕。不使用原版物品冷卻（切換限制交給 TaCZ 動畫流程）。
 */
public final class ClientGrenadeBusy {
    private ClientGrenadeBusy() {}

    public static boolean busy(Player p) {
        if (!(p instanceof LocalPlayer lp) || lp.isCreative()) return false;
        return ClientEquipAnim.raised(lp, 0f) < 1f || ClientGrenadeHand.sinceThrow(lp) < 7 + EquipLock.GRENADE_DRAW;
    }
}
