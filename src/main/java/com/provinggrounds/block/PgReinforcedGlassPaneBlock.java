package com.provinggrounds.block;

/** 強化戰術玻璃（玻璃片），行為同 {@link PgReinforcedGlassBlock}。 */
public class PgReinforcedGlassPaneBlock extends PgTacticalGlassPaneBlock {
    public PgReinforcedGlassPaneBlock(TacticalGlassVariant variant) {
        super(variant, createProperties(variant).strength(3f, 6f));
    }

    public static String paneIdOf(TacticalGlassVariant v) { return PgReinforcedGlassBlock.idOf(v) + "_pane"; }
}
