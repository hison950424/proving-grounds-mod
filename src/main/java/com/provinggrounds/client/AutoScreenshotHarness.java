package com.provinggrounds.client;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.gun.GunDataHelper;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

/**
 * 檔案: AutoScreenshotHarness.java
 * 目的: 僅當 JVM 指定 `-Dpg.autoShotDir=<dir>` 時啟用；自動載入測試超平坦世界並依次擷取
 *   (1) 腰射、(2) ADS 開鏡、(3) 衝刺跑步 三態第一人稱實機截圖後安全退出，平常遊玩零介入。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class AutoScreenshotHarness {

    private static final String DIR_PROP = "pg.autoShotDir";
    private static final String WORLD_ID = "PgVisualCheck";

    private enum Stage {
        IDLE, WORLD_REQUESTED, PREP_WORLD,
        WAIT_HIPFIRE, COPY_HIPFIRE,
        WAIT_ADS, COPY_ADS,
        WAIT_SPRINT, COPY_SPRINT,
        WAIT_RELOAD, COPY_RELOAD,
        DONE
    }

    private static Stage stage = Stage.IDLE;
    private static int waitTicks;
    private static int idleScreenTicks;
    private static Set<Path> beforeShots = new HashSet<>();

    private AutoScreenshotHarness() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        String outDirRaw = System.getProperty(DIR_PROP);
        if (outDirRaw == null || outDirRaw.isBlank() || stage == Stage.DONE) return;

        Minecraft mc = Minecraft.getInstance();
        Path outDir = Path.of(outDirRaw);
        mc.options.pauseOnLostFocus = false;

        switch (stage) {
            case IDLE -> {
                if (mc.level == null && mc.gui.screen() != null && ++idleScreenTicks >= 15) {
                    Screen screen = mc.gui.screen();
                    stage = Stage.WORLD_REQUESTED;
                    ProvingGroundsMod.LOGGER.info("AutoScreenshotHarness launching test world from screen {}", screen.getClass().getSimpleName());
                    try {
                        mc.options.onboardAccessibility = false;
                        if (mc.getLevelSource().levelExists(WORLD_ID)) {
                            mc.createWorldOpenFlows().openWorld(WORLD_ID, mc::stop);
                        } else {
                            LevelSettings settings = new LevelSettings(
                                WORLD_ID, GameType.CREATIVE, LevelSettings.DifficultySettings.DEFAULT,
                                true, WorldDataConfiguration.DEFAULT);
                            mc.createWorldOpenFlows().createFreshLevel(
                                WORLD_ID, settings, new WorldOptions(12345L, false, false),
                                WorldPresets::createTestWorldDimensions, screen);
                        }
                    } catch (Throwable t) {
                        ProvingGroundsMod.LOGGER.error("AutoScreenshotHarness world launch failed", t);
                        mc.stop();
                        stage = Stage.DONE;
                    }
                } else if (mc.player != null && mc.level != null) {
                    stage = Stage.PREP_WORLD;
                    waitTicks = 15;
                }
            }
            case WORLD_REQUESTED -> {
                if (mc.player != null && mc.level != null && mc.gui.screen() == null) {
                    stage = Stage.PREP_WORLD;
                    waitTicks = 25;
                }
            }
            case PREP_WORLD -> {
                if (--waitTicks > 0) return;
                if (mc.player == null) return;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.player.setXRot(0.0f);
                mc.player.setYRot(0.0f);
                equipLoadedGlock(mc);
                waitTicks = 30;
                stage = Stage.WAIT_HIPFIRE;
            }
            case WAIT_HIPFIRE -> {
                if (mc.player == null) return;
                setAdsKey(mc, false);
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
                mc.player.setXRot(0.0f);
                if (--waitTicks > 0) return;
                triggerGrab(mc);
                waitTicks = 5;
                stage = Stage.COPY_HIPFIRE;
            }
            case COPY_HIPFIRE -> {
                if (--waitTicks > 0) return;
                copyLatestScreenshot(mc, outDir.resolve("shot_1_hipfire.png"));
                setAdsKey(mc, true);
                waitTicks = 22;
                stage = Stage.WAIT_ADS;
            }
            case WAIT_ADS -> {
                if (mc.player == null) return;
                setAdsKey(mc, true);
                mc.player.setXRot(0.0f);
                if (--waitTicks > 0) return;
                triggerGrab(mc);
                waitTicks = 5;
                stage = Stage.COPY_ADS;
            }
            case COPY_ADS -> {
                if (--waitTicks > 0) return;
                copyLatestScreenshot(mc, outDir.resolve("shot_2_ads.png"));
                setAdsKey(mc, false);
                mc.options.keyUp.setDown(true);
                mc.options.keySprint.setDown(true);
                if (mc.player != null) mc.player.setSprinting(true);
                waitTicks = 24;
                stage = Stage.WAIT_SPRINT;
            }
            case WAIT_SPRINT -> {
                if (mc.player == null) return;
                setAdsKey(mc, false);
                mc.options.keyUp.setDown(true);
                mc.options.keySprint.setDown(true);
                mc.player.setSprinting(true);
                mc.player.setXRot(0.0f);
                if (--waitTicks > 0) return;
                triggerGrab(mc);
                waitTicks = 5;
                stage = Stage.COPY_SPRINT;
            }
            case COPY_SPRINT -> {
                if (--waitTicks > 0) return;
                copyLatestScreenshot(mc, outDir.resolve("shot_3_sprint.png"));
                setAdsKey(mc, false);
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
                if (mc.player != null) mc.player.setSprinting(false);
                startEmptyReloadForShot(mc);
                waitTicks = 14;
                stage = Stage.WAIT_RELOAD;
            }
            case WAIT_RELOAD -> {
                if (--waitTicks > 0) return;
                triggerGrab(mc);
                waitTicks = 5;
                stage = Stage.COPY_RELOAD;
            }
            case COPY_RELOAD -> {
                if (--waitTicks > 0) return;
                copyLatestScreenshot(mc, outDir.resolve("shot_4_reload.png"));
                stage = Stage.DONE;
                mc.stop();
            }
            case DONE -> {}
        }
    }

    private static void startEmptyReloadForShot(Minecraft mc) {
        var srv = mc.getSingleplayerServer();
        if (srv == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        srv.execute(() -> {
            ServerPlayer sp = srv.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var emptyGlock = GunDataHelper.createGunStack("glock_17", false);
            GunDataHelper.setAmmoCount(emptyGlock, 0);
            sp.setItemInHand(InteractionHand.MAIN_HAND, emptyGlock);
            sp.inventoryMenu.broadcastChanges();
            com.provinggrounds.gun.PgReloadManager.startReload(sp);
        });
    }

    private static void equipLoadedGlock(Minecraft mc) {
        var srv = mc.getSingleplayerServer();
        if (srv == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        srv.execute(() -> {
            ServerPlayer sp = srv.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            sp.setGameMode(GameType.CREATIVE);
            sp.getInventory().setSelectedSlot(0);
            sp.setItemInHand(InteractionHand.MAIN_HAND, GunDataHelper.createGunStack("glock_17", true));
            sp.setItemInHand(InteractionHand.OFF_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            sp.inventoryMenu.broadcastChanges();
        });
    }

    /** 模擬開鏡：同時按住原版使用鍵與「按住開鏡」鍵（開鏡改由按住開鏡鍵判定）。 */
    private static void setAdsKey(Minecraft mc, boolean down) {
        mc.options.keyUse.setDown(down);
        com.provinggrounds.ui.ClientGunInput.ADS_HOLD.setDown(down);
    }

    private static void triggerGrab(Minecraft mc) {
        try {
            Path shotsDir = mc.gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(shotsDir);
            beforeShots = new HashSet<>();
            try (var s = Files.list(shotsDir)) {
                s.filter(p -> p.toString().endsWith(".png")).forEach(beforeShots::add);
            }
            Screenshot.grab(mc, false);
        } catch (Exception e) {
            ProvingGroundsMod.LOGGER.error("Failed to trigger screenshot", e);
        }
    }

    private static void copyLatestScreenshot(Minecraft mc, Path dst) {
        try {
            Files.createDirectories(dst.getParent());
            Path shotsDir = mc.gameDirectory.toPath().resolve("screenshots");
            Path latest;
            try (var s = Files.list(shotsDir)) {
                latest = s.filter(p -> p.toString().endsWith(".png") && !beforeShots.contains(p))
                    .max(Comparator.comparingLong(p -> p.toFile().lastModified()))
                    .orElse(null);
            }
            if (latest == null) {
                try (var s = Files.list(shotsDir)) {
                    latest = s.filter(p -> p.toString().endsWith(".png"))
                        .max(Comparator.comparingLong(p -> p.toFile().lastModified()))
                        .orElse(null);
                }
            }
            if (latest != null) {
                Files.copy(latest, dst, StandardCopyOption.REPLACE_EXISTING);
                ProvingGroundsMod.LOGGER.info("Saved AutoScreenshotHarness shot: {}", dst);
            }
        } catch (Exception e) {
            ProvingGroundsMod.LOGGER.error("Failed to copy screenshot to {}", dst, e);
        }
    }
}
