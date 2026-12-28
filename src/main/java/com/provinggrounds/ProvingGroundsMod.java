package com.provinggrounds;

import com.provinggrounds.command.PGCommand;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.core.GameManager;
import com.provinggrounds.compat.AmmoCategories;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.events.BREvents;
import com.provinggrounds.events.DownedEvents;
import com.provinggrounds.events.PlayerEvents;
import com.provinggrounds.events.WorldEvents;
import com.provinggrounds.modes.br.BRMovement;
import com.provinggrounds.network.PGNetwork;
import com.provinggrounds.registry.PGBlocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(ProvingGroundsMod.MOD_ID)
public class ProvingGroundsMod {

    public static final String MOD_ID = "provinggrounds";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    /** 模組版本（來自 gradle.properties 的 mod_version，經 jar 的 manifest 帶入；開發環境會顯示 0.0NONE）。 */
    public static String version() {
        return net.minecraftforge.fml.ModList.get().getModContainerById(MOD_ID)
            .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
    }

    public ProvingGroundsMod() {
        com.provinggrounds.core.QuietTagErrors.install(); // 隱藏第三方槍包 immersive_ballistic 的標籤載入錯誤（0.73.6）
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(this::setup);

        // 方塊、物品、方塊實體（戰利品箱）
        PGBlocks.register(modBus);
        com.provinggrounds.special.SpecialRegistry.register(modBus); // 特殊物品、效果、實體（計畫書 4）

        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, PGConfig.SERVER_SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, com.provinggrounds.config.PGClientConfig.SPEC); // 客戶端設定（介面中走動）
        modBus.addListener(AmmoCategories::onConfig); // 彈藥分類對照表

        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new PlayerEvents());
        MinecraftForge.EVENT_BUS.register(new WorldEvents());
        MinecraftForge.EVENT_BUS.register(new BREvents());
        MinecraftForge.EVENT_BUS.register(new BRMovement());
        MinecraftForge.EVENT_BUS.register(new DownedEvents());
        MinecraftForge.EVENT_BUS.register(new ArmorEvents()); // 防彈
        MinecraftForge.EVENT_BUS.register(new com.provinggrounds.events.BulletHitEvents()); // 中彈不擊退
        MinecraftForge.EVENT_BUS.register(new com.provinggrounds.events.GlassEvents()); // 記錄被炸破的玻璃

        LOGGER.info("Proving Grounds initializing...");
    }

    private void setup(final FMLCommonSetupEvent event) {
        event.enqueueWork(PGNetwork::register);
        event.enqueueWork(com.provinggrounds.core.CompetitiveRules::install); // 競技模式：AI 強度鎖惡夢
        event.enqueueWork(GunCompat::init); // 槍械適配層：倒地時不能開槍
        event.enqueueWork(com.provinggrounds.events.InteractEvents::register); // 開槍中斷扶人／祭壇讀條
        LOGGER.info("Proving Grounds setup complete.");
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        PGCommand.register(event.getDispatcher());
        com.provinggrounds.command.RandomCommand.register(event.getDispatcher()); // 移植 1.20.2 的 /random
        com.provinggrounds.command.CircleCommand.register(event.getDispatcher()); // /pg circle：管理員自訂縮圈數值
        com.provinggrounds.command.ArenaCommand.register(event.getDispatcher()); // /pg arena：團隊死鬥／佔點／槍王之王
        com.provinggrounds.venue.Parkour.register(event.getDispatcher()); // /pg parkour：跑庫塔起點、終點、排行榜
        com.provinggrounds.data.MapImporter.register(event.getDispatcher()); // /pg map import：匯入新地圖
        LOGGER.info("Proving Grounds commands registered.");
    }
}
