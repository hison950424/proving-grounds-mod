package com.provinggrounds.block;

/**
 * 檔案: PgReinforcedGlassBlock.java
 * 目的: 強化戰術玻璃（整格）：子彈打不穿，累積足夠傷害（約 300 顯示傷害，見 BlockDurability.hardnessOf）才會破，
 *   爆炸傷害加倍（GlassEvents.onExplosion）；受損只顯示原版裂痕，聲音與一般玻璃相同。外觀為同色玻璃加整圈深色金屬框。
 *   只與同一組（同色、同類別）的玻璃相連。
 */
public class PgReinforcedGlassBlock extends PgTacticalGlassBlock {
    public PgReinforcedGlassBlock(TacticalGlassVariant variant) {
        super(variant, createProperties(variant).strength(3f, 6f));
    }

    public static String idOf(TacticalGlassVariant v) { return "tactical_reinforced_" + v.colorKey + "_glass"; }
}
