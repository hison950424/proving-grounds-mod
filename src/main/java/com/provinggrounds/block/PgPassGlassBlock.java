package com.provinggrounds.block;

/**
 * 檔案: PgPassGlassBlock.java
 * 目的: 計畫書 30「戰術」穿透玻璃（整格）：外觀與連接沿用同色戰術連接玻璃，但子彈穿過（tacz:bullet_ignore）、
 *   近戰與爆炸都打不壞（爆炸抗性極高；BlockLedger.isGlass／isMeleeBreakable 與 PgGlassHelper 都排除它）。人與投擲物照樣被擋。
 */
public class PgPassGlassBlock extends PgTacticalGlassBlock {
    public PgPassGlassBlock(TacticalGlassVariant variant) {
        super(variant, createProperties(variant).strength(0.3f, 3600000f));
    }

    public static String idOf(TacticalGlassVariant v) { return "tactical_pass_" + v.colorKey + "_glass"; }
}
