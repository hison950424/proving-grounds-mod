package com.provinggrounds.registry;

import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.block.AltarBlock;
import com.provinggrounds.block.AltarBlockEntity;
import com.provinggrounds.block.CrateBlock;
import com.provinggrounds.block.CrateBlockEntity;
import com.provinggrounds.block.ParkourBlock;
import com.provinggrounds.block.PgTacticalGlassBlock;
import com.provinggrounds.block.PgTacticalGlassPaneBlock;
import com.provinggrounds.block.RopeLadderBlock;
import com.provinggrounds.block.StatsBoardBlock;
import com.provinggrounds.block.StatsBoardBlockEntity;
import com.provinggrounds.block.TacticalGlassVariant;
import com.provinggrounds.block.TombstoneBlock;
import com.provinggrounds.block.TombstoneBlockEntity;
import com.provinggrounds.block.TombstoneMenu;
import com.provinggrounds.gun.AmmoType;
import com.provinggrounds.gun.AttachmentDefinition;
import com.provinggrounds.gun.AttachmentSlot;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.GunDefinitionRegistry;
import com.provinggrounds.gun.PgAmmoItem;
import com.provinggrounds.gun.PgAttachmentItem;
import com.provinggrounds.gun.PgGunItem;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.item.AdminToolItem;
import com.provinggrounds.item.AiTacticalAnalyzerItem;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.BackpackItem;
import com.provinggrounds.item.ParachuteItem;
import com.provinggrounds.item.PgFlashShieldItem;
import com.provinggrounds.item.PgMedkitItem;
import com.provinggrounds.item.PgMeleeItem;
import com.provinggrounds.item.PgThrowableEntity;
import com.provinggrounds.item.PgThrowableItem;
import com.provinggrounds.special.SpecialRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.Map;

/**
 * 檔案: PGBlocks.java
 * 目的: 計畫書 v0.49.0 (49-04) — NeoForge 26.3 核心方塊、方塊實體、實體、選單、物品與創造模式分頁註冊表。
 */
