package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.ClientProneData;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.core.DiveLock;
import com.provinggrounds.core.WallClimb;
import com.provinggrounds.gun.FireMode;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.PgBulletBallistics;
import com.provinggrounds.gun.PgReloadManager;
import com.provinggrounds.gun.PgWeaponRuntime;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.network.C2SSetAdsPacket;
import com.provinggrounds.network.C2SStartReloadPacket;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.special.ActionLock;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/**
 * 檔案: ClientGunHudAndAds.java
 * 目的: 計畫書 47-05 / 47-06 客戶端換彈按鍵(R)、配件改裝快捷鍵(Z)、開鏡平滑 FOV 縮放、
 *   高倍鏡十字遮罩、動態身法準心與右下角槍枝彈藥 HUD。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientGunHudAndAds {

    public static final KeyMapping RELOAD_KEY = new KeyMapping(
        "key.provinggrounds.reload",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_R,
        PgClientCompat.KEY_CATEGORY);

    public static final KeyMapping ATTACH_MENU_KEY = new KeyMapping(
        "key.provinggrounds.attachments",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_Z,
        PgClientCompat.KEY_CATEGORY);

    private static float adsSmooth;
    private static boolean prevServerAdsSent;
    private static long lastAdsRefreshMs;
    private static long lastRenderNs;

    private ClientGunHudAndAds() {}

    public static void requestReloadFromTrigger() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && GunDataHelper.isNativeGun(mc.player.getMainHandItem())) {
            PGNetwork.sendToServer(new C2SStartReloadPacket());
        }
    }

    public static void cancelForClimb(Player player) {
        adsSmooth = 0f;
        if (prevServerAdsSent) {
            prevServerAdsSent = false;
            PGNetwork.sendToServer(new C2SSetAdsPacket(false));
        }
        PgWeaponRuntime.setClientAdsProgress(0f);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null) {
            adsSmooth = 0f;
            if (prevServerAdsSent) prevServerAdsSent = false;
            PgWeaponRuntime.setClientAdsProgress(0f);
            return;
        }

        ItemStack held = player.getMainHandItem();
        boolean holdsGun = GunDataHelper.isNativeGun(held);

        while (RELOAD_KEY.consumeClick()) {
            if (mc.gui.screen() == null && holdsGun && !ActionLock.blocksActions(player) && !DiveLock.weaponsLocked(player)) {
                PGNetwork.sendToServer(new C2SStartReloadPacket());
            }
        }

        while (ATTACH_MENU_KEY.consumeClick()) {
            if (mc.gui.screen() == null && holdsGun && !ActionLock.blocksActions(player)) {
                mc.gui.setScreen(new PgAttachmentScreen());
            }
        }

        boolean wantAds = holdsGun
            && mc.gui.screen() == null
            && mc.options.keyUse.isDown()
            && !ActionLock.blocksActions(player)
            && !DiveLock.weaponsLocked(player)
            && !GunDataHelper.isReloading(held)
            && !player.hasEffect(SpecialRegistry.NO_ADS);

        long nowMs = System.currentTimeMillis();
        if (wantAds != prevServerAdsSent || (wantAds && (nowMs - lastAdsRefreshMs) >= 150L)) {
            prevServerAdsSent = wantAds;
            lastAdsRefreshMs = nowMs;
            PGNetwork.sendToServer(new C2SSetAdsPacket(wantAds));
        }
        if (!holdsGun) {
            adsSmooth = 0f;
            PgWeaponRuntime.setClientAdsProgress(0f);
        }
    }

    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        double dtSec = lastRenderNs == 0 ? 0.016 : Math.min(0.05, (now - lastRenderNs) / 1.0e9);
        lastRenderNs = now;

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !GunDataHelper.isNativeGun(player.getMainHandItem())) {
            adsSmooth = 0f;
            PgWeaponRuntime.setClientAdsProgress(0f);
            return;
        }
        ItemStack held = player.getMainHandItem();
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        int adsTicks = stats != null ? stats.adsTicks() : 5;
        float speed = (float) (20.0 / Math.max(1, adsTicks));
        float target = prevServerAdsSent ? 1.0f : 0.0f;
        if (adsSmooth < target) {
            adsSmooth = Math.min(target, adsSmooth + speed * (float) dtSec);
        } else if (adsSmooth > target) {
            adsSmooth = Math.max(target, adsSmooth - speed * (float) dtSec);
        }
        PgWeaponRuntime.setClientAdsProgress(adsSmooth);
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || adsSmooth <= 0.001f) return;
        ItemStack held = player.getMainHandItem();
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (stats == null) return;
        double fovMult = Mth.lerp(adsSmooth, 1.0, stats.adsFovMultiplier());
        event.setFOV((float) (event.getFOV() * fovMult));
    }

    public static final GuiLayer OVERLAY = (gfx, partialTick) -> {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (mc.gui.hud.isHidden() || player == null || player.hasEffect(SpecialRegistry.HUD_JAM)) return;
        int sw = gfx.guiWidth(), sh = gfx.guiHeight();
        ItemStack held = player.getMainHandItem();
        if (!GunDataHelper.isNativeGun(held)) return;
        WeaponDefinition def = GunDataHelper.resolveWeapon(held);
        WeaponDefinition.EffectiveStats stats = GunDataHelper.getEffectiveStats(held);
        if (def == null || stats == null) return;

        // 1. 高倍鏡十字遮罩（>= 2.1x 倍鏡即 adsFovMultiplier <= 0.48）
        if (adsSmooth > 0.72f && stats.adsFovMultiplier() <= 0.48) {
            renderHighPowerScopeMask(gfx, sw, sh, (adsSmooth - 0.72f) / 0.28f);
        } else if (adsSmooth < 0.75f) {
            // 2. 動態散布準心（完全開鏡時隱藏外部十字）
            renderDynamicCrosshair(gfx, player, def, stats, sw, sh);
        }

        // 3. 右下角武器狀態 HUD
        renderWeaponStatusPanel(gfx, mc.font, player, held, def, stats, sw, sh);
    };

    private static void renderDynamicCrosshair(GuiGraphicsExtractor gfx, Player player, WeaponDefinition def,
                                               WeaponDefinition.EffectiveStats stats, int sw, int sh) {
        double spreadDeg = PgBulletBallistics.computeSpreadDeg(
            def, stats,
            adsSmooth > 0.4f,
            player.isCrouching(),
            ClientProneData.isProne(player.getUUID()),
            player.isSprinting(),
            !player.onGround(),
            WallClimb.isSliding(player)
        );
        int gap = Mth.clamp((int) Math.round(4.0 + spreadDeg * 4.5), 3, 28);
        int len = 5;
        int cx = sw / 2;
        int cy = sh / 2;
        int col = 0xE6FFFFFF;
        int outline = 0x99000000;

        // 中心小點
        gfx.fill(cx - 1, cy - 1, cx + 1, cy + 1, col);
        // 上下左右四刻度
        fillOutlined(gfx, cx, cy - gap - len, cx + 1, cy - gap, col, outline);
        fillOutlined(gfx, cx, cy + gap + 1, cx + 1, cy + gap + 1 + len, col, outline);
        fillOutlined(gfx, cx - gap - len, cy, cx - gap, cy + 1, col, outline);
        fillOutlined(gfx, cx + gap + 1, cy, cx + gap + 1 + len, cy + 1, col, outline);
    }

    private static void fillOutlined(GuiGraphicsExtractor gfx, int x0, int y0, int x1, int y1, int col, int outline) {
        gfx.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, outline);
        gfx.fill(x0, y0, x1, y1, col);
    }

    private static void renderHighPowerScopeMask(GuiGraphicsExtractor gfx, int sw, int sh, float alphaFrac) {
        int a = Mth.clamp(Math.round(alphaFrac * 225.0f), 0, 225);
        int maskCol = (a << 24) | 0x05070B;
        int cx = sw / 2;
        int cy = sh / 2;
        int radius = Math.min(sw, sh) / 3;

        // 上下左右遮罩留下中央觀測窗
        gfx.fill(0, 0, sw, cy - radius, maskCol);
        gfx.fill(0, cy + radius, sw, sh, maskCol);
        gfx.fill(0, cy - radius, cx - radius, cy + radius, maskCol);
        gfx.fill(cx + radius, cy - radius, sw, cy + radius, maskCol);

        // 細十字準線與測距刻痕
        int lineCol = 0xD8E2E8F0;
        gfx.fill(cx - radius, cy, cx + radius, cy + 1, lineCol);
        gfx.fill(cx, cy - radius, cx + 1, cy + radius, lineCol);
        gfx.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFF3B30);
        for (int i = 1; i <= 3; i++) {
            int off = i * (radius / 5);
            gfx.fill(cx - 4, cy + off, cx + 5, cy + off + 1, lineCol);
            gfx.fill(cx - off, cy - 3, cx - off + 1, cy + 4, lineCol);
            gfx.fill(cx + off, cy - 3, cx + off + 1, cy + 4, lineCol);
        }
    }

    private static void renderWeaponStatusPanel(GuiGraphicsExtractor gfx, Font font, Player player, ItemStack held,
                                                WeaponDefinition def, WeaponDefinition.EffectiveStats stats, int sw, int sh) {
        int ammo = GunDataHelper.getAmmoCount(held);
        int maxMag = stats.magazineSize();
        int reserve = PgReloadManager.countReserveAmmo(player.getInventory(), def.ammoType());
        FireMode mode = GunDataHelper.getFireMode(held);
        if (mode == null) mode = def.defaultFireMode();
        boolean reloading = GunDataHelper.isReloading(held);

        int boxW = 148;
        int boxH = reloading ? 48 : 36;
        int x = sw - boxW - 10;
        int y = sh - boxH - 10;

        gfx.fill(x, y, x + boxW, y + boxH, 0xD80F141E);
        gfx.fill(x, y, x + boxW, y + 1, 0x8038BDF8);
        gfx.fill(x, y, x + 2, y + boxH, 0xFF38BDF8);

        String name = held.getHoverName().getString();
        if (font.width(name) > boxW - 12) {
            name = font.plainSubstrByWidth(name, boxW - 16) + "..";
        }
        gfx.text(font, name, x + 6, y + 4, 0xFFE2E8F0, false);

        int ammoColor = ammo == 0 ? 0xFFEF4444 : (ammo <= Math.max(1, maxMag / 4) ? 0xFFFACC15 : 0xFFFFFFFF);
        String ammoText = ammo + " / " + reserve;
        gfx.text(font, ammoText, x + 6, y + 16, ammoColor, false);

        String modeTag = "[" + mode.zhLabel + "]";
        int modeW = font.width(modeTag);
        gfx.text(font, modeTag, x + boxW - modeW - 6, y + 16, 0xFF38BDF8, false);

        if (reloading) {
            int rem = GunDataHelper.getReloadRemainingTicks(held);
            int total = Math.max(1, GunDataHelper.getReloadTotalTicks(held));
            float pct = Mth.clamp(1.0f - (rem / (float) total), 0.0f, 1.0f);
            String label = GunDataHelper.isEmptyReload(held) ? "空倉換彈..." : "戰術換彈...";
            gfx.text(font, label, x + 6, y + 29, 0xFFFACC15, false);
            int barX = x + 6;
            int barY = y + 40;
            int barW = boxW - 12;
            gfx.fill(barX, barY, barX + barW, barY + 3, 0xFF1E293B);
            gfx.fill(barX, barY, barX + Math.round(barW * pct), barY + 3, 0xFFFACC15);
        }
    }
}
