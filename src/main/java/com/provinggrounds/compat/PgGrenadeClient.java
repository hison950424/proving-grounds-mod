package com.provinggrounds.compat;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraftforge.fml.ModList;

/**
 * 檔案: PgGrenadeClient.java（只在客戶端，計畫書 50）
 * 目的: 給 GrenadeItem 的 IClientItemExtensions 用的入口（com.tacz 只能在 compat/）。
 *   沒裝 TaCZ、或 TaCZ 載入我們的資產失敗時回傳 null，手榴彈照舊用 ClientGrenadeHand 自己畫。
 */
public final class PgGrenadeClient {
    private static final java.util.Map<String, PgGrenadeRenderer> RENDERERS = new java.util.HashMap<>();
    private static boolean broken;

    private PgGrenadeClient() {}

    /** TaCZ 接手第一人稱時回傳渲染器，否則 null。 */
    public static BlockEntityWithoutLevelRenderer renderer(String asset) {
        if (broken || !ModList.get().isLoaded("tacz")) return null;
        try {
            PgGrenadeRenderer renderer = RENDERERS.computeIfAbsent(asset, PgGrenadeRenderer::new);
            return renderer.ensureBuilt() ? renderer : null;
        } catch (Throwable t) {
            broken = true;
            return null;
        }
    }

    /** 護甲電池（小型／大型）：同一套 TaCZ 動畫流程，貼圖依電量換（與物品模型的 charge_used 門檻一致）。 */
    public static BlockEntityWithoutLevelRenderer batteryRenderer(boolean large) {
        if (broken || !ModList.get().isLoaded("tacz")) return null;
        try {
            String key = large ? "battery_large" : "battery";
            PgGrenadeRenderer renderer = RENDERERS.computeIfAbsent(key, k -> new PgGrenadeRenderer(
                new net.minecraft.resources.ResourceLocation("provinggrounds", "item/" + (large ? "armor_battery_large" : "armor_battery") + "_geo"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "textures/item/" + (large ? "armor_battery_large" : "armor_battery") + ".png"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "item/battery"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "battery_state_machine"),
                large ? null : stack -> {
                    float used = 1f - com.provinggrounds.item.ArmorBatteryItem.chargeFraction(stack);
                    String n = used >= 0.66f ? "armor_battery_low" : used >= 0.33f ? "armor_battery_mid" : used >= 0.01f ? "armor_battery_high" : "armor_battery";
                    return new net.minecraft.resources.ResourceLocation("provinggrounds", "textures/item/" + n + ".png");
                }, com.provinggrounds.core.EquipLock.ITEM_PUT * 50L * 2));
            return renderer.ensureBuilt() ? renderer : null;
        } catch (Throwable t) {
            broken = true;
            return null;
        }
    }

    /** 戰術拋繩梯：與特殊道具丟出類同一套（方塊彈體貼繩梯圖示、破片手榴彈動畫、沒有插銷的狀態機）。 */
    public static BlockEntityWithoutLevelRenderer ropeRenderer() {
        if (broken || !ModList.get().isLoaded("tacz")) return null;
        try {
            PgGrenadeRenderer renderer = RENDERERS.computeIfAbsent("rope_ladder", k -> new PgGrenadeRenderer(
                new net.minecraft.resources.ResourceLocation("provinggrounds", "throwable/special_throw_geo"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "textures/item/rope_ladder.png"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "throwable/frag_grenade"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "special_throw_state_machine"),
                null, com.provinggrounds.core.EquipLock.GRENADE_PUT * 50L));
            return renderer.ensureBuilt() ? renderer : null;
        } catch (Throwable t) {
            broken = true;
            return null;
        }
    }

    /** 自製醫療用品（繃帶／針頭）：同一套電池動畫（雙手把東西壓進胸口），模型原創。 */
    public static BlockEntityWithoutLevelRenderer medicalRenderer(boolean large) {
        if (broken || !ModList.get().isLoaded("tacz")) return null;
        try {
            String n = large ? "medical_syringe" : "medical_bandage";
            PgGrenadeRenderer renderer = RENDERERS.computeIfAbsent(n, k -> new PgGrenadeRenderer(
                new net.minecraft.resources.ResourceLocation("provinggrounds", "item/" + n + "_geo"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "textures/item/medical_atlas.png"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "item/" + n),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "battery_state_machine"),
                null, com.provinggrounds.core.EquipLock.ITEM_PUT * 50L * 2));
            return renderer.ensureBuilt() ? renderer : null;
        } catch (Throwable t) {
            broken = true;
            return null;
        }
    }

    /** 進化核心：同一套電池動畫（壓進胸口），模型是原創的水晶。 */
    public static BlockEntityWithoutLevelRenderer coreRenderer() {
        if (broken || !ModList.get().isLoaded("tacz")) return null;
        try {
            PgGrenadeRenderer renderer = RENDERERS.computeIfAbsent("evolution_core", k -> new PgGrenadeRenderer(
                new net.minecraft.resources.ResourceLocation("provinggrounds", "item/evolution_core_geo"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "textures/item/evolution_core.png"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "item/battery"),
                new net.minecraft.resources.ResourceLocation("provinggrounds", "battery_state_machine"),
                null, com.provinggrounds.core.EquipLock.ITEM_PUT * 50L * 2));
            return renderer.ensureBuilt() ? renderer : null;
        } catch (Throwable t) {
            broken = true;
            return null;
        }
    }

    /** 新版渲染器是否正在接手（ClientGrenadeHand 據此停用自己的畫法）。 */
    public static boolean active() { return renderer("frag_grenade") != null; }
}
