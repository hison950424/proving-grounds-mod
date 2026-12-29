package com.provinggrounds.block;

import com.provinggrounds.lift.Lift;
import com.provinggrounds.lift.Lifts;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * 檔案: ElevatorBlockEntity.java（第 28 批）
 * 目的: 電梯底座的登記與存檔：載入時向 {@link Lifts} 登記；存著平台停在哪個高度、哪一場隨機過樓層。
 *   相連的底座只有主格（座標最小）會把整部電梯的狀態同步給客戶端。
 */
public class ElevatorBlockEntity extends BlockEntity {

    /** 平台表面高度（NaN＝沒存過，停在底座）。 */
    public double savedY = Double.NaN;
    public long savedEpoch;

    public ElevatorBlockEntity(BlockPos pos, BlockState state) { super(PGBlocks.ELEVATOR_BE.get(), pos, state); }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) Lifts.addBase(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        if (level != null) Lifts.removeBase(level, worldPosition);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (level != null) Lifts.removeBase(level, worldPosition);
        super.onChunkUnloaded();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (!Double.isNaN(savedY)) tag.putDouble("platform_y", savedY - worldPosition.getY()); // 存相對高度，結構複製到別處也對
        tag.putLong("epoch", savedEpoch);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        savedY = tag.contains("platform_y") ? tag.getDouble("platform_y") + worldPosition.getY() : Double.NaN;
        savedEpoch = tag.getLong("epoch");
    }

    @Override
    public CompoundTag getUpdateTag() {
        Lift l = level == null ? null : Lifts.byMaster(level, worldPosition);
        return l == null ? new CompoundTag() : Lifts.write(l);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) { apply(pkt.getTag()); }

    @Override
    public void handleUpdateTag(CompoundTag tag) { apply(tag); }

    private void apply(@Nullable CompoundTag tag) {
        if (level != null && level.isClientSide) Lifts.clientUpdate(level, worldPosition, tag);
    }
}
