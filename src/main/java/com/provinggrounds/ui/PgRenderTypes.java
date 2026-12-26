package com.provinggrounds.ui;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

/**
 * 檔案: PgRenderTypes.java（只在客戶端）
 * 目的: 自訂繪製類型。textBackgroundNoDepth＝原版文字展示實體的背景（textBackground）但不寫入深度：
 *   原版版本會把半透明背景的整塊矩形寫進深度，之後才畫的實體、掉落物、半透明方塊隔著它就被蓋掉（看起來像物品消失）。
 *   用法見 mixin/TextDisplayDepthMixin。
 */
public final class PgRenderTypes extends RenderType {
    private PgRenderTypes(String n, VertexFormat f, VertexFormat.Mode m, int b, boolean a, boolean s, Runnable setup, Runnable clear) {
        super(n, f, m, b, a, s, setup, clear);
    }

    private static RenderType textBackgroundNoDepth;

    public static RenderType textBackgroundNoDepth() {
        if (textBackgroundNoDepth == null) {
            textBackgroundNoDepth = RenderType.create("pg_text_background_no_depth", DefaultVertexFormat.POSITION_COLOR_LIGHTMAP,
                VertexFormat.Mode.QUADS, 1536, false, true,
                RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_TEXT_BACKGROUND_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setLightmapState(LIGHTMAP)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));
        }
        return textBackgroundNoDepth;
    }
}
