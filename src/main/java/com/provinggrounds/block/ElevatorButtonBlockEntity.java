package com.provinggrounds.block;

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
import java.util.Objects;

/** 電梯呼叫按鈕的登記（第 28 批）：記著自己屬於哪部電梯（主格位置，同步給客戶端畫亮燈與目前樓層；不存檔，載入時重算）。 */
public class ElevatorButtonBlockEntity extends BlockEntity {

    @Nullable private BlockPos lift;

    public ElevatorButtonBlockEntity(BlockPos pos, BlockState state) { super(PGBlocks.ELEVATOR_BUTTON_BE.get(), pos, state); }

    /** 所屬電梯的主格；沒有電梯回傳 null。 */
    @Nullable
    public BlockPos lift() { return lift; }

    public void setLift(@Nullable BlockPos master) {
        if (Objects.equals(lift, master)) return;
        lift = master;
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) Lifts.addButton(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        if (level != null) Lifts.removeButton(level, worldPosition);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (level != null) Lifts.removeButton(level, worldPosition);
        super.onChunkUnloaded();
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag t = new CompoundTag();
        if (lift != null) t.putLong("lift", lift.asLong());
        return t;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) { apply(pkt.getTag()); }

    @Override
    public void handleUpdateTag(CompoundTag tag) { apply(tag); }

    private void apply(@Nullable CompoundTag tag) {
        lift = tag != null && tag.contains("lift") ? BlockPos.of(tag.getLong("lift")) : null;
    }
}
