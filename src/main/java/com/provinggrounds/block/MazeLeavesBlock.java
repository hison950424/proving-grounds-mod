package com.provinggrounds.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 檔案: MazeLeavesBlock.java
 * 目的: 計畫書 27「鬼打牆」迷宮專用樹葉：外觀像樹葉、不透明擋視線、擋人（不加入 minecraft:leaves 標籤，所以不套用原版樹葉的可走入規則）。
 *   子彈穿過並扣耐久（TaczBlockShapeMixin → DeployedStructures）。只有道具會放，沒有合成。
 */
public class MazeLeavesBlock extends Block {
    public MazeLeavesBlock() {
        super(BlockBehaviour.Properties.of().strength(0.2f).sound(SoundType.AZALEA_LEAVES).isValidSpawn((s, l, p, t) -> false));
    }
}