public final class PGBlocks {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, ProvingGroundsMod.MOD_ID);
    public static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(ProvingGroundsMod.MOD_ID);

    public static final DeferredBlock<CrateBlock> CRATE_LOW     = crate("crate_low", MapColor.WOOD, SoundType.WOOD);
    public static final DeferredBlock<CrateBlock> CRATE_MID     = crate("crate_mid", MapColor.METAL, SoundType.METAL);
    public static final DeferredBlock<CrateBlock> CRATE_HIGH    = crate("crate_high", MapColor.GOLD, SoundType.METAL);
    public static final DeferredBlock<CrateBlock> CRATE_AIRDROP = crate("crate_airdrop", MapColor.GOLD, SoundType.METAL);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CrateBlockEntity>> CRATE_BE =
        BLOCK_ENTITIES.register("crate", () -> new BlockEntityType<>(CrateBlockEntity::new,
            CRATE_LOW.get(), CRATE_MID.get(), CRATE_HIGH.get(), CRATE_AIRDROP.get()));

    /** 復活祭壇（兩格高，就緒時亮度 7）。 */
    public static final DeferredBlock<AltarBlock> ALTAR = BLOCKS.registerBlock("altar", AltarBlock::new,
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3.0f, 1200f).sound(SoundType.STONE)
            .lightLevel(s -> s.getValue(AltarBlock.READY) ? 7 : 0));
    public static final DeferredItem<BlockItem> ALTAR_ITEM = ITEMS.registerSimpleBlockItem("altar", ALTAR);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AltarBlockEntity>> ALTAR_BE =
        BLOCK_ENTITIES.register("altar", () -> new BlockEntityType<>(AltarBlockEntity::new, ALTAR.get()));

    /** 墓碑：BR 淘汰時收納身上所有物品，一局結束清除（不掉落、一般玩家不能破壞）。 */
    public static final DeferredBlock<TombstoneBlock> TOMBSTONE = BLOCKS.registerBlock("tombstone", TombstoneBlock::new,
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(-1.0f, 3600000f).sound(SoundType.STONE).noOcclusion());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TombstoneBlockEntity>> TOMBSTONE_BE =
        BLOCK_ENTITIES.register("tombstone", () -> new BlockEntityType<>(TombstoneBlockEntity::new, TOMBSTONE.get()));

    /** 數據看板（計畫書 B5）：只有 OP 或創造模式能擺放、破壞。 */
    public static final DeferredBlock<StatsBoardBlock> STATS_BOARD = BLOCKS.registerBlock("stats_board", StatsBoardBlock::new,
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(1.5f, 3600000f).sound(SoundType.WOOD));
    public static final DeferredItem<BlockItem> STATS_BOARD_ITEM = ITEMS.registerSimpleBlockItem("stats_board", STATS_BOARD);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StatsBoardBlockEntity>> STATS_BOARD_BE =
        BLOCK_ENTITIES.register("stats_board", () -> new BlockEntityType<>(StatsBoardBlockEntity::new, STATS_BOARD.get()));

    /** 電梯方塊：站在上面跳躍 = 傳送到正上方的電梯、蹲下 = 傳送到正下方的電梯。 */
    public static final DeferredBlock<Block> ELEVATOR = BLOCKS.registerSimpleBlock("elevator",
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f, 6f).sound(SoundType.METAL));
    public static final DeferredItem<BlockItem> ELEVATOR_ITEM = ITEMS.registerSimpleBlockItem("elevator", ELEVATOR);

    /** 跑酷起點、檢查點、返回（功能）、終點方塊。 */
    public static final DeferredBlock<ParkourBlock> PARKOUR_START = parkour("parkour_start", ParkourBlock.Kind.START, MapColor.EMERALD);
    public static final DeferredBlock<ParkourBlock> PARKOUR_CHECKPOINT = parkour("parkour_checkpoint", ParkourBlock.Kind.CHECKPOINT, MapColor.GOLD);
    public static final DeferredBlock<ParkourBlock> PARKOUR_FUNCTION = parkour("parkour_function", ParkourBlock.Kind.RETURN, MapColor.LAPIS);
    public static final DeferredBlock<ParkourBlock> PARKOUR_END = parkour("parkour_end", ParkourBlock.Kind.END, MapColor.COLOR_RED);
    public static final DeferredItem<BlockItem> PARKOUR_START_ITEM = ITEMS.registerSimpleBlockItem("parkour_start", PARKOUR_START);
    public static final DeferredItem<BlockItem> PARKOUR_CHECKPOINT_ITEM = ITEMS.registerSimpleBlockItem("parkour_checkpoint", PARKOUR_CHECKPOINT);
    public static final DeferredItem<BlockItem> PARKOUR_FUNCTION_ITEM = ITEMS.registerSimpleBlockItem("parkour_function", PARKOUR_FUNCTION);
    public static final DeferredItem<BlockItem> PARKOUR_END_ITEM = ITEMS.registerSimpleBlockItem("parkour_end", PARKOUR_END);

    private static DeferredBlock<ParkourBlock> parkour(String id, ParkourBlock.Kind kind, MapColor color) {
        return BLOCKS.registerBlock(id, props -> new ParkourBlock(kind, props),
            () -> BlockBehaviour.Properties.of().mapColor(color).strength(1.5f, 6f).sound(SoundType.METAL));
    }

    public static final DeferredItem<Item> REVIVE_CARD = ITEMS.registerItem("revive_card",
        props -> new Item(props.stacksTo(1).rarity(Rarity.RARE)));

    /** 降落傘與傘衣模型。 */
    public static final DeferredItem<ParachuteItem> PARACHUTE = ITEMS.registerItem("parachute",
        props -> new ParachuteItem(props.stacksTo(1)));
    public static final DeferredItem<Item> PARACHUTE_CANOPY = ITEMS.registerItem("parachute_canopy",
        props -> new Item(props.stacksTo(1)));

    /** 一～三級背包與護甲電池。 */
    public static final DeferredItem<BackpackItem> BACKPACK_1 = ITEMS.registerItem("backpack_1",
        props -> new BackpackItem(1, props));
    public static final DeferredItem<BackpackItem> BACKPACK_2 = ITEMS.registerItem("backpack_2",
        props -> new BackpackItem(2, props.rarity(Rarity.UNCOMMON)));
    public static final DeferredItem<BackpackItem> BACKPACK_3 = ITEMS.registerItem("backpack_3",
        props -> new BackpackItem(3, props.rarity(Rarity.EPIC)));
    public static final DeferredItem<ArmorBatteryItem> ARMOR_BATTERY = ITEMS.registerItem("armor_battery",
        props -> new ArmorBatteryItem(props.rarity(Rarity.UNCOMMON)));

    /** 管理員工具物品（計畫書 B6～B10）。 */
    public static final Map<AdminToolItem.Tool, DeferredItem<AdminToolItem>> ADMIN_TOOLS = new EnumMap<>(AdminToolItem.Tool.class);
    static {
        for (AdminToolItem.Tool t : AdminToolItem.Tool.values()) {
            ADMIN_TOOLS.put(t, ITEMS.registerItem(t.id, props -> new AdminToolItem(t, props)));
        }
    }

    /** [AZ-01] 原生無縫連接戰術玻璃方塊與對應物品（18 變體）。 */
    public static final Map<TacticalGlassVariant, DeferredBlock<PgTacticalGlassBlock>> TACTICAL_GLASS_BLOCKS =
        new EnumMap<>(TacticalGlassVariant.class);
    public static final Map<TacticalGlassVariant, DeferredItem<BlockItem>> TACTICAL_GLASS_ITEMS =
        new EnumMap<>(TacticalGlassVariant.class);
    /** [v0.51.0] 原生水平／垂直雙向無縫連接戰術玻璃片與對應物品（18 變體）。 */
    public static final Map<TacticalGlassVariant, DeferredBlock<PgTacticalGlassPaneBlock>> TACTICAL_GLASS_PANE_BLOCKS =
        new EnumMap<>(TacticalGlassVariant.class);
    public static final Map<TacticalGlassVariant, DeferredItem<BlockItem>> TACTICAL_GLASS_PANE_ITEMS =
        new EnumMap<>(TacticalGlassVariant.class);
    static {
        for (TacticalGlassVariant v : TacticalGlassVariant.values()) {
            DeferredBlock<PgTacticalGlassBlock> b = BLOCKS.registerBlock(v.id,
                props -> new PgTacticalGlassBlock(v, props),
                () -> PgTacticalGlassBlock.createProperties(v));
            TACTICAL_GLASS_BLOCKS.put(v, b);
            TACTICAL_GLASS_ITEMS.put(v, ITEMS.registerSimpleBlockItem(v.id, b));

            DeferredBlock<PgTacticalGlassPaneBlock> pane = BLOCKS.registerBlock(v.paneId,
                props -> new PgTacticalGlassPaneBlock(v, props),
                () -> PgTacticalGlassPaneBlock.createProperties(v));
            TACTICAL_GLASS_PANE_BLOCKS.put(v, pane);
            TACTICAL_GLASS_PANE_ITEMS.put(v, ITEMS.registerSimpleBlockItem(v.paneId, pane));
        }
    }

    public static PgTacticalGlassBlock tacticalGlass(TacticalGlassVariant variant) {
        return TACTICAL_GLASS_BLOCKS.get(variant).get();
    }

    public static PgTacticalGlassPaneBlock tacticalGlassPane(TacticalGlassVariant variant) {
        return TACTICAL_GLASS_PANE_BLOCKS.get(variant).get();
    }

    /** 戰術槍械（v0.52.1 單一模板武器架構 glock_17）、五大配件槽位與彈藥（彈匣/彈殼保留純 3D 動畫模型不佔用背包實體物品）。 */
    public static final DeferredItem<PgGunItem> GLOCK_17 = ITEMS.registerItem("glock_17", PgGunItem::new);
    public static final DeferredItem<PgAttachmentItem> PG_SCOPE = ITEMS.registerItem("pg_scope",
        props -> new PgAttachmentItem(AttachmentSlot.SCOPE, props));
    public static final DeferredItem<PgAttachmentItem> PG_MUZZLE = ITEMS.registerItem("pg_muzzle",
        props -> new PgAttachmentItem(AttachmentSlot.MUZZLE, props));
    public static final DeferredItem<PgAttachmentItem> PG_GRIP = ITEMS.registerItem("pg_grip",
        props -> new PgAttachmentItem(AttachmentSlot.GRIP, props));
    public static final DeferredItem<PgAttachmentItem> PG_MAGAZINE = ITEMS.registerItem("pg_magazine",
        props -> new PgAttachmentItem(AttachmentSlot.MAGAZINE, props));
    public static final DeferredItem<PgAttachmentItem> PG_STOCK = ITEMS.registerItem("pg_stock",
        props -> new PgAttachmentItem(AttachmentSlot.STOCK, props));

    public static final DeferredItem<PgAmmoItem> LIGHT_AMMO = ITEMS.registerItem("light_ammo",
        props -> new PgAmmoItem(AmmoType.LIGHT_AMMO, props));
    public static final DeferredItem<PgAmmoItem> HEAVY_AMMO = ITEMS.registerItem("heavy_ammo",
        props -> new PgAmmoItem(AmmoType.HEAVY_AMMO, props));
    public static final DeferredItem<PgAmmoItem> SNIPER_AMMO = ITEMS.registerItem("sniper_ammo",
        props -> new PgAmmoItem(AmmoType.SNIPER_AMMO, props));
    public static final DeferredItem<PgAmmoItem> SHOTGUN_AMMO = ITEMS.registerItem("shotgun_ammo",
        props -> new PgAmmoItem(AmmoType.SHOTGUN_AMMO, props));

    /** 原生醫療用品、投擲物、閃光盾與近戰武器。 */
    public static final DeferredItem<PgMedkitItem> AI2 = ITEMS.registerItem("ai2",
        props -> new PgMedkitItem(PgMedkitItem.Tier.AI2, props));
    public static final DeferredItem<PgMedkitItem> CARFAK = ITEMS.registerItem("carfak",
        props -> new PgMedkitItem(PgMedkitItem.Tier.CARFAK, props));
    public static final DeferredItem<PgMedkitItem> SURV12 = ITEMS.registerItem("surv12",
        props -> new PgMedkitItem(PgMedkitItem.Tier.SURV12, props));

    public static final DeferredItem<PgThrowableItem> M67 = ITEMS.registerItem("m67",
        props -> new PgThrowableItem(PgThrowableItem.Kind.M67, props));
    public static final DeferredItem<PgThrowableItem> RGN = ITEMS.registerItem("rgn",
        props -> new PgThrowableItem(PgThrowableItem.Kind.RGN, props));
    public static final DeferredItem<PgThrowableItem> MOLOTOV = ITEMS.registerItem("molotov",
        props -> new PgThrowableItem(PgThrowableItem.Kind.MOLOTOV, props));
    public static final DeferredItem<PgThrowableItem> FLASH_GRENADE = ITEMS.registerItem("flash_grenade",
        props -> new PgThrowableItem(PgThrowableItem.Kind.FLASH_GRENADE, props));
    /** 戰術可拋繩梯方塊（頂端錨定鋼爪＋垂掛 10 格攀爬梯）。 */
    public static final DeferredBlock<RopeLadderBlock> ROPE_LADDER_BLOCK = BLOCKS.registerBlock("rope_ladder", RopeLadderBlock::new,
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(0.35f).sound(SoundType.LADDER).noOcclusion());

    public static final DeferredItem<PgThrowableItem> SMOKE_GRENADE = ITEMS.registerItem("smoke_grenade",
        props -> new PgThrowableItem(PgThrowableItem.Kind.SMOKE_GRENADE, props));
    public static final DeferredItem<PgThrowableItem> ROPE_LADDER = ITEMS.registerItem("rope_ladder",
        props -> new PgThrowableItem(PgThrowableItem.Kind.ROPE_LADDER, props));
    public static final DeferredItem<PgFlashShieldItem> FLASH_SHIELD = ITEMS.registerItem("flash_shield",
        PgFlashShieldItem::new);

    public static final DeferredItem<PgMeleeItem> TACTICAL_DAGGER = ITEMS.registerItem("tactical_dagger",
        props -> new PgMeleeItem(PgMeleeItem.Style.DAGGER, props));
    public static final DeferredItem<PgMeleeItem> KARAMBIT = ITEMS.registerItem("karambit",
        props -> new PgMeleeItem(PgMeleeItem.Style.KARAMBIT, props));
    public static final DeferredItem<PgMeleeItem> BASEBALL_BAT = ITEMS.registerItem("baseball_bat",
        props -> new PgMeleeItem(PgMeleeItem.Style.BASEBALL_BAT, props));

    public static final DeferredHolder<EntityType<?>, EntityType<PgThrowableEntity>> PG_THROWABLE =
        ENTITIES.registerEntityType("pg_throwable", PgThrowableEntity::new, MobCategory.MISC,
            b -> b.sized(0.25f, 0.25f).clientTrackingRange(8).updateInterval(2));

    public static Item attachmentItem(AttachmentSlot slot) {
        return switch (slot) {
            case SCOPE -> PG_SCOPE.get();
            case MUZZLE -> PG_MUZZLE.get();
            case GRIP -> PG_GRIP.get();
            case MAGAZINE -> PG_MAGAZINE.get();
            case STOCK -> PG_STOCK.get();
        };
    }

    public static Item ammoItem(AmmoType type) {
        return switch (type) {
            case LIGHT_AMMO -> LIGHT_AMMO.get();
            case HEAVY_AMMO -> HEAVY_AMMO.get();
            case SNIPER_AMMO -> SNIPER_AMMO.get();
            case SHOTGUN_AMMO -> SHOTGUN_AMMO.get();
        };
    }

    /** AI 戰術除錯分析儀。 */
    public static final DeferredItem<AiTacticalAnalyzerItem> AI_TACTICAL_ANALYZER =
        ITEMS.registerItem("ai_tactical_analyzer", AiTacticalAnalyzerItem::new);

    /** 墓碑畫面（跟物品欄一樣的分區）。 */
    public static final DeferredRegister<MenuType<?>> MENUS =
        DeferredRegister.create(BuiltInRegistries.MENU, ProvingGroundsMod.MOD_ID);
    public static final DeferredHolder<MenuType<?>, MenuType<TombstoneMenu>> TOMBSTONE_MENU =
        MENUS.register("tombstone", () -> new MenuType<>(TombstoneMenu::new, FeatureFlags.DEFAULT_FLAGS));

    /**
     * 創造模式分頁：槍械／配件／彈藥／醫療用品／戰術道具／管理與建築。
     * 每個分頁掃描 PGBlocks.ITEMS 與 SpecialRegistry.ITEMS 的全部註冊項，依 {@link PgCreativeCategory#of} 自動歸類，
     * 新物品只要落在正確分類（類別預設、實作 {@link PgCreativeCategory.Marked} 或 OVERRIDES）就會出現在對應分頁。
     * 註冊順序＝分頁顯示順序。
     */
    public static final DeferredRegister<CreativeModeTab> TABS =
        DeferredRegister.create(BuiltInRegistries.CREATIVE_MODE_TAB, ProvingGroundsMod.MOD_ID);
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> WEAPONS_TAB =
        categoryTab(PgCreativeCategory.WEAPONS, () -> new ItemStack(GLOCK_17.get()));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ATTACHMENTS_TAB =
        categoryTab(PgCreativeCategory.ATTACHMENTS, () -> GunDataHelper.createAttachmentStack("red_dot"));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> AMMO_TAB =
        categoryTab(PgCreativeCategory.AMMO, () -> new ItemStack(LIGHT_AMMO.get()));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MEDICAL_TAB =
        categoryTab(PgCreativeCategory.MEDICAL, () -> new ItemStack(CARFAK.get()));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TACTICAL_TAB =
        categoryTab(PgCreativeCategory.TACTICAL, () -> new ItemStack(M67.get()));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ADMIN_TAB =
        categoryTab(PgCreativeCategory.ADMIN, () -> new ItemStack(ADMIN_TOOLS.get(AdminToolItem.Tool.FLOAT_TEXT).get()));

    private static DeferredHolder<CreativeModeTab, CreativeModeTab> categoryTab(PgCreativeCategory category,
                                                                               java.util.function.Supplier<ItemStack> icon) {
        return TABS.register(category.tabId, () -> CreativeModeTab.builder()
            .title(Component.translatable(category.translationKey()))
            .icon(icon)
            .displayItems((params, out) -> {
                for (DeferredHolder<Item, ? extends Item> entry : allModItems()) {
                    Item item = entry.get();
                    if (PgCreativeCategory.of(entry.getId().getPath(), item) == category) {
                        acceptExpanded(item, out);
                    }
                }
            })
            .build());
    }

    /** 本模組全部已註冊物品（註冊順序）：PGBlocks 在前、特殊道具在後。 */
    public static java.util.List<DeferredHolder<Item, ? extends Item>> allModItems() {
        java.util.List<DeferredHolder<Item, ? extends Item>> all = new java.util.ArrayList<>(ITEMS.getEntries());
        all.addAll(SpecialRegistry.ITEMS.getEntries());
        return all;
    }

    /** 槍械依武器定義、配件依同槽位的配件定義各展開一個物品；其他物品原樣放入。 */
    private static void acceptExpanded(Item item, CreativeModeTab.Output out) {
        if (item instanceof PgGunItem) {
            for (WeaponDefinition w : GunDefinitionRegistry.allWeapons()) {
                out.accept(GunDataHelper.createGunStack(w.id(), true));
            }
        } else if (item instanceof PgAttachmentItem attachment) {
            for (AttachmentDefinition a : GunDefinitionRegistry.allAttachments()) {
                if (a.slot() == attachment.slot()) {
                    out.accept(GunDataHelper.createAttachmentStack(a.id()));
                }
            }
        } else {
            out.accept(item);
        }
    }

    private PGBlocks() {}

    private static DeferredBlock<CrateBlock> crate(String name, MapColor color, SoundType sound) {
        DeferredBlock<CrateBlock> block = BLOCKS.registerBlock(name, CrateBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(color).strength(2.5f).sound(sound));
        ITEMS.registerSimpleBlockItem(name, block);
        return block;
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        TABS.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(PGBlocks::onBuildCreativeTabContents);
    }

    private static void onBuildCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
        // 已透過 PgCreativeCategory 六個專屬分頁註冊完畢，預留事件掛鉤供跨版本相容。
    }
}
