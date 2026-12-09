package com.provinggrounds.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.serialization.MapCodec;
import com.provinggrounds.ProvingGroundsMod;
import com.provinggrounds.client.PgClientCompat;
import com.provinggrounds.gun.AttachmentSlot;
import com.provinggrounds.gun.GunDataHelper;
import com.provinggrounds.gun.WeaponDefinition;
import com.provinggrounds.item.ArmorBatteryItem;
import com.provinggrounds.item.ParachuteItem;
import com.provinggrounds.special.client.KnockbackShieldClientExt;
import com.provinggrounds.special.client.ShieldItemRenderer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperty;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterConditionalItemModelPropertyEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterRangeSelectItemModelPropertyEvent;
import net.neoforged.neoforge.client.event.RegisterSpecialModelRendererEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.jspecify.annotations.Nullable;

/**
 * 檔案: ClientModEvents.java
 * 目的: 客戶端啟動時的註冊（只在客戶端載入）：
 *       HUD layers，以及按鍵：打開主選單／大地圖（預設 M）、趴下／站起來（預設 C）。
 *       都可以在 選項 → 控制 → 按鍵設定 修改。
 */
@EventBusSubscriber(modid = ProvingGroundsMod.MOD_ID, value = Dist.CLIENT)
public final class ClientModEvents {

    public static final KeyMapping OPEN_MENU = new KeyMapping(
        "key.provinggrounds.menu",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_M,
        PgClientCompat.KEY_CATEGORY);

    /** 趴下／站起來（預設 C）。 */
    public static final KeyMapping PRONE = new KeyMapping(
        "key.provinggrounds.prone",
        KeyConflictContext.IN_GAME,
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_C,
        PgClientCompat.KEY_CATEGORY);

