package com.provinggrounds.registry;

import com.provinggrounds.block.PgTacticalGlassBlock;
import com.provinggrounds.block.PgTacticalGlassPaneBlock;
import com.provinggrounds.block.TacticalGlassVariant;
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

    /** 山吹城專用方塊的物品（創造分頁用；要宣告在方塊之前）。 */
    public static final java.util.List<RegistryObject<Item>> CASTLE_ITEMS = new java.util.ArrayList<>();

    public static final RegistryObject<Block> CRATE_LOW     = crate("crate_low", MapColor.WOOD, SoundType.WOOD);
    public static final RegistryObject<Block> CRATE_MID     = crate("crate_mid", MapColor.METAL, SoundType.METAL);
    public static final RegistryObject<Block> CRATE_HIGH    = crate("crate_high", MapColor.GOLD, SoundType.METAL);
    /** 空投箱（第 24 批）：3×3×3，中心方塊畫整個外觀，周圍 26 格是 AIRDROP_PART 填充方塊。 */
    public static final RegistryObject<Block> CRATE_AIRDROP = airdropCrate();
    public static final RegistryObject<Block> AIRDROP_PART = BLOCKS.register("airdrop_part", () -> new com.provinggrounds.block.AirdropPartBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(2.5f).sound(SoundType.METAL).noOcclusion()
            .isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false)));

    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<CrateBlockEntity>> CRATE_BE =
        BLOCK_ENTITIES.register("crate", () -> BlockEntityType.Builder.of(CrateBlockEntity::new,
            CRATE_LOW.get(), CRATE_MID.get(), CRATE_HIGH.get(), CRATE_AIRDROP.get()).build(null));

    /** 復活祭壇（兩格高，就緒時亮度 7）。 */
    /** 計畫書 27：迷宮樹葉（只由道具放置）。 */
    public static final RegistryObject<Block> MAZE_LEAVES = BLOCKS.register("maze_leaves", com.provinggrounds.block.MazeLeavesBlock::new);
    public static final RegistryObject<Item> MAZE_LEAVES_ITEM = ITEMS.register("maze_leaves", () -> new BlockItem(MAZE_LEAVES.get(), new Item.Properties()));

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
    /** 電梯底座與呼叫按鈕（第 28 批）：平台會實際升降，邏輯在 lift/Lifts；兩者都炸不壞。 */
    public static final RegistryObject<Block> ELEVATOR = BLOCKS.register("elevator", () -> new com.provinggrounds.block.ElevatorBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f, 3600000f).sound(SoundType.METAL)));
    public static final RegistryObject<Block> ELEVATOR_BUTTON = BLOCKS.register("elevator_button", () -> new com.provinggrounds.block.ElevatorButtonBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.0f, 3600000f).sound(SoundType.METAL).noOcclusion().noCollission()));
    /** 電梯每層的滑門（第 32 批）：貼在井道旁，開關由 lift/Lifts 控制。 */
    public static final RegistryObject<Block> ELEVATOR_DOOR = BLOCKS.register("elevator_door", () -> new com.provinggrounds.block.ElevatorDoorBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f, 3600000f).sound(SoundType.METAL).noOcclusion()
            .isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false)
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final RegistryObject<Item> ELEVATOR_DOOR_ITEM = ITEMS.register("elevator_door",
        () -> new BlockItem(ELEVATOR_DOOR.get(), new Item.Properties()));
    public static final RegistryObject<Item> ELEVATOR_BUTTON_ITEM = ITEMS.register("elevator_button",
        () -> new BlockItem(ELEVATOR_BUTTON.get(), new Item.Properties()));
    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<com.provinggrounds.block.ElevatorBlockEntity>> ELEVATOR_BE =
        BLOCK_ENTITIES.register("elevator", () -> BlockEntityType.Builder.of(com.provinggrounds.block.ElevatorBlockEntity::new, ELEVATOR.get()).build(null));
    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<com.provinggrounds.block.ElevatorButtonBlockEntity>> ELEVATOR_BUTTON_BE =
        BLOCK_ENTITIES.register("elevator_button", () -> BlockEntityType.Builder.of(com.provinggrounds.block.ElevatorButtonBlockEntity::new, ELEVATOR_BUTTON.get()).build(null));
    public static final RegistryObject<Item> ELEVATOR_ITEM = ITEMS.register("elevator",
        () -> new BlockItem(ELEVATOR.get(), new Item.Properties()));


    /** 跑酷起點、檢查點、返回（功能）、終點方塊；邏輯在 block/ParkourCourse。 */
    public static final RegistryObject<Block> PARKOUR_START = parkour("parkour_start", com.provinggrounds.block.ParkourBlock.Kind.START, MapColor.EMERALD);
    public static final RegistryObject<Block> PARKOUR_CHECKPOINT = parkour("parkour_checkpoint", com.provinggrounds.block.ParkourBlock.Kind.CHECKPOINT, MapColor.GOLD);
    public static final RegistryObject<Block> PARKOUR_FUNCTION = parkour("parkour_function", com.provinggrounds.block.ParkourBlock.Kind.RETURN, MapColor.LAPIS);
    public static final RegistryObject<Block> PARKOUR_END = parkour("parkour_end", com.provinggrounds.block.ParkourBlock.Kind.END, MapColor.COLOR_RED);
    public static final RegistryObject<Block> PARKOUR_STOP = parkour("parkour_stop", com.provinggrounds.block.ParkourBlock.Kind.STOP, MapColor.COLOR_GRAY);
    public static final RegistryObject<Item> PARKOUR_STOP_ITEM = parkourItem("parkour_stop", PARKOUR_STOP);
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

    /** 補血包生成器：上方浮著補血包，碰到就回滿血量與護盾，60 秒後再生成（block/HealPackSpawnerBlock）。 */
    public static final RegistryObject<Block> HEAL_PACK_SPAWNER = BLOCKS.register("heal_pack_spawner",
        () -> new com.provinggrounds.block.HealPackSpawnerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f, 6f).sound(SoundType.METAL)));
    public static final RegistryObject<Item> HEAL_PACK_SPAWNER_ITEM = ITEMS.register("heal_pack_spawner",
        () -> new BlockItem(HEAL_PACK_SPAWNER.get(), new Item.Properties()));
    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<com.provinggrounds.block.HealPackSpawnerBlockEntity>> HEAL_PACK_SPAWNER_BE =
        BLOCK_ENTITIES.register("heal_pack_spawner", () -> BlockEntityType.Builder.of(com.provinggrounds.block.HealPackSpawnerBlockEntity::new, HEAL_PACK_SPAWNER.get()).build(null));

    /** 滑索馬達座（第 26 批，霓虹深城）：成對出現，方塊實體記著另一端；沒有物品，只由地圖生成器放置（core/Zipline）。 */
    public static final RegistryObject<Block> ZIPLINE_ANCHOR = BLOCKS.register("zipline_anchor",
        () -> new com.provinggrounds.block.ZiplineAnchorBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
            .strength(1.5f, 6f).sound(SoundType.METAL).noOcclusion().noLootTable()));
    @SuppressWarnings("ConstantConditions")
    public static final RegistryObject<BlockEntityType<com.provinggrounds.block.ZiplineAnchorBlockEntity>> ZIPLINE_ANCHOR_BE =
        BLOCK_ENTITIES.register("zipline_anchor", () -> BlockEntityType.Builder.of(com.provinggrounds.block.ZiplineAnchorBlockEntity::new, ZIPLINE_ANCHOR.get()).build(null));

    /** 山吹城（第 27 批）：光滑岩壁、石垣、白灰泥牆（都不能攀爬、炸不壞）、城門門板、橋面、機關台、銀杏葉、山吹花。 */
    public static final RegistryObject<Block> GORGE_ROCK = slick("gorge_rock", MapColor.STONE, SoundType.STONE, 50f);
    public static final RegistryObject<Block> CASTLE_WALL = slick("castle_wall", MapColor.STONE, SoundType.STONE, 50f);
    public static final RegistryObject<Block> CASTLE_PLASTER = slick("castle_plaster", MapColor.SNOW, SoundType.STONE, 50f);
    public static final RegistryObject<Block> CASTLE_GATE = slick("castle_gate", MapColor.WOOD, SoundType.WOOD, -1f);
    public static final RegistryObject<Block> GORGE_BRIDGE_DECK = slick("gorge_bridge_deck", MapColor.WOOD, SoundType.WOOD, -1f);
    public static final RegistryObject<Block> MECHANISM_CONSOLE = castle("mechanism_console", () -> new com.provinggrounds.block.MechanismConsoleBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(-1f, 3600000f).sound(SoundType.STONE).noOcclusion().noLootTable().lightLevel(s -> 8)));
    public static final RegistryObject<Block> GINKGO_LEAVES = castle("ginkgo_leaves", () -> new net.minecraft.world.level.block.LeavesBlock(
        BlockBehaviour.Properties.copy(net.minecraft.world.level.block.Blocks.BIRCH_LEAVES).mapColor(MapColor.COLOR_YELLOW).noLootTable()));
    public static final RegistryObject<Block> YAMABUKI_FLOWER = castle("yamabuki_flower", () -> new net.minecraft.world.level.block.FlowerBlock(
        () -> net.minecraft.world.effect.MobEffects.SATURATION, 0, BlockBehaviour.Properties.copy(net.minecraft.world.level.block.Blocks.DANDELION).noLootTable()));

    /** 鐵灣港城碼頭與貨輪（第 29 批）：打不壞、炸不壞，可以攀爬。 */
    public static final java.util.Map<com.provinggrounds.block.PortBlocks.Part, RegistryObject<Block>> PORT = new java.util.EnumMap<>(com.provinggrounds.block.PortBlocks.Part.class);
    static {
        for (com.provinggrounds.block.PortBlocks.Part p : com.provinggrounds.block.PortBlocks.Part.values()) {
            PORT.put(p, castle(p.id, () -> new com.provinggrounds.block.PortBlocks.PortBlock(BlockBehaviour.Properties.of().mapColor(p.color)
                .strength(-1f, 3600000f).sound(p == com.provinggrounds.block.PortBlocks.Part.CONCRETE ? SoundType.STONE : SoundType.METAL)
                .noLootTable().lightLevel(s -> p == com.provinggrounds.block.PortBlocks.Part.LAMP ? 14 : 0))));
        }
    }
    /** 萬象大陸偵查氣球站與氣球實體（第 29 批）。 */
    public static final RegistryObject<Block> BALLOON_STATION = castle("balloon_station", () -> new com.provinggrounds.block.BalloonStationBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(-1f, 3600000f).sound(SoundType.METAL).noOcclusion().noLootTable()
            .lightLevel(s -> 6)));

    private static RegistryObject<Block> slick(String id, MapColor color, SoundType sound, float hardness) {
        return castle(id, () -> new com.provinggrounds.block.CastleBlocks.SlickBlock(
            BlockBehaviour.Properties.of().mapColor(color).strength(hardness, 3600000f).sound(sound).noLootTable()));
    }

    private static RegistryObject<Block> castle(String id, java.util.function.Supplier<Block> maker) {
        RegistryObject<Block> block = BLOCKS.register(id, maker);
        CASTLE_ITEMS.add(ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties())));
        return block;
    }

    /** 戰術拋繩梯：垂掛的繩梯方塊（只能用投擲物展開）、投擲物品、飛行中的實體。 */
    public static final RegistryObject<com.provinggrounds.block.RopeLadderBlock> ROPE_LADDER_BLOCK = BLOCKS.register("rope_ladder",
        () -> new com.provinggrounds.block.RopeLadderBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD)
            .strength(0.35f).sound(SoundType.LADDER).noOcclusion().noLootTable()));
    public static final RegistryObject<Item> ROPE_LADDER = ITEMS.register("rope_ladder",
        () -> new com.provinggrounds.item.RopeLadderItem(new Item.Properties().stacksTo(4)));
    public static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITIES =
        DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ProvingGroundsMod.MOD_ID);
    public static final RegistryObject<net.minecraft.world.entity.EntityType<com.provinggrounds.item.RopeLadderProjectile>> ROPE_LADDER_PROJECTILE =
        ENTITIES.register("rope_ladder", () -> net.minecraft.world.entity.EntityType.Builder
            .<com.provinggrounds.item.RopeLadderProjectile>of(com.provinggrounds.item.RopeLadderProjectile::new, net.minecraft.world.entity.MobCategory.MISC)
            .sized(0.18f, 0.18f).clientTrackingRange(8).updateInterval(2).build("rope_ladder"));

    /** 自製破片手榴彈（計畫書 44）：物品與共用的飛行實體。 */
    public static final RegistryObject<Item> FRAG_GRENADE = ITEMS.register("frag_grenade",
        () -> new com.provinggrounds.item.FragGrenadeItem(new Item.Properties().stacksTo(2)));
    public static final RegistryObject<Item> IMPACT_GRENADE = ITEMS.register("impact_grenade",
        () -> new com.provinggrounds.item.ImpactGrenadeItem(new Item.Properties().stacksTo(2)));
    public static final RegistryObject<Item> SMOKE_GRENADE = ITEMS.register("smoke_grenade",
        () -> new com.provinggrounds.item.SmokeGrenadeItem(new Item.Properties().stacksTo(2)));
    public static final RegistryObject<Item> INCENDIARY_GRENADE = ITEMS.register("incendiary_grenade",
        () -> new com.provinggrounds.item.IncendiaryGrenadeItem(new Item.Properties().stacksTo(2)));
    public static final RegistryObject<Item> FLASH_GRENADE = ITEMS.register("flash_grenade",
        () -> new com.provinggrounds.item.FlashGrenadeItem(new Item.Properties().stacksTo(2)));
    public static final RegistryObject<net.minecraft.world.entity.EntityType<com.provinggrounds.item.FireFieldEntity>> FIRE_FIELD =
        ENTITIES.register("fire_field", () -> net.minecraft.world.entity.EntityType.Builder
            .<com.provinggrounds.item.FireFieldEntity>of(com.provinggrounds.item.FireFieldEntity::new, net.minecraft.world.entity.MobCategory.MISC)
            .sized(1f, 1f).clientTrackingRange(10).updateInterval(20).fireImmune().build("fire_field"));
    public static final RegistryObject<net.minecraft.world.entity.EntityType<com.provinggrounds.special.entity.ReconBalloonEntity>> RECON_BALLOON =
        ENTITIES.register("recon_balloon", () -> net.minecraft.world.entity.EntityType.Builder
            .<com.provinggrounds.special.entity.ReconBalloonEntity>of(com.provinggrounds.special.entity.ReconBalloonEntity::new, net.minecraft.world.entity.MobCategory.MISC)
            .sized(2.2f, 3.0f).clientTrackingRange(24).updateInterval(2).fireImmune().noSave().build("recon_balloon"));
    public static final RegistryObject<net.minecraft.world.entity.EntityType<com.provinggrounds.item.SmokeCloudEntity>> SMOKE_CLOUD =
        ENTITIES.register("smoke_cloud", () -> net.minecraft.world.entity.EntityType.Builder
            .<com.provinggrounds.item.SmokeCloudEntity>of(com.provinggrounds.item.SmokeCloudEntity::new, net.minecraft.world.entity.MobCategory.MISC)
            .sized(1f, 1f).clientTrackingRange(10).updateInterval(1).fireImmune().build("smoke_cloud"));
    public static final RegistryObject<net.minecraft.world.entity.EntityType<com.provinggrounds.item.GrenadeEntity>> GRENADE_ENTITY =
        ENTITIES.register("grenade", () -> net.minecraft.world.entity.EntityType.Builder
            .<com.provinggrounds.item.GrenadeEntity>of(com.provinggrounds.item.GrenadeEntity::new, net.minecraft.world.entity.MobCategory.MISC)
            .sized(0.135f, 0.135f).clientTrackingRange(8).updateInterval(1).build("grenade"));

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
        () -> new com.provinggrounds.item.ArmorBatteryItem(false, new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<Item> EVOLUTION_CORE = ITEMS.register("evolution_core",
        () -> new com.provinggrounds.item.EvolutionCoreItem(new Item.Properties().rarity(Rarity.EPIC)));
    /** 迷你死鬥死亡補血包的外觀物品（綠色加號，只當掉落物外觀，不進任何分頁）。 */
    public static final RegistryObject<Item> HEAL_PACK = ITEMS.register("heal_pack", () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> MEDICAL_BANDAGE = ITEMS.register("medical_bandage",
        () -> new com.provinggrounds.item.MedicalItem(false, new Item.Properties()));
    public static final RegistryObject<Item> MEDICAL_SYRINGE = ITEMS.register("medical_syringe",
        () -> new com.provinggrounds.item.MedicalItem(true, new Item.Properties().rarity(Rarity.RARE)));
    public static final RegistryObject<Item> ARMOR_BATTERY_LARGE = ITEMS.register("armor_battery_large",
        () -> new com.provinggrounds.item.ArmorBatteryItem(true, new Item.Properties().rarity(Rarity.RARE)));

    /** 自製無縫連接戰術玻璃與玻璃片（無色、防眩光與 16 色）。 */
    public static final java.util.Map<TacticalGlassVariant, RegistryObject<PgTacticalGlassBlock>> TACTICAL_GLASS_BLOCKS = new java.util.EnumMap<>(TacticalGlassVariant.class);
    public static final java.util.Map<TacticalGlassVariant, RegistryObject<PgTacticalGlassPaneBlock>> TACTICAL_GLASS_PANE_BLOCKS = new java.util.EnumMap<>(TacticalGlassVariant.class);
    /** 戰術玻璃物品：先 18 種整格，再 18 種玻璃片（創造分頁順序）。 */
    public static final java.util.List<RegistryObject<Item>> TACTICAL_GLASS_ITEMS = new java.util.ArrayList<>();
    static {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            RegistryObject<PgTacticalGlassBlock> b = BLOCKS.register(v.id, () -> new PgTacticalGlassBlock(v));
            TACTICAL_GLASS_BLOCKS.put(v, b);
            TACTICAL_GLASS_ITEMS.add(ITEMS.register(v.id, () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            RegistryObject<PgTacticalGlassPaneBlock> b = BLOCKS.register(v.paneId, () -> new PgTacticalGlassPaneBlock(v));
            TACTICAL_GLASS_PANE_BLOCKS.put(v, b);
            TACTICAL_GLASS_ITEMS.add(ITEMS.register(v.paneId, () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    /** 計畫書 30：穿透戰術玻璃（整格與玻璃片各 18 種，只在創造分頁）。 */
    public static final java.util.Map<TacticalGlassVariant, RegistryObject<com.provinggrounds.block.PgPassGlassBlock>> PASS_GLASS_BLOCKS = new java.util.EnumMap<>(TacticalGlassVariant.class);
    public static final java.util.Map<TacticalGlassVariant, RegistryObject<com.provinggrounds.block.PgPassGlassPaneBlock>> PASS_GLASS_PANE_BLOCKS = new java.util.EnumMap<>(TacticalGlassVariant.class);
    public static final java.util.List<RegistryObject<Item>> PASS_GLASS_ITEMS = new java.util.ArrayList<>();
    static {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            RegistryObject<com.provinggrounds.block.PgPassGlassBlock> b = BLOCKS.register(com.provinggrounds.block.PgPassGlassBlock.idOf(v), () -> new com.provinggrounds.block.PgPassGlassBlock(v));
            PASS_GLASS_BLOCKS.put(v, b);
            PASS_GLASS_ITEMS.add(ITEMS.register(com.provinggrounds.block.PgPassGlassBlock.idOf(v), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            RegistryObject<com.provinggrounds.block.PgPassGlassPaneBlock> b = BLOCKS.register(com.provinggrounds.block.PgPassGlassPaneBlock.paneIdOf(v), () -> new com.provinggrounds.block.PgPassGlassPaneBlock(v));
            PASS_GLASS_PANE_BLOCKS.put(v, b);
            PASS_GLASS_ITEMS.add(ITEMS.register(com.provinggrounds.block.PgPassGlassPaneBlock.paneIdOf(v), () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    /** 強化戰術玻璃（整格與玻璃片各 18 種，只在創造分頁）：子彈打不穿、累積傷害才會破。 */
    public static final java.util.Map<TacticalGlassVariant, RegistryObject<com.provinggrounds.block.PgReinforcedGlassBlock>> REINFORCED_GLASS_BLOCKS = new java.util.EnumMap<>(TacticalGlassVariant.class);
    public static final java.util.Map<TacticalGlassVariant, RegistryObject<com.provinggrounds.block.PgReinforcedGlassPaneBlock>> REINFORCED_GLASS_PANE_BLOCKS = new java.util.EnumMap<>(TacticalGlassVariant.class);
    public static final java.util.List<RegistryObject<Item>> REINFORCED_GLASS_ITEMS = new java.util.ArrayList<>();
    static {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            RegistryObject<com.provinggrounds.block.PgReinforcedGlassBlock> b = BLOCKS.register(com.provinggrounds.block.PgReinforcedGlassBlock.idOf(v), () -> new com.provinggrounds.block.PgReinforcedGlassBlock(v));
            REINFORCED_GLASS_BLOCKS.put(v, b);
            REINFORCED_GLASS_ITEMS.add(ITEMS.register(com.provinggrounds.block.PgReinforcedGlassBlock.idOf(v), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            RegistryObject<com.provinggrounds.block.PgReinforcedGlassPaneBlock> b = BLOCKS.register(com.provinggrounds.block.PgReinforcedGlassPaneBlock.paneIdOf(v), () -> new com.provinggrounds.block.PgReinforcedGlassPaneBlock(v));
            REINFORCED_GLASS_PANE_BLOCKS.put(v, b);
            REINFORCED_GLASS_ITEMS.add(ITEMS.register(com.provinggrounds.block.PgReinforcedGlassPaneBlock.paneIdOf(v), () -> new BlockItem(b.get(), new Item.Properties())));
        }
    }

    public static PgTacticalGlassBlock tacticalGlass(TacticalGlassVariant variant) {
        return TACTICAL_GLASS_BLOCKS.get(variant).get();
    }

    public static PgTacticalGlassPaneBlock tacticalGlassPane(TacticalGlassVariant variant) {
        return TACTICAL_GLASS_PANE_BLOCKS.get(variant).get();
    }

    /** 管理員工具物品（計畫書 B6～B10），放在專屬的創造模式分頁「PG 管理工具」。 */
    public static final java.util.Map<com.provinggrounds.item.AdminToolItem.Tool, RegistryObject<Item>> ADMIN_TOOLS = new java.util.EnumMap<>(com.provinggrounds.item.AdminToolItem.Tool.class);
    static {
        for (com.provinggrounds.item.AdminToolItem.Tool t : com.provinggrounds.item.AdminToolItem.Tool.values()) {
            ADMIN_TOOLS.put(t, ITEMS.register(t.id, () -> new com.provinggrounds.item.AdminToolItem(t)));
        }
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

    /** 仿 PUBG 的背包畫面（附近所有物資箱與地面物品＋自己的背包與裝備，計劃書 34）。 */
    public static final RegistryObject<net.minecraft.world.inventory.MenuType<com.provinggrounds.block.PackMenu>> PACK_MENU =
        MENUS.register("pack", () -> net.minecraftforge.common.extensions.IForgeMenuType.create(
            (id, inv, buf) -> new com.provinggrounds.block.PackMenu(id, inv, buf)));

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
                out.accept(MAZE_LEAVES_ITEM.get());
                out.accept(ELEVATOR_ITEM.get()); out.accept(ELEVATOR_BUTTON_ITEM.get()); out.accept(ELEVATOR_DOOR_ITEM.get());
                CASTLE_ITEMS.forEach(r -> out.accept(r.get()));
                out.accept(HEAL_PACK_SPAWNER_ITEM.get());
                out.accept(PARKOUR_START_ITEM.get()); out.accept(PARKOUR_CHECKPOINT_ITEM.get());
                out.accept(PARKOUR_FUNCTION_ITEM.get()); out.accept(PARKOUR_END_ITEM.get()); out.accept(PARKOUR_STOP_ITEM.get());
                out.accept(BACKPACK_1.get()); out.accept(BACKPACK_2.get()); out.accept(BACKPACK_3.get());
                out.accept(ARMOR_BATTERY.get());
                out.accept(ARMOR_BATTERY_LARGE.get());
                out.accept(MEDICAL_BANDAGE.get()); out.accept(MEDICAL_SYRINGE.get());
                out.accept(EVOLUTION_CORE.get());
                out.accept(REVIVE_CARD.get());
                out.accept(ROPE_LADDER.get());
                out.accept(FRAG_GRENADE.get());
                out.accept(IMPACT_GRENADE.get());
                out.accept(SMOKE_GRENADE.get());
                out.accept(FLASH_GRENADE.get());
                out.accept(INCENDIARY_GRENADE.get());
                TACTICAL_GLASS_ITEMS.forEach(r -> out.accept(r.get()));
                REINFORCED_GLASS_ITEMS.forEach(r -> out.accept(r.get()));
                PASS_GLASS_ITEMS.forEach(r -> out.accept(r.get()));
                // 特殊物品（計畫書 4）與擊退盾：本模組所有物品都可以在創造模式拿到
                com.provinggrounds.special.SpecialRegistry.ITEM.values().forEach(r -> out.accept(r.get()));
                out.accept(com.provinggrounds.special.SpecialRegistry.SHIELD_HELD.get());
            })
            .build());

    private PGBlocks() {}

    private static RegistryObject<Block> airdropCrate() {
        RegistryObject<Block> block = BLOCKS.register("crate_airdrop", () -> new com.provinggrounds.block.AirdropCrateBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(2.5f).sound(SoundType.METAL).noOcclusion()
                .isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false)));
        ITEMS.register("crate_airdrop", () -> new com.provinggrounds.block.AirdropCrateItem(block.get(), new Item.Properties()));
        return block;
    }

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
            event.accept(ELEVATOR_BUTTON_ITEM);
            event.accept(HEAL_PACK_SPAWNER_ITEM);
            event.accept(PARKOUR_START_ITEM);
            event.accept(PARKOUR_CHECKPOINT_ITEM);
            event.accept(PARKOUR_FUNCTION_ITEM);
            event.accept(PARKOUR_END_ITEM);
            event.accept(PARKOUR_STOP_ITEM);
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BACKPACK_1);
            event.accept(BACKPACK_2);
            event.accept(BACKPACK_3);
        }
        if (event.getTabKey() == CreativeModeTabs.COLORED_BLOCKS) { TACTICAL_GLASS_ITEMS.forEach(event::accept); PASS_GLASS_ITEMS.forEach(event::accept); }
    }
}
