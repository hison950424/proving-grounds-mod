package com.provinggrounds.registry;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.AltarBlock;
import com.provinggrounds.block.AltarBlockEntity;
import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.CrateBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 檔案: PGBlocks.java
 * 目的: 註冊 Mod 自製方塊、方塊物品與方塊實體類型。
 */
public final class PGBlocks {

    public static final DeferredRegister<Block> BLOCKS =
        DeferredRegister.create(ForgeRegistries.BLOCKS, ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister<Item> ITEMS =
        DeferredRegister.create(ForgeRegistries.ITEMS, ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITIES =
        DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ProvingGroundsMod.MOD_ID);

    public static final RegistryObject<Block> CRATE_LOW     = crate("crate_low", MapColor.WOOD, SoundType.WOOD);
    public static final RegistryObject<Block> CRATE_MID     = crate("crate_mid", MapColor.METAL, SoundType.METAL);
    public static final RegistryObject<Block> CRATE_HIGH    = crate("crate_high", MapColor.GOLD, SoundType.METAL);
    public static final RegistryObject<Block> CRATE_AIRDROP = crate("crate_airdrop", MapColor.GOLD, SoundType.METAL);

    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<CrateBlockEntity>> CRATE_BE =
        BLOCK_ENTITIES.register("crate", () -> BlockEntityType.Builder.of(CrateBlockEntity::new,
            CRATE_LOW.get(), CRATE_MID.get(), CRATE_HIGH.get(), CRATE_AIRDROP.get()).build(null));

    /** 復活祭壇（兩格高，就緒時亮度 7）。 */
    public static final RegistryObject<Block> ALTAR = BLOCKS.register("altar", () -> new AltarBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3.0f, 1200f).sound(SoundType.STONE)
            .lightLevel(s -> s.getValue(AltarBlock.READY) ? 7 : 0)));
    public static final RegistryObject<Item> ALTAR_ITEM = ITEMS.register("altar",
        () -> new BlockItem(ALTAR.get(), new Item.Properties()));

    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<AltarBlockEntity>> ALTAR_BE =
        BLOCK_ENTITIES.register("altar", () -> BlockEntityType.Builder.of(AltarBlockEntity::new, ALTAR.get()).build(null));

    /** 墓碑：BR 淘汰時收納身上所有物品，一局結束清除（不掉落、一般玩家不能破壞）。 */
    public static final RegistryObject<Block> TOMBSTONE = BLOCKS.register("tombstone", () -> new com.provinggrounds.block.TombstoneBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(-1.0f, 3600000f).sound(SoundType.STONE).noOcclusion()));
    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<com.provinggrounds.block.TombstoneBlockEntity>> TOMBSTONE_BE =
        BLOCK_ENTITIES.register("tombstone", () -> BlockEntityType.Builder.of(com.provinggrounds.block.TombstoneBlockEntity::new, TOMBSTONE.get()).build(null));

    /** 數據看板（計畫書 B5）：只有 OP 或創造模式能擺放、破壞。 */
    public static final RegistryObject<Block> STATS_BOARD = BLOCKS.register("stats_board", () -> new com.provinggrounds.block.StatsBoardBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(1.5f, 3600000f).sound(SoundType.WOOD)));
    public static final RegistryObject<Item> STATS_BOARD_ITEM = ITEMS.register("stats_board",
        () -> new BlockItem(STATS_BOARD.get(), new Item.Properties()));
    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<com.provinggrounds.block.StatsBoardBlockEntity>> STATS_BOARD_BE =
        BLOCK_ENTITIES.register("stats_board", () -> BlockEntityType.Builder.of(com.provinggrounds.block.StatsBoardBlockEntity::new, STATS_BOARD.get()).build(null));

    /** 復活牌（只會以掉落物形式存在；撿起後轉成玩家身上的資料，不進背包）。 */
    /** 電梯方塊：站在上面跳躍 = 傳送到正上方的電梯、蹲下 = 傳送到正下方的電梯（邏輯在 block/ElevatorEvents）。 */
    public static final RegistryObject<Block> ELEVATOR = BLOCKS.register("elevator", () -> new Block(
        BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f, 6f).sound(SoundType.METAL)));
    public static final RegistryObject<Item> ELEVATOR_ITEM = ITEMS.register("elevator",
        () -> new BlockItem(ELEVATOR.get(), new Item.Properties()));


    /** 跑酷起點、檢查點、返回（功能）、終點方塊；邏輯在 block/ParkourCourse。 */
    public static final RegistryObject<Block> PARKOUR_START = parkour("parkour_start", com.provinggrounds.block.ParkourBlock.Kind.START, MapColor.EMERALD);
    public static final RegistryObject<Block> PARKOUR_CHECKPOINT = parkour("parkour_checkpoint", com.provinggrounds.block.ParkourBlock.Kind.CHECKPOINT, MapColor.GOLD);
    public static final RegistryObject<Block> PARKOUR_FUNCTION = parkour("parkour_function", com.provinggrounds.block.ParkourBlock.Kind.RETURN, MapColor.LAPIS);
    public static final RegistryObject<Block> PARKOUR_END = parkour("parkour_end", com.provinggrounds.block.ParkourBlock.Kind.END, MapColor.COLOR_RED);
    public static final RegistryObject<Item> PARKOUR_START_ITEM = parkourItem("parkour_start", PARKOUR_START);
    public static final RegistryObject<Item> PARKOUR_CHECKPOINT_ITEM = parkourItem("parkour_checkpoint", PARKOUR_CHECKPOINT);
    public static final RegistryObject<Item> PARKOUR_FUNCTION_ITEM = parkourItem("parkour_function", PARKOUR_FUNCTION);
    public static final RegistryObject<Item> PARKOUR_END_ITEM = parkourItem("parkour_end", PARKOUR_END);

    private static RegistryObject<Block> parkour(String id, com.provinggrounds.block.ParkourBlock.Kind kind, MapColor color) {
        return BLOCKS.register(id, () -> new com.provinggrounds.block.ParkourBlock(kind,
            BlockBehaviour.Properties.of().mapColor(color).strength(1.5f, 6f).sound(SoundType.METAL)));
    }

    private static RegistryObject<Item> parkourItem(String id, RegistryObject<Block> block) {
        return ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties()));
    }

    public static final RegistryObject<Item> REVIVE_CARD = ITEMS.register("revive_card",
        () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    /** 降落傘（跳傘時固定在第 9 格）與只用來畫在頭上的傘衣模型（不會出現在遊戲裡）。 */
    public static final RegistryObject<Item> PARACHUTE = ITEMS.register("parachute",
        () -> new com.provinggrounds.item.ParachuteItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> PARACHUTE_CANOPY = ITEMS.register("parachute_canopy",
        () -> new Item(new Item.Properties().stacksTo(1)));

    /** 一～三級背包（計畫書 B3）。 */

    public static final RegistryObject<Item> BACKPACK_1 = ITEMS.register("backpack_1",
        () -> new com.provinggrounds.item.BackpackItem(1, new Item.Properties()));
    public static final RegistryObject<Item> BACKPACK_2 = ITEMS.register("backpack_2",
        () -> new com.provinggrounds.item.BackpackItem(2, new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<Item> BACKPACK_3 = ITEMS.register("backpack_3",
        () -> new com.provinggrounds.item.BackpackItem(3, new Item.Properties().rarity(Rarity.EPIC)));
    public static final RegistryObject<Item> ARMOR_BATTERY = ITEMS.register("armor_battery",
        () -> new com.provinggrounds.item.ArmorBatteryItem(new Item.Properties().rarity(Rarity.UNCOMMON)));

    /** 管理員工具物品（計畫書 B6～B10），放在專屬的創造模式分頁「PG 管理工具」。 */
    public static final java.util.Map<com.provinggrounds.item.AdminToolItem.Tool, RegistryObject<Item>> ADMIN_TOOLS = new java.util.EnumMap<>(com.provinggrounds.item.AdminToolItem.Tool.class);
    static {
        for (com.provinggrounds.item.AdminToolItem.Tool t : com.provinggrounds.item.AdminToolItem.Tool.values()) {
            ADMIN_TOOLS.put(t, ITEMS.register(t.id, () -> new com.provinggrounds.item.AdminToolItem(t)));
        }
    }

    /** [AZ-01] 原生無縫連接戰術玻璃方塊與對應物品（含無色、防眩光與全部 16 種染色）。 */
    public static final java.util.Map<com.provinggrounds.block.TacticalGlassVariant, RegistryObject<com.provinggrounds.block.PgTacticalGlassBlock>> TACTICAL_GLASS_BLOCKS =
        new java.util.EnumMap<>(com.provinggrounds.block.TacticalGlassVariant.class);
    public static final java.util.Map<com.provinggrounds.block.TacticalGlassVariant, RegistryObject<Item>> TACTICAL_GLASS_ITEMS =
        new java.util.EnumMap<>(com.provinggrounds.block.TacticalGlassVariant.class);
    static {
        for (com.provinggrounds.block.TacticalGlassVariant v : com.provinggrounds.block.TacticalGlassVariant.values()) {
            RegistryObject<com.provinggrounds.block.PgTacticalGlassBlock> b = BLOCKS.register(v.id,
                () -> new com.provinggrounds.block.PgTacticalGlassBlock(v));
            TACTICAL_GLASS_BLOCKS.put(v, b);
            TACTICAL_GLASS_ITEMS.put(v, ITEMS.register(v.id, () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    public static com.provinggrounds.block.PgTacticalGlassBlock tacticalGlass(com.provinggrounds.block.TacticalGlassVariant variant) {
        return TACTICAL_GLASS_BLOCKS.get(variant).get();
    }

    /** 戰術槍械、五大配件槽位與四大彈藥（計畫書 v0.47.0 47-01）。 */
    public static final RegistryObject<Item> PG_GUN = ITEMS.register("pg_gun", com.provinggrounds.gun.PgGunItem::new);
    public static final RegistryObject<Item> PG_SCOPE = ITEMS.register("pg_scope",
        () -> new com.provinggrounds.gun.PgAttachmentItem(com.provinggrounds.gun.AttachmentSlot.SCOPE));
    public static final RegistryObject<Item> PG_MUZZLE = ITEMS.register("pg_muzzle",
        () -> new com.provinggrounds.gun.PgAttachmentItem(com.provinggrounds.gun.AttachmentSlot.MUZZLE));
    public static final RegistryObject<Item> PG_GRIP = ITEMS.register("pg_grip",
        () -> new com.provinggrounds.gun.PgAttachmentItem(com.provinggrounds.gun.AttachmentSlot.GRIP));
    public static final RegistryObject<Item> PG_MAGAZINE = ITEMS.register("pg_magazine",
        () -> new com.provinggrounds.gun.PgAttachmentItem(com.provinggrounds.gun.AttachmentSlot.MAGAZINE));
    public static final RegistryObject<Item> PG_STOCK = ITEMS.register("pg_stock",
        () -> new com.provinggrounds.gun.PgAttachmentItem(com.provinggrounds.gun.AttachmentSlot.STOCK));

    public static final RegistryObject<Item> LIGHT_AMMO = ITEMS.register("light_ammo",
        () -> new com.provinggrounds.gun.PgAmmoItem(com.provinggrounds.gun.AmmoType.LIGHT_AMMO));
    public static final RegistryObject<Item> HEAVY_AMMO = ITEMS.register("heavy_ammo",
        () -> new com.provinggrounds.gun.PgAmmoItem(com.provinggrounds.gun.AmmoType.HEAVY_AMMO));
    public static final RegistryObject<Item> SNIPER_AMMO = ITEMS.register("sniper_ammo",
        () -> new com.provinggrounds.gun.PgAmmoItem(com.provinggrounds.gun.AmmoType.SNIPER_AMMO));
    public static final RegistryObject<Item> SHOTGUN_AMMO = ITEMS.register("shotgun_ammo",
        () -> new com.provinggrounds.gun.PgAmmoItem(com.provinggrounds.gun.AmmoType.SHOTGUN_AMMO));

    /** 原生醫療用品、投擲物、閃光盾與近戰武器（v0.48.0 徹底取代外部模組依賴）。 */
    public static final RegistryObject<Item> AI2 = ITEMS.register("ai2",
        () -> new com.provinggrounds.item.PgMedkitItem(com.provinggrounds.item.PgMedkitItem.Tier.AI2));
    public static final RegistryObject<Item> CARFAK = ITEMS.register("carfak",
        () -> new com.provinggrounds.item.PgMedkitItem(com.provinggrounds.item.PgMedkitItem.Tier.CARFAK));
    public static final RegistryObject<Item> SURV12 = ITEMS.register("surv12",
        () -> new com.provinggrounds.item.PgMedkitItem(com.provinggrounds.item.PgMedkitItem.Tier.SURV12));

    public static final RegistryObject<Item> M67 = ITEMS.register("m67",
        () -> new com.provinggrounds.item.PgThrowableItem(com.provinggrounds.item.PgThrowableItem.Kind.M67));
    public static final RegistryObject<Item> RGN = ITEMS.register("rgn",
        () -> new com.provinggrounds.item.PgThrowableItem(com.provinggrounds.item.PgThrowableItem.Kind.RGN));
    public static final RegistryObject<Item> MOLOTOV = ITEMS.register("molotov",
        () -> new com.provinggrounds.item.PgThrowableItem(com.provinggrounds.item.PgThrowableItem.Kind.MOLOTOV));
    public static final RegistryObject<Item> FLASH_GRENADE = ITEMS.register("flash_grenade",
        () -> new com.provinggrounds.item.PgThrowableItem(com.provinggrounds.item.PgThrowableItem.Kind.FLASH_GRENADE));
    public static final RegistryObject<Item> SMOKE_GRENADE = ITEMS.register("smoke_grenade",
        () -> new com.provinggrounds.item.PgThrowableItem(com.provinggrounds.item.PgThrowableItem.Kind.SMOKE_GRENADE));
    public static final RegistryObject<Item> FLASH_SHIELD = ITEMS.register("flash_shield",
        com.provinggrounds.item.PgFlashShieldItem::new);

    public static final RegistryObject<Item> TACTICAL_DAGGER = ITEMS.register("tactical_dagger",
        () -> new com.provinggrounds.item.PgMeleeItem(com.provinggrounds.item.PgMeleeItem.Style.DAGGER));
    public static final RegistryObject<Item> KARAMBIT = ITEMS.register("karambit",
        () -> new com.provinggrounds.item.PgMeleeItem(com.provinggrounds.item.PgMeleeItem.Style.KARAMBIT));
    public static final RegistryObject<Item> BASEBALL_BAT = ITEMS.register("baseball_bat",
        () -> new com.provinggrounds.item.PgMeleeItem(com.provinggrounds.item.PgMeleeItem.Style.BASEBALL_BAT));

    public static final RegistryObject<net.minecraft.world.entity.EntityType<com.provinggrounds.item.PgThrowableEntity>> PG_THROWABLE =
        ENTITIES.register("pg_throwable",
            () -> net.minecraft.world.entity.EntityType.Builder.<com.provinggrounds.item.PgThrowableEntity>of(
                    com.provinggrounds.item.PgThrowableEntity::new, net.minecraft.world.entity.MobCategory.MISC)
                .sized(0.25f, 0.25f).clientTrackingRange(8).updateInterval(2).build("pg_throwable"));

    public static Item attachmentItem(com.provinggrounds.gun.AttachmentSlot slot) {
        return switch (slot) {
            case SCOPE -> PG_SCOPE.get();
            case MUZZLE -> PG_MUZZLE.get();
            case GRIP -> PG_GRIP.get();
            case MAGAZINE -> PG_MAGAZINE.get();
            case STOCK -> PG_STOCK.get();
        };
    }

    public static Item ammoItem(com.provinggrounds.gun.AmmoType type) {
        return switch (type) {
            case LIGHT_AMMO -> LIGHT_AMMO.get();
            case HEAVY_AMMO -> HEAVY_AMMO.get();
            case SNIPER_AMMO -> SNIPER_AMMO.get();
            case SHOTGUN_AMMO -> SHOTGUN_AMMO.get();
        };
    }

    /** AI 戰術除錯分析儀（管理員專用，只在創造分頁）。 */
    public static final RegistryObject<Item> AI_TACTICAL_ANALYZER =
        ITEMS.register("ai_tactical_analyzer", () -> new com.provinggrounds.item.AiTacticalAnalyzerItem());

    /** 墓碑畫面（跟物品欄一樣的分區）。 */
    public static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS =
        DeferredRegister.create(ForgeRegistries.MENU_TYPES, ProvingGroundsMod.MOD_ID);
    public static final RegistryObject<net.minecraft.world.inventory.MenuType<com.provinggrounds.block.TombstoneMenu>> TOMBSTONE_MENU =
        MENUS.register("tombstone", () -> new net.minecraft.world.inventory.MenuType<>(com.provinggrounds.block.TombstoneMenu::new,
            net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));

    public static final DeferredRegister<net.minecraft.world.item.CreativeModeTab> TABS =
        DeferredRegister.create(net.minecraft.core.registries.Registries.CREATIVE_MODE_TAB, ProvingGroundsMod.MOD_ID);
    public static final RegistryObject<net.minecraft.world.item.CreativeModeTab> ADMIN_TAB = TABS.register("admin_tools",
        () -> net.minecraft.world.item.CreativeModeTab.builder()
            .title(net.minecraft.network.chat.Component.literal("Proving Grounds"))
            .icon(() -> new net.minecraft.world.item.ItemStack(ADMIN_TOOLS.get(com.provinggrounds.item.AdminToolItem.Tool.FLOAT_TEXT).get()))
            .displayItems((params, out) -> {
                // 管理員會用到的全部放這裡（看板、箱子、祭壇、背包、工具），不用到各個原版分頁找
                ADMIN_TOOLS.values().forEach(r -> out.accept(r.get()));
                out.accept(AI_TACTICAL_ANALYZER.get());
                out.accept(STATS_BOARD_ITEM.get());
                out.accept(CRATE_LOW.get()); out.accept(CRATE_MID.get()); out.accept(CRATE_HIGH.get()); out.accept(CRATE_AIRDROP.get());
                out.accept(ALTAR_ITEM.get());
                out.accept(ELEVATOR_ITEM.get());
                out.accept(PARKOUR_START_ITEM.get()); out.accept(PARKOUR_CHECKPOINT_ITEM.get());
                out.accept(PARKOUR_FUNCTION_ITEM.get()); out.accept(PARKOUR_END_ITEM.get());
                out.accept(BACKPACK_1.get()); out.accept(BACKPACK_2.get()); out.accept(BACKPACK_3.get());
                out.accept(ARMOR_BATTERY.get());
                out.accept(REVIVE_CARD.get());
                TACTICAL_GLASS_ITEMS.values().forEach(r -> out.accept(r.get()));
                // 特殊物品（計畫書 4）與擊退盾：本模組所有物品都可以在創造模式拿到
                com.provinggrounds.special.SpecialRegistry.ITEM.values().forEach(r -> out.accept(r.get()));
                out.accept(com.provinggrounds.special.SpecialRegistry.SHIELD_HELD.get());
            })
            .build());

    public static final RegistryObject<net.minecraft.world.item.CreativeModeTab> WEAPONS_TAB = TABS.register("weapons",
        () -> net.minecraft.world.item.CreativeModeTab.builder()
            .title(net.minecraft.network.chat.Component.translatable("itemGroup.provinggrounds.weapons"))
            .icon(() -> new net.minecraft.world.item.ItemStack(PG_GUN.get()))
            .displayItems((params, out) -> {
                for (com.provinggrounds.gun.WeaponDefinition w : com.provinggrounds.gun.GunDefinitionRegistry.allWeapons()) {
                    out.accept(com.provinggrounds.gun.GunDataHelper.createGunStack(w.id(), true));
                }
                for (com.provinggrounds.gun.AttachmentDefinition a : com.provinggrounds.gun.GunDefinitionRegistry.allAttachments()) {
                    out.accept(com.provinggrounds.gun.GunDataHelper.createAttachmentStack(a.id()));
                }
                out.accept(LIGHT_AMMO.get());
                out.accept(HEAVY_AMMO.get());
                out.accept(SNIPER_AMMO.get());
                out.accept(SHOTGUN_AMMO.get());
                out.accept(AI2.get());
                out.accept(CARFAK.get());
                out.accept(SURV12.get());
                out.accept(M67.get());
                out.accept(RGN.get());
                out.accept(MOLOTOV.get());
                out.accept(FLASH_GRENADE.get());
                out.accept(SMOKE_GRENADE.get());
                out.accept(FLASH_SHIELD.get());
                out.accept(TACTICAL_DAGGER.get());
                out.accept(KARAMBIT.get());
                out.accept(BASEBALL_BAT.get());
            })
            .build());

    private PGBlocks() {}

    private static RegistryObject<Block> crate(String name, MapColor color, SoundType sound) {
        RegistryObject<Block> block = BLOCKS.register(name, () -> new CrateBlock(
            BlockBehaviour.Properties.of().mapColor(color).strength(2.5f).sound(sound)));
        ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        TABS.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(PGBlocks::addToCreativeTab);
    }

    private static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(CRATE_LOW);
            event.accept(CRATE_MID);
            event.accept(CRATE_HIGH);
            event.accept(CRATE_AIRDROP);
            event.accept(ALTAR_ITEM);
            event.accept(STATS_BOARD_ITEM);
            event.accept(ELEVATOR_ITEM);
            event.accept(PARKOUR_START_ITEM);
            event.accept(PARKOUR_CHECKPOINT_ITEM);
            event.accept(PARKOUR_FUNCTION_ITEM);
            event.accept(PARKOUR_END_ITEM);
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BACKPACK_1);
            event.accept(BACKPACK_2);
            event.accept(BACKPACK_3);
        }
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS || event.getTabKey() == CreativeModeTabs.COLORED_BLOCKS) {
            TACTICAL_GLASS_ITEMS.values().forEach(event::accept);
        }
    }
}
