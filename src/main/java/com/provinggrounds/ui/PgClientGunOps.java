package com.provinggrounds.ui;

import com.provinggrounds.gun.PgWeaponRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * 檔案: PgClientGunOps.java
 * 目的: 計畫書 v0.47.0 47-07 客戶端原生槍械輔助操作介面：
 *   供攀爬、飛撲、走火詛咒與近戰動作判定呼叫。
 */
public final class PgClientGunOps {

    private PgClientGunOps() {}

    public static void forceShoot(LocalPlayer player) {
        ClientGunInput.forceSingleShot(player);
    }

    public static void cancelForClimb(LocalPlayer player) {
        ClientGunHudAndAds.cancelForClimb(player);
    }

    public static boolean aiming() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && PgWeaponRuntime.adsProgress(mc.player) > 0.02f;
    }

    public static boolean recentlyShot() {
        return (System.currentTimeMillis() - PgWeaponRuntime.clientLastShootTimeMs()) < 300L;
    }
}
