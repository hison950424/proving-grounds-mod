package com.provinggrounds.block;

/** 計畫書 30「戰術」穿透玻璃（玻璃片），行為同 {@link PgPassGlassBlock}。 */
public class PgPassGlassPaneBlock extends PgTacticalGlassPaneBlock {
    public PgPassGlassPaneBlock(TacticalGlassVariant variant) {
        super(variant, createProperties(variant).strength(0.3f, 3600000f));
    }

    public static String paneIdOf(TacticalGlassVariant v) { return PgPassGlassBlock.idOf(v) + "_pane"; }
}
