package com.provinggrounds.block;

import com.provinggrounds.core.Zipline;
import com.provinggrounds.registry.PGBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;

/**
 * 檔案: ZiplineAnchorBlockEntity.java（第 26 批）
 * 目的: 記著滑索另一端的馬達座位置（存檔、同步給客戶端畫纜線）；載入時登記到 {@link Zipline} 的馬達座清單。
 */
public class ZiplineAnchorBlockEntity extends BlockEntity {

    @Nullable
    private BlockPos partner;

    public ZiplineAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(PGBlocks.ZIPLINE_ANCHOR_BE.get(), pos, state);
    }

    @Nullable
    public BlockPos partner() { return partner; }

    public void setPartner(@Nullable BlockPos p) {
        this.partner = p == null ? null : p.immutable();
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) Zipline.register(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        if (level != null) Zipline.unregister(level, worldPosition);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (level != null) Zipline.unregister(level, worldPosition);
        super.onChunkUnloaded();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (partner != null) tag.put("partner", NbtUtils.writeBlockPos(partner));
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        partner = tag.contains("partner") ? NbtUtils.readBlockPos(tag.getCompound("partner")) : null;
    }

    @Override
    public CompoundTag getUpdateTag() { return saveWithoutMetadata(); }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        CompoundTag t = pkt.getTag();
        if (t != null) load(t);
    }

    /** 纜線畫在兩端之間：可視範圍涵蓋整條線。 */
    @Override
    public AABB getRenderBoundingBox() {
        AABB box = new AABB(worldPosition).inflate(1.0);
        return partner == null ? box : box.minmax(new AABB(partner).inflate(1.0));
    }
}