    private ClientModEvents() {}

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(ProvingGroundsMod.MOD_ID, name);
    }

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(id("br_hud"), HUD.OVERLAY);
        event.registerAboveAll(id("lobby_menu_hint"), LobbyMenuHint.OVERLAY); // 大廳左下角「按下 [M] 打開選單」
        event.registerAboveAll(id("ping"), ClientPing.OVERLAY); // 標點（不會被方塊擋住）
        event.registerAboveAll(id("arena_hud"), ArenaHud.OVERLAY); // 團隊死鬥／佔點／槍王之王
        event.registerAboveAll(id("item_wheel"), ClientWheel.OVERLAY);
        event.registerAboveAll(id("enemy_scanner"), com.provinggrounds.special.client.ClientScanner.OVERLAY); // 敵人偵測器方位提示
        event.registerAboveAll(id("compass"), Compass.OVERLAY);
        event.registerAboveAll(id("possess_hud"), PossessHud.OVERLAY); // 附身觀戰的快捷欄與狀態（計畫書 Y-02）
        event.registerAboveAll(id("damage_indicator"), DamageIndicator.OVERLAY);
        event.registerBelowAll(id("gas_haze"), com.provinggrounds.special.client.ClientSpecial.GAS_OVERLAY); // 毒氣薄霧（在所有 HUD 下面）
        event.registerAboveAll(id("interact_hint"), ClientInteract.HINT_OVERLAY); // 準星下方的 F 互動提示
        event.registerAboveAll(id("kill_hud"), KillHud.OVERLAY); // 擊殺圖示與擊殺紀錄
        event.registerAboveAll(id("arena_world_hint"), ArenaWorldRenderer.OVERLAY); // 據點箭頭、敵方重生區提示
        event.registerAboveAll(id("armor_paper_doll"), ArmorPaperDollHud.OVERLAY); // Phase 2 左側四部位戰術人形護甲 HUD
        event.registerAboveAll(id("pg_gun_hud"), ClientGunHudAndAds.OVERLAY); // v0.47.0 動態準心、高倍鏡遮罩與右下角彈藥 HUD
        event.registerAboveAll(id("pg_hitmarker"), PgHitMarkerHud.OVERLAY); // v0.47.0 準心命中標記
        event.registerAboveAll(id("scoreboard"), ScoreboardPanel.OVERLAY); // 戰績面板（Caps Lock）

        event.registerAbove(VanillaGuiLayers.HOTBAR, id("special_hotbar"), com.provinggrounds.special.client.SpecialHotbar.OVERLAY); // 特殊物品快捷欄
    }

    @SubscribeEvent
    public static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(com.provinggrounds.registry.PGBlocks.TOMBSTONE_MENU.get(), TombstoneScreen::new); // 墓碑畫面
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.STATS_BOARD_BE.get(), StatsBoardRenderer::new);
        event.registerBlockEntityRenderer(com.provinggrounds.registry.PGBlocks.TOMBSTONE_BE.get(), TombstoneRenderer::new);
        // 特殊物品的實體（計畫書 4）
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.MINE.get(), com.provinggrounds.special.client.MineRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.DECOY.get(), com.provinggrounds.special.client.DecoyRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.BOOM_MELON.get(), com.provinggrounds.special.client.BoomMelonRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.special.SpecialRegistry.PROJECTILE.get(), net.minecraft.client.renderer.entity.ThrownItemRenderer::new);
        event.registerEntityRenderer(com.provinggrounds.registry.PGBlocks.PG_THROWABLE.get(), net.minecraft.client.renderer.entity.ThrownItemRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(KnockbackShieldClientExt.create(), com.provinggrounds.special.SpecialRegistry.SHIELD_HELD.get());
    }

    @SubscribeEvent
    public static void onRegisterSpecialModelRenderers(RegisterSpecialModelRendererEvent event) {
        event.register(ShieldItemRenderer.ID, ShieldItemRenderer.Unbaked.MAP_CODEC);
    }

    @SubscribeEvent
    public static void onRegisterConditionalProperties(RegisterConditionalItemModelPropertyEvent event) {
        event.register(id("open"), ParachuteOpenProperty.MAP_CODEC);
        event.register(id("slide_locked"), SlideLockedProperty.MAP_CODEC);
    }

    @SubscribeEvent
    public static void onRegisterRangeProperties(RegisterRangeSelectItemModelPropertyEvent event) {
        event.register(id("weapon_category"), WeaponCategoryProperty.MAP_CODEC);
        event.register(id("weapon_id"), WeaponIdProperty.MAP_CODEC);
        event.register(id("attachment_id"), AttachmentIdProperty.MAP_CODEC);
        event.register(id("mounted_scope"), MountedScopeProperty.MAP_CODEC);
        event.register(id("mounted_muzzle"), MountedMuzzleProperty.MAP_CODEC);
        event.register(id("mounted_grip"), MountedGripProperty.MAP_CODEC);
        event.register(id("mounted_magazine"), MountedMagazineProperty.MAP_CODEC);
        event.register(id("charge_level"), BatteryChargeProperty.MAP_CODEC);
    }

    private record SlideLockedProperty() implements ConditionalItemModelProperty {
        static final MapCodec<SlideLockedProperty> MAP_CODEC = MapCodec.unit(new SlideLockedProperty());

        @Override
        public boolean get(ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity owner,
                           int seed, ItemDisplayContext ctx) {
            if (!GunDataHelper.isNativeGun(stack)) return false;
            if (GunDataHelper.isReloading(stack)) {
                if (GunDataHelper.isUnloading(stack) || !GunDataHelper.isEmptyReload(stack)) return false;
                int total = Math.max(1, GunDataHelper.getReloadTotalTicks(stack));
                int rem = GunDataHelper.getReloadRemainingTicks(stack);
                float progress = (total - rem) / (float) total;
                return progress < 0.80f;
            }
            if (!GunDataHelper.isReloading(stack) && owner == net.minecraft.client.Minecraft.getInstance().player) {
                long sinceShot = System.currentTimeMillis() - com.provinggrounds.gun.PgWeaponRuntime.clientLastShootTimeMs();
                if (sinceShot >= 0L && sinceShot < 52L) {
                    return true;
                }
            }
            return GunDataHelper.getAmmoCount(stack) <= 0;
        }

        @Override
        public MapCodec<SlideLockedProperty> type() {
            return MAP_CODEC;
        }
    }

    private record ParachuteOpenProperty() implements ConditionalItemModelProperty {
        static final MapCodec<ParachuteOpenProperty> MAP_CODEC = MapCodec.unit(new ParachuteOpenProperty());

        @Override
        public boolean get(ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity owner,
                           int seed, ItemDisplayContext ctx) {
            return ParachuteItem.isOpen(stack);
        }

        @Override
        public MapCodec<ParachuteOpenProperty> type() {
            return MAP_CODEC;
        }
    }

    private record WeaponCategoryProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<WeaponCategoryProperty> MAP_CODEC = MapCodec.unit(new WeaponCategoryProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            WeaponDefinition def = GunDataHelper.resolveWeapon(stack);
            return def != null ? def.category().modelPredicate : 0.0f;
        }

        @Override
        public MapCodec<WeaponCategoryProperty> type() {
            return MAP_CODEC;
        }
    }

    private record WeaponIdProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<WeaponIdProperty> MAP_CODEC = MapCodec.unit(new WeaponIdProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            String gid = GunDataHelper.getGunId(stack);
            if (gid == null) return -1.0f;
            return switch (gid) {
                case "akm" -> 0.0f;
                case "awm" -> 0.1f;
                case "glock19" -> 0.2f;
                case "m4a1" -> 0.3f;
                case "m870" -> 0.4f;
                case "mk14_ebr" -> 0.5f;
                case "mp5" -> 0.6f;
                case "vector" -> 0.7f;
                case "m416" -> 0.8f;        // 長槍模板：items/glock_17.json 的 0.75 門檻分派到 M416 組合模型
                default -> -1.0f;
            };
        }

        @Override
        public MapCodec<WeaponIdProperty> type() {
            return MAP_CODEC;
        }
    }

    private record AttachmentIdProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<AttachmentIdProperty> MAP_CODEC = MapCodec.unit(new AttachmentIdProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            String aid = GunDataHelper.getAttachmentItemId(stack);
            if (aid == null) return -1.0f;
            return switch (aid) {
                case "angled_grip" -> 0.0f;
                case "compensator" -> 0.1f;
                case "drum_mag" -> 0.2f;
                case "extended_mag" -> 0.3f;
                case "laser_sight" -> 0.4f;
                case "lightweight_stock" -> 0.5f;
                case "precision_mag" -> 0.6f;
                case "red_dot" -> 0.7f;
                case "scope_2x" -> 0.8f;
                case "scope_4x" -> 0.9f;
                case "scope_8x" -> 1.0f;
                case "suppressor" -> 1.1f;
                case "tactical_stock" -> 1.2f;
                case "vertical_grip" -> 1.3f;
                default -> -1.0f;
            };
        }

        @Override
        public MapCodec<AttachmentIdProperty> type() {
            return MAP_CODEC;
        }
    }

    private record MountedScopeProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<MountedScopeProperty> MAP_CODEC = MapCodec.unit(new MountedScopeProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            String aid = GunDataHelper.getAttachment(stack, AttachmentSlot.SCOPE);
            if (aid == null) return 0.0f;
            return switch (aid) {          // Glock 只有 0.5 門檻（紅點）；長槍另有 2x／4x／8x
                case "red_dot" -> 1.0f;
                case "scope_2x" -> 2.0f;
                case "scope_4x" -> 3.0f;
                case "scope_8x" -> 4.0f;
                default -> 0.0f;
            };
        }

        @Override public MapCodec<MountedScopeProperty> type() { return MAP_CODEC; }
    }

    private record MountedMuzzleProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<MountedMuzzleProperty> MAP_CODEC = MapCodec.unit(new MountedMuzzleProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            String aid = GunDataHelper.getAttachment(stack, AttachmentSlot.MUZZLE);
            if ("compensator".equals(aid)) return 1.0f;
            if ("suppressor".equals(aid)) return 2.0f;
            return 0.0f;
        }

        @Override public MapCodec<MountedMuzzleProperty> type() { return MAP_CODEC; }
    }

    private record MountedGripProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<MountedGripProperty> MAP_CODEC = MapCodec.unit(new MountedGripProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            String aid = GunDataHelper.getAttachment(stack, AttachmentSlot.GRIP);
            if ("angled_grip".equals(aid)) return 1.0f;
            if ("laser_sight".equals(aid)) return 2.0f;
            if ("vertical_grip".equals(aid)) return 3.0f;
            return 0.0f;
        }

        @Override public MapCodec<MountedGripProperty> type() { return MAP_CODEC; }
    }

    private record MountedMagazineProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<MountedMagazineProperty> MAP_CODEC = MapCodec.unit(new MountedMagazineProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            String aid = GunDataHelper.getAttachment(stack, AttachmentSlot.MAGAZINE);
            return "extended_mag".equals(aid) ? 1.0f : 0.0f;
        }

        @Override public MapCodec<MountedMagazineProperty> type() { return MAP_CODEC; }
    }

    private record BatteryChargeProperty() implements RangeSelectItemModelProperty {
        static final MapCodec<BatteryChargeProperty> MAP_CODEC = MapCodec.unit(new BatteryChargeProperty());

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
            return (float) (ArmorBatteryItem.primaryCharge(stack) / ArmorBatteryItem.MAX_CHARGE);
        }

        @Override
        public MapCodec<BatteryChargeProperty> type() {
            return MAP_CODEC;
        }
    }

    @SubscribeEvent
    public static void onRegisterRenderStateModifiers(RegisterRenderStateModifiersEvent event) {
        PgClientCompat.registerRenderStateModifiers(event);
    }

    @SubscribeEvent
    public static void onRegisterRenderPipelines(net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent event) {
        event.registerPipeline(PgClientCompat.SEE_THROUGH_QUADS_PIPELINE);
        event.registerPipeline(PgClientCompat.SEE_THROUGH_LINES_PIPELINE);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        com.provinggrounds.core.Footsteps.setLocalAudioHandler(com.provinggrounds.client.ClientSpatialAudio::play);
        com.provinggrounds.modes.br.BRMovement.setClientJumpTakeoffHook(p -> {
            if (p instanceof net.minecraft.client.player.LocalPlayer lp) {
                com.provinggrounds.ui.ClientAirStrafe.onJumpTakeoff(lp);
            }
        });
        com.provinggrounds.compat.GunCompat.onShoot(e -> {
            if (e.level().isClientSide() && e == net.minecraft.client.Minecraft.getInstance().player) {
                com.provinggrounds.client.ClientModeAudio.markCombatActivity();
            }
        });
        com.provinggrounds.compat.GunCompat.setClientTriggerHeld(e -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            return mc.player != null && e == mc.player && mc.gui.screen() == null && mc.options.keyAttack.isDown();
        });
        ClientGunInput.setEmptyTriggerReloadHook(ClientGunHudAndAds::requestReloadFromTrigger);
    }

    @SubscribeEvent
    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.registerCategory(PgClientCompat.KEY_CATEGORY);
        event.register(OPEN_MENU);
        event.register(PRONE);
        event.register(com.provinggrounds.special.client.ClientSpecial.USE_KEY); // 使用特殊物品（預設 Q）
        event.register(ClientMovement.QUIET_WALK); // 靜走（預設 Shift）
        event.register(ClientInteract.INTERACT); // 互動（預設 F；計畫書 5）
        event.register(ScoreboardPanel.KEY); // 戰績面板（預設 Caps Lock）
        event.register(ClientPing.KEY); // 標點（預設 X）
        event.register(ClientGunInput.CYCLE_FIRE_MODE); // 切換射擊模式（預設 B）
        event.register(ClientGunInput.TOGGLE_LASER); // 切換戰術紅外線（預設 V）
        event.register(ClientGunInput.ADS_HOLD); // 按住開鏡（預設滑鼠右鍵；與點一下開鏡二選一）
        event.register(ClientGunInput.ADS_TOGGLE); // 點一下開鏡（預設未綁定）
        event.register(ClientGunHudAndAds.RELOAD_KEY); // 戰術／空倉換彈（預設 R）
        event.register(ClientGunHudAndAds.ATTACH_MENU_KEY); // 原生配件快速改裝（預設 Z）
    }
}
