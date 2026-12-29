package com.provinggrounds.block;

import com.provinggrounds.core.MatchArmor;
import com.provinggrounds.modes.br.BRDowned;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * 檔案: HealPackSpawnerBlockEntity.java
 * 目的: 補血包生成器的冷卻與「碰到就吃」（伺服器）。血量或護盾有缺的人碰到上方那一格就回滿，60 秒後再生成；
 *   旁觀、倒地、血盾都滿的人碰到不消耗。放在哪裡都有作用（只有管理員拿得到這個方塊）。
 */
public class HealPackSpawnerBlockEntity extends BlockEntity {

    public static final int COOLDOWN = 60 * 20;
    /** 下次生成的世界時間（game time）。 */
    private long readyAt;

    public HealPackSpawnerBlockEntity(BlockPos pos, BlockState state) {
        super(PGBlocks.HEAL_PACK_SPAWNER_BE.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, HealPackSpawnerBlockEntity be) {
        long now = level.getGameTime();
        if (!state.getValue(HealPackSpawnerBlock.READY)) {
            if (be.readyAt - now > COOLDOWN) be.readyAt = now + COOLDOWN; // 用 /clone 或結構複製到別的存檔：時間不同步時最多等一輪
            if (now >= be.readyAt) level.setBlock(pos, state.setValue(HealPackSpawnerBlock.READY, true), Block.UPDATE_ALL);
            return;
        }
        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, new AABB(pos.above()).inflate(0.2, 0, 0.2))) {
            if (!p.isAlive() || p.isSpectator() || BRDowned.isDowned(p) || !MatchArmor.hurt(p)) continue;
            MatchArmor.healFull(p);
            if (com.provinggrounds.venue.VenueCombat.inDeathmatch(p)) com.provinggrounds.achieve.AchEvents.add(p.getUUID(), com.provinggrounds.achieve.AchMode.MINI, com.provinggrounds.achieve.AchCatalog.HEAL_PACKS);
            be.readyAt = now + COOLDOWN;
            be.setChanged();
            level.setBlock(pos, state.setValue(HealPackSpawnerBlock.READY, false), Block.UPDATE_ALL);
            return;
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putLong("ready_at", readyAt);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        readyAt = tag.getLong("ready_at");
    }

    /** 補血包畫在方塊上方：可視範圍往上加一格。 */
    @Override
    public AABB getRenderBoundingBox() { return new AABB(worldPosition).expandTowards(0, 1.5, 0); }
}
