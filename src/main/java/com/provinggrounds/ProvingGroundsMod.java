package com.provinggrounds;

import com.provinggrounds.command.ArenaCommand;
import com.provinggrounds.command.CircleCommand;
import com.provinggrounds.command.PGCommand;
import com.provinggrounds.command.RandomCommand;
import com.provinggrounds.compat.GunCompat;
import com.provinggrounds.config.PGClientConfig;
import com.provinggrounds.config.PGConfig;
import com.provinggrounds.data.MapImporter;
import com.provinggrounds.events.ArmorEvents;
import com.provinggrounds.events.BREvents;
import com.provinggrounds.events.BulletHitEvents;
import com.provinggrounds.events.DownedEvents;
import com.provinggrounds.events.GlassEvents;
import com.provinggrounds.events.InteractEvents;
import com.provinggrounds.events.PlayerEvents;
import com.provinggrounds.events.WorldEvents;
import com.provinggrounds.modes.br.BRMovement;
import com.provinggrounds.registry.PGBlocks;
import com.provinggrounds.registry.PgDataComponents;
import com.provinggrounds.registry.PgSounds;
import com.provinggrounds.special.SpecialRegistry;
import com.provinggrounds.venue.Parkour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(ProvingGroundsMod.MOD_ID)
public class ProvingGroundsMod {

    public static final String MOD_ID = "provinggrounds";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    /** 模組版本（來自 gradle.properties 的 mod_version，經 neoforge.mods.toml 帶入）。 */
    public static String version() {
        return ModList.get().getModContainerById(MOD_ID)
            .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
    }

    public ProvingGroundsMod(IEventBus modBus, ModContainer modContainer) {
        modBus.addListener(this::setup);

        // 先註冊強型別 Data Components，再註冊方塊、物品、實體、選單與音效
        PgDataComponents.register(modBus);
        PGBlocks.register(modBus);
        PgSounds.register(modBus);
        SpecialRegistry.register(modBus);

        modContainer.registerConfig(ModConfig.Type.SYNCED, PGConfig.SERVER_SPEC, "provinggrounds-server.toml");
        modContainer.registerConfig(ModConfig.Type.CLIENT, PGClientConfig.SPEC);

        NeoForge.EVENT_BUS.register(this);
        NeoForge.EVENT_BUS.register(new PlayerEvents());
        NeoForge.EVENT_BUS.register(new WorldEvents());
        NeoForge.EVENT_BUS.register(new BREvents());
        NeoForge.EVENT_BUS.register(new BRMovement());
        NeoForge.EVENT_BUS.register(new DownedEvents());
        NeoForge.EVENT_BUS.register(new ArmorEvents());
        NeoForge.EVENT_BUS.register(new BulletHitEvents());
        NeoForge.EVENT_BUS.register(new GlassEvents());

        LOGGER.info("Proving Grounds initializing...");
    }

    private void setup(final FMLCommonSetupEvent event) {
        event.enqueueWork(GunCompat::init);
        event.enqueueWork(InteractEvents::register);
        LOGGER.info("Proving Grounds setup complete.");
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        PGCommand.register(event.getDispatcher());
        RandomCommand.register(event.getDispatcher());
        CircleCommand.register(event.getDispatcher());
        ArenaCommand.register(event.getDispatcher());
        Parkour.register(event.getDispatcher());
        MapImporter.register(event.getDispatcher());
        LOGGER.info("Proving Grounds commands registered.");
    }
}
