package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.provinggrounds.ProvingGroundsMod;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 檔案: ClientModEvents.java
 * 目的: 客戶端啟動時的註冊（只在客戶端載入）：
 *       HUD overlay，以及按鍵：打開主選單／大地圖（預設 M）、趴下／站起來（預設 C）。
 *       都可以在 選項 → 控制 → 按鍵設定 修改。
 */
@Mod.EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientModEvents {

    public static final KeyMapping OPEN_MENU = new KeyMapping(
        "key.provinggrounds.menu",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_M,
        "key.categories.provinggrounds");

    /** 趴下／站起來（預設 C）。 */
    public static final KeyMapping PRONE = new KeyMapping(
        "key.provinggrounds.prone",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_C,
        "key.categories.provinggrounds");

    private ClientModEvents() {}

    @SubscribeEvent
    public static void onRegisterOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("br_hud", HUD.OVERLAY);
        event.registerAboveAll("lobby_menu_hint", LobbyMenuHint.OVERLAY); // 大廳左下角「按下 [M] 打開選單」
        event.registerAboveAll("ping", ClientPing.OVERLAY); // 標點（不會被方塊擋住）
        event.registerAboveAll("arena_hud", ArenaHud.OVERLAY); // 團隊死鬥／佔點／槍王之王
        event.registerAboveAll("item_wheel", ClientWheel.OVERLAY);
        event.registerAboveAll("enemy_scanner", com.provinggrounds.special.client.ClientScanner.OVERLAY); // 敵人偵測器方位提示
        event.registerAboveAll("compass", Compass.OVERLAY);
        event.registerAboveAll("damage_indicator", DamageIndicator.OVERLAY);
        event.registerBelowAll("gas_haze", com.provinggrounds.special.client.ClientSpecial.GAS_OVERLAY); // 毒氣薄霧（在所有 HUD 下面）
        event.registerAboveAll("interact_hint", ClientInteract.HINT_OVERLAY); // 準星下方的 F 互動提示
        event.registerAboveAll("kill_hud", KillHud.OVERLAY); // 擊殺圖示與擊殺紀錄
        event.registerAboveAll("arena_world_hint", ArenaWorldRenderer.OVERLAY); // 據點箭頭、敵方重生區提示
        event.registerAboveAll("armor_paper_doll", ArmorPaperDollHud.OVERLAY); // 左下四部位護盾與電池讀條
        event.registerAboveAll("scoreboard", ScoreboardPanel.OVERLAY); // 戰績面板（Caps Lock）

        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "special_hotbar", com.provinggrounds.special.client.SpecialHotbar.OVERLAY); // 特殊物品快捷欄
    }

    @SubscribeEvent
    public static void onRegisterRenderers(net.minecraftforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.STATS_BOARD_BE.get(), StatsBoardRenderer::new);
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.HEAL_PACK_SPAWNER_BE.get(), HealPackSpawnerRenderer::new);
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.TOMBSTONE_BE.get(), TombstoneRenderer::new); // 墓碑外觀（靠近或瞄準時 65% 不透明）
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.ZIPLINE_ANCHOR_BE.get(), ZiplineRenderer::new); // 滑索纜線（第 26 批）
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.ELEVATOR_BUTTON_BE.get(), ElevatorButtonRenderer::new); // 呼叫按鈕的燈號與樓層（第 28 批）
        // 特殊物品的實體（計畫書 4）
        event.registerEntityRenderer(net.minecraft.world.entity.EntityType.ITEM, FlatItemRenderer::new); // 掉落物平躺（計劃書 38）
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.MINE.get(), com.provinggrounds.special.client.MineRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.DECOY.get(), com.provinggrounds.special.client.DecoyRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.BOOM_MELON.get(), com.provinggrounds.special.client.BoomMelonRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.PROJECTILE.get(), net.minecraft.client.renderer.entity.ThrownItemRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.registry.PGBlocks.ROPE_LADDER_PROJECTILE.get(), net.minecraft.client.renderer.entity.ThrownItemRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.registry.PGBlocks.GRENADE_ENTITY.get(), GrenadeRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.registry.PGBlocks.SMOKE_CLOUD.get(), SmokeCloudRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.registry.PGBlocks.RECON_BALLOON.get(), ReconBalloonRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.registry.PGBlocks.FIRE_FIELD.get(), FireFieldRenderer::new);
    }

    @SubscribeEvent
    public static void onClientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        com.provinggrounds.core.Footsteps.setLocalAudioHandler(com.provinggrounds.client.ClientSpatialAudio::play); // 本機腳步聲空間定位
        event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(
            com.provinggrounds.registry.PGBlocks.TOMBSTONE_MENU.get(), TombstoneScreen::new)); // 墓碑畫面
        event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(
            com.provinggrounds.registry.PGBlocks.PACK_MENU.get(), PackScreen::new)); // 仿 PUBG 背包畫面（0.68.0）
        // 戰術玻璃貼圖是半透明的，要用半透明圖層；無色玻璃中間全透明，用鏤空圖層（不會擋住後面的水、雲與粒子）
        event.enqueueWork(() -> {
            com.provinggrounds.registry.PGBlocks.TACTICAL_GLASS_BLOCKS.forEach((v, b) ->
                net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(b.get(), glassLayer(v)));
            com.provinggrounds.registry.PGBlocks.TACTICAL_GLASS_PANE_BLOCKS.forEach((v, b) ->
                net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(b.get(), glassLayer(v)));
            com.provinggrounds.registry.PGBlocks.REINFORCED_GLASS_BLOCKS.forEach((v, b) ->
                net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(b.get(), glassLayer(v)));
            com.provinggrounds.registry.PGBlocks.REINFORCED_GLASS_PANE_BLOCKS.forEach((v, b) ->
                net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(b.get(), glassLayer(v)));
            com.provinggrounds.registry.PGBlocks.PASS_GLASS_BLOCKS.forEach((v, b) ->
                net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(b.get(), glassLayer(v)));
            com.provinggrounds.registry.PGBlocks.PASS_GLASS_PANE_BLOCKS.forEach((v, b) ->
                net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(b.get(), glassLayer(v)));
        });
        // 降落傘打開時手上的傘包改用看不見的模型（models/item/parachute.json 的 overrides）
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
            com.provinggrounds.registry.PGBlocks.PARACHUTE.get(),
            new net.minecraft.resources.ResourceLocation(com.provinggrounds.ProvingGroundsMod.MOD_ID, "open"),
            (stack, level, entity, seed) -> com.provinggrounds.item.ParachuteItem.isOpen(stack) ? 1f : 0f));
        // 護甲電池依最優先那一顆「用掉的比例」換模型（滿／高／中／低，models/item/armor_battery.json 的 overrides）
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
            com.provinggrounds.registry.PGBlocks.ARMOR_BATTERY.get(),
            new net.minecraft.resources.ResourceLocation(com.provinggrounds.ProvingGroundsMod.MOD_ID, "charge_used"),
            (stack, level, entity, seed) -> 1f - com.provinggrounds.item.ArmorBatteryItem.chargeFraction(stack)));
    }

    private static net.minecraft.client.renderer.RenderType glassLayer(com.provinggrounds.block.TacticalGlassVariant v) {
        return v == com.provinggrounds.block.TacticalGlassVariant.CLEAR
            ? net.minecraft.client.renderer.RenderType.cutout() : net.minecraft.client.renderer.RenderType.translucent();
    }


    /** 額外模型：第一人稱的降落傘傘衣（沒有傘繩，不擋視野）。 */
    @SubscribeEvent
    public static void onRegisterModels(net.minecraftforge.client.event.ModelEvent.RegisterAdditional event) {
        event.register(LiftRenderer.PLATFORM);
        event.register(LiftRenderer.PANEL);
        for (net.minecraft.resources.ResourceLocation m : LiftRenderer.DOOR) event.register(m);
        event.register(ReconBalloonRenderer.MODEL);
        event.register(ParachuteRenderer.FP_MODEL);
    }

    @SubscribeEvent
    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_MENU);
        event.register(PRONE);
        event.register(com.provinggrounds.special.client.ClientSpecial.USE_KEY); // 使用特殊物品（預設 E）
        event.register(ClientWheel.THROW_KEY); // 切到投擲物格、長按開投擲物輪盤（預設 G）
        event.register(ClientMovement.QUIET_WALK); // 靜走（預設 Shift）
        event.register(ClientInteract.INTERACT); // 互動（預設 F；計畫書 5）
        event.register(ScoreboardPanel.KEY); // 戰績面板（預設 Caps Lock）
        event.register(ClientPing.KEY); // 標點（預設 X）
        event.register(ClientSpectate.NEXT); // 旁觀切換下一位（預設 ]）
        event.register(ClientSpectate.PREV); // 旁觀切換上一位（預設 [）
    }
}
