package com.provinggrounds.block;

import com.provinggrounds.registry.PGBlocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.RegistryObject;

/**
 * 檔案: CastleBlocks.java
 * 目的: 山吹城（機關城）專用方塊的取用與判斷。單元測試沒有註冊本模組方塊時退回相近的原版方塊。
 */
public final class CastleBlocks {

    private CastleBlocks() {}

    /** 光滑岩壁、城牆、門板、橋面：不能攀爬、窺探、貼牆滑行，也炸不壞（由方塊強度決定）。 */
    public static class SlickBlock extends Block {
        public SlickBlock(Properties props) { super(props); }
    }

    /** 不能攀爬的方塊（core/WallClimb 用）。 */
    public static boolean unclimbable(BlockState s) { return s.getBlock() instanceof SlickBlock; }

    public static BlockState rock() { return of(PGBlocks.GORGE_ROCK, Blocks.STONE); }
    public static BlockState wall() { return of(PGBlocks.CASTLE_WALL, Blocks.STONE_BRICKS); }
    public static BlockState plaster() { return of(PGBlocks.CASTLE_PLASTER, Blocks.WHITE_CONCRETE); }
    public static BlockState gate() { return of(PGBlocks.CASTLE_GATE, Blocks.DARK_OAK_PLANKS); }
    public static BlockState deck() { return of(PGBlocks.GORGE_BRIDGE_DECK, Blocks.SPRUCE_PLANKS); }
    public static BlockState console() { return of(PGBlocks.MECHANISM_CONSOLE, Blocks.LODESTONE); }
    public static BlockState yamabuki() { return of(PGBlocks.YAMABUKI_FLOWER, Blocks.DANDELION); }
    public static Block ginkgoLeaves() { return of(PGBlocks.GINKGO_LEAVES, Blocks.BIRCH_LEAVES).getBlock(); }

    private static BlockState of(RegistryObject<? extends Block> block, Block fallback) {
        return (block.isPresent() ? block.get() : fallback).defaultBlockState();
    }
}
