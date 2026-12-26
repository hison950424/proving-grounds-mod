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

    /** 新版渲染器是否正在接手（ClientGrenadeHand 據此停用自己的畫法）。 */
    public static boolean active() { return renderer("frag_grenade") != null; }
}
